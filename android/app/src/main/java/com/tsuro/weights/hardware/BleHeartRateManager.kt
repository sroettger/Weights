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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

data class LiveHrSnapshot(
    val status: String = "disconnected", // "disconnected" | "connecting" | "connected" | "simulating"
    val deviceName: String = "",
    val bpm: Int? = null,
    val hrvRmssdMs: Int? = null,
    val batteryPct: Int? = null,
    val contactDetected: Boolean = true,
    val stageHint: String = "",
    val errorMessage: String = "",
    val recentBpms: List<Int> = emptyList(),
)

data class ParsedHeartRatePacket(
    val bpm: Int,
    val contactDetected: Boolean,
    val rrIntervalsMs: List<Double>,
)

class BleHeartRateManager(private val context: Context) {
    companion object {
        val HR_SERVICE_UUID: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HR_MEASUREMENT_UUID: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL_UUID: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        fun parseHeartRateMeasurement(bytes: ByteArray): ParsedHeartRatePacket? {
            if (bytes.size < 2) return null
            val flags = bytes[0].toInt() and 0xFF
            val is16Bit = (flags and 0x01) != 0
            val contactSupported = (flags and 0x04) != 0
            val contactDetected = if (contactSupported) (flags and 0x02) != 0 else true
            val energyPresent = (flags and 0x08) != 0
            val rrPresent = (flags and 0x10) != 0

            var offset = 1
            if (bytes.size < offset + (if (is16Bit) 2 else 1)) return null
            val bpm = if (is16Bit) {
                (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
            } else {
                bytes[offset].toInt() and 0xFF
            }
            offset += if (is16Bit) 2 else 1
            if (energyPresent && bytes.size >= offset + 2) {
                offset += 2
            }
            val rrs = mutableListOf<Double>()
            if (rrPresent) {
                while (offset + 1 < bytes.size) {
                    val rawRr = (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
                    val ms = (rawRr / 1024.0) * 1000.0
                    if (ms in 260.0..2000.0) rrs += ms
                    offset += 2
                }
            }
            return ParsedHeartRatePacket(bpm, contactDetected, rrs)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _live = MutableStateFlow(LiveHrSnapshot())
    val live: StateFlow<LiveHrSnapshot> = _live.asStateFlow()

    private var activeGatt: BluetoothGatt? = null
    private var scanJob: Job? = null
    private var simJob: Job? = null
    private var activeScanCallback: ScanCallback? = null
    private val rrWindow = ArrayDeque<Double>()
    private val bpmHistory = ArrayDeque<Int>()
    var isRestingProvider: () -> Boolean = { false }

    private fun bluetoothAdapter(): BluetoothAdapter? {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return mgr?.adapter
    }

    @SuppressLint("MissingPermission")
    fun startConnect(preferredDeviceType: String = "fitbit_air") {
        disconnect()
        val adapter = bluetoothAdapter()
        if (adapter == null || !adapter.isEnabled) {
            _live.value = LiveHrSnapshot(
                status = "disconnected",
                errorMessage = "Turn on Bluetooth first, or tap Simulate HR to preview live zones.",
            )
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            _live.value = LiveHrSnapshot(
                status = "disconnected",
                errorMessage = "BLE scanner unavailable on this device.",
            )
            return
        }

        val label = if (preferredDeviceType == "garmin_venu_4s") "Garmin Venu 4s" else "Fitbit Air"
        _live.value = LiveHrSnapshot(
            status = "connecting",
            stageHint = "Scanning for $label Heart Rate broadcast (0x180D)…",
        )

        val blePrefs = context.getSharedPreferences("weights_ble_devices", Context.MODE_PRIVATE)
        val savedWatchMac = blePrefs.getString("watch_mac", null)?.trim().orEmpty()
        var fallbackCandidate: BluetoothDevice? = null

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                if (savedWatchMac.isEmpty() || device.address.equals(savedWatchMac, ignoreCase = true)) {
                    stopScanningInternal()
                    blePrefs.edit().putString("watch_mac", device.address).apply()
                    connectToDevice(device)
                } else if (fallbackCandidate == null) {
                    fallbackCandidate = device
                    scope.launch {
                        delay(1500L)
                        val fb = fallbackCandidate
                        if (_live.value.status == "connecting" && activeGatt == null && fb != null) {
                            stopScanningInternal()
                            blePrefs.edit().putString("watch_mac", fb.address).apply()
                            connectToDevice(fb)
                        }
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                stopScanningInternal()
                _live.value = LiveHrSnapshot(
                    status = "disconnected",
                    errorMessage = "BLE scan failed (code $errorCode). Check Bluetooth permissions.",
                )
            }
        }
        activeScanCallback = callback

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(HR_SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        runCatching { scanner.startScan(listOf(filter), settings, callback) }
            .onFailure { err ->
                _live.value = LiveHrSnapshot(
                    status = "disconnected",
                    errorMessage = err.message ?: "Could not start BLE Heart Rate scan.",
                )
                return
            }

        scanJob = scope.launch {
            delay(12_000L)
            if (_live.value.status == "connecting" && activeGatt == null) {
                stopScanningInternal()
                val hint = if (preferredDeviceType == "garmin_venu_4s") {
                    "No Venu 4s HR broadcast found — enable Wrist HR → Broadcast Heart Rate on watch."
                } else {
                    "No Fitbit HR broadcast found — in Google Health → Fitbit Air → Share heart rate, toggle Always visible Off → On."
                }
                _live.value = LiveHrSnapshot(status = "disconnected", errorMessage = hint)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanningInternal() {
        scanJob?.cancel()
        scanJob = null
        val cb = activeScanCallback ?: return
        activeScanCallback = null
        runCatching { bluetoothAdapter()?.bluetoothLeScanner?.stopScan(cb) }
    }

    @SuppressLint("MissingPermission")
    private fun connectToDevice(device: BluetoothDevice) {
        val devName = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "BLE Watch"
        _live.value = _live.value.copy(
            status = "connecting",
            deviceName = devName,
            stageHint = "Connecting GATT to $devName…",
        )

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    scope.launch {
                        _live.value = _live.value.copy(stageHint = "Subscribing to 0x2A37 live BPM…")
                    }
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    runCatching { gatt.close() }
                    if (activeGatt === gatt) activeGatt = null
                    scope.launch {
                        if (_live.value.status != "simulating") {
                            _live.value = LiveHrSnapshot(
                                status = "disconnected",
                                errorMessage = "$devName disconnected.",
                            )
                        }
                    }
                }
            }

            @Suppress("DEPRECATION")
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val hrChar = gatt.getService(HR_SERVICE_UUID)?.getCharacteristic(HR_MEASUREMENT_UUID)
                if (hrChar == null) {
                    gatt.disconnect()
                    scope.launch {
                        _live.value = LiveHrSnapshot(
                            status = "disconnected",
                            errorMessage = "$devName does not expose Heart Rate service 0x180D.",
                        )
                    }
                    return
                }
                gatt.setCharacteristicNotification(hrChar, true)
                val cccd = hrChar.getDescriptor(CCCD_UUID)
                if (cccd != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    } else {
                        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        gatt.writeDescriptor(cccd)
                    }
                }
                scope.launch {
                    _live.value = _live.value.copy(
                        status = "connected",
                        stageHint = "",
                        errorMessage = "",
                    )
                    delay(1800L)
                    runCatching {
                        val battChar = gatt.getService(BATTERY_SERVICE_UUID)?.getCharacteristic(BATTERY_LEVEL_UUID)
                        if (battChar != null) gatt.readCharacteristic(battChar)
                    }
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (characteristic.uuid == HR_MEASUREMENT_UUID) {
                    handleHrPacket(value)
                }
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == HR_MEASUREMENT_UUID) {
                    characteristic.value?.let { handleHrPacket(it) }
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == BATTERY_LEVEL_UUID && value.isNotEmpty()) {
                    val pct = (value[0].toInt() and 0xFF).coerceIn(0, 100)
                    scope.launch { _live.value = _live.value.copy(batteryPct = pct) }
                }
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                    status == BluetoothGatt.GATT_SUCCESS &&
                    characteristic.uuid == BATTERY_LEVEL_UUID
                ) {
                    val v = characteristic.value
                    if (v != null && v.isNotEmpty()) {
                        val pct = (v[0].toInt() and 0xFF).coerceIn(0, 100)
                        scope.launch { _live.value = _live.value.copy(batteryPct = pct) }
                    }
                }
            }
        }

        activeGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(context, false, gattCallback)
        }
    }

    private fun handleHrPacket(bytes: ByteArray) {
        val parsed = parseHeartRateMeasurement(bytes) ?: return
        if (parsed.bpm <= 0) return
        scope.launch {
            recordSample(parsed.bpm, parsed.contactDetected, parsed.rrIntervalsMs)
        }
    }

    private fun recordSample(bpm: Int, contact: Boolean, rrs: List<Double> = emptyList()) {
        if (bpmHistory.size >= 45) bpmHistory.removeFirst()
        bpmHistory.addLast(bpm)

        for (rr in rrs) {
            if (rrWindow.size >= 32) rrWindow.removeFirst()
            rrWindow.addLast(rr)
        }
        val rmssd = if (rrWindow.size >= 5) {
            val list = rrWindow.toList()
            var sqSum = 0.0
            var count = 0
            for (i in 1 until list.size) {
                val diff = list[i] - list[i - 1]
                if (kotlin.math.abs(diff) < 350.0) {
                    sqSum += diff * diff
                    count++
                }
            }
            if (count >= 3) sqrt(sqSum / count).roundToInt() else _live.value.hrvRmssdMs
        } else {
            _live.value.hrvRmssdMs
        }

        _live.value = _live.value.copy(
            status = if (_live.value.status == "simulating") "simulating" else "connected",
            bpm = bpm,
            contactDetected = contact,
            hrvRmssdMs = rmssd,
            stageHint = "",
            errorMessage = "",
            recentBpms = bpmHistory.toList(),
        )
    }

    fun startSimulation(deviceType: String = "fitbit_air") {
        disconnect()
        val label = if (deviceType == "garmin_venu_4s") "Garmin Venu 4s (Demo)" else "Fitbit Air (Demo)"
        var currentBpm = 114
        _live.value = LiveHrSnapshot(
            status = "simulating",
            deviceName = label,
            bpm = currentBpm,
            batteryPct = 84,
            recentBpms = listOf(currentBpm),
        )
        simJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val resting = isRestingProvider()
                val target = if (resting) 102 else 146
                val step = if (resting) -2.2 else 2.8
                val jitter = (Random.nextDouble() - 0.5) * 3.0
                val delta = (if (target > currentBpm) kotlin.math.abs(step) else -kotlin.math.abs(step)) + jitter
                currentBpm = max(82, min(168, (currentBpm + delta).roundToInt()))
                recordSample(currentBpm, true)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        stopScanningInternal()
        simJob?.cancel()
        simJob = null
        activeGatt?.let { g ->
            runCatching { g.disconnect() }
            runCatching { g.close() }
        }
        activeGatt = null
        rrWindow.clear()
        bpmHistory.clear()
        _live.value = LiveHrSnapshot(status = "disconnected")
    }
}
