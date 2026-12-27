package com.tsuro.weights.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

val WeightsJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
    coerceInputValues = true
}

const val DEFAULT_GOOGLE_CLIENT_ID =
    "686596967939-eoestqpnd71j460chmvigjkn15u46mm2.apps.googleusercontent.com"

const val GITHUB_PAGES_REDIRECT_URI = "https://sroettger.github.io/Weights/"

@Serializable
data class WeightsState(
    val version: Int = 10,
    val gymName: String = "Manegg Motion",
    val settings: AppSettings = AppSettings(),
    val athlete: AthleteProfile = AthleteProfile(),
    val partner: PartnerProfile = PartnerProfile(),
    val friends: List<FriendEntry> = emptyList(),
    val partnerSync: PartnerSyncMeta = PartnerSyncMeta(),
    val cloudSync: CloudSyncState = CloudSyncState(),
    val wearable: WearablePrefsState = WearablePrefsState(),
    val updatedAt: Long = 0L,
    val localMutationSeq: Long = 0L,
    val deletedHistoryIds: List<String> = emptyList(),
    val deletedFriendSecrets: List<String> = emptyList(),
    val floorOverrides: Map<String, FloorOverride> = emptyMap(),
    val activeSession: WorkoutSession? = null,
    val history: List<WorkoutHistoryEntry> = emptyList(),
    val timer: TimerState = TimerState(),
)

@Serializable
data class AppSettings(
    val unit: String = "kg", // "kg" | "lb"
    val theme: String = "dark", // "dark" | "light"
    val sound: Boolean = true,
    val wakeLock: Boolean = true,
    val hrAutoExtendRest: Boolean = true,
)

@Serializable
data class AthleteProfile(
    val onboarded: Boolean = false,
    val name: String = "You",
    val bodyweightKg: Double = 70.0,
    val age: Int = 34,
    val experience: String = "moderate", // "beginner" | "moderate" | "experienced"
    val goal: String = "max_strength",
    val goals: List<String> = listOf("max_strength"),
    val climberMode: Boolean? = null,
    val cardioGoal: String = "cardio_health", // "cardio_health" | "fat_burn" | "minimal"
    val focusAreas: List<String> = listOf("pull", "core"),
    val daysPerWeek: Int = 3,
    val targetMinutes: Int = 45,
    val baselineRhr: Int = 58,
    val todayRhr: Int = 58,
    val baselineHrv: Double = 58.0,
    val baselineHrvSd: Double? = null,
    val todayHrv: Double? = null,
    val sleepHours: Double? = null,
    val sleepAvg7d: Double? = null,
    val sleepEfficiency: Double? = null,
    val vo2Max: Double? = null,
    val todayAzm: Int? = null,
    val weeklyAzm: Int? = null,
    val recentClimbingAt: Long? = null,
    val climbingMin72h: Int = 0,
    val cardioMin72h: Int = 0,
    val maxHr: Int = 188,
    val inSeasonNeuralOnly: Boolean = false,
    val lastWorkoutAt: Long? = null,
    val lastRecoveryAt: Long? = null,
    val lastSplitId: String = "finger_safe_lower",
    val lastUpperSplitId: String? = null,
    val jointFlags: Map<String, Long> = emptyMap(),
    val formNotes: Map<String, FormNote> = emptyMap(),
    val favoriteStationIds: List<String> = emptyList(),
    val vo2TreadmillKmh: Double = 0.0,
    val zone2TreadmillKmh: Double = 0.0,
    val weeklyZone2TargetMin: Int = 120,
    val mesocycle: MesocycleState = MesocycleState(),
    val fingerTraining: FingerTrainingState = FingerTrainingState(),
    val lifts: Map<String, LiftRecord> = emptyMap(),
    val vo2History: List<MetricTrendPoint> = emptyList(),
    val rhrHistory: List<MetricTrendPoint> = emptyList(),
    val zone2Logs: List<CardioSessionLog> = emptyList(),
)

@Serializable
data class CardioSessionLog(
    val id: String = "",
    val date: Long = 0L,
    val durationMin: Int = 0,
    val zone2Min: Int = 0,
    val vo2Min: Int = 0,
    val modality: String = "treadmill", // "treadmill" | "bike" | "elliptical" | "rower" | "climbmill" | "outdoor_run" | "outdoor_walk" | "outdoor_bike" | "hike" | "other"
    val label: String = "",
    val source: String = "app", // "app" | "hc" | "gym_finisher"
    val avgBpm: Int? = null,
    val peakBpm: Int? = null,
    val avgKmh: Double? = null,
    val efficiencyKmh: Double? = null,
)

@Serializable
data class MetricTrendPoint(
    val date: Long = 0L,
    val value: Double = 0.0,
    val source: String = "est", // "hc" | "manual" | "rhr" | "pace"
)

@Serializable
data class MesocycleState(
    val week: Int = 1,
    val sessionInWeek: Int = 1,
    val totalCompleted: Int = 1,
)

@Serializable
data class FormNote(
    val seenGuide: Boolean = false,
    val pinnedCue: String = "",
    val preferSwapId: String = "",
)

@Serializable
data class LiftRecord(
    val e1rm: Double = 0.0,
    val tareKg: Double = 0.0,
    val lastWeight: Double = 0.0,
    val lastWorkingKg: Double = 0.0,
    val lastRepMax: Int = 10,
    val repBonus: Int = 0,
    val progressionState: String = "hold", // "hold" | "step_up" | "step_down"
    val calibrated: Boolean = false,
    val lastReps: List<Int> = emptyList(),
    val lastAt: Long = 0L,
    val history: List<LiftHistoryPoint> = emptyList(),
)

@Serializable
data class LiftHistoryPoint(
    val date: Long = 0L,
    val e1rm: Double = 0.0,
    val weightKg: Double = 0.0,
    val repBonus: Int? = null,
    val discounted: Boolean = false,
)

@Serializable
data class FingerTrainingState(
    val enabled: Boolean = true,
    val preferredProtocol: String = "auto", // "auto" | "submax_daily" | "max_1arm" | "max_2hand" | "rehab_asymmetric"
    val lastMaxVariant: String = "max_1arm",
    val mvc2Hand20mmKg: Double = 78.5,
    val mvc2Hand14mmKg: Double = 0.0,
    val mvcLeft20mmKg: Double = 40.5,
    val mvcRight20mmKg: Double = 40.5,
    val calibrated2Hand: Boolean = false,
    val calibrated1Arm: Boolean = false,
    val hasWeightBelt: Boolean = false,
    val injuredHand: String = "none", // "none" | "left" | "right"
    val injuredFinger: String = "none", // "none" | "index" | "middle" | "ring" | "pinky"
    val injurySeverity: String = "slight_pain", // "slight_pain" | "partial_tear" | "full_rupture_acute" | "full_rupture_reloading"
    val injuryOnsetAt: Long? = null,
    val rehabIntensityPct: Double = 0.40,
    val targetOffsetKg: Double = 0.0,
    val streak1Arm: Int = 0,
    val streakLeft: Int = 0,
    val streakRight: Int = 0,
    val streak2Hand: Int = 0,
    val lastSubmaxAt: Long? = null,
    val lastMaxAt: Long? = null,
    val totalSessions: Int = 0,
    val recentLogs: List<HangboardLog> = emptyList(),
)

@Serializable
data class HangboardLog(
    val id: String = "",
    val date: Long = 0L,
    val protocolId: String = "submax_daily",
    val protocolName: String = "",
    val completedIntervals: Int = 0,
    val peak2HandKg: Double? = null,
    val peakLeftKg: Double? = null,
    val peakRightKg: Double? = null,
    val meanWorkKg: Double? = null,
    val steppedUp: Boolean = false,
)

@Serializable
data class PartnerProfile(
    val enabled: Boolean = false,
    val name: String = "Partner",
    val pairSecret: String = "",
    val syncedPlanVersion: Long = 0L,
    val bodyweightKg: Double = 62.0,
    val goal: String = "body_focus",
    val focusAreas: List<String> = listOf("glutes", "core"),
    val cardioGoal: String = "fat_burn",
    val baselineRhr: Int = 62,
    val todayRhr: Int = 62,
    val maxHr: Int = 190,
    val jointFlags: Map<String, Long> = emptyMap(),
    val mesocycle: MesocycleState = MesocycleState(week = 1, sessionInWeek = 1, totalCompleted = 0),
    val lifts: Map<String, LiftRecord> = emptyMap(),
)

@Serializable
data class FriendEntry(
    val id: String = "",
    val name: String = "Friend",
    val email: String = "",
    val pairSecret: String = "",
    val addedAt: Long = 0L,
)

@Serializable
data class PartnerSyncMeta(
    val deviceId: String = "",
    val myInviteSecret: String = "",
    val localEmail: String = "",
)

@Serializable
data class OAuthTokenState(
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAt: Long = 0L,
    val scope: String = "",
    val purpose: String = "cloud",
)

@Serializable
data class CloudSyncState(
    val auth: OAuthTokenState? = null,
    val sub: String = "",
    val email: String = "",
    val name: String = "",
    val picture: String = "",
    val driveFileId: String = "",
    val lastSyncedAt: Long = 0L,
    val lastError: String = "",
    val driveApiEnableUrl: String = "",
    val mirrorFolderId: String = "",
    val mirrorFileId: String = "",
    val mirrorLastSyncedAt: Long = 0L,
    val mirrorLastError: String = "",
)

@Serializable
data class WearablePrefsState(
    val deviceType: String = "fitbit_air", // "fitbit_air" | "garmin_venu_4s"
    val restingHr: Int = 58,
    val maxHr: Int = 188,
    val googleHealthClientId: String = DEFAULT_GOOGLE_CLIENT_ID,
    val googleHealthClientSecret: String = "",
    val googleHealthAutoWrite: Boolean = true,
    val googleHealthAuth: OAuthTokenState? = null,
    val googleHealthSummary: HealthSummary? = null,
    val uploadedSessionIds: Map<String, JsonElement> = emptyMap(),
)

@Serializable
data class HealthSummary(
    val syncedAt: Long = 0L,
    val todayRhr: Int? = null,
    val baselineRhr: Int? = null,
    val todayHrv: Double? = null,
    val baselineHrv: Double? = null,
    val baselineHrvSd: Double? = null,
    val sleepHours: Double? = null,
    val sleepAvg7d: Double? = null,
    val sleepEfficiency: Double? = null,
    val todayAzm: Int? = null,
    val weeklyAzm: Int? = null,
    val vo2Max: Double? = null,
    val stepsToday: Int? = null,
    val recentClimbingAt: Long? = null,
    val climbingMin72h: Int = 0,
    val cardioMin72h: Int = 0,
    val vo2MaxHistory: List<MetricTrendPoint> = emptyList(),
    val rhrHistory: List<MetricTrendPoint> = emptyList(),
    val recentCardioSessions: List<CardioSessionLog> = emptyList(),
)

@Serializable
data class FloorOverride(
    val x: Double? = null,
    val y: Double? = null,
    val matrixCode: String? = null,
    val rot: Int? = null,
    val note: String? = null,
)

@Serializable
data class ReadinessSnapshot(
    val score: Int = 86,
    val status: String = "prime", // "prime" | "ready" | "fatigued" | "recover"
    val label: String = "Fresh",
    val summary: String = "",
    val loadMult: Double = 1.0,
    val setMult: Double = 1.0,
)

@Serializable
data class WorkoutSession(
    val id: String = "",
    val createdAt: Long = 0L,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    val lastStepDoneAt: Long? = null,
    val phase: String = "briefing", // "briefing" | "active" | "resting" | "summary"
    val splitId: String = "finger_safe_lower",
    val splitCode: String = "B",
    val splitName: String = "Lower + Shoulders",
    val splitReason: String = "",
    val mesoWeek: Int = 1,
    val mesoBlock: Int = 1,
    val mesoName: String = "Base W1",
    val mesoHeaderTag: String = "Base · W1/8",
    val mesoSummary: String = "",
    val isDeload: Boolean = false,
    val isDiscounted: Boolean = false,
    val readiness: ReadinessSnapshot = ReadinessSnapshot(),
    val durationTargetMin: Int = 45,
    val estimatedMin: Int = 45,
    val currentStepIndex: Int = 0,
    val busyIds: List<String> = emptyList(),
    val adaptations: List<String> = emptyList(),
    val feedbackNote: String = "",
    val steps: List<WorkoutStep> = emptyList(),
    val bpmSamples: List<Int> = emptyList(),
    val hrSamples: List<TimedHrSample> = emptyList(),
    val activeGroupSecret: String? = null,
    val planRevision: Long = 0L,
    val planChangeOrigin: String = "",
    val planChangeNote: String = "",
    val tweaks: SessionTweaks = SessionTweaks(),
)

@Serializable
data class TimedHrSample(
    val timestampMs: Long = 0L,
    val bpm: Int = 0,
)

/**
 * User-requested modifications for today's session. Stored on the session so that every
 * regeneration (Health Connect refresh, profile edits, further tweaks) re-applies them
 * instead of silently wiping them.
 */
@Serializable
data class SessionTweaks(
    val durationMin: Int? = null,
    val splitId: String? = null,
    val tired: Boolean = false,
    val feelStrong: Boolean = false,
    val skipCardio: Boolean = false,
    val cardioMode: String? = null, // "zone2" | "vo2_4x3" | null = auto
    val loadStepDelta: Int = 0,
    val avoidJoints: List<String> = emptyList(), // fingers | shoulder | knee | lower_back
    val addedStationIds: List<String> = emptyList(),
    val removedStationIds: List<String> = emptyList(),
    val swaps: Map<String, String> = emptyMap(),
    val customOrder: List<String> = emptyList(),
    val setCountOverrides: Map<String, Int> = emptyMap(),
    val coachReply: String = "",
) {
    val isDefault: Boolean
        get() = copy(coachReply = "") == SessionTweaks()
}

@Serializable
data class CardioHrPoint(
    val sec: Int = 0,
    val bpm: Int = 0,
)

@Serializable
data class WorkoutStep(
    val id: String = "",
    val type: String = "lift", // "warmup" | "lift" | "cardio"
    val stationId: String = "",
    val stationName: String = "",
    val gymLabel: String = "",
    val zoneCode: String = "2A",
    val setup: String = "",
    val cue: String = "",
    val durationSec: Int = 300,
    val completedActualSec: Int? = null,
    val cardioMode: String = "zone2", // "warmup" | "zone2" | "vo2_4x3"
    val targetHrZone: String = "Z2",
    val cardioHrTrace: List<CardioHrPoint> = emptyList(),
    val sets: List<LiftSet> = emptyList(),
    val partner: PartnerStepInfo? = null,
    val calibrationShown: Boolean = false,
    val adaptationBanner: String = "",
    val rationale: String = "",
    val done: Boolean = false,
)

@Serializable
data class LiftSet(
    val kind: String = "work", // "warmup" | "work"
    val side: String = "", // "" (bilateral) | "L" | "R"
    val warmupIndex: Int = 0,
    val warmupTotal: Int = 0,
    val setIndex: Int = 1,
    val targetReps: Int = 8,
    val repMin: Int = 8,
    val repMax: Int = 10,
    val weightKg: Double = 36.0,
    val rir: Int = 2,
    val restSec: Int = 120,
    val done: Boolean = false,
    val actualReps: Int? = null,
    val hitFailureEarly: Boolean = false,
)

@Serializable
data class PartnerStepInfo(
    val name: String = "Partner",
    val stationId: String = "",
    val stationName: String = "",
    val distanceM: Double = 0.0,
    val shared: Boolean = false,
    val prescription: String = "",
)

@Serializable
data class WorkoutHistoryEntry(
    val id: String = "",
    val startedAt: Long? = null,
    val date: Long = 0L,
    val isFingerSession: Boolean = false,
    val splitName: String = "",
    val mesoWeek: Int = 1,
    val mesoName: String = "Base W1",
    val durationMin: Int = 40,
    val totalSets: Int = 0,
    val cardioMin: Int = 0,
    val avgBpm: Int? = null,
    val peakBpm: Int? = null,
    val estKcal: Int? = null,
    val highlights: List<WorkoutHighlight> = emptyList(),
)

@Serializable
data class WorkoutHighlight(
    val name: String = "",
    val summary: String = "",
    val e1rmGain: Double = 0.0,
    val stationId: String = "",
    val weightKg: Double? = null,
    val reps: List<Int> = emptyList(),
    val repMin: Int = 0,
    val repMax: Int = 0,
    val rir: Int = 2,
)

@Serializable
data class TimerState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val mode: String = "rest", // "rest" | "warmup" | "cardio"
    val stepId: String = "",
    val startedAt: Long? = null,
    val durationSec: Int = 120,
    val endTime: Long? = null,
    val pausedRemainingMs: Long? = null,
    val label: String = "Rest",
    val hrExtensions: Int = 0,
    val hrReason: String = "",
    val notifiedComplete: Boolean = false,
)

@Serializable
data class CloudPayload(
    val schemaVersion: Int = 1,
    val updatedAt: Long = 0L,
    val accountSub: String = "",
    val accountEmail: String = "",
    val settings: AppSettings = AppSettings(),
    val athlete: AthleteProfile = AthleteProfile(),
    val floorOverrides: Map<String, FloorOverride> = emptyMap(),
    val friends: List<FriendEntry> = emptyList(),
    val deletedHistoryIds: List<String> = emptyList(),
    val deletedFriendSecrets: List<String> = emptyList(),
    val history: List<WorkoutHistoryEntry> = emptyList(),
    val wearablePrefs: WearablePrefsState = WearablePrefsState(),
)

/**
 * Human- and assistant-readable mirror written to `My Drive / Weights Coach / weights_live_state.json`
 * via the non-sensitive `drive.file` scope. Includes the active/proposed workout briefing and full
 * workout history, while intentionally excluding OAuth tokens, Gemini keys, and partner secrets.
 */
@Serializable
data class DriveLiveSnapshot(
    val schemaVersion: Int = 2,
    val exportedAt: Long = 0L,
    val exportedIso: String = "",
    val accountEmail: String = "",
    val settings: AppSettings = AppSettings(),
    val athlete: AthleteProfile = AthleteProfile(),
    val activeSession: WorkoutSession? = null,
    val history: List<WorkoutHistoryEntry> = emptyList(),
    val wearableSummary: HealthSummary? = null,
)
