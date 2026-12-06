package com.tsuro.weights

import com.tsuro.weights.data.GoogleCloudSyncClient
import com.tsuro.weights.domain.FloorCatalog
import com.tsuro.weights.domain.HangboardEngine
import com.tsuro.weights.domain.PlannerEngine
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.hardware.BleHeartRateManager
import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.CloudPayload
import com.tsuro.weights.model.LiftRecord
import com.tsuro.weights.model.MesocycleState
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.model.WorkoutHistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ScienceAndPlannerTest {

    @Test
    fun epleyAndInverseRoundTripHasZeroDrift() {
        val totalKg = 100.7
        val reps = 8
        val rir = 2
        val e1rm = ScienceEngine.estimate1RM(totalKg, reps, rir)
        val inverted = ScienceEngine.inverseEpleyKg(e1rm, reps, rir)
        assertTrue("Expected < 0.05 kg round-trip drift, got ${abs(inverted - totalKg)}", abs(inverted - totalKg) < 0.05)
    }

    @Test
    fun matrixStackLaddersAndSledTareMatchManeggMotion() {
        val latPull = FloorCatalog.getMachineById("m_lat_pull")!!
        assertEquals(38.3, ScienceEngine.snapMachineLoadKg(latPull, 38.2), 0.01)
        val nudged = ScienceEngine.nudgeWeightKg(latPull, 38.3, +1)
        assertEquals(40.6, nudged, 0.01)

        val legPress = FloorCatalog.getMachineById("m_leg_press")!!
        // 75.7 kg empty sled + 2 * 12.5 kg/side = 100.7 kg total mechanical load
        assertEquals(100.7, ScienceEngine.totalMechanicalKg(legPress, 12.5), 0.01)
        assertEquals(12.5, ScienceEngine.displayedFromTotalKg(legPress, 100.7), 0.01)
    }

    @Test
    fun corridorPathfindingRoutesAroundConcreteCore() {
        // West Wing Smith Press (2.2, 4.9) -> East Wing Treadmill (25.95, 5.95)
        val dist = FloorCatalog.walkingDistanceMeters("m_smith_incline", "c_treadmill")
        assertTrue("Expected U-corridor walk > 30m around core, got $dist", dist >= 30)
    }

    @Test
    fun plannerCreatesSessionAndDoubleProgressesIntraAndCrossSession() {
        val seedLifts = ScienceEngine.buildSeedLifts(1_700_000_000_000L)
        val initial = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                name = "Stephen",
                goals = listOf("max_strength"),
                climberMode = true,
                lifts = seedLifts,
            ),
        )
        val session = PlannerEngine.createDynamicSession(initial, requestedSplitId = "upper_push_pull", nowMs = 1_700_000_000_000L)
        assertTrue(session.steps.size >= 5)

        // Advance to first lift step
        val firstLiftIndex = session.steps.indexOfFirst { it.type == "lift" }
        assertTrue(firstLiftIndex >= 0)
        var active = session.copy(currentStepIndex = firstLiftIndex, phase = "active", startedAt = 1_700_000_000_000L)

        // Complete all warmup and working sets above repMax to trigger intra-session nudge & cross-session step_up
        val liftStep = active.steps[firstLiftIndex]
        val machineId = liftStep.stationId
        repeat(liftStep.sets.size) {
            val currentStep = active.steps[firstLiftIndex]
            val undone = currentStep.sets.first { !it.done }
            val reps = if (undone.kind == "warmup") undone.targetReps else undone.repMax + 2
            val (nextSess, _) = PlannerEngine.recordLiftSetAndAdapt(active, reps)
            active = nextSess.copy(currentStepIndex = firstLiftIndex)
        }

        val finalized = PlannerEngine.finalizeSessionToPlan(
            initial.copy(activeSession = active),
            nowMs = 1_700_000_002_400L,
        )
        val updatedLift = finalized.athlete.lifts[machineId]
        assertNotNull(updatedLift)
        assertEquals("step_up", updatedLift?.progressionState)
        assertEquals(2, finalized.athlete.mesocycle.sessionInWeek)
        assertTrue(finalized.history.isNotEmpty())
    }

    @Test
    fun hangboardProtocolsAndBleHrParserWorkAccurately() {
        val athlete = AthleteProfile(bodyweightKg = 70.0, climberMode = true)
        val (proto, plan) = HangboardEngine.buildHangboardPlan(athlete, "submax_daily")
        assertEquals("submax_daily", proto.id)
        assertEquals(11, plan.size) // 6 half-crimp + 5 3-finger drag

        // Parse 8-bit BLE HR packet with 1 RR interval (flags = 0x16 -> 8-bit BPM, contact detected, RR present)
        val packet = byteArrayOf(0x16, 134.toByte(), 0x00, 0x04) // RR = 1024/1024s = 1000ms
        val parsed = BleHeartRateManager.parseHeartRateMeasurement(packet)
        assertNotNull(parsed)
        assertEquals(134, parsed?.bpm)
        assertTrue(parsed?.contactDetected == true)
        assertEquals(1, parsed?.rrIntervalsMs?.size)
        assertEquals(1000.0, parsed!!.rrIntervalsMs[0], 1.0)
    }

    @Test
    fun cloudMergeUnionsHistoryAndSelectsFreshestLifts() {
        val local = WeightsState(
            updatedAt = 1000L,
            athlete = AthleteProfile(
                onboarded = true,
                mesocycle = MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
                lifts = mapOf("m_lat_pull" to LiftRecord(e1rm = 52.0, lastWorkingKg = 38.3, lastAt = 1000L)),
            ),
            history = listOf(WorkoutHistoryEntry(id = "h_local", date = 1000L, splitName = "Upper")),
        )
        val cloud = CloudPayload(
            updatedAt = 2000L,
            athlete = AthleteProfile(
                onboarded = true,
                mesocycle = MesocycleState(week = 2, sessionInWeek = 2, totalCompleted = 5),
                lifts = mapOf("m_lat_pull" to LiftRecord(e1rm = 55.0, lastWorkingKg = 40.6, lastAt = 2000L)),
            ),
            history = listOf(WorkoutHistoryEntry(id = "h_cloud", date = 2000L, splitName = "Lower")),
        )
        val client = GoogleCloudSyncClient()
        val merged = client.mergeCloudAndLocalState(local, cloud)
        assertEquals(2, merged.history.size)
        assertEquals(5, merged.athlete.mesocycle.totalCompleted)
        assertEquals(40.6, merged.athlete.lifts["m_lat_pull"]!!.lastWorkingKg, 0.01)
    }

    @Test
    fun timestampNormalizationHandlesPostgresAndIsoOffsets() {
        val t1 = GoogleCloudSyncClient.parseIsoEpochMs("2026-12-06 10:30:00+00")
        val t2 = GoogleCloudSyncClient.parseIsoEpochMs("2026-12-06T10:30:00+00:00")
        val t3 = GoogleCloudSyncClient.parseIsoEpochMs("2026-12-06T10:30:00Z")
        assertNotNull(t1)
        assertEquals(t1, t2)
        assertEquals(t2, t3)
        assertFalse(GoogleCloudSyncClient.isPureHealthScope("openid https://www.googleapis.com/auth/drive.appdata"))
        assertTrue(GoogleCloudSyncClient.isPureHealthScope("https://www.googleapis.com/auth/googlehealth.sleep.readonly"))
    }
}
