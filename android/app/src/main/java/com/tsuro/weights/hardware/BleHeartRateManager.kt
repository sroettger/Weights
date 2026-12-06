package com.tsuro.weights.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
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
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

data class DiscoveredHrDevice(
    val address: String,
    val name: String,
    val source: String, // "live_ble" | "connected_gatt" | "bonded"
    val advertisesHrService: Boolean,
    val rssi: Int? = null,
    val score: Int = 0,
)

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
    val discoveredDevices: List<DiscoveredHrDevice> = emptyList(),
)

data class ParsedHeartRatePacket(
    val bpm: Int,
    val contactDetected: Boolean,
    val rrIntervalsMs: List<Double>,
)

class BleHeartRateManager(private val context: Context) {
    companion object {
        val HR_SERVICE_UUID: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HR_SERVICE_PARCEL_UUID: ParcelUuid by lazy { ParcelUuid(HR_SERVICE_UUID) }
        val HR_MEASUREMENT_UUID: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL_UUID: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        // Garmin International Bluetooth SIG Company Identifier (0x0087)
        const val GARMIN_MANUFACTURER_ID = 0x0087

        private val HR_UUID_128_LE = byteArrayOf(
            0xFB.toByte(), 0x34.toByte(), 0x9B.toByte(), 0x5F.toByte(),
            0x80.toByte(), 0x00.toByte(), 0x00.toByte(), 0x80.toByte(),
            0x00.toByte(), 0x10.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x0D.toByte(), 0x18.toByte(), 0x00.toByte(), 0x00.toByte(),
        )

        /**
         * Inspects raw BLE Advertisement + Scan Response AD structures directly so 16-bit `0x180D`
         * UUIDs in incomplete lists (`0x02`), complete lists (`0x03`), service data (`0x16`),
         * 128-bit lists (`0x06`/`0x07`), or GAP Heart Rate Sensor Appearance (`0x19` = `0x0340`/`0x0341`)
         * are detected even when OEM hardware scan filters miss them.
         */
        fun rawAdvertisementContainsHeartRateUuid(rawBytes: ByteArray?): Boolean {
            if (rawBytes == null || rawBytes.size < 4) return false
            var idx = 0
            while (idx < rawBytes.size) {
                val len = rawBytes[idx].toInt() and 0xFF
                if (len == 0 || idx + len >= rawBytes.size) break
                val adType = rawBytes[idx + 1].toInt() and 0xFF
                val dataStart = idx + 2
                val dataLen = len - 1
                when (adType) {
                    0x02, 0x03 -> {
                        var p = dataStart
                        while (p + 1 < dataStart + dataLen) {
                            val lo = rawBytes[p].toInt() and 0xFF
                            val hi = rawBytes[p + 1].toInt() and 0xFF
                            if (lo == 0x0D && hi == 0x18) return true
                            p += 2
                        }
                    }
                    0x16 -> {
                        if (dataLen >= 2) {
                            val lo = rawBytes[dataStart].toInt() and 0xFF
                            val hi = rawBytes[dataStart + 1].toInt() and 0xFF
                            if (lo == 0x0D && hi == 0x18) return true
                        }
                    }
                    0x19 -> {
                        // GAP Appearance: 0x0340 (Generic HR Sensor) or 0x0341 (HR Belt)
                        if (dataLen >= 2) {
                            val lo = rawBytes[dataStart].toInt() and 0xFF
                            val hi = rawBytes[dataStart + 1].toInt() and 0xFF
                            if (hi == 0x03 && (lo == 0x40 || lo == 0x41)) return true
                        }
                    }
                    0x06, 0x07 -> {
                        var p = dataStart
                        while (p + 15 < dataStart + dataLen) {
                            var match = true
                            for (k in 0..15) {
                                if (rawBytes[p + k] != HR_UUID_128_LE[k]) {
                                    match = false
                                    break
                                }
                            }
                            if (match) return true
                            p += 16
                        }
                    }
                }
                idx += len + 1
            }
            return false
        }

        fun isLikelyGarminName(name: String?): Boolean {
            val lower = name?.trim()?.lowercase().orEmpty()
            return lower.contains("venu") ||
                lower.contains("garmin") ||
                lower.contains("forerunner") ||
                lower.contains("fenix") ||
                lower.contains("fēnix") ||
                lower.contains("epix") ||
                lower.contains("vivoactive") ||
                lower.contains("vívoactive") ||
                lower.contains("instinct") ||
                lower.contains("lily") ||
                lower.contains("marq") ||
                lower.contains("cirqa") ||
                lower.contains("enduro") ||
                lower.contains("hrm")
        }

        fun scoreWearableCandidate(
            name: String?,
            preferredDeviceType: String,
            advertisesHrService: Boolean,
            hasGarminMfgData: Boolean,
            isSavedWatchMac: Boolean,
        ): Int {
            val lower = name?.trim()?.lowercase().orEmpty()
            // Ignore non-HR peripherals (Motherboard hangboard, audio earbuds, TVs)
            if (lower.contains("motherboard") || lower.contains("griptonite")) return -100

            var score = 0
            if (isSavedWatchMac) score += 140
            if (advertisesHrService) score += 160
            if (hasGarminMfgData) {
                score += if (preferredDeviceType == "garmin_venu_4s") 95 else 45
            }

            val isGarmin = isLikelyGarminName(name)
            val isFitbit = lower.contains("fitbit") ||
                lower.contains("pixel watch") ||
                Regex("\\bair\\b").containsMatchIn(lower) ||
                lower.contains("charge") ||
                lower.contains("versa") ||
                lower.contains("sense") ||
                lower.contains("inspire")

            val isGenericHr = lower.contains("polar") ||
                lower.contains("wahoo") ||
                lower.contains("tickr") ||
                lower.contains("coros") ||
                lower.contains("suunto") ||
                lower.contains("whoop") ||
                lower.contains("coospo") ||
                lower.contains("magene") ||
                lower.contains("heart")

            if (isGarmin) {
                score += if (preferredDeviceType == "garmin_venu_4s") 110 else 65
                if (lower.contains("venu")) score += 25
            } else if (isFitbit) {
                score += if (preferredDeviceType == "fitbit_air") 110 else 65
            } else if (isGenericHr) {
                score += 70
            }

            return score
        }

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
    private val blePrefs = context.getSharedPreferences("weights_ble_devices", Context.MODE_PRIVATE)
    private val _live = MutableStateFlow(LiveHrSnapshot())
    val live: StateFlow<LiveHrSnapshot> = _live.asStateFlow()

    private var activeGatt: BluetoothGatt? = null
    private var connectWorkflowJob: Job? = null
    private var simJob: Job? = null
    private var watchdogJob: Job? = null
    private var activeScanCallback: ScanCallback? = null

    private val candidateDevices = ConcurrentHashMap<String, Pair<BluetoothDevice, DiscoveredHrDevice>>()
    private val rrWindow = ArrayDeque<Double>()
    private val bpmHistory = ArrayDeque<Int>()
    var isRestingProvider: () -> Boolean = { false }

    private fun bluetoothManager(): BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    private fun bluetoothAdapter(): BluetoothAdapter? = bluetoothManager()?.adapter

    fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Populates already-paired / Garmin-Connect-attached watches into `discoveredDevices` when opening
     * the Watch & Health sheet (if permission is already granted) so the user can tap their watch directly.
     */
    @SuppressLint("MissingPermission")
    fun seedKnownDevicesIfPermitted(preferredDeviceType: String = "garmin_venu_4s") {
        if (_live.value.status != "disconnected" || !hasBluetoothConnectPermission()) return
        val mgr = bluetoothManager() ?: return
        val adapter = mgr.adapter ?: return
        if (!adapter.isEnabled) return
        val savedWatchMac = blePrefs.getString("watch_mac", null)?.trim().orEmpty()
        runCatching {
            mgr.getConnectedDevices(BluetoothProfile.GATT).forEach { dev ->
                registerSystemDevice(dev, "connected_gatt", preferredDeviceType, savedWatchMac)
            }
        }
        runCatching {
            adapter.bondedDevices?.forEach { dev ->
                if (!candidateDevices.containsKey(dev.address)) {
                    registerSystemDevice(dev, "bonded", preferredDeviceType, savedWatchMac)
                }
            }
        }
        _live.value = _live.value.copy(discoveredDevices = sortedDiscoveredList())
    }

    /**
     * Clears Android's cached GATT service table on bonded watches (e.g. Garmin Venu 4s paired to
     * Garmin Connect) so dynamically enabled `0x180D` Heart Rate Broadcast services are discovered.
     */
    private fun refreshGattCache(gatt: BluetoothGatt): Boolean {
        return runCatching {
            val refreshMethod = gatt.javaClass.getMethod("refresh")
            (refreshMethod.invoke(gatt) as? Boolean) ?: false
        }.getOrDefault(false)
    }

    private fun sortedDiscoveredList(): List<DiscoveredHrDevice> =
        candidateDevices.values
            .map { it.second }
            .sortedWith(
                compareByDescending<DiscoveredHrDevice> { it.advertisesHrService }
                    .thenByDescending { it.score }
                    .thenByDescending { it.rssi ?: -100 },
            )

    @SuppressLint("MissingPermission")
    fun startConnect(preferredDeviceType: String = "garmin_venu_4s") {
        val prevDiscovered = _live.value.discoveredDevices
        disconnectInternal(keepDiscovered = false)

        val mgr = bluetoothManager()
        val adapter = mgr?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _live.value = LiveHrSnapshot(
                status = "disconnected",
                errorMessage = "Turn on Bluetooth first, or tap Simulate HR to preview live zones.",
                discoveredDevices = prevDiscovered,
            )
            return
        }

        val savedWatchMac = blePrefs.getString("watch_mac", null)?.trim().orEmpty()
        val label = if (preferredDeviceType == "garmin_venu_4s") "Garmin Venu 4s" else "Fitbit Air"
        candidateDevices.clear()

        // 1. Seed already-connected GATT peripherals & OS-bonded watches (critical when Garmin Connect
        //    already holds an active BLE link to Venu 4s on the same phone, suppressing advertisements!)
        runCatching {
            mgr.getConnectedDevices(BluetoothProfile.GATT).forEach { dev ->
                registerSystemDevice(dev, "connected_gatt", preferredDeviceType, savedWatchMac)
            }
        }
        runCatching {
            adapter.bondedDevices?.forEach { dev ->
                if (!candidateDevices.containsKey(dev.address)) {
                    registerSystemDevice(dev, "bonded", preferredDeviceType, savedWatchMac)
                }
            }
        }

        val hasStrongSystemCandidate = candidateDevices.values.any { it.second.score >= 60 }
        _live.value = LiveHrSnapshot(
            status = "connecting",
            stageHint = "Scanning for $label BLE broadcast & paired watches…",
            discoveredDevices = sortedDiscoveredList(),
        )

        // 2. Run a SINGLE uninterrupted unfiltered BLE scan (avoids OEM UUID filter bugs AND avoids
        //    Android's silent 5-scans-per-30-seconds AppScanStats throttle!)
        val firstHrAdvDetected = CompletableDeferred<Unit>()
        val scanner = adapter.bluetoothLeScanner
        if (scanner != null) {
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val device = result.device ?: return
                    val rec = result.scanRecord
                    val advName = rec?.deviceName?.takeIf { it.isNotBlank() }
                        ?: runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
                    val hasHrService = rec?.serviceUuids?.any { it.uuid == HR_SERVICE_UUID } == true ||
                        rec?.serviceData?.containsKey(HR_SERVICE_PARCEL_UUID) == true ||
                        rawAdvertisementContainsHeartRateUuid(rec?.bytes)
                    val hasGarminMfg = rec?.manufacturerSpecificData?.get(GARMIN_MANUFACTURER_ID) != null
                    val isSaved = savedWatchMac.isNotEmpty() && device.address.equals(savedWatchMac, ignoreCase = true)

                    val score = scoreWearableCandidate(
                        name = advName,
                        preferredDeviceType = preferredDeviceType,
                        advertisesHrService = hasHrService,
                        hasGarminMfgData = hasGarminMfg,
                        isSavedWatchMac = isSaved,
                    )
                    if (score <= 0 && !hasHrService) return

                    val prevEntry = candidateDevices[device.address]?.second
                    val mergedHr = hasHrService || (prevEntry?.advertisesHrService == true)
                    val displayName = advName
                        ?: prevEntry?.name?.takeIf { !it.startsWith("HR Sensor") && !it.startsWith("BLE ") }
                        ?: if (hasGarminMfg) "Garmin Watch (${device.address.takeLast(5)})" else "HR Sensor (${device.address.takeLast(5)})"

                    val info = DiscoveredHrDevice(
                        address = device.address,
                        name = displayName,
                        source = "live_ble",
                        advertisesHrService = mergedHr,
                        rssi = result.rssi,
                        score = max(score, prevEntry?.score ?: 0),
                    )
                    candidateDevices[device.address] = device to info
                    _live.value = _live.value.copy(discoveredDevices = sortedDiscoveredList())

                    if (mergedHr) {
                        firstHrAdvDetected.complete(Unit)
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    // Proceed with connected_gatt / bonded candidates even if scanner reports busy
                    firstHrAdvDetected.complete(Unit)
                }
            }
            activeScanCallback = callback
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .build()
            runCatching { scanner.startScan(null, settings, callback) }
                .onFailure {
                    runCatching { scanner.startScan(emptyList(), settings, callback) }
                }
        }

        // 3. Wait for live 0x180D advertisement (or full scan window), stop scan cleanly, then probe ranked GATT candidates
        connectWorkflowJob = scope.launch {
            val scanWindowMs = if (hasStrongSystemCandidate) 4500L else 8500L
            val sawLiveHr = withTimeoutOrNull(scanWindowMs) { firstHrAdvDetected.await() } != null
            if (sawLiveHr && activeScanCallback != null) {
                // Allow 450ms for SCAN_RSP device name & multi-sensor RSSI comparison
                delay(450L)
            }
            stopScanningInternal()

            val ranked = candidateDevices.values
                .sortedWith(
                    compareByDescending<Pair<BluetoothDevice, DiscoveredHrDevice>> { it.second.advertisesHrService }
                        .thenByDescending { it.second.score }
                        .thenByDescending { it.second.rssi ?: -100 },
                )
                .filter { (_, info) ->
                    info.advertisesHrService || info.score >= 60 || info.source == "connected_gatt"
                }
                .take(4)

            var watchWithoutHrBroadcastName: String? = null
            for ((candidateDev, info) in ranked) {
                if (!isActive) return@launch
                val outcome = probeCandidateWithRetries(candidateDev, info.name)
                if (outcome == ProbeOutcome.CONNECTED) {
                    return@launch
                } else if (outcome == ProbeOutcome.MISSING_HR_SERVICE) {
                    if (watchWithoutHrBroadcastName == null || info.score >= 60) {
                        watchWithoutHrBroadcastName = info.name
                    }
                }
            }

            val finalHint = when {
                watchWithoutHrBroadcastName != null && (preferredDeviceType == "garmin_venu_4s" || isLikelyGarminName(watchWithoutHrBroadcastName)) ->
                    "Reached $watchWithoutHrBroadcastName via Bluetooth, but Heart Rate Broadcast is OFF — on your watch open Settings → Health & Wellness → Wrist Heart Rate → Broadcast Heart Rate and press the top-right button so 'Broadcasting' is active."
                watchWithoutHrBroadcastName != null ->
                    "Reached $watchWithoutHrBroadcastName, but Heart Rate sharing (0x180D) is inactive — enable Broadcast / Share Heart Rate on your watch and tap Pair Watch BLE again."
                preferredDeviceType == "garmin_venu_4s" ->
                    "No Venu 4s HR broadcast found — on watch open Settings → Health & Wellness → Wrist Heart Rate → Broadcast Heart Rate (press top-right button to start), or tap your watch below if listed."
                else ->
                    "No Fitbit HR broadcast found — in Fitbit / Health app → Fitbit Air → Share heart rate, toggle Always visible Off → On."
            }
            _live.value = LiveHrSnapshot(
                status = "disconnected",
                errorMessage = finalHint,
                discoveredDevices = sortedDiscoveredList(),
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToAddress(address: String) {
        val pair = candidateDevices[address]
        val adapter = bluetoothAdapter()
        val dev = pair?.first ?: runCatching { adapter?.getRemoteDevice(address) }.getOrNull() ?: return
        val name = pair?.second?.name
            ?: runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "BLE Watch"

        val currentDiscovered = sortedDiscoveredList()
        disconnectInternal(keepDiscovered = true)
        _live.value = LiveHrSnapshot(
            status = "connecting",
            deviceName = name,
            stageHint = "Connecting to $name…",
            discoveredDevices = currentDiscovered,
        )

        connectWorkflowJob = scope.launch {
            val outcome = probeCandidateWithRetries(dev, name)
            if (outcome != ProbeOutcome.CONNECTED) {
                val msg = if (outcome == ProbeOutcome.MISSING_HR_SERVICE) {
                    "$name reached via Bluetooth, but Heart Rate Broadcast (0x180D) is OFF — press the top-right button inside Broadcast Heart Rate on the watch first."
                } else {
                    "Could not open live HR stream on $name — ensure Broadcast Heart Rate is active on the watch."
                }
                _live.value = LiveHrSnapshot(
                    status = "disconnected",
                    errorMessage = msg,
                    discoveredDevices = sortedDiscoveredList(),
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerSystemDevice(
        dev: BluetoothDevice,
        source: String,
        preferredDeviceType: String,
        savedWatchMac: String,
    ) {
        val devType = runCatching { dev.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
        val majorClass = runCatching { dev.bluetoothClass?.majorDeviceClass }.getOrNull()
        val name = runCatching { dev.name }.getOrNull()?.trim().orEmpty()
        val cachedUuids = runCatching { dev.uuids?.map { it.uuid }.orEmpty() }.getOrDefault(emptyList())
        val hasCachedHr = cachedUuids.contains(HR_SERVICE_UUID)
        val isSaved = savedWatchMac.isNotEmpty() && dev.address.equals(savedWatchMac, ignoreCase = true)

        // Exclude non-wearable Bluetooth classes (earbuds, speakers, laptops, mice, keyboards, cars)
        val isNonWearableClass = majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
            majorClass == BluetoothClass.Device.Major.COMPUTER ||
            majorClass == BluetoothClass.Device.Major.PHONE ||
            majorClass == BluetoothClass.Device.Major.IMAGING ||
            majorClass == BluetoothClass.Device.Major.PERIPHERAL

        var score = scoreWearableCandidate(
            name = name,
            preferredDeviceType = preferredDeviceType,
            advertisesHrService = hasCachedHr,
            hasGarminMfgData = false,
            isSavedWatchMac = isSaved,
        )
        if (score < 0) return
        if (isNonWearableClass && !hasCachedHr && score < 65) return

        val isWearableOrHealthClass = majorClass == BluetoothClass.Device.Major.WEARABLE ||
            majorClass == BluetoothClass.Device.Major.HEALTH
        if (isWearableOrHealthClass) {
            score += 75
        }
        if (source == "connected_gatt") {
            score += 25
        }

        if (devType == BluetoothDevice.DEVICE_TYPE_CLASSIC && score < 65) return
        if (score <= 0) return

        val info = DiscoveredHrDevice(
            address = dev.address,
            name = name.ifBlank { "Paired Watch (${dev.address.takeLast(5)})" },
            source = source,
            advertisesHrService = hasCachedHr,
            score = score,
        )
        candidateDevices[dev.address] = dev to info
    }

    private enum class ProbeOutcome {
        CONNECTED,
        MISSING_HR_SERVICE,
        FAILED,
    }

    private suspend fun probeCandidateWithRetries(device: BluetoothDevice, devName: String): ProbeOutcome {
        for (attempt in 1..2) {
            val res = probeSingleAttempt(device, devName, useAutoTransport = attempt == 2)
            if (res == ProbeOutcome.CONNECTED || res == ProbeOutcome.MISSING_HR_SERVICE) {
                return res
            }
            delay(550L)
        }
        return ProbeOutcome.FAILED
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun probeSingleAttempt(
        device: BluetoothDevice,
        devName: String,
        useAutoTransport: Boolean,
    ): ProbeOutcome {
        _live.value = _live.value.copy(
            status = "connecting",
            deviceName = devName,
            stageHint = "Connecting GATT to $devName…",
            discoveredDevices = sortedDiscoveredList(),
        )

        val connectedDef = CompletableDeferred<Boolean>()
        var servicesDef = CompletableDeferred<Boolean>()
        var descriptorDef = CompletableDeferred<Int>()
        val firstPacketDef = CompletableDeferred<Boolean>()

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connectedDef.complete(true)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connectedDef.complete(false)
                    servicesDef.complete(false)
                    descriptorDef.complete(-1)
                    runCatching { gatt.close() }
                    if (activeGatt === gatt) {
                        activeGatt = null
                        scope.launch {
                            if (_live.value.status == "connected") {
                                _live.value = LiveHrSnapshot(
                                    status = "disconnected",
                                    errorMessage = "$devName disconnected.",
                                    discoveredDevices = sortedDiscoveredList(),
                                )
                            }
                        }
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                servicesDef.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                descriptorDef.complete(status)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (characteristic.uuid == HR_MEASUREMENT_UUID) {
                    firstPacketDef.complete(true)
                    handleHrPacket(value)
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == HR_MEASUREMENT_UUID) {
                    firstPacketDef.complete(true)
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

        val gatt = runCatching {
            val transport = if (useAutoTransport) BluetoothDevice.TRANSPORT_AUTO else BluetoothDevice.TRANSPORT_LE
            device.connectGatt(context, false, gattCallback, transport)
        }.getOrNull() ?: return ProbeOutcome.FAILED

        val gattOk = withTimeoutOrNull(6500L) { connectedDef.await() } ?: false
        if (!gattOk) {
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
            return ProbeOutcome.FAILED
        }

        // Allow bonded Garmin watches ~350ms to finish link encryption before service discovery
        val isBonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        if (isBonded) {
            delay(350L)
        }

        _live.value = _live.value.copy(stageHint = "Discovering Heart Rate service (0x180D)…")
        if (!gatt.discoverServices()) {
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
            return ProbeOutcome.FAILED
        }
        val discoveredOk = withTimeoutOrNull(5500L) { servicesDef.await() } ?: false
        var hrChar = if (discoveredOk) {
            gatt.getService(HR_SERVICE_UUID)?.getCharacteristic(HR_MEASUREMENT_UUID)
        } else {
            null
        }

        // If bonded watch GATT cache was stale (from before Broadcast Heart Rate was enabled),
        // force a GATT cache refresh and discover services a second time!
        if (hrChar == null) {
            val refreshed = refreshGattCache(gatt)
            if (refreshed) {
                delay(650L)
                servicesDef = CompletableDeferred()
                if (gatt.discoverServices()) {
                    val secondOk = withTimeoutOrNull(5000L) { servicesDef.await() } ?: false
                    if (secondOk) {
                        hrChar = gatt.getService(HR_SERVICE_UUID)?.getCharacteristic(HR_MEASUREMENT_UUID)
                    }
                }
            }
        }

        if (hrChar == null) {
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
            return ProbeOutcome.MISSING_HR_SERVICE
        }

        _live.value = _live.value.copy(stageHint = "Subscribing to live BPM (0x2A37)…")
        gatt.setCharacteristicNotification(hrChar, true)
        val cccd = hrChar.getDescriptor(CCCD_UUID)
        if (cccd != null) {
            val enableValue = if (
                (hrChar.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0 &&
                (hrChar.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
            ) {
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            } else {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            }

            var subOk = false
            for (subTry in 1..2) {
                descriptorDef = CompletableDeferred()
                val wrote = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(cccd, enableValue) == BluetoothGatt.GATT_SUCCESS
                } else {
                    cccd.value = enableValue
                    gatt.writeDescriptor(cccd)
                }
                if (wrote) {
                    val descStatus = withTimeoutOrNull(3500L) { descriptorDef.await() } ?: -1
                    if (descStatus == BluetoothGatt.GATT_SUCCESS || firstPacketDef.isCompleted) {
                        subOk = true
                        break
                    }
                }
                if (firstPacketDef.isCompleted) {
                    subOk = true
                    break
                }
                delay(500L)
            }
            if (!subOk && !firstPacketDef.isCompleted) {
                runCatching { gatt.disconnect() }
                runCatching { gatt.close() }
                return ProbeOutcome.FAILED
            }
        }

        // Verified 0x180D subscription! Persist watch MAC for fast priority on future workouts.
        activeGatt = gatt
        blePrefs.edit().putString("watch_mac", device.address).apply()
        val resolvedName = runCatching { gatt.device?.name?.trim() }.getOrNull()
            ?.takeIf { it.isNotBlank() && (devName.startsWith("HR Sensor") || devName.startsWith("Garmin Watch") || devName.startsWith("BLE ")) }
            ?: devName
        _live.value = _live.value.copy(
            status = "connected",
            deviceName = resolvedName,
            stageHint = "",
            errorMessage = "",
            discoveredDevices = sortedDiscoveredList(),
        )

        // Arm silent-stream watchdog & delayed battery read so we never contend with initial BPM stream
        val targetHrChar = hrChar
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            val gotFirst = withTimeoutOrNull(4500L) { firstPacketDef.await() } ?: false
            if (!gotFirst && activeGatt === gatt && _live.value.bpm == null) {
                // Re-kick CCCD once if watch needed an extra beat after subscribing
                targetHrChar.getDescriptor(CCCD_UUID)?.let { d ->
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                        } else {
                            d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            gatt.writeDescriptor(d)
                        }
                    }
                }
            }
            delay(1500L)
            if (activeGatt === gatt) {
                runCatching {
                    val battChar = gatt.getService(BATTERY_SERVICE_UUID)?.getCharacteristic(BATTERY_LEVEL_UUID)
                    if (battChar != null) gatt.readCharacteristic(battChar)
                }
            }
        }

        return ProbeOutcome.CONNECTED
    }

    @SuppressLint("MissingPermission")
    private fun stopScanningInternal() {
        val cb = activeScanCallback ?: return
        activeScanCallback = null
        runCatching { bluetoothAdapter()?.bluetoothLeScanner?.stopScan(cb) }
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
                if (abs(diff) < 350.0) {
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

    fun startSimulation(deviceType: String = "garmin_venu_4s") {
        disconnectInternal(keepDiscovered = false)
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
                val delta = (if (target > currentBpm) abs(step) else -abs(step)) + jitter
                currentBpm = max(82, min(168, (currentBpm + delta).roundToInt()))
                recordSample(currentBpm, true)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun disconnectInternal(keepDiscovered: Boolean) {
        stopScanningInternal()
        connectWorkflowJob?.cancel()
        connectWorkflowJob = null
        watchdogJob?.cancel()
        watchdogJob = null
        simJob?.cancel()
        simJob = null
        val g = activeGatt
        activeGatt = null
        g?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        rrWindow.clear()
        bpmHistory.clear()
        val kept = if (keepDiscovered) sortedDiscoveredList() else emptyList()
        _live.value = LiveHrSnapshot(status = "disconnected", discoveredDevices = kept)
    }

    fun disconnect() {
        disconnectInternal(keepDiscovered = false)
    }
}
