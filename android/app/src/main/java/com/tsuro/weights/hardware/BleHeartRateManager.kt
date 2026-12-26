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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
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
        const val VERIFIED_WATCH_MAC_KEY = "verified_hr_watch_mac_v2"
        const val VERIFIED_WATCH_NAME_KEY = "verified_hr_watch_name_v2"

        private val HR_UUID_128_LE = byteArrayOf(
            0xFB.toByte(), 0x34.toByte(), 0x9B.toByte(), 0x5F.toByte(),
            0x80.toByte(), 0x00.toByte(), 0x00.toByte(), 0x80.toByte(),
            0x00.toByte(), 0x10.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x0D.toByte(), 0x18.toByte(), 0x00.toByte(), 0x00.toByte(),
        )

        fun isHeartRateMeasurementUuid(uuid: UUID?): Boolean {
            if (uuid == null) return false
            if (uuid == HR_MEASUREMENT_UUID) return true
            val short16 = (uuid.mostSignificantBits ushr 32) and 0xFFFFL
            return short16 == 0x2A37L
        }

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

        fun isLikelyFitbitName(name: String?): Boolean {
            val lower = name?.trim()?.lowercase().orEmpty()
            return lower.contains("fitbit") ||
                lower.contains("pixel watch") ||
                Regex("\\bair\\b").containsMatchIn(lower) ||
                lower.contains("charge") ||
                lower.contains("versa") ||
                lower.contains("sense") ||
                lower.contains("inspire")
        }

        fun candidateSourcePriority(info: DiscoveredHrDevice): Int = when {
            info.source == "live_ble" && info.advertisesHrService -> 4
            info.source == "live_ble" && info.score >= 60 -> 3
            info.source == "connected_gatt" -> 2
            info.source == "bonded" -> 1
            else -> 0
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
            val isFitbit = isLikelyFitbitName(name)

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
            if (bytes.isEmpty()) return null
            if (bytes.size == 1) {
                // Tolerate non-standard 1-byte raw BPM notifications from quirky optical firmwares
                val singleBpm = bytes[0].toInt() and 0xFF
                return ParsedHeartRatePacket(singleBpm, singleBpm > 0, emptyList())
            }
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

    private val gattMutex = Mutex()
    @Volatile private var activeGatt: BluetoothGatt? = null
    @Volatile private var activeCallback: BluetoothGattCallback? = null
    private var connectWorkflowJob: Job? = null
    private var simJob: Job? = null
    private var watchdogJob: Job? = null
    @Volatile private var activeScanCallback: ScanCallback? = null
    private var lastPreferredDeviceType: String = "garmin_venu_4s"
    private var lastPersistedWatchMac: String? = null
    private var lastPersistedWatchName: String? = null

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

    fun hasBluetoothScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Populates already-paired / Garmin-Connect-attached watches into `discoveredDevices` when opening
     * the Watch & Health sheet (if permission is already granted) so the user can tap their watch directly.
     */
    @SuppressLint("MissingPermission")
    fun seedKnownDevicesIfPermitted(preferredDeviceType: String = "garmin_venu_4s") {
        lastPreferredDeviceType = preferredDeviceType
        if (_live.value.status != "disconnected" || !hasBluetoothConnectPermission()) return
        val mgr = bluetoothManager() ?: return
        val adapter = mgr.adapter ?: return
        if (!adapter.isEnabled) return
        val savedWatchMac = blePrefs.getString(VERIFIED_WATCH_MAC_KEY, null)?.trim().orEmpty()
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
     * Garmin Connect) so dynamically enabled `0x180D` Heart Rate Broadcast handles are fresh.
     */
    private fun refreshGattCache(gatt: BluetoothGatt): Boolean {
        return runCatching {
            val refreshMethod = gatt.javaClass.getMethod("refresh")
            (refreshMethod.invoke(gatt) as? Boolean) ?: false
        }.getOrDefault(false)
    }

    private fun findHeartRateCharacteristics(gatt: BluetoothGatt): List<BluetoothGattCharacteristic> {
        val result = mutableListOf<BluetoothGattCharacteristic>()
        gatt.getService(HR_SERVICE_UUID)?.getCharacteristic(HR_MEASUREMENT_UUID)?.let { result += it }
        gatt.services.orEmpty().forEach { svc ->
            svc.characteristics.orEmpty().forEach { ch ->
                if (isHeartRateMeasurementUuid(ch.uuid) && result.none { it === ch }) {
                    result += ch
                }
            }
        }
        return result
    }

    private fun sortedDiscoveredList(): List<DiscoveredHrDevice> =
        candidateDevices.values
            .map { it.second }
            .sortedWith(
                compareByDescending<DiscoveredHrDevice> { candidateSourcePriority(it) }
                    .thenByDescending { it.score }
                    .thenByDescending { it.rssi ?: -100 },
            )

    @SuppressLint("MissingPermission")
    private fun runBleScanWindow(
        preferredDeviceType: String,
        savedWatchMac: String,
        maxDurationMs: Long,
    ): suspend () -> Boolean = {
        val firstHrAdvDetected = CompletableDeferred<Unit>()
        val scanner = bluetoothAdapter()?.bluetoothLeScanner
        if (scanner != null && hasBluetoothScanPermission()) {
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (activeScanCallback !== this) return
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
                    val mergedHr = hasHrService || (prevEntry?.source == "live_ble" && prevEntry.advertisesHrService)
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
        } else {
            firstHrAdvDetected.complete(Unit)
        }

        val sawLiveHr = withTimeoutOrNull(maxDurationMs) { firstHrAdvDetected.await() } != null
        if (sawLiveHr && activeScanCallback != null) {
            // Allow 450ms for SCAN_RSP device name & multi-sensor RSSI comparison
            delay(450L)
        }
        stopScanningInternal()
        sawLiveHr
    }

    @SuppressLint("MissingPermission")
    fun startConnect(
        preferredDeviceType: String = "garmin_venu_4s",
        onFailed: (() -> Unit)? = null,
    ) {
        lastPreferredDeviceType = preferredDeviceType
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
            onFailed?.invoke()
            return
        }
        if (!hasBluetoothConnectPermission()) {
            _live.value = LiveHrSnapshot(
                status = "disconnected",
                errorMessage = "Grant Nearby Devices / Bluetooth permission to connect your watch.",
                discoveredDevices = prevDiscovered,
            )
            onFailed?.invoke()
            return
        }

        val savedWatchMac = blePrefs.getString(VERIFIED_WATCH_MAC_KEY, null)?.trim().orEmpty()
        val savedWatchName = blePrefs.getString(VERIFIED_WATCH_NAME_KEY, null)?.trim().orEmpty()
        val label = if (preferredDeviceType == "garmin_venu_4s") "Garmin Venu 4s" else "Fitbit Air"
        candidateDevices.clear()

        // 1. Seed already-connected GATT peripherals & OS-bonded watches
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
            deviceName = savedWatchName,
            stageHint = if (savedWatchMac.isNotEmpty()) "Reconnecting to ${savedWatchName.ifBlank { label }}…" else "Scanning for $label BLE broadcast…",
            discoveredDevices = sortedDiscoveredList(),
        )

        connectWorkflowJob = scope.launch {
            // Fast-path: instantly try direct GATT connect to the last verified watch MAC (0ms scan wait!)
            if (savedWatchMac.isNotEmpty()) {
                val fastDev = runCatching { adapter.getRemoteDevice(savedWatchMac) }.getOrNull()
                if (fastDev != null) {
                    val fastName = savedWatchName
                        .ifBlank { runCatching { fastDev.name }.getOrNull()?.trim().orEmpty() }
                        .ifBlank { label }
                    val fastOutcome = probeSingleAttempt(
                        device = fastDev,
                        devName = fastName,
                        useAutoTransport = false,
                        keepOpenIfSilent = false,
                        connectTimeoutMs = 3600L,
                    )
                    if (fastOutcome == ProbeOutcome.STREAMING) {
                        return@launch
                    }
                }
            }

            if (!isActive) return@launch
            _live.value = _live.value.copy(
                status = "connecting",
                stageHint = "Scanning for $label BLE broadcast…",
            )
            val scanWindowMs = if (hasStrongSystemCandidate) 5000L else 8500L
            runBleScanWindow(preferredDeviceType, savedWatchMac, scanWindowMs).invoke()

            val probedAddresses = mutableSetOf<String>()
            var watchWithoutHrBroadcastName: String? = null
            var silentHrWatchPair: Pair<BluetoothDevice, String>? = null

            fun nextRankedBatch(): List<Pair<BluetoothDevice, DiscoveredHrDevice>> =
                candidateDevices.values
                    .sortedWith(
                        compareByDescending<Pair<BluetoothDevice, DiscoveredHrDevice>> { candidateSourcePriority(it.second) }
                            .thenByDescending { it.second.score }
                            .thenByDescending { it.second.rssi ?: -100 },
                    )
                    .filter { (dev, info) ->
                        !probedAddresses.contains(dev.address) &&
                            (info.advertisesHrService || info.score >= 60 || info.source == "connected_gatt")
                    }
                    .take(5)

            // Pass 1: Probe all discovered candidates (live_ble 0x180D first, then connected_gatt / bonded),
            // requiring actual 0x2A37 packet delivery before accepting a candidate as STREAMING!
            for ((candidateDev, info) in nextRankedBatch()) {
                if (!isActive) return@launch
                probedAddresses += candidateDev.address
                val outcome = probeCandidateForLiveStream(candidateDev, info.name, keepOpenIfSilent = false)
                when (outcome) {
                    ProbeOutcome.STREAMING -> return@launch
                    ProbeOutcome.SILENT_HR_SERVICE -> {
                        if (silentHrWatchPair == null || info.score >= 60) {
                            silentHrWatchPair = candidateDev to info.name
                        }
                    }
                    ProbeOutcome.MISSING_HR_SERVICE -> {
                        if (watchWithoutHrBroadcastName == null || info.score >= 60) {
                            watchWithoutHrBroadcastName = info.name
                        }
                    }
                    ProbeOutcome.FAILED -> Unit
                }
            }

            // Pass 2: If we saw a silent 0x180D service (e.g. Garmin Connect's GATT handle while Venu 4s
            // broadcasts live HR on a secondary BLE MAC), run one 4s follow-up scan for any newly advertised MAC!
            if (isActive && silentHrWatchPair != null) {
                _live.value = _live.value.copy(
                    status = "connecting",
                    stageHint = "Checking for secondary BLE HR broadcast channel…",
                )
                runBleScanWindow(preferredDeviceType, savedWatchMac, 4000L).invoke()
                for ((candidateDev, info) in nextRankedBatch()) {
                    if (!isActive) return@launch
                    probedAddresses += candidateDev.address
                    val outcome = probeCandidateForLiveStream(candidateDev, info.name, keepOpenIfSilent = false)
                    if (outcome == ProbeOutcome.STREAMING) return@launch
                }

                // Keep the best 0x180D watch link open & actively listening in case optical lock or toggle completes
                val (silentDev, silentName) = silentHrWatchPair
                val finalTry = probeCandidateForLiveStream(silentDev, silentName, keepOpenIfSilent = true)
                if (finalTry == ProbeOutcome.STREAMING || activeGatt != null) {
                    return@launch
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
            onFailed?.invoke()
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToAddress(address: String) {
        val adapter = bluetoothAdapter()
        if (adapter == null || !adapter.isEnabled) {
            _live.value = _live.value.copy(
                status = "disconnected",
                errorMessage = "Turn on Bluetooth first before connecting to your watch.",
            )
            return
        }
        if (!hasBluetoothConnectPermission()) {
            _live.value = _live.value.copy(
                status = "disconnected",
                errorMessage = "Grant Nearby Devices / Bluetooth permission to connect your watch.",
            )
            return
        }
        val pair = candidateDevices[address]
        val dev = pair?.first ?: runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return
        val name = pair?.second?.name
            ?: runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "BLE Watch"
        val source = pair?.second?.source ?: "bonded"

        val currentDiscovered = sortedDiscoveredList()
        disconnectInternal(keepDiscovered = true)
        _live.value = LiveHrSnapshot(
            status = "connecting",
            deviceName = name,
            stageHint = "Connecting to $name…",
            discoveredDevices = currentDiscovered,
        )

        connectWorkflowJob = scope.launch {
            val outcome = probeCandidateForLiveStream(dev, name, keepOpenIfSilent = false)
            if (outcome == ProbeOutcome.STREAMING) return@launch

            // If user tapped the paired/Garmin-Connect entry ("connected_gatt" / "bonded") while Venu 4s
            // actually broadcasts 0x180D on a secondary BLE MAC, automatically scan & connect to that broadcast!
            if (source != "live_ble" && hasBluetoothScanPermission()) {
                startConnect(lastPreferredDeviceType)
                return@launch
            }

            if (outcome == ProbeOutcome.SILENT_HR_SERVICE) {
                val kept = probeCandidateForLiveStream(dev, name, keepOpenIfSilent = true)
                if (kept == ProbeOutcome.STREAMING || activeGatt != null) return@launch
            }

            val msg = if (outcome == ProbeOutcome.MISSING_HR_SERVICE) {
                "$name reached via Bluetooth, but Heart Rate Broadcast (0x180D) is OFF — press the top-right button inside Broadcast Heart Rate on the watch first."
            } else {
                "Could not open live HR stream on $name — toggle Broadcast Heart Rate Off → On on the watch and try again."
            }
            _live.value = LiveHrSnapshot(
                status = "disconnected",
                errorMessage = msg,
                discoveredDevices = sortedDiscoveredList(),
            )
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

        // Never pass advertisesHrService = true for OS-cached system devices — only live BLE 0x180D
        // packets should get advertisesHrService = true so Garmin's active BLE broadcast always wins!
        var score = scoreWearableCandidate(
            name = name,
            preferredDeviceType = preferredDeviceType,
            advertisesHrService = false,
            hasGarminMfgData = false,
            isSavedWatchMac = isSaved,
        )
        if (score < 0) return
        if (isNonWearableClass && !hasCachedHr && score < 65) return

        if (hasCachedHr) {
            score += 35
        }
        val isWearableOrHealthClass = majorClass == BluetoothClass.Device.Major.WEARABLE ||
            majorClass == BluetoothClass.Device.Major.HEALTH
        if (isWearableOrHealthClass) {
            score += 55
        }
        if (source == "connected_gatt") {
            score += 20
        }

        if (devType == BluetoothDevice.DEVICE_TYPE_CLASSIC && score < 65) return
        if (score <= 0) return

        val info = DiscoveredHrDevice(
            address = dev.address,
            name = name.ifBlank { "Paired Watch (${dev.address.takeLast(5)})" },
            source = source,
            advertisesHrService = false,
            score = score,
        )
        candidateDevices[dev.address] = dev to info
    }

    private enum class ProbeOutcome {
        STREAMING,
        SILENT_HR_SERVICE,
        MISSING_HR_SERVICE,
        FAILED,
    }

    private suspend fun probeCandidateForLiveStream(
        device: BluetoothDevice,
        devName: String,
        keepOpenIfSilent: Boolean,
    ): ProbeOutcome {
        for (attempt in 1..2) {
            val res = probeSingleAttempt(
                device = device,
                devName = devName,
                useAutoTransport = attempt == 2,
                keepOpenIfSilent = keepOpenIfSilent,
            )
            if (res == ProbeOutcome.STREAMING ||
                res == ProbeOutcome.SILENT_HR_SERVICE ||
                res == ProbeOutcome.MISSING_HR_SERVICE
            ) {
                return res
            }
            delay(500L)
        }
        return ProbeOutcome.FAILED
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun writeCccdDescriptor(
        gatt: BluetoothGatt,
        hrChar: BluetoothGattCharacteristic,
        preferIndication: Boolean,
        prepareDescriptorAwait: () -> CompletableDeferred<Int>,
    ): Boolean {
        hrChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        gatt.setCharacteristicNotification(hrChar, true)
        delay(60L) // Ensure Binder registerForNotification finishes before ATT CCCD Write Request

        val cccd = hrChar.getDescriptor(CCCD_UUID) ?: return true
        val supportsNotify = (hrChar.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
        val supportsIndicate = (hrChar.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
        val enableValue = when {
            preferIndication && supportsIndicate -> BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            !supportsNotify && supportsIndicate -> BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            else -> BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        }

        for (subTry in 1..2) {
            val def = prepareDescriptorAwait()
            cccd.value = enableValue
            val wrote = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(cccd, enableValue) == BluetoothGatt.GATT_SUCCESS
            } else {
                gatt.writeDescriptor(cccd)
            }
            if (wrote) {
                val status = withTimeoutOrNull(3200L) { def.await() } ?: -1
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    return true
                }
                // Status 5 / 8 / 15 / 137 = bond encryption in progress; give Android time to finish link encryption
                if (status == 5 || status == 8 || status == 15 || status == 137) {
                    delay(1400L)
                    continue
                }
            }
            delay(450L)
        }
        return false
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun probeSingleAttempt(
        device: BluetoothDevice,
        devName: String,
        useAutoTransport: Boolean,
        keepOpenIfSilent: Boolean,
        connectTimeoutMs: Long = 6500L,
    ): ProbeOutcome {
        _live.value = _live.value.copy(
            status = "connecting",
            deviceName = devName,
            stageHint = "Connecting GATT to $devName…",
            discoveredDevices = sortedDiscoveredList(),
        )

        val connectedDef = CompletableDeferred<Boolean>()
        val servicesDefRef = AtomicReference(CompletableDeferred<Boolean>())
        val descriptorDefRef = AtomicReference(CompletableDeferred<Int>())
        val firstPacketDef = CompletableDeferred<Boolean>()
        val serviceChangedDefRef = AtomicReference(CompletableDeferred<Boolean>())
        val serviceChangedCount = AtomicInteger(0)
        val probeActive = AtomicBoolean(true)
        val gattRef = AtomicReference<BluetoothGatt?>(null)

        fun isCurrentGatt(gatt: BluetoothGatt): Boolean =
            (probeActive.get() && gattRef.get() === gatt) || activeGatt === gatt

        fun onIncomingHrBytes(gatt: BluetoothGatt, rawValue: ByteArray) {
            if (!isCurrentGatt(gatt)) return
            firstPacketDef.complete(true)
            handleHrPacket(gatt, rawValue, gatt.device?.address.orEmpty()) { isCurrentGatt(it) }
        }

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    if (!probeActive.get() && activeGatt !== gatt) {
                        runCatching { gatt.disconnect() }
                        runCatching { gatt.close() }
                        return
                    }
                    connectedDef.complete(true)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    connectedDef.complete(false)
                    servicesDefRef.get().complete(false)
                    descriptorDefRef.get().complete(-1)
                    firstPacketDef.complete(false)
                    runCatching { gatt.close() }
                    if (activeGatt === gatt) {
                        activeGatt = null
                        activeCallback = null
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
                if (!isCurrentGatt(gatt)) return
                servicesDefRef.get().complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onServiceChanged(gatt: BluetoothGatt) {
                if (!isCurrentGatt(gatt)) return
                // Android API 31+ wipes all setCharacteristicNotification registrations in bta_gattc_act.cc
                // when a bonded Garmin watch sends a Service Changed (0x2A05) indication!
                serviceChangedCount.incrementAndGet()
                serviceChangedDefRef.get().complete(true)
                // Only run background re-discovery once probe handoff is complete so we don't collide with probeSingleAttempt
                if (!probeActive.get() && activeGatt === gatt) {
                    scope.launch {
                        delay(350L)
                        gattMutex.withLock {
                            if (activeGatt === gatt) {
                                val rediscoverDef = CompletableDeferred<Boolean>()
                                servicesDefRef.set(rediscoverDef)
                                if (runCatching { gatt.discoverServices() }.getOrDefault(false)) {
                                    val ok = withTimeoutOrNull(4500L) { rediscoverDef.await() } ?: false
                                    if (ok && activeGatt === gatt) {
                                        findHeartRateCharacteristics(gatt).forEach { ch ->
                                            if (activeGatt !== gatt) return@forEach
                                            writeCccdDescriptor(gatt, ch, preferIndication = false) {
                                                CompletableDeferred<Int>().also { descriptorDefRef.set(it) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                if (!isCurrentGatt(gatt)) return
                descriptorDefRef.get().complete(status)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (isHeartRateMeasurementUuid(characteristic.uuid)) {
                    onIncomingHrBytes(gatt, value.clone())
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                // Do NOT gate on SDK_INT < TIRAMISU: AOSP never double-calls because 3-arg doesn't call super,
                // while custom OEM Android 13+ Bluetooth stacks may still invoke this 2-arg callback!
                if (isHeartRateMeasurementUuid(characteristic.uuid)) {
                    val copy = characteristic.value?.clone() ?: return
                    onIncomingHrBytes(gatt, copy)
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                if (!isCurrentGatt(gatt) || status != BluetoothGatt.GATT_SUCCESS || value.isEmpty()) return
                if (characteristic.uuid == BATTERY_LEVEL_UUID) {
                    val pct = (value[0].toInt() and 0xFF).coerceIn(0, 100)
                    scope.launch {
                        if (activeGatt === gatt) _live.value = _live.value.copy(batteryPct = pct)
                    }
                } else if (isHeartRateMeasurementUuid(characteristic.uuid)) {
                    onIncomingHrBytes(gatt, value.clone())
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (!isCurrentGatt(gatt) || status != BluetoothGatt.GATT_SUCCESS) return
                val v = characteristic.value?.clone() ?: return
                if (v.isEmpty()) return
                if (characteristic.uuid == BATTERY_LEVEL_UUID) {
                    val pct = (v[0].toInt() and 0xFF).coerceIn(0, 100)
                    scope.launch {
                        if (activeGatt === gatt) _live.value = _live.value.copy(batteryPct = pct)
                    }
                } else if (isHeartRateMeasurementUuid(characteristic.uuid)) {
                    onIncomingHrBytes(gatt, v)
                }
            }
        }

        activeCallback = gattCallback
        val gatt = runCatching {
            val transport = if (useAutoTransport) BluetoothDevice.TRANSPORT_AUTO else BluetoothDevice.TRANSPORT_LE
            device.connectGatt(context, false, gattCallback, transport)
        }.getOrNull() ?: run {
            probeActive.set(false)
            return ProbeOutcome.FAILED
        }
        gattRef.set(gatt)

        var handedOff = false
        try {
            val gattOk = withTimeoutOrNull(connectTimeoutMs) { connectedDef.await() } ?: false
            if (!gattOk) {
                return ProbeOutcome.FAILED
            }

            runCatching { gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED) }

            // Allow bonded Garmin watches time to complete link encryption & Service Changed indication
            var waitBondTicks = 0
            while (runCatching { device.bondState == BluetoothDevice.BOND_BONDING }.getOrDefault(false) && waitBondTicks < 12) {
                delay(400L)
                waitBondTicks++
            }
            if (runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)) {
                delay(450L)
            }

            val resolvedName = runCatching { gatt.device?.name?.trim() }.getOrNull()
                ?.takeIf { it.isNotBlank() && (devName.startsWith("HR Sensor") || devName.startsWith("Garmin Watch") || devName.startsWith("BLE ")) }
                ?: devName

            suspend fun discoverHrChars(): List<BluetoothGattCharacteristic> {
                val discDef = CompletableDeferred<Boolean>()
                servicesDefRef.set(discDef)
                val seqBefore = serviceChangedCount.get()
                if (!gatt.discoverServices()) return emptyList()
                val ok = withTimeoutOrNull(5500L) { discDef.await() } ?: false
                if (!ok) return emptyList()
                if (serviceChangedCount.get() != seqBefore) {
                    delay(350L)
                    val discDef2 = CompletableDeferred<Boolean>()
                    servicesDefRef.set(discDef2)
                    if (gatt.discoverServices()) {
                        withTimeoutOrNull(5000L) { discDef2.await() }
                    }
                }
                return findHeartRateCharacteristics(gatt)
            }

            _live.value = _live.value.copy(
                deviceName = resolvedName,
                stageHint = "Discovering Heart Rate service (0x180D) on $resolvedName…",
            )
            var didRefreshCache = false
            var hrChars = discoverHrChars()

            if (hrChars.isEmpty()) {
                didRefreshCache = refreshGattCache(gatt)
                if (didRefreshCache) {
                    delay(700L)
                    hrChars = discoverHrChars()
                }
            }

            if (hrChars.isEmpty()) {
                return ProbeOutcome.MISSING_HR_SERVICE
            }

            suspend fun subscribeAll(chars: List<BluetoothGattCharacteristic>, preferInd: Boolean): Boolean {
                var anySubscribed = false
                for (ch in chars) {
                    val ok = writeCccdDescriptor(gatt, ch, preferIndication = preferInd) {
                        CompletableDeferred<Int>().also { descriptorDefRef.set(it) }
                    }
                    if (ok || (firstPacketDef.isCompleted && firstPacketDef.getCompleted())) anySubscribed = true
                }
                return anySubscribed
            }

            _live.value = _live.value.copy(stageHint = "Subscribing to live BPM (0x2A37) on $resolvedName…")
            serviceChangedDefRef.set(CompletableDeferred())
            val initialSubOk = subscribeAll(hrChars, preferInd = false)

            fun gotRealPacket(): Boolean = firstPacketDef.isCompleted && firstPacketDef.getCompleted()
            fun disconnectedEarly(): Boolean = firstPacketDef.isCompleted && !firstPacketDef.getCompleted()

            if (initialSubOk || gotRealPacket()) {
                _live.value = _live.value.copy(stageHint = "Connected to $resolvedName · Verifying live BPM stream…")
                // Wait up to 3.8s for an actual 0x2A37 notification packet (or Service Changed event!)
                var waitedMs = 0L
                while (!firstPacketDef.isCompleted && waitedMs < 3800L) {
                    if (serviceChangedDefRef.get().isCompleted) {
                        serviceChangedDefRef.set(CompletableDeferred())
                        delay(350L)
                        hrChars = discoverHrChars()
                        if (hrChars.isNotEmpty()) {
                            subscribeAll(hrChars, preferInd = false)
                        }
                    }
                    delay(200L)
                    waitedMs += 200L
                }
            }

            if (disconnectedEarly()) {
                return ProbeOutcome.FAILED
            }

            // CRITICAL FIX: If 0 packets arrived even though 0x180D/0x2A37 was found, Android's bonded GATT
            // handle cache was likely stale (since hrChars wasn't empty, refreshGattCache hadn't run yet!).
            // Force a GATT cache refresh & fresh handle re-subscription right now!
            if (!firstPacketDef.isCompleted && !didRefreshCache) {
                _live.value = _live.value.copy(stageHint = "Refreshing $resolvedName GATT handles & re-subscribing…")
                val refreshed = refreshGattCache(gatt)
                if (refreshed) {
                    delay(750L)
                    hrChars = discoverHrChars()
                    if (hrChars.isEmpty()) {
                        // 0x180D was a ghost cached service from an earlier session!
                        return ProbeOutcome.MISSING_HR_SERVICE
                    }
                    subscribeAll(hrChars, preferInd = false)
                    withTimeoutOrNull(3600L) { firstPacketDef.await() }
                }
            }

            if (disconnectedEarly()) {
                return ProbeOutcome.FAILED
            }

            // Fallback: try Indication / direct Read if characteristic supports it and notifications were quiet
            if (!firstPacketDef.isCompleted && hrChars.isNotEmpty()) {
                val anyIndicate = hrChars.any { (it.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0 }
                if (anyIndicate) {
                    subscribeAll(hrChars, preferInd = true)
                    withTimeoutOrNull(2200L) { firstPacketDef.await() }
                }
                if (!firstPacketDef.isCompleted) {
                    hrChars.firstOrNull { (it.properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0 }?.let { ch ->
                        runCatching { gatt.readCharacteristic(ch) }
                        withTimeoutOrNull(1000L) { firstPacketDef.await() }
                    }
                }
            }

            if (disconnectedEarly()) {
                return ProbeOutcome.FAILED
            }

            if (!gotRealPacket()) {
                if (!keepOpenIfSilent) {
                    return ProbeOutcome.SILENT_HR_SERVICE
                }
                // Keep open as last-resort listener & periodically re-kick CCCD until packets arrive
                activeGatt = gatt
                handedOff = true
                _live.value = _live.value.copy(
                    status = "connected",
                    deviceName = resolvedName,
                    stageHint = "Subscribed to 0x2A37 on $resolvedName (0 packets yet) — toggle Broadcast Heart Rate Off → On on your watch & wear snug.",
                    errorMessage = "",
                    discoveredDevices = sortedDiscoveredList(),
                )
                armActiveWatchdogAndBatteryRead(gatt, hrChars)
                return ProbeOutcome.SILENT_HR_SERVICE
            }

            // Verified live 0x2A37 packets are actively arriving!
            activeGatt = gatt
            handedOff = true
            _live.value = _live.value.copy(
                status = "connected",
                deviceName = resolvedName,
                errorMessage = "",
                discoveredDevices = sortedDiscoveredList(),
            )
            armActiveWatchdogAndBatteryRead(gatt, hrChars)
            return ProbeOutcome.STREAMING
        } finally {
            probeActive.set(false)
            if (!handedOff) {
                runCatching { gatt.disconnect() }
                runCatching { gatt.close() }
                if (activeCallback === gattCallback && activeGatt !== gatt) {
                    activeCallback = null
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun armActiveWatchdogAndBatteryRead(
        gatt: BluetoothGatt,
        initialHrChars: List<BluetoothGattCharacteristic>,
    ) {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            delay(1600L)
            gattMutex.withLock {
                if (activeGatt === gatt) {
                    runCatching {
                        val battChar = gatt.getService(BATTERY_SERVICE_UUID)?.getCharacteristic(BATTERY_LEVEL_UUID)
                        if (battChar != null) gatt.readCharacteristic(battChar)
                    }
                }
            }
            // If kept open while waiting for watch toggle / wrist lock, gently re-kick subscription every 6s
            var retries = 0
            while (isActive && activeGatt === gatt && _live.value.bpm == null && retries < 6) {
                delay(6000L)
                retries++
                gattMutex.withLock {
                    if (activeGatt === gatt && _live.value.bpm == null) {
                        val chars = findHeartRateCharacteristics(gatt).ifEmpty { initialHrChars }
                        for (ch in chars) {
                            if (activeGatt !== gatt || _live.value.bpm != null) break
                            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                            runCatching { gatt.setCharacteristicNotification(ch, true) }
                            delay(60L)
                            ch.getDescriptor(CCCD_UUID)?.let { d ->
                                runCatching {
                                    d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        gatt.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                                    } else {
                                        gatt.writeDescriptor(d)
                                    }
                                }
                                delay(350L) // Serialize GATT descriptor writes so Android doesn't drop subsequent writes
                            }
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanningInternal() {
        val cb = activeScanCallback ?: return
        activeScanCallback = null
        runCatching { bluetoothAdapter()?.bluetoothLeScanner?.stopScan(cb) }
    }

    private fun handleHrPacket(
        gatt: BluetoothGatt,
        bytes: ByteArray,
        deviceAddress: String,
        isStillCurrent: (BluetoothGatt) -> Boolean,
    ) {
        val parsed = parseHeartRateMeasurement(bytes) ?: return
        scope.launch {
            if (!isStillCurrent(gatt) || _live.value.status == "simulating") return@launch
            if (parsed.bpm <= 0) {
                // Watch is transmitting 0x2A37 packets with 0 BPM while optical wrist lock warms up
                if (_live.value.bpm == null) {
                    val name = _live.value.deviceName.ifBlank { "Watch" }
                    _live.value = _live.value.copy(
                        status = "connected",
                        contactDetected = false,
                        stageHint = "Receiving BLE stream from $name (0 bpm) — wear watch snug & wait a few seconds for pulse lock…",
                    )
                }
                return@launch
            }
            val currentName = _live.value.deviceName.trim()
            if (deviceAddress.isNotBlank() &&
                (deviceAddress != lastPersistedWatchMac || (currentName.isNotBlank() && currentName != lastPersistedWatchName))
            ) {
                val edit = blePrefs.edit().putString(VERIFIED_WATCH_MAC_KEY, deviceAddress)
                if (currentName.isNotBlank()) {
                    edit.putString(VERIFIED_WATCH_NAME_KEY, currentName)
                }
                edit.apply()
                lastPersistedWatchMac = deviceAddress
                if (currentName.isNotBlank()) lastPersistedWatchName = currentName
            }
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
        lastPersistedWatchMac = null
        lastPersistedWatchName = null
        val g = activeGatt
        activeGatt = null
        activeCallback = null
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

    fun release() {
        disconnectInternal(keepDiscovered = false)
        scope.cancel()
    }
}
