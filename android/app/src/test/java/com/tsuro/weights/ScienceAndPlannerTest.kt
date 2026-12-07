package com.tsuro.weights

import androidx.health.connect.client.records.ExerciseSessionRecord
import com.tsuro.weights.data.GoogleCloudSyncClient
import com.tsuro.weights.data.HealthConnectManager
import com.tsuro.weights.domain.FloorCatalog
import com.tsuro.weights.domain.HangboardEngine
import com.tsuro.weights.domain.PlannerEngine
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.hardware.BleHeartRateManager
import com.tsuro.weights.hardware.CalibrationRow
import com.tsuro.weights.hardware.MotherboardBleManager
import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.CloudPayload
import com.tsuro.weights.model.FingerTrainingState
import com.tsuro.weights.model.HangboardLog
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
        // MG-5STACK Lat Pulldown uses whole-number upper pins (18, 25, 32, 39, 45 kg) then +9 kg 20-lb plates (54, 63, 72... kg)
        assertFalse(ScienceEngine.MATRIX_STACK_PINS.getValue("magnum_heavy").contains(24.8))
        assertEquals(25.0, ScienceEngine.snapMachineLoadKg(latPull, 24.8, mainPinOnly = true), 0.01)
        assertEquals(39.0, ScienceEngine.snapMachineLoadKg(latPull, 38.3), 0.01)
        val nudged = ScienceEngine.nudgeWeightKg(latPull, 39.0, +1)
        assertEquals(41.3, nudged, 0.01) // Pin 39 + 1 × 2.3 kg rubber add-on
        assertEquals(54.0, ScienceEngine.snapMachineLoadKg(latPull, 53.0, mainPinOnly = true), 0.01)
        assertEquals(63.0, ScienceEngine.snapMachineLoadKg(latPull, 62.5, mainPinOnly = true), 0.01)

        // Legacy persisted 24.8 kg warm-up & 38.3 kg work set heal automatically via resnapStateToCatalog
        val legacySession = com.tsuro.weights.model.WorkoutSession(
            steps = listOf(
                com.tsuro.weights.model.WorkoutStep(
                    type = "lift",
                    stationId = "m_lat_pull",
                    sets = listOf(
                        com.tsuro.weights.model.LiftSet(setIndex = 1, kind = "warmup", weightKg = 24.8),
                        com.tsuro.weights.model.LiftSet(setIndex = 2, kind = "work", weightKg = 38.3),
                    ),
                ),
            ),
        )
        val healed = ScienceEngine.resnapStateToCatalog(WeightsState(activeSession = legacySession))
        assertEquals(25.0, healed.activeSession!!.steps[0].sets[0].weightKg, 0.01)
        assertEquals(39.0, healed.activeSession!!.steps[0].sets[1].weightKg, 0.01)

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

        val firstLiftIndex = session.steps.indexOfFirst { it.type == "lift" }
        assertTrue(firstLiftIndex >= 0)
        var active = session.copy(currentStepIndex = firstLiftIndex, phase = "active", startedAt = 1_700_000_000_000L)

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
    fun hangboardProtocolsAlternationAndBleHrParserWorkAccurately() {
        val athlete = AthleteProfile(
            bodyweightKg = 70.0,
            climberMode = true,
            fingerTraining = FingerTrainingState(targetOffsetKg = 2.0),
        )
        val (proto, plan) = HangboardEngine.buildHangboardPlan(athlete, "max_1arm")
        assertEquals("max_1arm", proto.id)
        val donePlan = plan.map { it.copy(done = true, peakKg = it.targetKg, meanKg = it.targetKg) }
        val afterMax1 = HangboardEngine.finalizeHangboardWorkout(
            state = WeightsState(athlete = athlete),
            protocolId = "max_1arm",
            completedSteps = donePlan,
            nowMs = 1_700_000_000_000L,
        )
        assertEquals(0.0, afterMax1.athlete.fingerTraining.targetOffsetKg, 0.01)
        assertEquals("max_1arm", afterMax1.athlete.fingerTraining.lastMaxVariant)

        // 7 days later, recommended max protocol should alternate to max_2hand
        val nextRec = HangboardEngine.recommendFingerProtocol(
            athlete = afterMax1.athlete,
            nowMs = 1_700_000_000_000L + 7 * 86_400_000L,
        )
        assertEquals("max_2hand", nextRec.protocolId)

        // Verify Front-3 Drag vs 4-Finger Half-Crimp posture & BM2000 20mm inlay pocket vs 14mm lower edge geometry
        val (_, submaxSteps) = HangboardEngine.buildHangboardPlan(athlete, "submax_daily")
        assertEquals(11, submaxSteps.size)
        val crimpSteps = submaxSteps.take(6)
        val dragSteps = submaxSteps.drop(6)
        assertTrue(crimpSteps.all { it.gripType == "half_crimp" && it.activeFingers == listOf(true, true, true, true) })
        assertTrue(dragSteps.all { it.gripType == "front3_drag" && it.activeFingers == listOf(true, true, true, false) })
        assertTrue(dragSteps.all { it.fingersSubtitle.contains("Pinky OFF") })
        assertTrue(submaxSteps.all { it.holdLabel == "BM2000 Big Side Pockets · 20mm Inlays" })
        assertFalse(submaxSteps.any { it.gripLabel.contains("Lower Outer 20mm") })

        // Verify unilateral Left/Right 20mm inlay pocket labels on max_1arm
        assertTrue(plan.filter { it.hand == "left" }.all { it.holdLabel == "BM2000 Left Side Pocket · 20mm Inlay" })
        assertTrue(plan.filter { it.hand == "right" }.all { it.holdLabel == "BM2000 Right Side Pocket · 20mm Inlay" })

        // Verify 14mm lower edge & 35mm top jug labels when workTarget >= 96% BW on max_2hand
        val strongAthlete = athlete.copy(
            bodyweightKg = 70.0,
            fingerTraining = FingerTrainingState(mvc2Hand20mmKg = 85.0),
        )
        val (_, max2Steps) = HangboardEngine.buildHangboardPlan(strongAthlete, "max_2hand")
        assertEquals(35, max2Steps.first().edgeMm)
        assertEquals("BM2000 Top Outer Jugs", max2Steps.first().holdLabel)
        assertEquals(14, max2Steps.last().edgeMm)
        assertEquals("BM2000 Lower Outer 14mm Edges", max2Steps.last().holdLabel)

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
    fun motherboardFactoryPiecewiseCalibrationAndHexStreamMatchGriptoniteSpec() {
        val cal0 = MotherboardBleManager.parseCalibrationLine("0,0,0,500")
        val cal1 = MotherboardBleManager.parseCalibrationLine("0,1,20,40500")
        assertNotNull(cal0)
        assertNotNull(cal1)
        assertEquals(0, cal0!!.first)

        // Custom factory calibration: 2000 ADC counts per kg above 500 zero offset
        val customCal: List<List<CalibrationRow>> = listOf(
            listOf(CalibrationRow(0.0, 0.0, 500.0), CalibrationRow(1.0, 50.0, 100_500.0)),
            listOf(CalibrationRow(0.0, 0.0, 0.0), CalibrationRow(1.0, 50.0, 100_000.0)),
            listOf(CalibrationRow(0.0, 0.0, 0.0), CalibrationRow(1.0, 50.0, 100_000.0)),
        )

        fun encode24Le(v: Int): String {
            val u = v and 0xFFFFFF
            return "%02x%02x%02x".format(u and 0xFF, (u shr 8) and 0xFF, (u shr 16) and 0xFF)
        }

        // Left = +40,500 ADC -> 20.0 kg; Center = 0; Right = -30,000 ADC -> inverted to +15.0 kg -> total = 35.0 kg
        val hex = "0100" + "6400" + encode24Le(40_500) + encode24Le(0) + encode24Le(-30_000) + "000000"
        assertEquals(32, hex.length)

        val frame = MotherboardBleManager.parseHexPacket(hex, customCal, DoubleArray(3))
        assertNotNull(frame)
        assertEquals(20.0, frame!!.leftKg, 0.1)
        assertEquals(15.0, frame.rightKg, 0.1)
        assertEquals(35.0, frame.totalKg, 0.1)
        assertEquals(57, frame.leftPct)
    }

    @Test
    fun cloudMergePreservesFingerTrainingAndPartnerCryptoMatchesWeb() {
        val local = WeightsState(
            updatedAt = 1000L,
            athlete = AthleteProfile(
                onboarded = true,
                mesocycle = MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
                fingerTraining = FingerTrainingState(
                    calibrated1Arm = true,
                    mvcLeft20mmKg = 46.5,
                    mvcRight20mmKg = 47.0,
                    lastSubmaxAt = 1800L,
                    recentLogs = listOf(HangboardLog(id = "hb_loc", date = 1800L, protocolId = "submax_daily")),
                ),
                lifts = mapOf("m_lat_pull" to LiftRecord(e1rm = 52.0, lastWorkingKg = 38.3, lastAt = 1000L)),
            ),
            history = listOf(WorkoutHistoryEntry(id = "h_local", date = 1000L, splitName = "Upper")),
        )
        val cloud = CloudPayload(
            updatedAt = 2500L, // Cloud touched later, but uncalibrated fingerTraining
            athlete = AthleteProfile(
                onboarded = true,
                mesocycle = MesocycleState(week = 2, sessionInWeek = 2, totalCompleted = 5),
                fingerTraining = FingerTrainingState(
                    calibrated1Arm = false,
                    mvcLeft20mmKg = 40.5,
                    mvcRight20mmKg = 40.5,
                    lastSubmaxAt = 900L,
                    recentLogs = listOf(HangboardLog(id = "hb_cld", date = 900L, protocolId = "submax_daily")),
                ),
                lifts = mapOf("m_lat_pull" to LiftRecord(e1rm = 55.0, lastWorkingKg = 40.6, lastAt = 2000L)),
            ),
            history = listOf(WorkoutHistoryEntry(id = "h_cloud", date = 2000L, splitName = "Lower")),
        )
        val client = GoogleCloudSyncClient()
        val merged = client.mergeCloudAndLocalState(local, cloud)
        assertEquals(2, merged.history.size)
        assertEquals(5, merged.athlete.mesocycle.totalCompleted)
        assertEquals(40.6, merged.athlete.lifts["m_lat_pull"]!!.lastWorkingKg, 0.01)

        // Finger calibration & logs from local device must survive even though cloud.updatedAt was newer
        assertTrue(merged.athlete.fingerTraining.calibrated1Arm)
        assertEquals(46.5, merged.athlete.fingerTraining.mvcLeft20mmKg, 0.01)
        assertEquals(2, merged.athlete.fingerTraining.recentLogs.size)

        // Partner topic & AES-GCM envelope round-trip
        val topic = GoogleCloudSyncClient.deriveGroupTopicId("SECRET123456")
        assertTrue(topic.startsWith("wgt28_ch_") && topic.length == 31)
        assertEquals("alice@gmail.com", GoogleCloudSyncClient.normalizeFriendEmail(" Alice@GoogleMail.com "))
        val enc = GoogleCloudSyncClient.encryptPartnerPayload("SECRET123456", """{"split":"Upper","step":2}""")
        val dec = GoogleCloudSyncClient.decryptPartnerPayload("SECRET123456", enc)
        assertEquals("""{"split":"Upper","step":2}""", dec)

        val inviteUrl = GoogleCloudSyncClient.encodeFriendInvite("Stephen", "SECRET123456", "s@example.com")
        val decodedFriend = GoogleCloudSyncClient.decodeFriendInvite(inviteUrl)
        assertNotNull(decodedFriend)
        assertEquals("Stephen", decodedFriend!!.name)
        assertEquals("SECRET123456", decodedFriend.pairSecret)
    }

    @Test
    fun healthConnectHelpersClassifyClimbingAndWorkoutTypesAccurately() {
        assertTrue(HealthConnectManager.isClimbingWorkout(ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING, null))
        assertTrue(HealthConnectManager.isClimbingWorkout(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, "Evening Bouldering"))
        assertFalse(HealthConnectManager.isClimbingWorkout(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, "Morning 5k"))

        val fingerEntry = WorkoutHistoryEntry(id = "hb_1", isFingerSession = true, splitName = "🧗 Tendon 5.5m")
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
            HealthConnectManager.mapWeightsWorkoutToExerciseType(fingerEntry),
        )
        val vo2Entry = WorkoutHistoryEntry(id = "c_1", splitName = "Force Compounds & VO₂max")
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
            HealthConnectManager.mapWeightsWorkoutToExerciseType(vo2Entry),
        )

        val (med, sd) = HealthConnectManager.computeMedianAndSd(listOf(50.0, 54.0, 58.0, 62.0))
        assertEquals(56.0, med!!, 0.1)
        assertTrue(sd != null && sd > 4.5)
    }

    @Test
    fun timestampNormalizationHandlesPostgresAndIsoOffsets() {
        val t1 = GoogleCloudSyncClient.parseIsoEpochMs("2026-12-06 10:30:00+00")
        val t2 = GoogleCloudSyncClient.parseIsoEpochMs("2026-12-06T10:30:00+00:00")
        val t3 = GoogleCloudSyncClient.parseIsoEpochMs("2026-12-06T10:30:00Z")
        assertNotNull(t1)
        assertEquals(t1, t2)
        assertEquals(t2, t3)
    }

    @Test
    fun garminVenu4sBleAdvertisementAndScoringHandleAllModes() {
        // Incomplete 16-bit UUID list (0x02) containing 0x180D (little-endian 0x0D, 0x18)
        val advIncomplete16 = byteArrayOf(0x02, 0x01, 0x06, 0x03, 0x02, 0x0D, 0x18)
        assertTrue(BleHeartRateManager.rawAdvertisementContainsHeartRateUuid(advIncomplete16))

        // Service data (0x16) for 0x180D
        val advServiceData = byteArrayOf(0x04, 0x16, 0x0D, 0x18, 0x48)
        assertTrue(BleHeartRateManager.rawAdvertisementContainsHeartRateUuid(advServiceData))

        // GAP Appearance (0x19) = 0x0340 Generic Heart Rate Sensor
        val advHrAppearance = byteArrayOf(0x03, 0x19, 0x40, 0x03)
        assertTrue(BleHeartRateManager.rawAdvertisementContainsHeartRateUuid(advHrAppearance))

        // Non-HR advertisement (Battery 0x180F only)
        val advBatteryOnly = byteArrayOf(0x03, 0x03, 0x0F, 0x18)
        assertFalse(BleHeartRateManager.rawAdvertisementContainsHeartRateUuid(advBatteryOnly))

        // Venu 4S scores high (>= 90) even if user hasn't switched chip away from fitbit_air yet
        val scoreWhenFitbitSelected = BleHeartRateManager.scoreWearableCandidate(
            name = "Venu 4S",
            preferredDeviceType = "fitbit_air",
            advertisesHrService = false,
            hasGarminMfgData = false,
            isSavedWatchMac = false,
        )
        assertTrue(scoreWhenFitbitSelected >= 90)

        val scoreWhenGarminSelected = BleHeartRateManager.scoreWearableCandidate(
            name = "Venu 4s",
            preferredDeviceType = "garmin_venu_4s",
            advertisesHrService = true,
            hasGarminMfgData = true,
            isSavedWatchMac = false,
        )
        assertTrue(scoreWhenGarminSelected >= 350)

        // Motherboard hangboard is strictly excluded from watch HR probing
        assertTrue(
            BleHeartRateManager.scoreWearableCandidate(
                name = "Motherboard",
                preferredDeviceType = "garmin_venu_4s",
                advertisesHrService = false,
                hasGarminMfgData = false,
                isSavedWatchMac = false,
            ) < 0,
        )

        // Garmin Connect HeartRateRecord calm 5th-percentile RHR derivation
        val calmSamples = listOf(52, 53, 54, 55, 56, 58, 60, 62, 65, 70, 74, 82)
        assertEquals(53, HealthConnectManager.computeCalmDailyRhr(calmSamples))

        // Active over-the-air 0x180D broadcast (even anonymous secondary MAC) MUST outrank cached connected_gatt link
        val liveSecondaryHr = com.tsuro.weights.hardware.DiscoveredHrDevice(
            address = "DD:EE:FF:11:22:33",
            name = "HR Sensor (22:33)",
            source = "live_ble",
            advertisesHrService = true,
            score = 160,
        )
        val cachedPhoneLink = com.tsuro.weights.hardware.DiscoveredHrDevice(
            address = "AA:BB:CC:11:22:33",
            name = "Venu 4S",
            source = "connected_gatt",
            advertisesHrService = false,
            score = 245,
        )
        assertTrue(
            BleHeartRateManager.candidateSourcePriority(liveSecondaryHr) >
                BleHeartRateManager.candidateSourcePriority(cachedPhoneLink),
        )
        assertTrue(BleHeartRateManager.isHeartRateMeasurementUuid(BleHeartRateManager.HR_MEASUREMENT_UUID))

        val parsed8Bit = BleHeartRateManager.parseHeartRateMeasurement(byteArrayOf(0x06, 74))
        assertNotNull(parsed8Bit)
        assertEquals(74, parsed8Bit!!.bpm)
        assertTrue(parsed8Bit.contactDetected)
    }
}
