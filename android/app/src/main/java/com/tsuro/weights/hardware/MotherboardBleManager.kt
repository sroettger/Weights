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
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.max
import kotlin.math.round

data class MotherboardSnapshot(
    val status: String = "disconnected", // "disconnected" | "connecting" | "connected" | "simulating"
    val deviceName: String = "",
    val totalKg: Double = 0.0,
    val leftPct: Int = 50,
    val batteryPct: Int? = null,
    val errorMessage: String = "",
)

class MotherboardBleManager(private val context: Context) {
    companion object {
        val UART_SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val UART_TX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val UART_RX: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _live = MutableStateFlow(MotherboardSnapshot())
    val live: StateFlow<MotherboardSnapshot> = _live.asStateFlow()

    private var activeGatt: BluetoothGatt? = null
    private var scanCallback: ScanCallback? = null
    private var scanJob: Job? = null
    private var tareOffsets = DoubleArray(3)
    private var quietSamples = 0
    private var lastRawCells = DoubleArray(3)
    private val rxBuffer = StringBuilder()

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

        _live.value = MotherboardSnapshot(status = "connecting", deviceName = "Motherboard")
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                stopScan()
                connectGatt(dev)
            }
        }
        scanCallback = cb
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(UART_SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { scanner.startScan(listOf(filter), settings, cb) }

        scanJob = scope.launch {
            delay(10_000L)
            if (_live.value.status == "connecting" && activeGatt == null) {
                stopScan()
                _live.value = MotherboardSnapshot(
                    status = "disconnected",
                    errorMessage = "No Griptonite Motherboard found nearby — wake board or use Demo Force slider.",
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
    private fun connectGatt(device: BluetoothDevice) {
        val name = runCatching { device.name }.getOrNull()?.ifBlank { null } ?: "Griptonite Motherboard"
        quietSamples = 0
        rxBuffer.clear()

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    runCatching { gatt.close() }
                    if (activeGatt === gatt) activeGatt = null
                    scope.launch {
                        if (_live.value.status != "simulating") {
                            _live.value = MotherboardSnapshot(status = "disconnected")
                        }
                    }
                }
            }

            @Suppress("DEPRECATION")
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val svc = gatt.getService(UART_SERVICE)
                val rx = svc?.getCharacteristic(UART_RX)
                val tx = svc?.getCharacteristic(UART_TX)
                if (rx == null || tx == null) {
                    gatt.disconnect()
                    return
                }
                gatt.setCharacteristicNotification(rx, true)
                rx.getDescriptor(CCCD_UUID)?.let { desc ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    } else {
                        desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        gatt.writeDescriptor(desc)
                    }
                }
                scope.launch {
                    _live.value = MotherboardSnapshot(status = "connected", deviceName = name)
                    delay(450L)
                    writeUartCommand(gatt, tx, "S30\r\n")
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

        activeGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(context, false, callback)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeUartCommand(gatt: BluetoothGatt, tx: BluetoothGattCharacteristic, cmd: String) {
        val bytes = cmd.toByteArray(StandardCharsets.US_ASCII)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(tx, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        } else {
            tx.value = bytes
            gatt.writeCharacteristic(tx)
        }
    }

    private fun onUartBytes(bytes: ByteArray) {
        val text = String(bytes, StandardCharsets.US_ASCII)
        rxBuffer.append(text)
        while (true) {
            val nl = rxBuffer.indexOf("\n")
            if (nl < 0) break
            val line = rxBuffer.substring(0, nl).trim()
            rxBuffer.delete(0, nl + 1)
            if (line.length == 32 && line.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                parseHexStreamFrame(line)
            }
        }
    }

    private fun parseSigned24Le(hex: String, byteOffset: Int): Int {
        val b0 = hex.substring(byteOffset * 2, byteOffset * 2 + 2).toInt(16)
        val b1 = hex.substring(byteOffset * 2 + 2, byteOffset * 2 + 4).toInt(16)
        val b2 = hex.substring(byteOffset * 2 + 4, byteOffset * 2 + 6).toInt(16)
        var v = b0 or (b1 shl 8) or (b2 shl 16)
        if ((v and 0x800000) != 0) v = v or -0x1000000
        return v
    }

    private fun parseHexStreamFrame(hex: String) {
        // 2B sampleIdx, 2B batt, 3 x 3B signed 24-bit load cells (Left, Center inverted, Right inverted)
        val c0 = parseSigned24Le(hex, 4) / 1000.0
        val c1 = -parseSigned24Le(hex, 7) / 1000.0
        val c2 = -parseSigned24Le(hex, 10) / 1000.0
        lastRawCells = doubleArrayOf(c0, c1, c2)

        if (quietSamples < 6) {
            for (i in 0..2) {
                tareOffsets[i] = (tareOffsets[i] * quietSamples + lastRawCells[i]) / (quietSamples + 1)
            }
            quietSamples++
        }

        val lKg = max(0.0, c0 - tareOffsets[0]) + max(0.0, c1 - tareOffsets[1]) * 0.5
        val rKg = max(0.0, c2 - tareOffsets[2]) + max(0.0, c1 - tareOffsets[1]) * 0.5
        val total = round((lKg + rKg) * 10.0) / 10.0
        val lPct = if (total > 1.5) ((lKg / (lKg + rKg)) * 100.0).toInt().coerceIn(0, 100) else 50
        scope.launch {
            _live.value = _live.value.copy(
                status = "connected",
                totalKg = total,
                leftPct = lPct,
            )
        }
    }

    fun zeroTare() {
        tareOffsets = lastRawCells.copyOf()
        _live.value = _live.value.copy(totalKg = 0.0)
    }

    fun setSimulatedForce(kg: Double, leftPct: Int = 50) {
        _live.value = MotherboardSnapshot(
            status = "simulating",
            deviceName = "Demo Force Gauge",
            totalKg = round(max(0.0, kg) * 10.0) / 10.0,
            leftPct = leftPct.coerceIn(0, 100),
        )
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        stopScan()
        activeGatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        activeGatt = null
        _live.value = MotherboardSnapshot(status = "disconnected")
    }
}
