package com.tsuro.weights.hardware

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

data class CalibrationRow(
    val pointIndex: Double,
    val kg: Double,
    val adcRaw: Double,
)

data class ParsedMotherboardFrame(
    val sampleIndex: Int,
    val battRaw: Int,
    val rawForces: DoubleArray,
    val leftKg: Double,
    val centerKg: Double,
    val rightKg: Double,
    val totalKg: Double,
    val leftPct: Int,
)

data class MotherboardSnapshot(
    val status: String = "disconnected", // "disconnected" | "connecting" | "connected" | "simulating"
    val deviceName: String = "",
    val totalKg: Double = 0.0,
    val leftKg: Double = 0.0,
    val rightKg: Double = 0.0,
    val leftPct: Int = 50,
    val batteryPct: Int? = null,
    val ledColor: String = "off",
    val calibratedFactory: Boolean = false,
    val errorMessage: String = "",
)

class MotherboardBleManager(private val context: Context) {
    companion object {
        val UART_SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val UART_TX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val UART_RX: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        val LED_SERVICE: UUID = UUID.fromString("10ababcd-15e1-28ff-de13-725bea03b127")
        val LED_RED: UUID = UUID.fromString("10ab1524-15e1-28ff-de13-725bea03b127")
        val LED_GREEN: UUID = UUID.fromString("10ab1525-15e1-28ff-de13-725bea03b127")
        val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        const val PACKET_HEX_LEN = 32

        val DEFAULT_LINEAR_CALIBRATION: List<List<CalibrationRow>> = List(3) {
            listOf(
                CalibrationRow(0.0, 0.0, 0.0),
                CalibrationRow(1.0, 100.0, 100_000.0),
            )
        }

        fun applySensorCalibration(sample: Int, calibrationRows: List<CalibrationRow>): Double {
            if (calibrationRows.size < 2) {
                return sample / 1000.0
            }
            val zeroCalibration = calibrationRows[0].adcRaw
            var sign = 1.0
            var s = sample.toDouble()
            if (s < zeroCalibration) {
                sign = -1.0
                s = -s
            }
            var finalKg = 0.0
            var matched = false
            for (i in 1 until calibrationRows.size) {
                val cStart = calibrationRows[i - 1].adcRaw
                val cEnd = calibrationRows[i].adcRaw
                if (s < cEnd || i == calibrationRows.lastIndex) {
                    val denom = cEnd - cStart
                    finalKg = if (abs(denom) > 1e-6) {
                        calibrationRows[i - 1].kg + ((s - cStart) / denom) * (calibrationRows[i].kg - calibrationRows[i - 1].kg)
                    } else {
                        calibrationRows[i].kg
                    }
                    matched = true
                    break
                }
            }
            return if (matched) sign * finalKg else 0.0
        }

        fun parseCalibrationLine(line: String): Pair<Int, CalibrationRow>? {
            val trimmed = line.trim()
            if (trimmed.count { it == ',' } != 3) return null
            val parts = trimmed.split(',').map { it.trim().toDoubleOrNull() }
            if (parts.size != 4 || parts.any { it == null || !it.isFinite() }) return null
            val sensorIdx = parts[0]!!.toInt()
            if (sensorIdx !in 0..2 || parts[0] != sensorIdx.toDouble()) return null
            return sensorIdx to CalibrationRow(
                pointIndex = parts[1]!!,
                kg = parts[2]!!,
                adcRaw = parts[3]!!,
            )
        }

        fun parseHexPacket(
            hexLine: String,
            calibrationData: List<List<CalibrationRow>> = DEFAULT_LINEAR_CALIBRATION,
            tareOffsets: DoubleArray = DoubleArray(3),
        ): ParsedMotherboardFrame? {
            val clean = hexLine.trim()
            if (clean.length != PACKET_HEX_LEN || !clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                return null
            }
            val bytes = IntArray(16) { idx ->
                clean.substring(idx * 2, idx * 2 + 2).toInt(16)
            }
            val sampleIndex = bytes[0] or (bytes[1] shl 8)
            val battRaw = bytes[2] or (bytes[3] shl 8)

            val rawForces = DoubleArray(3)
            for (i in 0..2) {
                val off = 4 + 3 * i
                var raw = bytes[off] or (bytes[off + 1] shl 8) or (bytes[off + 2] shl 16)
                if (raw >= 0x7FFFFF) {
                    raw -= 0x1000000
                }
                val calRows = calibrationData.getOrNull(i)?.takeIf { it.size >= 2 }
                    ?: DEFAULT_LINEAR_CALIBRATION[i]
                rawForces[i] = applySensorCalibration(raw, calRows)
            }

            // Invert Center & Right load cells per Griptonite Motherboard physical strain-gauge orientation
            rawForces[1] *= -1.0
            rawForces[2] *= -1.0

            val leftKg = rawForces[0] - tareOffsets.getOrElse(0) { 0.0 }
            val centerKg = rawForces[1] - tareOffsets.getOrElse(1) { 0.0 }
            val rightKg = rawForces[2] - tareOffsets.getOrElse(2) { 0.0 }
            val totalKg = max(0.0, round((leftKg + centerKg + rightKg) * 10.0) / 10.0)

            val posL = max(0.0, leftKg + max(0.0, centerKg) * 0.5)
            val posR = max(0.0, rightKg + max(0.0, centerKg) * 0.5)
            val lrSum = posL + posR
            val leftPct = if (lrSum >= 3.0) ((posL / lrSum) * 100.0).roundToInt().coerceIn(0, 100) else 50

            return ParsedMotherboardFrame(
                sampleIndex = sampleIndex,
                battRaw = battRaw,
                rawForces = rawForces,
                leftKg = round(leftKg * 10.0) / 10.0,
                centerKg = round(centerKg * 10.0) / 10.0,
                rightKg = round(rightKg * 10.0) / 10.0,
                totalKg = totalKg,
                leftPct = leftPct,
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val blePrefs = context.getSharedPreferences("weights_ble_devices", Context.MODE_PRIVATE)
    private val _live = MutableStateFlow(MotherboardSnapshot())
    val live: StateFlow<MotherboardSnapshot> = _live.asStateFlow()

    private val gattOpMutex = Mutex()
    private var activeGatt: BluetoothGatt? = null
    private var uartTxChar: BluetoothGattCharacteristic? = null
    private var ledRedChar: BluetoothGattCharacteristic? = null
    private var ledGreenChar: BluetoothGattCharacteristic? = null

    private var pendingDescriptorDeferred: CompletableDeferred<Boolean>? = null
    private var pendingWriteDeferred: CompletableDeferred<Boolean>? = null
    private var pendingReadDeferred: CompletableDeferred<ByteArray?>? = null
    private var calibrationReadyDeferred: CompletableDeferred<Unit>? = null
    private var calibrationQuietJob: Job? = null

    private var scanCallback: ScanCallback? = null
    private var scanJob: Job? = null

    private var readingCalibration = false
    private val calibrationData: Array<MutableList<CalibrationRow>> = Array(3) { mutableListOf() }
    private var tareOffsets = DoubleArray(3)
    private val autoTareSamples = mutableListOf<DoubleArray>()
    private var autoTareDone = false
    private var lastRawCells = DoubleArray(3)
    private val rxByteBuffer = ArrayList<Byte>(128)

    private fun adapter(): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    @SuppressLint("MissingPermission")
    fun connect() {
        disconnect()
        val bt = adapter()
        val scanner = bt?.bluetoothLeScanner
        if (bt == null || !bt.isEnabled || scanner == null) {
            _live.value = MotherboardSnapshot(
                status = "disconnected",
                errorMessage = "Enable Bluetooth to pair Griptonite Motherboard, or use Demo Pull mode.",
            )
            return
        }

        val savedMac = blePrefs.getString("motherboard_mac", null)?.trim().orEmpty()
        _live.value = MotherboardSnapshot(status = "connecting", deviceName = "Motherboard")

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val advName = result.scanRecord?.deviceName ?: runCatching { dev.name }.getOrNull()
                val hasNusUuid = result.scanRecord?.serviceUuids?.any { it.uuid == UART_SERVICE } == true
                val matchesSavedMac = savedMac.isNotEmpty() && dev.address.equals(savedMac, ignoreCase = true)
                val matchesName = advName?.contains("Motherboard", ignoreCase = true) == true ||
                    advName?.contains("Griptonite", ignoreCase = true) == true
                val matchesAnonymousNus = advName.isNullOrBlank() && hasNusUuid

                if (matchesSavedMac || matchesName || matchesAnonymousNus) {
                    stopScan()
                    blePrefs.edit().putString("motherboard_mac", dev.address).apply()
                    connectGatt(dev, advName)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                stopScan()
                _live.value = MotherboardSnapshot(
                    status = "disconnected",
                    errorMessage = "BLE scan failed (code $errorCode). Check Bluetooth permissions.",
                )
            }
        }
        scanCallback = cb
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { scanner.startScan(null, settings, cb) }
            .onFailure { err ->
                _live.value = MotherboardSnapshot(
                    status = "disconnected",
                    errorMessage = err.message ?: "Could not start Motherboard BLE scan.",
                )
                return
            }

        scanJob = scope.launch {
            delay(10_000L)
            if (_live.value.status == "connecting" && activeGatt == null) {
                stopScan()
                _live.value = MotherboardSnapshot(
                    status = "disconnected",
                    errorMessage = "No Griptonite Motherboard found nearby — pull/tap board to wake it or use Demo Force slider.",
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        val cb = scanCallback ?: return
        scanCallback = null
        runCatching { adapter()?.bluetoothLeScanner?.stopScan(cb) }
    }

    @SuppressLint("MissingPermission")
    private fun connectGatt(device: BluetoothDevice, advertisedName: String? = null) {
        val name = advertisedName?.takeIf { it.isNotBlank() }
            ?: runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "Motherboard"

        rxByteBuffer.clear()
        autoTareSamples.clear()
        autoTareDone = false
        tareOffsets = DoubleArray(3)
        readingCalibration = false

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    runCatching { gatt.close() }
                    if (activeGatt === gatt) {
                        activeGatt = null
                        uartTxChar = null
                        ledRedChar = null
                        ledGreenChar = null
                    }
                    scope.launch {
                        if (_live.value.status != "simulating") {
                            _live.value = MotherboardSnapshot(status = "disconnected")
                        }
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val svc = gatt.getService(UART_SERVICE)
                val rx = svc?.getCharacteristic(UART_RX)
                val tx = svc?.getCharacteristic(UART_TX)
                if (status != BluetoothGatt.GATT_SUCCESS || rx == null || tx == null) {
                    gatt.disconnect()
                    return
                }
                uartTxChar = tx
                val ledSvc = gatt.getService(LED_SERVICE)
                ledRedChar = ledSvc?.getCharacteristic(LED_RED)
                ledGreenChar = ledSvc?.getCharacteristic(LED_GREEN)
                val battChar = gatt.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)

                scope.launch {
                    bootstrapMotherboardSession(gatt, name, rx, tx, battChar)
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                pendingDescriptorDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                pendingWriteDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                pendingReadDeferred?.complete(if (status == BluetoothGatt.GATT_SUCCESS) value else null)
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    pendingReadDeferred?.complete(
                        if (status == BluetoothGatt.GATT_SUCCESS) characteristic.value else null,
                    )
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (characteristic.uuid == UART_RX) {
                    onUartBytes(value)
                }
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == UART_RX) {
                    characteristic.value?.let { onUartBytes(it) }
                }
            }
        }

        activeGatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun bootstrapMotherboardSession(
        gatt: BluetoothGatt,
        name: String,
        rx: BluetoothGattCharacteristic,
        tx: BluetoothGattCharacteristic,
        battChar: BluetoothGattCharacteristic?,
    ) {
        // 1. Enable UART_RX notifications and wait for CCCD descriptor write completion
        val notifyOk = gattOpMutex.withLock {
            gatt.setCharacteristicNotification(rx, true)
            val desc = rx.getDescriptor(CCCD_UUID) ?: return@withLock true
            val def = CompletableDeferred<Boolean>()
            pendingDescriptorDeferred = def
            val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
            } else {
                desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                gatt.writeDescriptor(desc)
            }
            if (!started) {
                pendingDescriptorDeferred = null
                false
            } else {
                withTimeoutOrNull(2500L) { def.await() } ?: false
            }
        }
        if (!notifyOk) {
            gatt.disconnect()
            return
        }

        // 2. Optional Battery Level read
        var battPct: Int? = null
        if (battChar != null) {
            val battBytes = gattOpMutex.withLock {
                val def = CompletableDeferred<ByteArray?>()
                pendingReadDeferred = def
                val started = gatt.readCharacteristic(battChar)
                if (!started) {
                    pendingReadDeferred = null
                    null
                } else {
                    withTimeoutOrNull(1200L) { def.await() }
                }
            }
            if (battBytes != null && battBytes.isNotEmpty()) {
                battPct = (battBytes[0].toInt() and 0xFF).coerceIn(0, 100)
            }
        }

        // 3. Request factory piecewise calibration table ('C') if not already loaded
        if (calibrationData.any { it.size < 2 }) {
            calibrationData.forEach { it.clear() }
            val calDef = CompletableDeferred<Unit>()
            calibrationReadyDeferred = calDef
            readingCalibration = true
            writeCharacteristicBytes(gatt, tx, "C".toByteArray(StandardCharsets.US_ASCII))
            withTimeoutOrNull(1600L) { calDef.await() }
            readingCalibration = false
            calibrationReadyDeferred = null
            calibrationQuietJob?.cancel()
        }

        val hasFactoryCal = calibrationData.all { it.size >= 2 }
        _live.value = MotherboardSnapshot(
            status = "connected",
            deviceName = name,
            batteryPct = battPct,
            calibratedFactory = hasFactoryCal,
        )

        // 4. Start 30 Hz load-cell stream with bare "S30" (no trailing CRLF, which stops streaming!)
        writeCharacteristicBytes(gatt, tx, "S30".toByteArray(StandardCharsets.US_ASCII))
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun writeCharacteristicBytes(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray,
    ): Boolean = gattOpMutex.withLock {
        val def = CompletableDeferred<Boolean>()
        pendingWriteDeferred = def
        val writeType = if ((characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(characteristic, bytes, writeType) == BluetoothGatt.GATT_SUCCESS
        } else {
            characteristic.writeType = writeType
            characteristic.value = bytes
            gatt.writeCharacteristic(characteristic)
        }
        if (!started) {
            pendingWriteDeferred = null
            false
        } else {
            withTimeoutOrNull(800L) { def.await() } ?: false
        }
    }

    private fun onUartBytes(bytes: ByteArray) {
        synchronized(rxByteBuffer) {
            for (b in bytes) rxByteBuffer.add(b)
            while (true) {
                val lfIdx = rxByteBuffer.indexOf(10.toByte())
                if (lfIdx < 0) break
                val lineBytes = ByteArray(lfIdx) { i -> rxByteBuffer[i] }
                rxByteBuffer.subList(0, lfIdx + 1).clear()
                val line = String(lineBytes, StandardCharsets.UTF_8).trimEnd('\r').trim()
                if (line.isNotEmpty()) {
                    handleUartLine(line)
                }
            }
        }
    }

    private fun handleUartLine(line: String) {
        if (line.length == PACKET_HEX_LEN && line.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            val calSnapshot = calibrationData.map { it.toList() }
            val rawFrame = parseHexPacket(line, calSnapshot, DoubleArray(3)) ?: return
            lastRawCells = rawFrame.rawForces

            // Conditional auto-tare on first 6 unloaded frames (< 4.5 kg raw total)
            if (!autoTareDone) {
                val rawSum = rawFrame.rawForces[0] + rawFrame.rawForces[1] + rawFrame.rawForces[2]
                if (abs(rawSum) < 4.5) {
                    autoTareSamples += rawFrame.rawForces.copyOf()
                    if (autoTareSamples.size >= 6) {
                        val n = autoTareSamples.size.toDouble()
                        tareOffsets = DoubleArray(3) { k ->
                            autoTareSamples.sumOf { it[k] } / n
                        }
                        autoTareDone = true
                    }
                } else {
                    autoTareDone = true
                }
            }

            val calibratedFrame = parseHexPacket(line, calSnapshot, tareOffsets) ?: return
            scope.launch {
                _live.value = _live.value.copy(
                    status = "connected",
                    totalKg = calibratedFrame.totalKg,
                    leftKg = calibratedFrame.leftKg,
                    rightKg = calibratedFrame.rightKg,
                    leftPct = calibratedFrame.leftPct,
                )
            }
        } else if (readingCalibration) {
            val parsedCal = parseCalibrationLine(line) ?: return
            val (sensorIdx, row) = parsedCal
            calibrationData[sensorIdx].add(row)
            if (calibrationData.all { it.size >= 2 }) {
                calibrationQuietJob?.cancel()
                calibrationQuietJob = scope.launch {
                    delay(90L)
                    calibrationReadyDeferred?.complete(Unit)
                }
            }
        }
    }

    fun setLed(color: String) {
        val next = when (color) {
            "green", "orange", "red" -> color
            else -> "off"
        }
        if (_live.value.ledColor == next) return
        _live.value = _live.value.copy(ledColor = next)

        val gatt = activeGatt ?: return
        val rChar = ledRedChar ?: return
        val gChar = ledGreenChar ?: return
        val (rByte, gByte) = when (next) {
            "green" -> byteArrayOf(0x00) to byteArrayOf(0x01)
            "red" -> byteArrayOf(0x01) to byteArrayOf(0x00)
            "orange" -> byteArrayOf(0x01) to byteArrayOf(0x01)
            else -> byteArrayOf(0x00) to byteArrayOf(0x00)
        }
        scope.launch {
            writeCharacteristicBytes(gatt, rChar, rByte)
            writeCharacteristicBytes(gatt, gChar, gByte)
        }
    }

    fun zeroTare() {
        tareOffsets = lastRawCells.copyOf()
        autoTareDone = true
        _live.value = _live.value.copy(totalKg = 0.0, leftKg = 0.0, rightKg = 0.0, leftPct = 50)
    }

    fun setSimulatedForce(kg: Double, leftPct: Int = 50) {
        val total = round(max(0.0, kg) * 10.0) / 10.0
        val lPct = leftPct.coerceIn(0, 100)
        val lKg = round(total * (lPct / 100.0) * 10.0) / 10.0
        _live.value = MotherboardSnapshot(
            status = "simulating",
            deviceName = "Demo Force Gauge",
            totalKg = total,
            leftKg = lKg,
            rightKg = round((total - lKg) * 10.0) / 10.0,
            leftPct = lPct,
        )
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        stopScan()
        calibrationQuietJob?.cancel()
        pendingDescriptorDeferred?.complete(false)
        pendingWriteDeferred?.complete(false)
        pendingReadDeferred?.complete(null)
        calibrationReadyDeferred?.complete(Unit)

        val gatt = activeGatt
        activeGatt = null
        uartTxChar = null
        ledRedChar = null
        ledGreenChar = null
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        _live.value = MotherboardSnapshot(status = "disconnected")
    }
}
