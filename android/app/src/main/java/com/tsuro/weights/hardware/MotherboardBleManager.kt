package com.tsuro.weights.hardware

import android.Manifest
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
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import java.util.concurrent.atomic.AtomicBoolean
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
        private const val MAX_RX_BUFFER_BYTES = 4096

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
                // Mirror symmetrically around zeroCalibration so non-zero ADC baselines interpolate accurately
                s = zeroCalibration + (zeroCalibration - s)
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
                if (raw >= 0x800000) {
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
    private val stateLock = Any()
    private val connectLock = Any()
    private val connectingFromScan = AtomicBoolean(false)

    @Volatile private var activeGatt: BluetoothGatt? = null
    @Volatile private var uartTxChar: BluetoothGattCharacteristic? = null
    @Volatile private var ledRedChar: BluetoothGattCharacteristic? = null
    @Volatile private var ledGreenChar: BluetoothGattCharacteristic? = null

    @Volatile private var pendingDescriptorDeferred: CompletableDeferred<Boolean>? = null
    @Volatile private var pendingWriteDeferred: CompletableDeferred<Boolean>? = null
    @Volatile private var pendingReadDeferred: CompletableDeferred<ByteArray?>? = null
    @Volatile private var calibrationReadyDeferred: CompletableDeferred<Unit>? = null
    @Volatile private var calibrationQuietJob: Job? = null
    @Volatile private var bootstrapJob: Job? = null
    @Volatile private var ledJob: Job? = null
    @Volatile private var connectTimeoutJob: Job? = null

    @Volatile private var scanCallback: ScanCallback? = null
    @Volatile private var scanJob: Job? = null

    @Volatile private var readingCalibration = false
    private val calibrationData: Array<MutableList<CalibrationRow>> = Array(3) { mutableListOf() }
    private var lastCalibratedMac: String? = null
    private var tareOffsets = DoubleArray(3)
    private val autoTareSamples = mutableListOf<DoubleArray>()
    private var autoTareDone = false
    private var lastRawCells = DoubleArray(3)
    private val rxByteBuffer = ArrayList<Byte>(128)

    private fun adapter(): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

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
        if (!hasBlePermissions()) {
            _live.value = MotherboardSnapshot(
                status = "disconnected",
                errorMessage = "Grant Nearby Devices / Bluetooth permissions to pair Griptonite Motherboard.",
            )
            return
        }

        val savedMac = blePrefs.getString("motherboard_mac", null)?.trim().orEmpty()
        connectingFromScan.set(false)
        _live.value = MotherboardSnapshot(status = "connecting", deviceName = "Motherboard")

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (scanCallback !== this) return
                val dev = result.device ?: return
                val advName = result.scanRecord?.deviceName ?: runCatching { dev.name }.getOrNull()
                val hasNusUuid = result.scanRecord?.serviceUuids?.any { it.uuid == UART_SERVICE } == true
                val matchesSavedMac = savedMac.isNotEmpty() && dev.address.equals(savedMac, ignoreCase = true)
                val matchesName = advName?.contains("Motherboard", ignoreCase = true) == true ||
                    advName?.contains("Griptonite", ignoreCase = true) == true
                val matchesAnonymousNus = advName.isNullOrBlank() && hasNusUuid

                if ((matchesSavedMac || matchesName || matchesAnonymousNus) && connectingFromScan.compareAndSet(false, true)) {
                    stopScan()
                    connectGatt(dev, advName)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                if (scanCallback !== this) return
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

        synchronized(rxByteBuffer) { rxByteBuffer.clear() }
        synchronized(stateLock) {
            if (lastCalibratedMac != null && !lastCalibratedMac.equals(device.address, ignoreCase = true)) {
                calibrationData.forEach { it.clear() }
                lastCalibratedMac = null
            }
            autoTareSamples.clear()
            autoTareDone = false
            tareOffsets = DoubleArray(3)
            readingCalibration = false
        }

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                val isCurrent = synchronized(connectLock) { activeGatt === gatt }
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    if (!isCurrent) {
                        runCatching { gatt.disconnect() }
                        runCatching { gatt.close() }
                        return
                    }
                    runCatching { gatt.discoverServices() }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    runCatching { gatt.close() }
                    val wasActive = synchronized(connectLock) {
                        if (activeGatt === gatt) {
                            activeGatt = null
                            true
                        } else {
                            false
                        }
                    }
                    if (wasActive) {
                        uartTxChar = null
                        ledRedChar = null
                        ledGreenChar = null
                        connectTimeoutJob?.cancel()
                        bootstrapJob?.cancel()
                        pendingDescriptorDeferred?.complete(false)
                        pendingWriteDeferred?.complete(false)
                        pendingReadDeferred?.complete(null)
                        calibrationReadyDeferred?.complete(Unit)
                    }
                    if (wasActive) {
                        val errMsg = when {
                            status == 133 -> "Bluetooth GATT error 133 connecting to $name — pull board to wake & tap Connect again."
                            status != BluetoothGatt.GATT_SUCCESS && _live.value.status == "connecting" ->
                                "Could not connect to $name (GATT status $status) — try again."
                            else -> ""
                        }
                        scope.launch {
                            if (_live.value.status != "simulating") {
                                _live.value = MotherboardSnapshot(status = "disconnected", errorMessage = errMsg)
                            }
                        }
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (activeGatt !== gatt) return
                val svc = gatt.getService(UART_SERVICE)
                val rx = svc?.getCharacteristic(UART_RX)
                val tx = svc?.getCharacteristic(UART_TX)
                if (status != BluetoothGatt.GATT_SUCCESS || rx == null || tx == null) {
                    connectTimeoutJob?.cancel()
                    scope.launch {
                        _live.value = MotherboardSnapshot(
                            status = "disconnected",
                            errorMessage = "$name UART service unavailable (status $status) — wake board and reconnect.",
                        )
                    }
                    runCatching { gatt.disconnect() }
                    return
                }
                // Only persist MAC after confirming real Nordic UART service (avoid saving random NUS peripherals)
                blePrefs.edit().putString("motherboard_mac", device.address).apply()
                uartTxChar = tx
                val ledSvc = gatt.getService(LED_SERVICE)
                ledRedChar = ledSvc?.getCharacteristic(LED_RED)
                ledGreenChar = ledSvc?.getCharacteristic(LED_GREEN)
                val battChar = gatt.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)

                bootstrapJob?.cancel()
                bootstrapJob = scope.launch {
                    bootstrapMotherboardSession(gatt, name, rx, tx, battChar)
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                if (activeGatt !== gatt) return
                pendingDescriptorDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (activeGatt !== gatt) return
                pendingWriteDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                if (activeGatt !== gatt) return
                pendingReadDeferred?.complete(if (status == BluetoothGatt.GATT_SUCCESS) value.clone() else null)
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (activeGatt !== gatt) return
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    pendingReadDeferred?.complete(
                        if (status == BluetoothGatt.GATT_SUCCESS) characteristic.value?.clone() else null,
                    )
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (activeGatt === gatt && characteristic.uuid == UART_RX) {
                    onUartBytes(value.clone())
                }
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (activeGatt === gatt && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == UART_RX) {
                    characteristic.value?.clone()?.let { onUartBytes(it) }
                }
            }
        }

        val gatt = synchronized(connectLock) {
            runCatching {
                device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            }.getOrNull()?.also { activeGatt = it }
        }
        if (gatt == null) {
            _live.value = MotherboardSnapshot(
                status = "disconnected",
                errorMessage = "Could not open GATT link to $name.",
            )
            return
        }

        // Guard against silent Android BLE connect hangs (e.g. board went to sleep between scan & connect)
        connectTimeoutJob?.cancel()
        connectTimeoutJob = scope.launch {
            delay(12_000L)
            if (activeGatt === gatt && _live.value.status == "connecting") {
                disconnect()
                _live.value = MotherboardSnapshot(
                    status = "disconnected",
                    errorMessage = "Timed out connecting to $name — pull/tap the board to wake it and retry.",
                )
            }
        }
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
            if (activeGatt !== gatt) return@withLock false
            gatt.setCharacteristicNotification(rx, true)
            val desc = rx.getDescriptor(CCCD_UUID) ?: return@withLock true
            val def = CompletableDeferred<Boolean>()
            pendingDescriptorDeferred = def
            try {
                val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
                } else {
                    desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    gatt.writeDescriptor(desc)
                }
                if (!started) false else (withTimeoutOrNull(2500L) { def.await() } ?: false)
            } finally {
                if (pendingDescriptorDeferred === def) pendingDescriptorDeferred = null
            }
        }
        if (!notifyOk || activeGatt !== gatt) {
            if (activeGatt === gatt) {
                connectTimeoutJob?.cancel()
                _live.value = MotherboardSnapshot(
                    status = "disconnected",
                    errorMessage = "Could not enable force notifications on $name — wake board and reconnect.",
                )
            }
            runCatching { gatt.disconnect() }
            return
        }

        // 2. Optional Battery Level read
        var battPct: Int? = null
        if (battChar != null && activeGatt === gatt) {
            val battBytes = gattOpMutex.withLock {
                val def = CompletableDeferred<ByteArray?>()
                pendingReadDeferred = def
                try {
                    val started = gatt.readCharacteristic(battChar)
                    if (!started) null else withTimeoutOrNull(1200L) { def.await() }
                } finally {
                    if (pendingReadDeferred === def) pendingReadDeferred = null
                }
            }
            if (battBytes != null && battBytes.isNotEmpty()) {
                battPct = (battBytes[0].toInt() and 0xFF).coerceIn(0, 100)
            }
        }

        // 3. Request factory piecewise calibration table ('C') if not already loaded
        val needsCal = synchronized(stateLock) { calibrationData.any { it.size < 2 } }
        if (needsCal && activeGatt === gatt) {
            val calDef = CompletableDeferred<Unit>()
            synchronized(stateLock) {
                calibrationData.forEach { it.clear() }
                lastCalibratedMac = gatt.device?.address
                calibrationReadyDeferred = calDef
                readingCalibration = true
            }
            try {
                writeCharacteristicBytes(gatt, tx, "C".toByteArray(StandardCharsets.US_ASCII))
                withTimeoutOrNull(1600L) { calDef.await() }
            } finally {
                synchronized(stateLock) {
                    readingCalibration = false
                    if (calibrationReadyDeferred === calDef) calibrationReadyDeferred = null
                }
                calibrationQuietJob?.cancel()
            }
        }

        if (activeGatt !== gatt) return
        connectTimeoutJob?.cancel()
        val hasFactoryCal = synchronized(stateLock) { calibrationData.all { it.size >= 2 } }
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
        if (activeGatt !== gatt) return@withLock false
        val def = CompletableDeferred<Boolean>()
        pendingWriteDeferred = def
        try {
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
            if (!started) false else (withTimeoutOrNull(800L) { def.await() } ?: false)
        } finally {
            if (pendingWriteDeferred === def) pendingWriteDeferred = null
        }
    }

    private fun onUartBytes(bytes: ByteArray) {
        val lines = mutableListOf<String>()
        synchronized(rxByteBuffer) {
            if (rxByteBuffer.size + bytes.size > MAX_RX_BUFFER_BYTES) {
                rxByteBuffer.clear()
            }
            for (b in bytes) rxByteBuffer.add(b)
            while (true) {
                val lfIdx = rxByteBuffer.indexOf(10.toByte())
                if (lfIdx < 0) break
                val lineBytes = ByteArray(lfIdx) { i -> rxByteBuffer[i] }
                rxByteBuffer.subList(0, lfIdx + 1).clear()
                val line = String(lineBytes, StandardCharsets.UTF_8).trimEnd('\r').trim()
                if (line.isNotEmpty()) {
                    lines += line
                }
            }
        }
        lines.forEach { handleUartLine(it) }
    }

    private fun handleUartLine(line: String) {
        if (line.length == PACKET_HEX_LEN && line.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            val calSnapshot: List<List<CalibrationRow>>
            val tareSnapshot: DoubleArray
            synchronized(stateLock) {
                calSnapshot = calibrationData.map { it.toList() }
                val rawFrame = parseHexPacket(line, calSnapshot, DoubleArray(3)) ?: return
                lastRawCells = rawFrame.rawForces.copyOf()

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
                tareSnapshot = tareOffsets.copyOf()
            }

            val calibratedFrame = parseHexPacket(line, calSnapshot, tareSnapshot) ?: return
            scope.launch {
                if (activeGatt != null) {
                    _live.value = _live.value.copy(
                        status = "connected",
                        totalKg = calibratedFrame.totalKg,
                        leftKg = calibratedFrame.leftKg,
                        rightKg = calibratedFrame.rightKg,
                        leftPct = calibratedFrame.leftPct,
                    )
                }
            }
        } else if (readingCalibration) {
            val parsedCal = parseCalibrationLine(line) ?: return
            val (sensorIdx, row) = parsedCal
            val allReady = synchronized(stateLock) {
                if (!readingCalibration) return
                calibrationData[sensorIdx].add(row)
                calibrationData.all { it.size >= 2 }
            }
            if (allReady) {
                scope.launch {
                    calibrationQuietJob?.cancel()
                    calibrationQuietJob = launch {
                        delay(90L)
                        calibrationReadyDeferred?.complete(Unit)
                    }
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
        ledJob?.cancel()
        ledJob = scope.launch {
            writeCharacteristicBytes(gatt, rChar, rByte)
            writeCharacteristicBytes(gatt, gChar, gByte)
        }
    }

    fun zeroTare() {
        synchronized(stateLock) {
            tareOffsets = lastRawCells.copyOf()
            autoTareDone = true
        }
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
        connectingFromScan.set(false)
        connectTimeoutJob?.cancel()
        connectTimeoutJob = null
        bootstrapJob?.cancel()
        bootstrapJob = null
        ledJob?.cancel()
        ledJob = null
        calibrationQuietJob?.cancel()
        calibrationQuietJob = null
        pendingDescriptorDeferred?.complete(false)
        pendingDescriptorDeferred = null
        pendingWriteDeferred?.complete(false)
        pendingWriteDeferred = null
        pendingReadDeferred?.complete(null)
        pendingReadDeferred = null
        calibrationReadyDeferred?.complete(Unit)
        calibrationReadyDeferred = null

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

    fun release() {
        disconnect()
        scope.cancel()
    }
}
