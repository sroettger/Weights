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
import com.tsuro.weights.model.LiftSet
import com.tsuro.weights.model.MesocycleState
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.model.WorkoutHistoryEntry
import com.tsuro.weights.model.WorkoutStep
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
        // MG-5STACK Lat Pulldown uses uniform 15-lb plates all the way down: 4.5, 11, 18, 25, 32, 39, 45, 52, 59, 66, ..., 134 kg
        val heavyPins = ScienceEngine.MATRIX_STACK_PINS.getValue("magnum_heavy")
        assertFalse(heavyPins.contains(24.8))
        assertFalse(heavyPins.contains(54.0))
        assertFalse(heavyPins.contains(63.0))
        assertEquals(25.0, ScienceEngine.snapMachineLoadKg(latPull, 24.8, mainPinOnly = true), 0.01)
        assertEquals(39.0, ScienceEngine.snapMachineLoadKg(latPull, 38.3), 0.01)
        val nudged = ScienceEngine.nudgeWeightKg(latPull, 39.0, +1)
        assertEquals(41.3, nudged, 0.01) // Pin 39 + 1 × 2.3 kg rubber add-on
        assertEquals(52.0, ScienceEngine.snapMachineLoadKg(latPull, 53.0, mainPinOnly = true), 0.01)
        assertEquals(59.0, ScienceEngine.snapMachineLoadKg(latPull, 58.6, mainPinOnly = true), 0.01)
        assertEquals(66.0, ScienceEngine.snapMachineLoadKg(latPull, 65.0, mainPinOnly = true), 0.01)
        assertEquals(134.0, heavyPins.last(), 0.01)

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

        // Verify Front-3 Drag vs 4-Finger Half-Crimp posture & BM2000 20mm inlay pocket vs 14mm lower edge geometry (NO jugs!)
        val (_, submaxSteps) = HangboardEngine.buildHangboardPlan(athlete, "submax_daily")
        assertEquals(14, submaxSteps.size) // 1 tendon glide + 2 primers + 6 Half-Crimp + 5 Front-3 Drag
        assertEquals("glide", submaxSteps.first().kind)
        val workSubmax = submaxSteps.filter { it.kind == "work" }
        val crimpSteps = workSubmax.take(6)
        val dragSteps = workSubmax.drop(6)
        assertTrue(crimpSteps.all { it.gripType == "half_crimp" && it.activeFingers == listOf(true, true, true, true) })
        assertTrue(dragSteps.all { it.gripType == "front3_drag" && it.activeFingers == listOf(true, true, true, false) })
        assertTrue(dragSteps.all { it.fingersSubtitle.contains("Drop Pinky") })
        assertTrue(workSubmax.all { it.holdLabel == "Side Pockets · 20mm" })
        assertFalse(submaxSteps.any { it.gripLabel.contains("Jug", ignoreCase = true) })

        // Verify unilateral Left/Right 20mm inlay pocket labels on max_1arm
        assertTrue(plan.filter { it.hand == "left" }.all { it.holdLabel == "Left Side Pocket · 20mm" })
        assertTrue(plan.filter { it.hand == "right" }.all { it.holdLabel == "Right Side Pocket · 20mm" })

        // Verify 14mm lower edge stays safely on 20mm until calibrated, and unlocks on calibrated athletes >= 96% BW (without belt)
        val uncalibratedStrong = athlete.copy(
            bodyweightKg = 70.0,
            fingerTraining = FingerTrainingState(mvc2Hand20mmKg = 85.0, calibrated2Hand = false, hasWeightBelt = false),
        )
        val (_, uncalMax2Steps) = HangboardEngine.buildHangboardPlan(uncalibratedStrong, "max_2hand")
        assertEquals(20, uncalMax2Steps.last().edgeMm)
        assertTrue("Without belt, 20mm work target must be capped at BW", uncalMax2Steps.last().targetKg <= 70.0)

        val strongAthlete = athlete.copy(
            bodyweightKg = 70.0,
            fingerTraining = FingerTrainingState(mvc2Hand20mmKg = 85.0, calibrated2Hand = true, hasWeightBelt = false),
        )
        val (_, max2Steps) = HangboardEngine.buildHangboardPlan(strongAthlete, "max_2hand")
        assertEquals("max_2hand must start with off-board tendon glides, never fake jugs", 0, max2Steps.first().edgeMm)
        assertFalse("BM2000 has no jugs", max2Steps.any { it.edgeMm == 35 || it.holdLabel.contains("Jug", ignoreCase = true) })
        assertEquals(14, max2Steps.last().edgeMm)
        assertEquals("Lower Edges · 14mm", max2Steps.last().holdLabel)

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

    @Test
    fun vo2MaxIntervalTimelineAndPaceCoachHandleCardiacLagAndSpeedFeedback() {
        val athlete = AthleteProfile(
            baselineRhr = 55,
            todayRhr = 55,
            maxHr = 185,
            experience = "intermediate",
            vo2TreadmillKmh = 12.5,
        )
        // Standard 18:00 (1080s) 4x3m VO2max protocol -> 4 x 180s work + 3 x 120s recovery = 7 segments
        val tlStart = ScienceEngine.buildCardioTimeline(
            cardioMode = "vo2_4x3",
            totalDurationSec = 1080,
            elapsedSec = 25,
            restingHr = 55,
            maxHr = 185,
        )
        assertEquals(7, tlStart.segments.size)
        assertEquals(1080, tlStart.segments.sumOf { it.durationSec })
        assertEquals("work", tlStart.currentSegment.kind)
        assertEquals(1, tlStart.currentSegment.round)
        assertEquals(180, tlStart.currentSegment.durationSec)
        assertEquals(155, tlStart.remainingInSegmentSec)
        // Karvonen 85-93% HRR for RHR=55, MaxHR=185 (HRR=130): 55 + 110.5 = 166 .. 55 + 120.9 = 176
        assertEquals(166, tlStart.workTargetMinBpm)
        assertEquals(176, tlStart.workTargetMaxBpm)

        val baseStep = com.tsuro.weights.model.WorkoutStep(
            id = "step_vo2",
            type = "cardio",
            stationId = "c_treadmill",
            stationName = "Matrix Treadmill",
            durationSec = 1080,
            cardioMode = "vo2_4x3",
            targetHrZone = "Z4–Z5",
            cardioHrTrace = listOf(
                com.tsuro.weights.model.CardioHrPoint(sec = 5, bpm = 132),
                com.tsuro.weights.model.CardioHrPoint(sec = 25, bpm = 148),
            ),
        )

        // 1. At 25s into Interval 1, BPM=148 (< 166): 55s cardiac-lag protection prevents over-sprinting
        val gEarly = ScienceEngine.evaluateCardioPaceGuidance(
            step = baseStep,
            athlete = athlete,
            timeline = tlStart,
            liveBpm = 148,
            timerRunning = true,
        )
        assertEquals("ramping", gEarly.status)
        assertTrue(gEarly.headline.contains("HOLD 12.5 km/h"))

        // 2. At 95s into Interval 1, BPM still plateaued at 148: commands +1.0 km/h speed-up
        val tlMid = ScienceEngine.buildCardioTimeline("vo2_4x3", 1080, elapsedSec = 95, restingHr = 55, maxHr = 185)
        val stepMid = baseStep.copy(
            cardioHrTrace = listOf(
                com.tsuro.weights.model.CardioHrPoint(sec = 70, bpm = 147),
                com.tsuro.weights.model.CardioHrPoint(sec = 95, bpm = 148),
            ),
        )
        val gTooSlow = ScienceEngine.evaluateCardioPaceGuidance(
            step = stepMid,
            athlete = athlete,
            timeline = tlMid,
            liveBpm = 148,
            timerRunning = true,
        )
        assertEquals("speed_up", gTooSlow.status)
        assertTrue(gTooSlow.headline.contains("+1 km/h") || gTooSlow.headline.contains("+1.0 km/h"))

        // 3. At 120s into Interval 1, BPM=171 (inside 166..176): locks in PERFECT PACE + counts time in VO2 zone
        val tlInZone = ScienceEngine.buildCardioTimeline("vo2_4x3", 1080, elapsedSec = 120, restingHr = 55, maxHr = 185)
        val stepInZone = baseStep.copy(
            cardioHrTrace = (60..120).map { s ->
                com.tsuro.weights.model.CardioHrPoint(sec = s, bpm = 170)
            },
        )
        val gInZone = ScienceEngine.evaluateCardioPaceGuidance(
            step = stepInZone,
            athlete = athlete,
            timeline = tlInZone,
            liveBpm = 171,
            timerRunning = true,
        )
        assertEquals("in_zone", gInZone.status)
        assertTrue(gInZone.headline.contains("PERFECT PACE"))
        assertEquals(61, gInZone.vo2SecondsBanked)

        // 4. Overshooting ceiling (BPM=183 > 176 + 4) commands slow-down
        val gRedline = ScienceEngine.evaluateCardioPaceGuidance(
            step = stepInZone,
            athlete = athlete,
            timeline = tlInZone,
            liveBpm = 183,
            timerRunning = true,
        )
        assertEquals("slow_down", gRedline.status)

        // 5. At 292s (8s left in Recovery 1, right before Interval 2 at 300s): 15s pre-interval belt ramp alert!
        val tlPreRamp = ScienceEngine.buildCardioTimeline("vo2_4x3", 1080, elapsedSec = 292, restingHr = 55, maxHr = 185)
        assertEquals("recovery", tlPreRamp.currentSegment.kind)
        assertTrue(tlPreRamp.isPreWorkRampWindow)
        assertEquals(8, tlPreRamp.remainingInSegmentSec)
        val gRamp = ScienceEngine.evaluateCardioPaceGuidance(
            step = stepInZone,
            athlete = athlete,
            timeline = tlPreRamp,
            liveBpm = 128,
            timerRunning = true,
        )
        assertEquals("ramp_belt_now", gRamp.status)
        assertTrue(gRamp.headline.contains("RAMP BELT TO 12.5 km/h NOW"))

        // 6. Legacy persisted 15:00 (900s) undone vo2_4x3 step upgrades to 18:00 (1080s) via resnapStateToCatalog
        val legacyVo2State = WeightsState(
            activeSession = com.tsuro.weights.model.WorkoutSession(
                steps = listOf(baseStep.copy(durationSec = 900, targetHrZone = "Z4")),
            ),
        )
        val upgraded = ScienceEngine.resnapStateToCatalog(legacyVo2State)
        assertEquals(1080, upgraded.activeSession!!.steps.first().durationSec)
        assertEquals("Z4–Z5", upgraded.activeSession!!.steps.first().targetHrZone)
    }

    @Test
    fun maneggMotionCompleteCatalogAndVerifiedMatrixStacksAreExact() {
        val machines = FloorCatalog.GYM_MACHINES
        assertEquals(57, machines.size)
        assertEquals(57, machines.map { it.id }.toSet().size)
        assertEquals(49, machines.count { it.loadType != "cardio" })
        assertEquals(8, machines.count { it.loadType == "cardio" })

        // Every loaded station must produce a non-empty ladder and snap its baseline cleanly
        for (m in machines) {
            if (m.loadType == "stack") {
                assertTrue("Unknown stackMode ${m.stackMode} on ${m.id}", ScienceEngine.MATRIX_STACK_PINS.containsKey(m.stackMode))
            }
            if (m.loadType in setOf("stack", "plate_per_side", "dumbbell")) {
                val ladder = ScienceEngine.getMachineLoadLadder(m)
                assertTrue("Empty ladder on ${m.id}", ladder.isNotEmpty())
                val snapped = ScienceEngine.snapMachineLoadKg(m, m.baselineWorkKg)
                assertEquals("Baseline ${m.baselineWorkKg} on ${m.id} should be on ladder", m.baselineWorkKg, snapped, 0.02)
            }
        }

        fun maxKg(id: String) = ScienceEngine.getMachineLoadLadder(FloorCatalog.getMachineById(id)!!).last().kg
        fun mainPins(id: String) = ScienceEngine.getMachineLoadLadder(FloorCatalog.getMachineById(id)!!, mainPinOnly = true).map { it.kg }

        // Exact verified Matrix Ultra G7-S stack caps & mixed upper/lower plate profiles
        assertEquals(66.4, maxKg("m_glute_kickback"), 0.01) // G7-S78: 14×10 lb (63 kg) + 3.4
        assertEquals(93.4, maxKg("m_shoulder_press"), 0.01) // G7-S23: 20×10 lb (90 kg) + 3.4
        assertEquals(93.4, maxKg("m_leg_curl"), 0.01)       // G7-S72: 20×10 lb (90 kg) + 3.4
        assertEquals(111.4, maxKg("m_chest_press"), 0.01)   // G7-S13: 24×10 lb (108 kg) + 3.4
        assertEquals(111.4, maxKg("m_lower_back"), 0.01)    // G7-S52: 24×10 lb (108 kg) + 3.4

        // Photo-verified Matrix Ultra G7-S23 Shoulder Press 200 lb / 90 kg stack stickers + top dial (0 / 1.1 / 2.3 / 3.4)
        val shoulderPress = FloorCatalog.getMachineById("m_shoulder_press")!!
        val shoulderPins = mainPins("m_shoulder_press")
        assertEquals(
            listOf(
                4.5, 9.0, 14.0, 18.0, 23.0, 27.0, 32.0, 36.0, 41.0, 45.0,
                50.0, 54.0, 59.0, 63.0, 68.0, 72.0, 77.0, 81.0, 86.0, 90.0,
            ),
            shoulderPins,
        )
        assertFalse(shoulderPins.contains(13.5))
        assertFalse(shoulderPins.contains(22.5))
        assertFalse(shoulderPins.contains(40.5))
        assertEquals(23.0, ScienceEngine.snapMachineLoadKg(shoulderPress, 22.5), 0.01)
        assertEquals(14.0, ScienceEngine.snapMachineLoadKg(shoulderPress, 13.5, mainPinOnly = true), 0.01)
        assertEquals("Pin at 23 · top dial 1.1 kg (24.1 kg)", ScienceEngine.describeMachineSetupLoad(shoulderPress, 24.1))
        assertEquals("Top plate only (no pin · 4.5 kg)", ScienceEngine.describeMachineSetupLoad(shoulderPress, 4.5))

        // G7-S42 Triceps Press: 16×10 lb (4.5..72 kg) + 7×15 lb (79..120 kg) + 3.4 dial = 123.4 kg
        val tricepsPins = mainPins("m_triceps_press")
        assertEquals(23, tricepsPins.size)
        assertTrue(tricepsPins.contains(72.0))
        assertTrue(tricepsPins.contains(79.0))
        assertFalse(tricepsPins.contains(76.5))
        assertEquals(123.4, maxKg("m_triceps_press"), 0.01)

        // G7-S22 Pec Fly / Rear Delt: 10×10 lb (4.5..45 kg) + 10×20 lb (54..135 kg) + 3.4 dial = 138.4 kg
        val flyPins = mainPins("m_butterfly")
        assertEquals(20, flyPins.size)
        assertTrue(flyPins.contains(45.0))
        assertTrue(flyPins.contains(54.0))
        assertFalse(flyPins.contains(49.5))
        assertFalse(flyPins.contains(58.5))
        assertEquals(138.4, maxKg("m_butterfly"), 0.01)

        // G7-S70 Seated Leg Press (180 kg) vs G7-S79 Hip Thrust (189 kg)
        val seatedLpPins = mainPins("m_seated_leg_press")
        assertEquals(180.0, seatedLpPins.last(), 0.01)
        assertFalse(seatedLpPins.contains(189.0))
        assertEquals(186.8, maxKg("m_seated_leg_press"), 0.01)

        val hipThrustPins = mainPins("m_hip_thrust")
        assertEquals(189.0, hipThrustPins.last(), 0.01)
        assertEquals(195.8, maxKg("m_hip_thrust"), 0.01)

        // Magnum & Versa cable stacks
        assertEquals(92.3, maxKg("m_cable_triceps"), 0.01) // MG-5STACK Triceps 90 + 2.3
        assertEquals(45.0, mainPins("m_face_pull").last(), 0.01)
        assertEquals(46.1, maxKg("m_face_pull"), 0.01)     // MG-924 2:1 45 + 1.1
        assertEquals(47.5, mainPins("m_func_trainer").last(), 0.01)
        assertEquals(48.6, maxKg("m_func_trainer"), 0.01)  // VS-VFT Heavy Stack 47.5 + 1.1

        // 2.5 kg smallest Olympic plate: guided rails (Smith/Sled/Perfect Squat) allow a single 2.5 kg plate on one side
        // for low weights (< 7.5 kg/side), while free barbells stay strictly symmetric (2.5 kg/side steps)
        val smith = FloorCatalog.getMachineById("m_smith_incline")!!
        val bbBench = FloorCatalog.getMachineById("m_bb_bench")!!
        assertEquals(1.25, ScienceEngine.nudgeWeightKg(smith, 0.0, +1), 0.01)
        assertEquals(3.75, ScienceEngine.nudgeWeightKg(smith, 5.0, -1), 0.01)
        assertEquals(10.0, ScienceEngine.nudgeWeightKg(smith, 7.5, +1), 0.01)
        assertEquals(2.5, ScienceEngine.nudgeWeightKg(bbBench, 0.0, +1), 0.01)
        assertEquals(2.5, ScienceEngine.nudgeWeightKg(bbBench, 5.0, -1), 0.01)
        assertEquals("7.5", ScienceEngine.formatKgNumber(7.5))
        assertEquals("/side", ScienceEngine.loadUnitSuffix(smith))
        assertTrue(
            "All plate_per_side machines should use >= 2.5 kg plates",
            FloorCatalog.GYM_MACHINES.filter { it.loadType == "plate_per_side" }.all { it.stepKg >= 2.5 },
        )

        // MG-A538 Dumbbells (1..10 kg + 12.5..35 kg)
        val dbIncline = FloorCatalog.getMachineById("m_db_incline_press")!!
        assertEquals(ScienceEngine.DUMBBELL_KG_LADDER, mainPins("m_db_incline_press"))
        assertEquals("/hand", ScienceEngine.loadUnitSuffix(dbIncline))
        assertEquals(12.5, ScienceEngine.nudgeWeightKg(dbIncline, 10.0, +1), 0.01)
        assertTrue(ScienceEngine.describeMachineSetupLoad(dbIncline, 17.5).contains("17.5 kg per hand"))
    }

    @Test
    fun extendSwapAndTweakParserWorkWithNewStationsAndCardio() {
        val state = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                lifts = ScienceEngine.buildSeedLifts(1_700_000_000_000L),
            ),
        )
        val baseSess = PlannerEngine.createDynamicSession(state, requestedSplitId = "upper_push_pull", nowMs = 1_700_000_000_000L)
        val st0 = state.copy(activeSession = baseSess)

        // Extending with new lift, dumbbell, and cardio stations
        val st1 = PlannerEngine.appendExtensionStep(st0, "m_ultra_lat")
        val st2 = PlannerEngine.appendExtensionStep(st1, "m_db_incline_press")
        val st3 = PlannerEngine.appendExtensionStep(st2, "c_airbike", customMinutes = 12)
        val ids = st3.activeSession!!.steps.map { it.stationId }
        assertTrue(ids.contains("m_ultra_lat"))
        assertTrue(ids.contains("m_db_incline_press"))
        assertTrue(ids.contains("c_airbike"))
        val airbikeStep = st3.activeSession!!.steps.last { it.stationId == "c_airbike" }
        assertEquals("vo2_4x3", airbikeStep.cardioMode)

        // Cardio swap proposals and swap preserving warmup type/duration
        val warmupIdx = st3.activeSession!!.steps.indexOfFirst { it.type == "warmup" }
        assertTrue(warmupIdx >= 0)
        val cardioProposals = PlannerEngine.buildStationSwapProposals(st3, warmupIdx)
        assertEquals(3, cardioProposals.size)
        val swappedWarmup = PlannerEngine.swapStepToMachine(st3, warmupIdx, "c_elliptical")
        val newWarmup = swappedWarmup.activeSession!!.steps[warmupIdx]
        assertEquals("warmup", newWarmup.type)
        assertEquals("c_elliptical", newWarmup.stationId)
        assertEquals(st3.activeSession!!.steps[warmupIdx].durationSec, newWarmup.durationSec)

        // Offline coach parser recognizes new Manegg Motion stations
        val planAdd = com.tsuro.weights.domain.SessionTweakEngine.parseFeedbackLocally("add biceps curl and face pull", st0)
        assertTrue(planAdd.understood)
        assertTrue(planAdd.addStations.contains("m_biceps_curl"))
        assertTrue(planAdd.addStations.contains("m_face_pull"))

        val planSwap = com.tsuro.weights.domain.SessionTweakEngine.parseFeedbackLocally("swap lat pulldown for ultra lat", st0)
        assertTrue(planSwap.understood)
        assertTrue(planSwap.swaps.any { it.from == "m_lat_pull" && it.to == "m_ultra_lat" })
    }

    @Test
    fun climbingOnlyAffectsHangboardAndExerciseSelectionUpgradesWork() {
        val now = 1_797_164_552_418L
        val baseAthlete = AthleteProfile(
            onboarded = true,
            name = "Stephen",
            bodyweightKg = 70.0,
            goals = listOf("max_strength"),
            focusAreas = listOf("pull", "core"),
            daysPerWeek = 3,
            targetMinutes = 60,
            todayRhr = 70,
            baselineRhr = 73,
            todayHrv = 23.1,
            baselineHrv = 20.2,
            baselineHrvSd = 2.3,
            sleepHours = 7.0,
            sleepAvg7d = 7.0,
            lastWorkoutAt = now - 48 * 3_600_000L,
            lastSplitId = "upper_push_pull",
            mesocycle = MesocycleState(week = 3, sessionInWeek = 2, totalCompleted = 8),
            lifts = ScienceEngine.buildSeedLifts(now),
        )

        // 1. Recent climbing (92m, 1.5h ago) does NOT reduce strength readiness or hijack Split C -> Split B,
        //    but STILL gates HangboardEngine to submax_daily!
        val climbedAthlete = baseAthlete.copy(
            recentClimbingAt = now - 90 * 60_000L,
            climbingMin72h = 92,
        )
        assertEquals(
            ScienceEngine.evaluateReadiness(baseAthlete, now).score,
            ScienceEngine.evaluateReadiness(climbedAthlete, now).score,
        )
        val afterClimbSess = PlannerEngine.createDynamicSession(WeightsState(athlete = climbedAthlete), nowMs = now)
        assertEquals("power_vo2", afterClimbSess.splitId)
        val hbRec = HangboardEngine.recommendFingerProtocol(climbedAthlete, now)
        assertEquals("submax_daily", hbRec.protocolId)

        // 2. Explicit fingers joint flag still rotates to power_vo2 (keeps VO2max!), swapping only grip-heavy m_pullup
        val fingerFlagAthlete = baseAthlete.copy(jointFlags = mapOf("fingers" to now - 24 * 3_600_000L))
        val fingerSess = PlannerEngine.createDynamicSession(WeightsState(athlete = fingerFlagAthlete), nowMs = now)
        assertEquals("power_vo2", fingerSess.splitId)
        assertTrue(fingerSess.steps.none { it.stationId == "m_pullup" })
        assertTrue(fingerSess.steps.any { it.type == "cardio" && it.cardioMode == "vo2_4x3" })

        // 3. step_down from W2 (8-10 reps) does NOT falsely drop W3 Heavy (6-8 reps) below 5.0 kg/side on Smith Incline
        val smithMachine = FloorCatalog.getMachineById("m_smith_incline")!!
        val smithRec = LiftRecord(
            e1rm = 34.76,
            tareKg = 11.3,
            lastWeight = 5.0,
            lastWorkingKg = 5.0,
            lastRepMax = 10,
            progressionState = "step_down",
            calibrated = true,
            lastReps = listOf(7, 7, 8),
            lastAt = now - 5 * 86_400_000L,
        )
        val athWithSmith = baseAthlete.copy(lifts = baseAthlete.lifts + ("m_smith_incline" to smithRec))
        val readiness = ScienceEngine.evaluateReadiness(athWithSmith, now)
        val w3HeavyStep = PlannerEngine.buildLiftStepForMachine(
            machine = smithMachine,
            athlete = athWithSmith,
            meso = ScienceEngine.getMesocyclePhase(athWithSmith, 3), // 6-8 reps
            readiness = readiness,
        )
        val w3WorkKg = w3HeavyStep.sets.first { it.kind == "work" }.weightKg
        assertTrue("Expected W3 Heavy Smith Incline >= 7.5 kg/side, got $w3WorkKg", w3WorkKg >= 7.5)

        val w2SameRepsStep = PlannerEngine.buildLiftStepForMachine(
            machine = smithMachine,
            athlete = athWithSmith,
            meso = ScienceEngine.getMesocyclePhase(athWithSmith, 2), // 8-10 reps (same repMax=10)
            readiness = readiness,
        )
        val w2WorkKg = w2SameRepsStep.sets.first { it.kind == "work" }.weightKg
        assertEquals(3.75, w2WorkKg, 0.01)

        // 4. Block 2 (Week 5) rotates template slots to fresh Manegg Motion variants from the 55-station catalog
        val block2Ath = baseAthlete.copy(
            lastSplitId = "finger_safe_lower",
            mesocycle = MesocycleState(week = 5, sessionInWeek = 1, totalCompleted = 12),
        )
        val block2Upper = PlannerEngine.createDynamicSession(WeightsState(athlete = block2Ath), nowMs = now)
        val b2Ids = block2Upper.steps.map { it.stationId }.toSet()
        assertTrue("Expected m_ultra_lat in Block 2 upper, got $b2Ids", "m_ultra_lat" in b2Ids)
        assertTrue("Expected m_vert_chest_press in Block 2 upper, got $b2Ids", "m_vert_chest_press" in b2Ids)
        assertTrue("Expected m_ultra_row in Block 2 upper, got $b2Ids", "m_ultra_row" in b2Ids)

        // 5. Focus-area & staleness-aware trimming protects focus core (m_abs_mat) over recently-trained non-focus leg curl
        val recentLegCurl = LiftRecord(
            e1rm = 60.0,
            lastWorkingKg = 40.5,
            calibrated = true,
            lastReps = listOf(10, 10, 10),
            lastAt = now - 24 * 3_600_000L,
            history = listOf(
                com.tsuro.weights.model.LiftHistoryPoint(date = now - 24 * 3_600_000L, e1rm = 60.0, weightKg = 40.5),
                com.tsuro.weights.model.LiftHistoryPoint(date = now - 72 * 3_600_000L, e1rm = 60.0, weightKg = 40.5),
            ),
        )
        val trimmedAth = baseAthlete.copy(lifts = baseAthlete.lifts + ("m_leg_curl" to recentLegCurl))
        val trimmedPower = PlannerEngine.createDynamicSession(WeightsState(athlete = trimmedAth), nowMs = now)
        val trimmedIds = trimmedPower.steps.filter { it.type == "lift" }.map { it.stationId }
        assertTrue("Expected core-focus m_abs_mat protected in 60m power_vo2, got $trimmedIds", "m_abs_mat" in trimmedIds)

        // 6. Floor-routing optimizer keeps primary compounds first while reducing zigzag walk distance
        val zigzag = listOf("m_pullup", "m_seated_leg_press", "m_smith_incline", "m_leg_curl", "m_abs_mat").map { id ->
            PlannerEngine.buildLiftStepForMachine(FloorCatalog.getMachineById(id)!!, baseAthlete, ScienceEngine.getMesocyclePhase(baseAthlete, 3), readiness)
        }
        val optimized = PlannerEngine.optimizeLiftOrderForFloor(zigzag, startStationId = "c_rower")
        fun walkDist(list: List<com.tsuro.weights.model.WorkoutStep>): Int {
            var prev = "c_rower"
            var d = 0
            for (st in list) {
                d += FloorCatalog.walkingDistanceMeters(prev, st.stationId)
                prev = st.stationId
            }
            return d
        }
        assertTrue("Optimized walk ${walkDist(optimized)}m should be <= zigzag ${walkDist(zigzag)}m", walkDist(optimized) <= walkDist(zigzag))
        // Primary compounds (Tier 0) must all come before Tier 1/2 accessories
        val firstNonCompound = optimized.indexOfFirst { FloorCatalog.getMachineById(it.stationId)?.compound != true }
        val lastPrimaryCompound = optimized.indexOfLast {
            val m = FloorCatalog.getMachineById(it.stationId)
            m?.compound == true && (m.tier == "t1_upper" || m.tier == "t2_lean_legs")
        }
        assertTrue(lastPrimaryCompound < firstNonCompound)
    }

    @Test
    fun reorderPersistsAcrossRebuildsAndSwapRecommendationsAreBiomechanicallySound() {
        val now = 1_797_164_552_418L
        val baseState = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                goals = listOf("max_strength"),
                targetMinutes = 60,
                lifts = ScienceEngine.buildSeedLifts(now),
            ),
        )
        val sess = PlannerEngine.createDynamicSession(baseState, requestedSplitId = "upper_push_pull", nowMs = now)
        val liftIndices = sess.steps.indices.filter { sess.steps[it].type == "lift" }
        assertTrue(liftIndices.size >= 3)
        val firstLiftIdx = liftIndices[0]
        val secondLiftIdx = liftIndices[1]
        val firstId = sess.steps[firstLiftIdx].stationId
        val secondId = sess.steps[secondLiftIdx].stationId

        // Move second lift ahead of first lift
        val moved = PlannerEngine.moveStep(baseState.copy(activeSession = sess), secondLiftIdx, firstLiftIdx)
        val movedSteps = moved.activeSession!!.steps
        assertEquals(secondId, movedSteps[firstLiftIdx].stationId)
        assertEquals(firstId, movedSteps[secondLiftIdx].stationId)
        assertTrue(moved.activeSession!!.tweaks.customOrder.indexOf(secondId) < moved.activeSession!!.tweaks.customOrder.indexOf(firstId))

        // Manual order survives rebuildPreservingProgress
        val rebuilt = PlannerEngine.rebuildPreservingProgress(moved, moved.activeSession!!.tweaks, now)
        val rebuiltLiftIds = rebuilt.steps.filter { it.type == "lift" }.map { it.stationId }
        assertTrue(rebuiltLiftIds.indexOf(secondId) < rebuiltLiftIds.indexOf(firstId))

        // Swapping with ANY arbitrary machine (e.g., biceps curl) keeps exact custom-ordered slot
        val swapped = PlannerEngine.swapStepToMachine(moved, firstLiftIdx, "m_biceps_curl")
        assertEquals("m_biceps_curl", swapped.activeSession!!.steps[firstLiftIdx].stationId)
        assertEquals(firstId, swapped.activeSession!!.steps[secondLiftIdx].stationId)

        // Cannot move into a completed step
        val withDone = moved.copy(
            activeSession = moved.activeSession!!.copy(
                steps = movedSteps.mapIndexed { i, st -> if (i == 0) st.copy(done = true) else st },
            ),
        )
        val blockedMove = PlannerEngine.moveStep(withDone, 1, 0)
        assertEquals(withDone.activeSession!!.steps[0].stationId, blockedMove.activeSession!!.steps[0].stationId)

        // Audit swap recommendations across ALL 47 lift stations: zero unrelated swaps!
        fun proposalsFor(id: String): List<String> {
            val m = FloorCatalog.getMachineById(id)!!
            val s = com.tsuro.weights.model.WorkoutSession(
                steps = listOf(
                    com.tsuro.weights.model.WorkoutStep(type = "lift", stationId = m.id, stationName = m.name),
                ),
            )
            return PlannerEngine.buildStationSwapProposals(baseState.copy(activeSession = s), 0).map { it.machine.id }
        }

        val calfSwaps = proposalsFor("m_calf")
        assertTrue("Calf swaps should be non-empty: $calfSwaps", calfSwaps.isNotEmpty())
        assertFalse("Calf must not recommend butterfly: $calfSwaps", "m_butterfly" in calfSwaps)
        assertFalse("Calf must not recommend reverse fly: $calfSwaps", "m_reverse_fly" in calfSwaps)

        val triSwaps = proposalsFor("m_cable_triceps")
        assertTrue("Cable triceps should recommend triceps press: $triSwaps", "m_triceps_press" in triSwaps)
        assertFalse("Cable triceps must not recommend calf: $triSwaps", "m_calf" in triSwaps)
        assertFalse("Cable triceps must not recommend leg ext: $triSwaps", "m_leg_ext" in triSwaps)

        val latRaiseSwaps = proposalsFor("m_lat_raise")
        assertTrue("Lat raise should recommend DB lat raise: $latRaiseSwaps", "m_db_lat_raise" in latRaiseSwaps)
        assertTrue("Lat raise should recommend shoulder press: $latRaiseSwaps", "m_shoulder_press" in latRaiseSwaps)
        assertFalse("Lat raise must not recommend butterfly: $latRaiseSwaps", "m_butterfly" in latRaiseSwaps)

        val chestSwaps = proposalsFor("m_chest_press")
        assertTrue("Chest press should include vert chest press or bench: $chestSwaps", "m_vert_chest_press" in chestSwaps || "m_bb_bench" in chestSwaps)

        val hipSwaps = proposalsFor("m_hip_thrust")
        assertTrue("Hip thrust should recommend glute kickback: $hipSwaps", "m_glute_kickback" in hipSwaps)

        for (m in FloorCatalog.GYM_MACHINES.filter { it.loadType != "cardio" }) {
            val swaps = proposalsFor(m.id)
            assertTrue("Expected >= 1 swap for ${m.id}", swaps.isNotEmpty())
            for (candId in swaps) {
                val cand = FloorCatalog.getMachineById(candId)!!
                val sharedMuscle = m.muscles.keys.any { cand.muscles.containsKey(it) }
                assertTrue(
                    "Unrelated swap ${m.id} -> ${cand.id} (no shared muscle or movement)",
                    cand.movement == m.movement || sharedMuscle,
                )
            }
        }
    }

    @Test
    fun twoPhonePartnerSyncMatchesExactStationsWithPersonalizedWeights() {
        val now = 1_797_170_000_000L
        val secret = "L7KDYMDHZH4UN2"
        val stephenLifts = mapOf(
            "m_lat_pull" to LiftRecord(e1rm = 80.0, lastWorkingKg = 59.0, calibrated = true, lastAt = now),
            "m_chest_press" to LiftRecord(e1rm = 54.0, lastWorkingKg = 40.5, calibrated = true, lastAt = now),
            "m_leg_press" to LiftRecord(e1rm = 150.0, tareKg = 75.7, lastWorkingKg = 15.0, calibrated = true, lastAt = now),
        )
        val yoshimiLifts = mapOf(
            "m_lat_pull" to LiftRecord(e1rm = 42.0, lastWorkingKg = 32.0, calibrated = true, lastAt = now),
            "m_chest_press" to LiftRecord(e1rm = 28.0, lastWorkingKg = 20.3, calibrated = true, lastAt = now),
            "m_leg_press" to LiftRecord(e1rm = 105.0, tareKg = 75.7, lastWorkingKg = 5.0, calibrated = true, lastAt = now),
        )
        val stephenState0 = WeightsState(
            updatedAt = now,
            partnerSync = com.tsuro.weights.model.PartnerSyncMeta(deviceId = "dev_stephen"),
            athlete = AthleteProfile(onboarded = true, name = "Stephen", bodyweightKg = 70.0, lifts = stephenLifts),
            partner = com.tsuro.weights.model.PartnerProfile(enabled = true, name = "Yoshimi", pairSecret = secret),
        )
        val stephenSess = PlannerEngine.createDynamicSession(stephenState0, requestedSplitId = "upper_push_pull", nowMs = now)
        val stephenState = stephenState0.copy(
            activeSession = stephenSess.copy(phase = "resting", currentStepIndex = 1),
            timer = com.tsuro.weights.model.TimerState(running = true, mode = "rest", endTime = now + 90_000L),
        )

        // 1. E2EE v2 snapshot round-trip carries full ordered station list + live status
        val client = GoogleCloudSyncClient()
        val rawJson = client.encodePartnerSnapshotJson(stephenState, now)
        val enc = GoogleCloudSyncClient.encryptPartnerPayload(secret, rawJson)
        val dec = GoogleCloudSyncClient.decryptPartnerPayload(secret, enc)!!
        val friendEntry = com.tsuro.weights.model.FriendEntry(id = "fr_s", name = "Stephen", pairSecret = secret)
        // Sender's own device ignores its own snapshot
        assertEquals(null, client.parsePartnerSnapshotJson(dec, friendEntry, localDeviceId = "dev_stephen"))
        // Yoshimi's device parses full v2 snapshot
        val parsed = client.parsePartnerSnapshotJson(dec, friendEntry, localDeviceId = "dev_yoshimi")
        assertNotNull(parsed)
        assertEquals(stephenSess.steps.map { it.stationId }, parsed!!.planStationIds)
        assertEquals(1, parsed.stepIndex)
        assertEquals(now + 90_000L, parsed.restEndMs)
        assertEquals(secret, parsed.pairSecret)

        // Legacy v1 snapshot still parses gracefully
        val legacy = client.parsePartnerSnapshotJson("""{"from":"dev_stephen","name":"Stephen","split":"Upper","step":2,"ts":$now}""", friendEntry, "dev_yoshimi")
        assertNotNull(legacy)
        assertEquals("Upper", legacy!!.splitName)
        assertEquals(2, legacy.stepIndex)

        // 2. Yoshimi syncs her workout to Stephen's exact stations -> identical station order, HER OWN weights!
        val yoshimiState = WeightsState(
            partnerSync = com.tsuro.weights.model.PartnerSyncMeta(deviceId = "dev_yoshimi"),
            athlete = AthleteProfile(onboarded = true, name = "Yoshimi", bodyweightKg = 55.0, lifts = yoshimiLifts),
        )
        val syncedForYoshimi = PlannerEngine.buildSyncedPartnerSession(
            state = yoshimiState,
            partnerName = parsed.friendName,
            pairSecret = parsed.pairSecret,
            partnerSplitId = parsed.splitId,
            partnerSplitName = parsed.splitName,
            partnerStationIds = parsed.planStationIds,
            partnerCardioMode = parsed.cardioMode,
            partnerCardioMin = parsed.cardioMin,
            nowMs = now,
        )
        assertEquals(stephenSess.steps.map { it.stationId }, syncedForYoshimi.steps.map { it.stationId })
        // Every step shares the same station (never sends partner to a random different machine)
        assertTrue(syncedForYoshimi.steps.all { it.partner?.shared == true && it.partner?.stationId == it.stationId })
        // Lat Pulldown weights are personalized (Yoshimi lighter than Stephen!)
        val stephenLatKg = stephenSess.steps.first { it.stationId == "m_lat_pull" }.sets.first { it.kind == "work" }.weightKg
        val yoshimiLatKg = syncedForYoshimi.steps.first { it.stationId == "m_lat_pull" }.sets.first { it.kind == "work" }.weightKg
        assertTrue("Expected Yoshimi Lat Pull ($yoshimiLatKg) < Stephen ($stephenLatKg)", yoshimiLatKg < stephenLatKg)
    }

    @Test
    fun severeRepMissDropsTwoStepsAndUsesZeroRirForE1rm() {
        val now = 1_760_000_000_000L
        val machine = FloorCatalog.getMachineById("m_shoulder_press")!!
        val startKg = 32.0
        val baseStep = com.tsuro.weights.model.WorkoutStep(
            id = "step_sp",
            type = "lift",
            stationId = machine.id,
            stationName = machine.name,
            sets = listOf(
                com.tsuro.weights.model.LiftSet(kind = "work", setIndex = 1, targetReps = 9, repMin = 8, repMax = 10, weightKg = startKg, rir = 2, restSec = 120),
                com.tsuro.weights.model.LiftSet(kind = "work", setIndex = 2, targetReps = 9, repMin = 8, repMax = 10, weightKg = startKg, rir = 2, restSec = 120),
                com.tsuro.weights.model.LiftSet(kind = "work", setIndex = 3, targetReps = 9, repMin = 8, repMax = 10, weightKg = startKg, rir = 0, restSec = 120),
            ),
        )
        val baseSession = com.tsuro.weights.model.WorkoutSession(
            id = "sess_rep_test",
            createdAt = now,
            startedAt = now,
            phase = "active",
            currentStepIndex = 0,
            steps = listOf(baseStep),
        )

        // Logging 7 reps (repMin - 1) keeps weight and only adds +15s rest
        val (after7, _) = PlannerEngine.recordLiftSetAndAdapt(baseSession, actualReps = 7)
        val next7 = after7.steps.first().sets[1]
        assertEquals(startKg, next7.weightKg, 0.01)
        assertEquals(135, next7.restSec)

        // Logging 3 reps (<= repMin - 4) immediately drops remaining sets by -2 steps and adds +25s rest
        val (after3, _) = PlannerEngine.recordLiftSetAndAdapt(baseSession, actualReps = 3)
        val next3 = after3.steps.first().sets[1]
        assertEquals(ScienceEngine.nudgeWeightKg(machine, startKg, -2), next3.weightKg, 0.01)
        assertEquals(145, next3.restSec)

        // Complete a 3-rep miss session vs a 7-rep miss session and compare e1RM & progressionState
        val stateWithPrev = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                lifts = mapOf(
                    machine.id to LiftRecord(
                        e1rm = 44.0,
                        lastWeight = startKg,
                        lastWorkingKg = startKg,
                        lastRepMax = 10,
                        calibrated = true,
                    ),
                ),
            ),
            activeSession = after3.copy(
                steps = listOf(
                    after3.steps.first().copy(
                        done = true,
                        sets = after3.steps.first().sets.mapIndexed { idx, s ->
                            if (idx == 0) s else s.copy(done = true, actualReps = 5)
                        },
                    ),
                ),
            ),
        )
        val finished3 = PlannerEngine.finalizeSessionToPlan(stateWithPrev, nowMs = now + 600_000L)
        val rec3 = finished3.athlete.lifts[machine.id]!!
        assertEquals("step_down", rec3.progressionState)
        // With 0 RIR on early-failure sets, median e1RM is 29.3*(1+5/30) ≈ 34.18 -> blended 50/50 with 44.0 ≈ 39.1 (well below 44.0!)
        assertTrue("Expected e1RM (${rec3.e1rm}) < 40.5 after severe miss", rec3.e1rm < 40.5)
    }

    @Test
    fun partnerSyncMatchesSetCountsAndSharedMaxTime() {
        val now = 1_765_000_000_000L
        val secret = "PAIRPACE123456"
        val stephenLifts = ScienceEngine.buildSeedLifts(now)
        val yoshimiLifts = ScienceEngine.buildPersonalizedInitialLifts(54.0, "moderate")

        val yoshimiBase = WeightsState(
            partner = com.tsuro.weights.model.PartnerProfile(enabled = true, name = "Stephen", pairSecret = secret),
            partnerSync = com.tsuro.weights.model.PartnerSyncMeta(deviceId = "dev_yoshimi"),
            athlete = AthleteProfile(onboarded = true, name = "Yoshimi", bodyweightKg = 54.0, targetMinutes = 75, lifts = yoshimiLifts),
        )
        val yoshimiSess = PlannerEngine.createDynamicSession(
            yoshimiBase,
            requestedSplitId = "upper_push_pull",
            nowMs = now,
            tweaks = com.tsuro.weights.model.SessionTweaks(durationMin = 75),
        )
        val yoshimiState = yoshimiBase.copy(activeSession = yoshimiSess)

        // 1. Snapshot carries exact per-station set counts, estimatedMin, and sharedTimeMin
        val client = GoogleCloudSyncClient()
        val raw = client.encodePartnerSnapshotJson(yoshimiState, now)
        val friendEntry = com.tsuro.weights.model.FriendEntry(id = "fr_y", name = "Yoshimi", pairSecret = secret)
        val snap = client.parsePartnerSnapshotJson(raw, friendEntry, localDeviceId = "dev_stephen")!!
        val yoshimiSets = yoshimiSess.steps.filter { it.type == "lift" }.associate { st -> st.stationId to st.sets.count { it.kind == "work" } }
        assertEquals(yoshimiSets, snap.planSetCounts)
        assertEquals(yoshimiSess.estimatedMin, snap.estimatedMin)
        assertEquals(75, snap.sharedTimeMin)

        // 2. Stephen (climber with shorter default) syncs to Yoshimi's exact sets -> exact same set count on EVERY lift!
        val stephenState = WeightsState(
            partnerSync = com.tsuro.weights.model.PartnerSyncMeta(deviceId = "dev_stephen"),
            athlete = AthleteProfile(onboarded = true, name = "Stephen", bodyweightKg = 70.0, climberMode = true, targetMinutes = 40, lifts = stephenLifts),
        )
        val matchedExact = PlannerEngine.buildSyncedPartnerSession(
            state = stephenState,
            partnerName = snap.friendName,
            pairSecret = snap.pairSecret,
            partnerSplitId = snap.splitId,
            partnerSplitName = snap.splitName,
            partnerStationIds = snap.planStationIds,
            partnerSetCounts = snap.planSetCounts,
            nowMs = now,
        )
        val stephenMatchedSets = matchedExact.steps.filter { it.type == "lift" }.associate { st -> st.stationId to st.sets.count { it.kind == "work" } }
        assertEquals(yoshimiSets, stephenMatchedSets)

        // 3. Stephen instead picks a shared 45m max time -> equalized sets fit cleanly inside ~45m and broadcast back to Yoshimi
        val shared45 = PlannerEngine.buildSyncedPartnerSession(
            state = stephenState,
            partnerName = snap.friendName,
            pairSecret = snap.pairSecret,
            partnerSplitId = snap.splitId,
            partnerSplitName = snap.splitName,
            partnerStationIds = snap.planStationIds,
            sharedMaxMinutes = 45,
            matchPartnerSets = false,
            nowMs = now,
        )
        assertEquals(45, shared45.tweaks.durationMin)
        assertTrue("Expected shared45 (${shared45.estimatedMin}m) < yoshimi (${yoshimiSess.estimatedMin}m)", shared45.estimatedMin < yoshimiSess.estimatedMin)
        val shared45Sets = shared45.steps.filter { it.type == "lift" }.associate { st -> st.stationId to st.sets.count { it.kind == "work" } }
        assertEquals(shared45Sets, shared45.tweaks.setCountOverrides)

        // When Yoshimi accepts Stephen's 45m broadcast, BOTH have identical stations & identical sets per station!
        val stephenSnap = client.parsePartnerSnapshotJson(
            client.encodePartnerSnapshotJson(
                stephenState.copy(
                    partner = com.tsuro.weights.model.PartnerProfile(enabled = true, name = "Yoshimi", pairSecret = secret),
                    activeSession = shared45,
                ),
                now + 1000L,
            ),
            com.tsuro.weights.model.FriendEntry(id = "fr_s", name = "Stephen", pairSecret = secret),
            localDeviceId = "dev_yoshimi",
        )!!
        assertEquals(45, stephenSnap.sharedTimeMin)
        val yoshimiAccepted = PlannerEngine.buildSyncedPartnerSession(
            state = yoshimiState.copy(activeSession = null),
            partnerName = stephenSnap.friendName,
            pairSecret = stephenSnap.pairSecret,
            partnerSplitId = stephenSnap.splitId,
            partnerSplitName = stephenSnap.splitName,
            partnerStationIds = stephenSnap.planStationIds,
            partnerSetCounts = stephenSnap.planSetCounts,
            sharedMaxMinutes = stephenSnap.sharedTimeMin,
            matchPartnerSets = true,
            nowMs = now + 2000L,
        )
        val yoshimiFinalSets = yoshimiAccepted.steps.filter { it.type == "lift" }.associate { st -> st.stationId to st.sets.count { it.kind == "work" } }
        assertEquals(shared45Sets, yoshimiFinalSets)
    }

    @Test
    fun focusAreaSpecialtyMachinesAndFavoritesWorkAcrossSplits() {
        val now = 1_766_000_000_000L
        val baseLifts = ScienceEngine.buildSeedLifts(now)

        // 1. Glutes focus brings Ultra Hip Abductor into lower/full-body workouts automatically
        val gluteState = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                goals = listOf("hypertrophy"),
                focusAreas = listOf("glutes"),
                climberMode = false,
                targetMinutes = 60,
                lifts = baseLifts,
            ),
        )
        val lowerGlutes = PlannerEngine.createDynamicSession(gluteState, requestedSplitId = "lower_b", nowMs = now)
        val lowerGluteIds = lowerGlutes.steps.filter { it.type == "lift" }.map { it.stationId }
        assertTrue("Expected m_hip_abductor on glutes-focused lower_b, got $lowerGluteIds", "m_hip_abductor" in lowerGluteIds)

        // Once Hip Abductor was just trained, Glutes focus rotates in Ultra Glute Kickback
        val recentAbductorState = gluteState.copy(
            athlete = gluteState.athlete.copy(
                lifts = baseLifts + ("m_hip_abductor" to LiftRecord(e1rm = 48.0, lastWorkingKg = 36.0, calibrated = true, lastAt = now - 86_400_000L)),
            ),
        )
        val rotatedGlutes = PlannerEngine.createDynamicSession(recentAbductorState, requestedSplitId = "lower_b", nowMs = now)
        val rotatedIds = rotatedGlutes.steps.filter { it.type == "lift" }.map { it.stationId }
        assertTrue("Expected m_glute_kickback rotation after recent abductor, got $rotatedIds", "m_glute_kickback" in rotatedIds)

        // 2. Push focus brings Ultra Lateral Raise (side delts) onto upper days
        val pushState = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                goals = listOf("hypertrophy"),
                focusAreas = listOf("push"),
                climberMode = false,
                targetMinutes = 60,
                lifts = baseLifts,
            ),
        )
        val upperPush = PlannerEngine.createDynamicSession(pushState, requestedSplitId = "upper_a", nowMs = now)
        assertTrue(upperPush.steps.any { it.stationId == "m_lat_raise" })

        // 3. Favorite machines: m_hip_abductor appears on lower/full-body days (even without glutes focus)
        //    and does NOT leak onto upper-only days; m_bar_pullup cleanly replaces m_lat_pull on upper days
        val favState = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                goals = listOf("max_strength"),
                focusAreas = emptyList(),
                favoriteStationIds = listOf("m_hip_abductor", "m_bar_pullup"),
                climberMode = false,
                targetMinutes = 45,
                lifts = baseLifts,
            ),
        )
        val favLower = PlannerEngine.createDynamicSession(favState, requestedSplitId = "lower_a", nowMs = now)
        assertTrue("Favorite m_hip_abductor should appear on lower_a", favLower.steps.any { it.stationId == "m_hip_abductor" })
        assertFalse("Upper favorite m_bar_pullup should not appear on lower_a", favLower.steps.any { it.stationId == "m_bar_pullup" })

        val favUpper = PlannerEngine.createDynamicSession(favState, requestedSplitId = "upper_push_pull", nowMs = now)
        val favUpperIds = favUpper.steps.filter { it.type == "lift" }.map { it.stationId }
        assertFalse("Lower favorite m_hip_abductor should not leak onto upper_push_pull", "m_hip_abductor" in favUpperIds)
        assertTrue("Favorite m_bar_pullup should appear on upper_push_pull", "m_bar_pullup" in favUpperIds)
        assertFalse("Same-movement m_lat_pull should be replaced by favorite m_bar_pullup", "m_lat_pull" in favUpperIds)
    }

    @Test
    fun deloadStaysLowVolumeAndIntentRationalesAreClear() {
        val now = 1_767_000_000_000L
        val lifts = ScienceEngine.buildSeedLifts(now).toMutableMap()
        lifts["m_chest_press"] = LiftRecord(
            e1rm = 52.65,
            lastWeight = 41.0,
            lastWorkingKg = 41.0,
            lastRepMax = 10,
            progressionState = "step_up",
            calibrated = true,
            lastReps = listOf(10, 10, 10),
            lastAt = now - 2 * 86_400_000L,
        )
        lifts["m_lat_pull"] = LiftRecord(
            e1rm = 79.8,
            lastWeight = 66.0,
            lastWorkingKg = 66.0,
            lastRepMax = 8,
            progressionState = "hold",
            calibrated = true,
            lastReps = listOf(7, 7, 7),
            lastAt = now - 2 * 86_400_000L,
        )

        // 1. Deload W4 with 60m default targetMinutes MUST stay short (~30-42m) & low-volume (<= 2 work sets/lift)
        val deloadState = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                goals = listOf("max_strength"),
                focusAreas = listOf("pull", "core"),
                climberMode = true,
                targetMinutes = 60,
                sleepHours = 5.5,
                mesocycle = com.tsuro.weights.model.MesocycleState(week = 4, sessionInWeek = 1, totalCompleted = 9),
                lifts = lifts,
            ),
        )
        val deloadSess = PlannerEngine.createDynamicSession(deloadState, requestedSplitId = "upper_push_pull", nowMs = now)
        assertTrue(deloadSess.isDeload)
        assertTrue("Deload session should stay <= 42 min (got ${deloadSess.estimatedMin})", deloadSess.estimatedMin <= 42)
        val deloadLifts = deloadSess.steps.filter { it.type == "lift" }
        assertTrue(
            "Deload lifts should stay <= 2 work sets each, got ${deloadLifts.map { it.stationId to it.sets.count { s -> s.kind == "work" } }}",
            deloadLifts.all { st -> st.sets.count { it.kind == "work" } <= 2 },
        )
        assertTrue(deloadLifts.all { it.rationale.startsWith("Deload") })

        val deloadIntent = PlannerEngine.describeSessionIntent(deloadState, deloadSess, now)
        assertTrue(deloadIntent.canSkipDeload)
        assertEquals(5, deloadIntent.nextNonDeloadWeek)
        assertEquals("Bridge W5", deloadIntent.nextNonDeloadLabel)
        assertTrue(deloadIntent.why.contains("Sleep 5.5h"))

        // 2. Normal W2 week produces clear per-lift progression rationales (▲ +1 step, Hold, climber leg cap)
        val normalState = deloadState.copy(
            athlete = deloadState.athlete.copy(
                sleepHours = 7.5,
                mesocycle = com.tsuro.weights.model.MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
            ),
        )
        val upperNormal = PlannerEngine.createDynamicSession(normalState, requestedSplitId = "upper_push_pull", nowMs = now)
        val chestStep = upperNormal.steps.first { it.stationId == "m_chest_press" }
        val latStep = upperNormal.steps.first { it.stationId == "m_lat_pull" }
        assertTrue("Expected step_up rationale on chest press, got '${chestStep.rationale}'", chestStep.rationale.contains("+1 step"))
        assertTrue("Expected hold rationale with last reps on lat pull, got '${latStep.rationale}'", latStep.rationale.contains("7/7/7"))

        val lowerNormal = PlannerEngine.createDynamicSession(normalState, requestedSplitId = "finger_safe_lower", nowMs = now)
        val legPressStep = lowerNormal.steps.first { it.stationId == "m_leg_press" }
        assertTrue("Expected climber leg cap rationale, got '${legPressStep.rationale}'", legPressStep.rationale.contains("climber leg cap"))
    }

    @Test
    fun testWarmupWeightNudgeScalesWorkingSetsAndSkipsCleanly() {
        val now = 1_797_300_000_000L
        val ultraLat = FloorCatalog.getMachineById("m_ultra_lat")!!

        // 1. Nudging WU 1 up on a stack machine steps WU 1 by a clean main pin, scales working sets UP,
        //    and keeps WU 1 <= WU 2 <= Work strictly monotonic.
        val step = WorkoutStep(
            stationId = ultraLat.id,
            stationName = ultraLat.name,
            type = "lift",
            sets = listOf(
                LiftSet(kind = "warmup", warmupIndex = 1, warmupTotal = 2, setIndex = 0, targetReps = 8, weightKg = 23.0),
                LiftSet(kind = "warmup", warmupIndex = 2, warmupTotal = 2, setIndex = 0, targetReps = 4, weightKg = 36.0),
                LiftSet(kind = "work", setIndex = 1, targetReps = 8, repMin = 6, repMax = 8, weightKg = 45.0),
                LiftSet(kind = "work", setIndex = 2, targetReps = 8, repMin = 6, repMax = 8, weightKg = 45.0),
            ),
        )
        val nudgedUp = PlannerEngine.nudgeStepWeight(step, ultraLat, +1)
        val wu1 = nudgedUp.sets[0].weightKg
        val wu2 = nudgedUp.sets[1].weightKg
        val w1 = nudgedUp.sets[2].weightKg
        val w2 = nudgedUp.sets[3].weightKg
        assertEquals("WU 1 should step to next main pin (27 kg)", 27.0, wu1, 0.01)
        assertTrue("Working weight must scale up above 45 kg (got $w1)", w1 > 45.0)
        assertEquals("All undone working sets should match", w1, w2, 0.01)
        assertTrue("WU 1 ($wu1) <= WU 2 ($wu2) <= Work ($w1)", wu1 <= wu2 && wu2 <= w1)

        // 2. Nudging a working set shifts only remaining undone working sets by 1 exact ladder step (incl. dial)
        val onWorkStep = step.copy(
            sets = step.sets.mapIndexed { idx, s -> if (idx < 2) s.copy(done = true, actualReps = s.targetReps) else s },
        )
        val workNudged = PlannerEngine.nudgeStepWeight(onWorkStep, ultraLat, +1)
        assertEquals(23.0, workNudged.sets[0].weightKg, 0.01)
        assertEquals(36.0, workNudged.sets[1].weightKg, 0.01)
        assertEquals(46.1, workNudged.sets[2].weightKg, 0.05)
        assertEquals(46.1, workNudged.sets[3].weightKg, 0.05)

        // 3. Redundant WU 2 collapses on light loads (e.g. leg press @ 15 kg/side with 75.7 kg tare),
        //    while heavy loads with a real gap (e.g. lat pull @ 72 kg) keep 2 warm-up sets.
        val state = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                goals = listOf("max_strength"),
                focusAreas = listOf("pull"),
                targetMinutes = 60,
                sleepHours = 7.5,
                mesocycle = com.tsuro.weights.model.MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
                lifts = mapOf(
                    "m_leg_press" to LiftRecord(
                        e1rm = 149.74,
                        tareKg = 75.7,
                        lastWeight = 15.0,
                        lastWorkingKg = 15.0,
                        lastRepMax = 10,
                        calibrated = true,
                        lastAt = now - 2 * 86_400_000L,
                    ),
                    "m_lat_pull" to LiftRecord(
                        e1rm = 92.0,
                        tareKg = 0.0,
                        lastWeight = 72.0,
                        lastWorkingKg = 72.0,
                        lastRepMax = 8,
                        calibrated = true,
                        lastAt = now - 2 * 86_400_000L,
                    ),
                ),
            ),
        )
        val lowerSess = PlannerEngine.createDynamicSession(state, requestedSplitId = "finger_safe_lower", nowMs = now)
        val legPressStep = lowerSess.steps.first { it.stationId == "m_leg_press" }
        val legPressWarmups = legPressStep.sets.filter { it.kind == "warmup" }
        assertEquals("Light leg press should collapse redundant WU 2 to 1 warm-up set", 1, legPressWarmups.size)
        assertEquals(1, legPressWarmups.first().warmupTotal)

        val upperSess = PlannerEngine.createDynamicSession(state, requestedSplitId = "upper_push_pull", nowMs = now)
        val latStep = upperSess.steps.first { it.stationId == "m_lat_pull" }
        val latWarmups = latStep.sets.filter { it.kind == "warmup" }
        assertEquals("Heavy lat pulldown (72 kg) should keep 2 distinct warm-up sets", 2, latWarmups.size)

        // 4. Skipping the active warm-up removes it and re-indexes remaining warm-ups cleanly
        val activeState = state.copy(activeSession = upperSess)
        val latIdx = upperSess.steps.indexOfFirst { it.stationId == "m_lat_pull" }
        val afterSkip1 = PlannerEngine.skipCurrentWarmupSet(activeState, latIdx)
        val latAfterSkip1 = afterSkip1.activeSession!!.steps[latIdx]
        val wuAfterSkip1 = latAfterSkip1.sets.filter { it.kind == "warmup" }
        assertEquals(1, wuAfterSkip1.size)
        assertEquals(1, wuAfterSkip1.first().warmupIndex)
        assertEquals(1, wuAfterSkip1.first().warmupTotal)

        val afterSkip2 = PlannerEngine.skipCurrentWarmupSet(afterSkip1, latIdx)
        val latAfterSkip2 = afterSkip2.activeSession!!.steps[latIdx]
        assertEquals(0, latAfterSkip2.sets.count { it.kind == "warmup" })
        assertEquals("work", latAfterSkip2.sets.first().kind)
    }

    @Test
    fun testUnilateralLeftRightFlowAndProportionalRepOverload() {
        val now = 1_797_400_000_000L
        val rotary = FloorCatalog.getMachineById("m_rotary_torso")!!
        val splitSquat = FloorCatalog.getMachineById("m_db_split_squat")!!
        assertTrue(rotary.unilateral)
        assertEquals(20, rotary.sideSwitchRestSec)
        assertTrue(splitSquat.unilateral)
        assertEquals(35, splitSquat.sideSwitchRestSec)

        // 1. Rotary Torso builds paired L/R sets with short 20s switch rest after L and full rest after R
        val athlete = AthleteProfile(
            onboarded = true,
            goals = listOf("hypertrophy"),
            focusAreas = listOf("core"),
            targetMinutes = 60,
            sleepHours = 7.5,
            mesocycle = MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
        )
        val meso = ScienceEngine.getMesocyclePhase(athlete, 2)
        val readiness = ScienceEngine.evaluateReadiness(athlete, now)
        val rotaryStep = PlannerEngine.buildLiftStepForMachine(rotary, athlete, meso, readiness)
        val work = rotaryStep.sets.filter { it.kind == "work" }
        val rounds = PlannerEngine.countWorkRounds(rotaryStep)
        assertEquals("Each unilateral round emits both L and R sets", rounds * 2, work.size)
        assertEquals("L", work[0].side)
        assertEquals("R", work[1].side)
        assertEquals(work[0].setIndex, work[1].setIndex)
        assertEquals(20, work[0].restSec)
        assertTrue("Full rest after R (${work[1].restSec}s) should exceed 20s switch rest", work[1].restSec >= 60)

        // 2. Adding / removing a set on unilateral lifts adds/removes a full L+R pair
        val addedStep = PlannerEngine.addWorkSet(rotaryStep)
        assertEquals(rounds + 1, PlannerEngine.countWorkRounds(addedStep))
        assertEquals((rounds + 1) * 2, addedStep.sets.count { it.kind == "work" })
        val removedStep = PlannerEngine.removeLastWorkSet(addedStep)
        assertEquals(rounds, PlannerEngine.countWorkRounds(removedStep))
        assertEquals(rounds * 2, removedStep.sets.count { it.kind == "work" })

        // 3. Logging L does NOT change same-round R weight; logging R adapts Round 2+ by weaker side (min(L, R))
        val baseSess = com.tsuro.weights.model.WorkoutSession(
            id = "sess_uni",
            phase = "active",
            splitId = "upper_push_pull",
            splitName = "Test",
            currentStepIndex = 0,
            steps = listOf(rotaryStep),
        )
        val startW = rotaryStep.sets.first { it.kind == "work" }.weightKg
        val repMax = rotaryStep.sets.first { it.kind == "work" }.repMax
        // Crush Left by +6 reps -> Right in Round 1 MUST stay at startW
        val (afterLeft, loggedL) = PlannerEngine.recordLiftSetAndAdapt(baseSess, repMax + 6)
        assertEquals("L", loggedL?.side)
        val round1R = afterLeft.steps[0].sets.first { it.setIndex == 1 && it.side == "R" }
        assertEquals("Right in Round 1 must keep same weight as Left", startW, round1R.weightKg, 0.01)
        val round2LBeforeR = afterLeft.steps[0].sets.first { it.setIndex == 2 && it.side == "L" }
        assertEquals("Round 2 should wait for Right before bumping", startW, round2LBeforeR.weightKg, 0.01)

        // Now Right also crushes (+5 reps over repMax) -> Round 2 L & R jump proportionally (more than +1 dial step!)
        val (afterRight, loggedR) = PlannerEngine.recordLiftSetAndAdapt(afterLeft, repMax + 5)
        assertEquals("R", loggedR?.side)
        val round2L = afterRight.steps[0].sets.first { it.setIndex == 2 && it.side == "L" }
        val round2R = afterRight.steps[0].sets.first { it.setIndex == 2 && it.side == "R" }
        val oneStep = ScienceEngine.nudgeWeightKg(rotary, startW, +1)
        assertEquals("Round 2 L and R should match weight", round2L.weightKg, round2R.weightKg, 0.01)
        assertTrue("Beating repMax by 5+ reps should jump beyond a single +1.1 kg dial step ($oneStep -> ${round2L.weightKg})", round2L.weightKg > oneStep + 0.5)

        // 4. Finalizing with an L/R gap (L hits repMax, R falls short) must NOT trigger step_up and formats L/R summary
        val asymStep = WorkoutStep(
            stationId = rotary.id,
            stationName = rotary.name,
            type = "lift",
            done = true,
            sets = listOf(
                LiftSet(kind = "work", side = "L", setIndex = 1, targetReps = 11, repMin = 10, repMax = 12, weightKg = 27.0, done = true, actualReps = 13),
                LiftSet(kind = "work", side = "R", setIndex = 1, targetReps = 11, repMin = 10, repMax = 12, weightKg = 27.0, done = true, actualReps = 10),
                LiftSet(kind = "work", side = "L", setIndex = 2, targetReps = 11, repMin = 10, repMax = 12, weightKg = 27.0, done = true, actualReps = 12),
                LiftSet(kind = "work", side = "R", setIndex = 2, targetReps = 11, repMin = 10, repMax = 12, weightKg = 27.0, done = true, actualReps = 10),
            ),
        )
        val stAsym = WeightsState(
            athlete = athlete,
            activeSession = baseSess.copy(steps = listOf(asymStep)),
        )
        val finalized = PlannerEngine.finalizeSessionToPlan(stAsym, nowMs = now)
        assertEquals("Should hold when weaker side didn't hit repMax", "hold", finalized.athlete.lifts[rotary.id]?.progressionState)
        val hl = finalized.history.first().highlights.first().summary
        assertTrue("Expected L/R paired highlight with gap note, got '$hl'", hl.contains("13/10") && hl.contains("L/R") && hl.contains("L/R gap"))

        // 5. Bilateral proportional overload: 1 rep over = +1 step; 6 reps over = larger Epley jump capped at +30%
        val chest = FloorCatalog.getMachineById("m_chest_press")!!
        val chestStep = WorkoutStep(
            stationId = chest.id,
            stationName = chest.name,
            type = "lift",
            sets = listOf(
                LiftSet(kind = "work", setIndex = 1, targetReps = 9, repMin = 8, repMax = 10, weightKg = 41.0, rir = 2),
                LiftSet(kind = "work", setIndex = 2, targetReps = 9, repMin = 8, repMax = 10, weightKg = 41.0, rir = 2),
            ),
        )
        val chestSess = baseSess.copy(steps = listOf(chestStep))
        val (mild, _) = PlannerEngine.recordLiftSetAndAdapt(chestSess, 11) // +1 over
        assertEquals("1 rep over should bump exactly +1 dial step", ScienceEngine.nudgeWeightKg(chest, 41.0, +1), mild.steps[0].sets[1].weightKg, 0.01)

        val (crushed, _) = PlannerEngine.recordLiftSetAndAdapt(chestSess, 16) // +6 over
        val jumpedW = crushed.steps[0].sets[1].weightKg
        assertTrue("6 reps over on 41 kg should jump meaningfully (~48–50 kg, got $jumpedW)", jumpedW in 46.0..53.5)

        val (extreme, _) = PlannerEngine.recordLiftSetAndAdapt(chestSess, 35) // +25 over -> capped at +30% (<= 54 kg)
        val cappedW = extreme.steps[0].sets[1].weightKg
        assertTrue("Extreme overage must be safely capped around +30% (<= 54.5 kg, got $cappedW)", cappedW <= 54.5)
    }

    @Test
    fun testDynamicSplitNameReflectsActualCardioAndHealthConnectType() {
        val now = 1_797_500_000_000L
        val freshAthlete = AthleteProfile(
            onboarded = true,
            goals = listOf("max_strength"),
            focusAreas = listOf("pull", "core"),
            targetMinutes = 60,
            sleepHours = 8.0,
            todayHrv = 35.0,
            baselineHrv = 32.0,
            todayRhr = 68,
            baselineRhr = 70,
            mesocycle = MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
        )

        // 1. Fresh power_vo2 has real VO2max intervals -> title includes VO2max
        val freshSess = PlannerEngine.createDynamicSession(WeightsState(athlete = freshAthlete), requestedSplitId = "power_vo2", nowMs = now)
        assertEquals("Force Compounds & VO₂max", freshSess.splitName)
        assertTrue(freshSess.steps.any { it.type == "cardio" && it.cardioMode == "vo2_4x3" })

        // 2. Deload week auto-downgrades VO2max -> Zone 2, renames title, and explains why in adaptations
        val deloadAthlete = freshAthlete.copy(mesocycle = MesocycleState(week = 4, sessionInWeek = 1, totalCompleted = 9))
        val deloadSess = PlannerEngine.createDynamicSession(WeightsState(athlete = deloadAthlete), requestedSplitId = "power_vo2", nowMs = now)
        assertEquals("Force Compounds & Zone 2", deloadSess.splitName)
        assertTrue(deloadSess.steps.any { it.type == "cardio" && it.cardioMode == "zone2" })
        assertTrue("Expected deload downgrade adaptation note, got ${deloadSess.adaptations}", deloadSess.adaptations.any { it.contains("Deload week") })

        // 3. Recover/Fatigued readiness auto-downgrades VO2max -> Zone 2 with explicit note
        val fatiguedAthlete = freshAthlete.copy(
            sleepHours = 4.2,
            sleepAvg7d = 4.5,
            todayHrv = 12.0,
            baselineHrv = 32.0,
            baselineHrvSd = 3.0,
            todayRhr = 82,
            baselineRhr = 68,
        )
        val fatiguedSess = PlannerEngine.createDynamicSession(WeightsState(athlete = fatiguedAthlete), requestedSplitId = "power_vo2", nowMs = now)
        assertEquals("Force Compounds & Zone 2", fatiguedSess.splitName)
        assertTrue(
            "Expected readiness downgrade adaptation note, got ${fatiguedSess.adaptations}",
            fatiguedSess.adaptations.any { it.contains("VO₂max → Zone 2") && it.contains("readiness") },
        )

        // 4. Skip cardio -> title strips cardio suffix completely
        val noCardioSess = PlannerEngine.createDynamicSession(
            WeightsState(athlete = freshAthlete),
            requestedSplitId = "power_vo2",
            nowMs = now,
            tweaks = com.tsuro.weights.model.SessionTweaks(skipCardio = true),
        )
        assertEquals("Force Compounds", noCardioSess.splitName)

        // 5. Finalizing a planned power_vo2 where the athlete skipped the VO2max step saves as "Force Compounds" (Strength, NOT HIIT)
        val liftsDoneCardioSkipped = freshSess.copy(
            steps = freshSess.steps.map { st ->
                if (st.type == "lift") {
                    st.copy(done = true, sets = st.sets.map { s -> s.copy(done = true, actualReps = s.targetReps) })
                } else {
                    st.copy(done = false)
                }
            },
        )
        val savedNoVo2 = PlannerEngine.finalizeSessionToPlan(
            WeightsState(athlete = freshAthlete, activeSession = liftsDoneCardioSkipped),
            nowMs = now,
        )
        val entryNoVo2 = savedNoVo2.history.first()
        assertEquals("Force Compounds", entryNoVo2.splitName)
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
            HealthConnectManager.mapWeightsWorkoutToExerciseType(entryNoVo2),
        )

        // 6. Finalizing when the VO2max step WAS completed keeps VO2max and maps to HIIT
        val allDone = freshSess.copy(
            steps = freshSess.steps.map { st ->
                if (st.type == "lift") {
                    st.copy(done = true, sets = st.sets.map { s -> s.copy(done = true, actualReps = s.targetReps) })
                } else {
                    st.copy(done = true)
                }
            },
        )
        val savedWithVo2 = PlannerEngine.finalizeSessionToPlan(
            WeightsState(athlete = freshAthlete, activeSession = allDone),
            nowMs = now,
        )
        val entryWithVo2 = savedWithVo2.history.first()
        assertEquals("Force Compounds & VO₂max", entryWithVo2.splitName)
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
            HealthConnectManager.mapWeightsWorkoutToExerciseType(entryWithVo2),
        )
    }

    @Test
    fun testExtraQueueNeverDuplicatesMovementPatterns() {
        val now = 1_797_600_000_000L
        val climberAthlete = AthleteProfile(
            onboarded = true,
            goals = listOf("max_strength"),
            focusAreas = listOf("pull", "core"),
            climberMode = true,
            targetMinutes = 75, // Plenty of spare budget to trigger extraQueue expansion
            sleepHours = 8.0,
            mesocycle = MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
        )
        for (splitId in listOf("finger_safe_lower", "lower_a", "lower_b", "upper_push_pull", "power_vo2")) {
            val sess = PlannerEngine.createDynamicSession(
                WeightsState(athlete = climberAthlete),
                requestedSplitId = splitId,
                nowMs = now,
            )
            val liftMachines = sess.steps
                .filter { it.type == "lift" }
                .mapNotNull { FloorCatalog.getMachineById(it.stationId) }
            val squats = liftMachines.filter { it.movement == "squat" }
            assertTrue(
                "Split $splitId should never auto-schedule multiple squat/leg-press stations, got ${squats.map { it.id }}",
                squats.size <= 1,
            )
            val horizPush = liftMachines.filter { it.movement == "horiz_push" }
            assertTrue(
                "Split $splitId should never auto-schedule multiple horiz_push stations, got ${horizPush.map { it.id }}",
                horizPush.size <= 1,
            )
            val vertPull = liftMachines.filter { it.movement == "vert_pull" }
            assertTrue(
                "Split $splitId should never auto-schedule multiple vert_pull stations, got ${vertPull.map { it.id }}",
                vertPull.size <= 1,
            )
        }

        // Photo-verified South Window #2 = GHD (MG-A96), NW corner = 45° Back Extension (MG-A52); no phantom MG-405
        assertEquals(null, FloorCatalog.getMachineById("m_rev_hyper"))
        val ghd = FloorCatalog.getMachineById("m_ghd")!!
        assertEquals("MG-A96", ghd.matrixCode)
        assertEquals(5.5, ghd.pos.x, 0.01)
        assertEquals(16.2, ghd.pos.y, 0.01)
        val backExt45 = FloorCatalog.getMachineById("m_back_ext_45")!!
        assertEquals("MG-A52", backExt45.matrixCode)
        assertEquals(1.95, backExt45.pos.x, 0.01)

        // Legacy active sessions with undone m_rev_hyper auto-heal to m_back_ext_45
        val legacySess = com.tsuro.weights.model.WorkoutSession(
            id = "sess_legacy_rev",
            phase = "briefing",
            steps = listOf(
                WorkoutStep(
                    stationId = "m_rev_hyper",
                    stationName = "Reverse Back Extension",
                    type = "lift",
                    sets = listOf(LiftSet(kind = "work", setIndex = 1, weightKg = 5.0)),
                ),
            ),
        )
        val healed = ScienceEngine.resnapStateToCatalog(WeightsState(activeSession = legacySess))
        val healedStep = healed.activeSession!!.steps.first()
        assertEquals("m_back_ext_45", healedStep.stationId)
        assertEquals("45° Back Extension", healedStep.stationName)
        assertEquals(0.0, healedStep.sets.first().weightKg, 0.01)

        // GHD (MG-A96) & 45° Back Extension (MG-A52) support bodyweight (0 kg) + single Olympic plates only (no 7.5/12.5/17.5 kg)
        assertEquals("plate_held", ghd.loadType)
        assertEquals("plate_held", backExt45.loadType)
        assertTrue(ScienceEngine.canUseZeroPlates(ghd))
        assertEquals(listOf(0.0, 2.5, 5.0, 10.0, 15.0, 20.0), ScienceEngine.getMachineLoadLadder(ghd).map { it.kg })
        assertEquals(listOf(0.0, 2.5, 5.0, 10.0, 15.0, 20.0), ScienceEngine.getMachineLoadLadder(backExt45).map { it.kg })
        assertEquals(0.0, ScienceEngine.nudgeWeightKg(ghd, 2.5, -1), 0.01)
        assertEquals(2.5, ScienceEngine.nudgeWeightKg(ghd, 0.0, +1), 0.01)
        assertEquals(10.0, ScienceEngine.nudgeWeightKg(backExt45, 5.0, +1), 0.01)
        assertEquals(15.0, ScienceEngine.nudgeWeightKg(backExt45, 10.0, +1), 0.01)
        assertEquals(5.0, ScienceEngine.snapMachineLoadKg(backExt45, 7.5), 0.01)
        assertEquals(32.0, ScienceEngine.totalMechanicalKg(ghd, 0.0), 0.01)
        assertEquals(42.0, ScienceEngine.totalMechanicalKg(ghd, 10.0), 0.01)
        assertEquals(10.0, ScienceEngine.displayedFromTotalKg(ghd, 42.0), 0.01)
        assertEquals("Bodyweight", ScienceEngine.formatSetLoadDisplay(ghd, 0.0))
        assertEquals("+10 kg", ScienceEngine.formatSetLoadDisplay(ghd, 10.0))
        assertTrue(ScienceEngine.describeMachineSetupLoad(ghd, 0.0).contains("Bodyweight"))
        assertTrue(ScienceEngine.describeMachineSetupLoad(backExt45, 10.0).contains("single 10 kg plate"))
    }

    @Test
    fun testPlateChangeEffortWarmupsSoloAndPartnerMode() {
        val now = 1_797_400_000_000L
        val smithIncline = FloorCatalog.getMachineById("m_smith_incline")!!
        val bbBench = FloorCatalog.getMachineById("m_bb_bench")!!
        val bbSquat = FloorCatalog.getMachineById("m_bb_squat")!!
        val readiness = ScienceEngine.evaluateReadiness(AthleteProfile(onboarded = true, sleepHours = 7.5), now)
        val mesoW2 = ScienceEngine.getMesocyclePhase(
            AthleteProfile(onboarded = true, goals = listOf("max_strength"), mesocycle = com.tsuro.weights.model.MesocycleState(week = 2)),
        )

        // 1. Smith Incline @ 5, 7.5, or 10 kg/side should warm up at 0 kg/side (empty bar), NOT fussy 2.5 kg/side plates
        for (workSide in listOf(5.0, 7.5, 10.0)) {
            val wu = ScienceEngine.choosePlateFriendlyWarmupKg(smithIncline, workSide, targetFraction = 0.58, partnerMode = false)
            assertEquals("Smith Incline @ $workSide kg/side should warm up with empty bar (0 kg/side)", 0.0, wu, 0.01)
        }
        val smithAthlete = AthleteProfile(
            onboarded = true,
            goals = listOf("max_strength"),
            sleepHours = 7.5,
            mesocycle = com.tsuro.weights.model.MesocycleState(week = 2),
            lifts = mapOf(
                "m_smith_incline" to LiftRecord(
                    e1rm = ScienceEngine.estimate1RM(ScienceEngine.totalMechanicalKg(smithIncline, 7.5), 10, 2),
                    tareKg = smithIncline.tareKg,
                    lastWeight = 7.5,
                    lastWorkingKg = 7.5,
                    lastRepMax = 10,
                    calibrated = true,
                    lastAt = now - 2 * 86_400_000L,
                ),
            ),
        )
        val smithStep = PlannerEngine.buildLiftStepForMachine(smithIncline, smithAthlete, mesoW2, readiness, partnerMode = false)
        val smithWarmups = smithStep.sets.filter { it.kind == "warmup" }
        assertEquals(1, smithWarmups.size)
        assertEquals("Smith Incline @ 7.5 kg/side should warm up at 0 kg/side", 0.0, smithWarmups.first().weightKg, 0.01)

        // 2. Barbell Bench @ 25 kg/side (20 + 5): solo gets a 2-step zero-strip ramp 0 -> 20 -> 25;
        //    Partner Mode collapses it to 1 clean empty-bar warm-up (0 -> 25) to avoid extra plate swaps between partners.
        val benchAthlete = AthleteProfile(
            onboarded = true,
            goals = listOf("max_strength"),
            sleepHours = 7.5,
            mesocycle = com.tsuro.weights.model.MesocycleState(week = 2),
            lifts = mapOf(
                "m_bb_bench" to LiftRecord(
                    e1rm = ScienceEngine.estimate1RM(ScienceEngine.totalMechanicalKg(bbBench, 25.0), 10, 2),
                    tareKg = bbBench.tareKg,
                    lastWeight = 25.0,
                    lastWorkingKg = 25.0,
                    lastRepMax = 10,
                    calibrated = true,
                    lastAt = now - 2 * 86_400_000L,
                ),
            ),
        )
        val benchSolo = PlannerEngine.buildLiftStepForMachine(bbBench, benchAthlete, mesoW2, readiness, partnerMode = false)
        val benchSoloWus = benchSolo.sets.filter { it.kind == "warmup" }
        assertEquals("Solo Bench @ 25 kg/side should use 2 zero-strip warm-ups", 2, benchSoloWus.size)
        assertEquals(0.0, benchSoloWus[0].weightKg, 0.01)
        assertEquals(20.0, benchSoloWus[1].weightKg, 0.01)

        val benchPartner = PlannerEngine.buildLiftStepForMachine(bbBench, benchAthlete, mesoW2, readiness, partnerMode = true)
        val benchPartnerWus = benchPartner.sets.filter { it.kind == "warmup" }
        assertEquals("Partner Mode Bench @ 25 kg/side should collapse to 1 low-effort warm-up", 1, benchPartnerWus.size)
        assertEquals(0.0, benchPartnerWus[0].weightKg, 0.01)

        // 3. Heavy Barbell Squat @ 50 kg/side (120 kg total, plates 20+20+10) keeps 2 zero-strip warm-ups (20 -> 40) even in Partner Mode
        val squatAthlete = AthleteProfile(
            onboarded = true,
            goals = listOf("max_strength"),
            sleepHours = 7.5,
            mesocycle = com.tsuro.weights.model.MesocycleState(week = 2),
            lifts = mapOf(
                "m_bb_squat" to LiftRecord(
                    e1rm = ScienceEngine.estimate1RM(ScienceEngine.totalMechanicalKg(bbSquat, 50.0), 10, 2),
                    tareKg = bbSquat.tareKg,
                    lastWeight = 50.0,
                    lastWorkingKg = 50.0,
                    lastRepMax = 10,
                    calibrated = true,
                    lastAt = now - 2 * 86_400_000L,
                ),
            ),
        )
        val squatPartner = PlannerEngine.buildLiftStepForMachine(bbSquat, squatAthlete, mesoW2, readiness, partnerMode = true)
        val squatPartnerWus = squatPartner.sets.filter { it.kind == "warmup" }
        assertEquals("Heavy Squat (120 kg total) keeps 2 zero-strip warm-ups in Partner Mode", 2, squatPartnerWus.size)
        assertEquals(20.0, squatPartnerWus[0].weightKg, 0.01)
        assertEquals(40.0, squatPartnerWus[1].weightKg, 0.01)
    }

    @Test
    fun testPartnerSyncPlanRevisionNoFalseNagsAndAutoApply() {
        val now = 1_797_500_000_000L
        val client = GoogleCloudSyncClient()
        val friend = com.tsuro.weights.model.FriendEntry(
            id = "fr_test",
            name = "Yoshimi",
            email = "y@example.com",
            pairSecret = "SECRET123456",
        )
        val mySteps = listOf(
            WorkoutStep(
                id = "s1",
                type = "lift",
                stationId = "m_lat_pull",
                stationName = "Lat Pulldown",
                done = true,
                sets = listOf(
                    LiftSet(kind = "work", setIndex = 1, done = true, actualReps = 8, weightKg = 60.0),
                    LiftSet(kind = "work", setIndex = 2, done = true, actualReps = 8, weightKg = 60.0),
                ),
            ),
            WorkoutStep(
                id = "s2",
                type = "lift",
                stationId = "m_chest_press",
                stationName = "Chest Press",
                done = false,
                sets = listOf(
                    LiftSet(kind = "work", setIndex = 1, done = false, weightKg = 40.0),
                    LiftSet(kind = "work", setIndex = 2, done = false, weightKg = 40.0),
                ),
            ),
            WorkoutStep(
                id = "s3",
                type = "lift",
                stationId = "m_low_row",
                stationName = "Low Row",
                done = false,
                sets = listOf(
                    LiftSet(kind = "work", setIndex = 1, done = false, weightKg = 45.0),
                    LiftSet(kind = "work", setIndex = 2, done = false, weightKg = 45.0),
                ),
            ),
        )
        val mySess = com.tsuro.weights.model.WorkoutSession(
            id = "sess_partner_test",
            phase = "active",
            currentStepIndex = 1,
            steps = mySteps,
            planRevision = 1000L,
            planChangeOrigin = "dev_me",
            planChangeNote = "",
        )
        val partnerState = WeightsState(
            updatedAt = now + 99_999L, // updatedAt changes on every set logged, must NOT leak into planVersion
            athlete = AthleteProfile(onboarded = true, name = "Yoshimi"),
            partner = com.tsuro.weights.model.PartnerProfile(enabled = true, name = "Stephen", pairSecret = "SECRET123456"),
            partnerSync = com.tsuro.weights.model.PartnerSyncMeta(deviceId = "dev_partner"),
            activeSession = mySess.copy(
                currentStepIndex = 2, // Partner moved ahead to Low Row!
                planRevision = 1000L,
                planChangeOrigin = "dev_me",
            ),
        )

        // 1. encodePartnerSnapshotJson uses planRevision (1000L), NOT updatedAt, and parses back cleanly
        val json = client.encodePartnerSnapshotJson(partnerState, nowMs = now)
        val snapAhead = client.parsePartnerSnapshotJson(json, friend, localDeviceId = "dev_me")!!
        assertEquals(1000L, snapAhead.planVersion)
        assertEquals("m_low_row", snapAhead.stationId)
        assertFalse(
            "Partner simply advancing to the next station must NOT trigger Match nag",
            PlannerEngine.hasPartnerPlanDiverged(mySess, snapAhead, syncedPlanVersion = 1000L),
        )
        assertFalse(
            "Same planRevision must NOT trigger auto-apply",
            PlannerEngine.canAutoApplyPartnerPlan(mySess, snapAhead, localDeviceId = "dev_me", syncedPlanVersion = 1000L),
        )

        // 2. Partner finishes workout -> phaseOverride = "finished" never triggers Match nag
        val finishedJson = client.encodePartnerSnapshotJson(partnerState, nowMs = now, phaseOverride = "finished")
        val snapFinished = client.parsePartnerSnapshotJson(finishedJson, friend, localDeviceId = "dev_me")!!
        assertEquals("finished", snapFinished.phase)
        assertFalse(
            "Finished partner must never trigger Match nag",
            PlannerEngine.hasPartnerPlanDiverged(mySess, snapFinished, syncedPlanVersion = 0L),
        )

        // 3. Partner opens tomorrow's briefing while we are still active -> never triggers Match nag
        val snapNextDayBriefing = snapAhead.copy(
            phase = "briefing",
            planVersion = 2000L,
            planOrigin = "dev_partner",
            planStationIds = listOf("m_leg_press", "m_leg_curl"),
        )
        assertFalse(
            "Partner's next-day briefing while we are mid-workout must never trigger Match nag",
            PlannerEngine.hasPartnerPlanDiverged(mySess, snapNextDayBriefing, syncedPlanVersion = 1000L),
        )

        // 4. Partner explicitly swaps Low Row -> Pull-Up with "Change for both" ON -> auto-applies cleanly,
        //    and echoing back with same planVersion + planOrigin never ping-pongs!
        val snapSharedSwap = snapAhead.copy(
            phase = "active",
            planVersion = 2000L,
            planOrigin = "dev_partner",
            planChangeNote = "Swapped Low Row → Pull-Up",
            planStationIds = listOf("m_lat_pull", "m_chest_press", "m_pullup"),
            planSetCounts = mapOf("m_lat_pull" to 2, "m_chest_press" to 2, "m_pullup" to 2),
        )
        assertTrue(
            "New explicit shared edit from partner should auto-apply",
            PlannerEngine.canAutoApplyPartnerPlan(mySess, snapSharedSwap, localDeviceId = "dev_me", syncedPlanVersion = 1000L),
        )
        assertFalse(
            "Echoed edit carrying our own deviceId as planOrigin must NEVER ping-pong",
            PlannerEngine.canAutoApplyPartnerPlan(mySess, snapSharedSwap.copy(planOrigin = "dev_me"), localDeviceId = "dev_me", syncedPlanVersion = 1000L),
        )
        val autoApplied = PlannerEngine.buildSyncedPartnerSession(
            state = WeightsState(
                athlete = AthleteProfile(onboarded = true, name = "Stephen"),
                activeSession = mySess,
            ),
            partnerName = snapSharedSwap.friendName,
            pairSecret = snapSharedSwap.pairSecret,
            partnerSplitId = snapSharedSwap.splitId,
            partnerSplitName = snapSharedSwap.splitName,
            partnerStationIds = snapSharedSwap.planStationIds,
            partnerSetCounts = snapSharedSwap.planSetCounts,
            partnerPlanVersion = snapSharedSwap.planVersion,
            partnerPlanOrigin = snapSharedSwap.planOrigin,
            partnerPlanChangeNote = snapSharedSwap.planChangeNote,
            nowMs = now,
        )
        assertEquals(2000L, autoApplied.planRevision)
        assertEquals("dev_partner", autoApplied.planChangeOrigin)
        assertTrue("Already-done step (Lat Pulldown) must stay done", autoApplied.steps[0].done)
        assertEquals("m_pullup", autoApplied.steps[2].stationId)
        assertFalse(
            "After auto-applying, divergence must be false immediately",
            PlannerEngine.hasPartnerPlanDiverged(autoApplied, snapSharedSwap, syncedPlanVersion = 2000L),
        )
    }

    @Test
    fun testSingleSidePlateLoadingOnGuidedRailMachines() {
        val now = 1_797_600_000_000L
        val smith = FloorCatalog.getMachineById("m_smith_incline")!!
        val sled = FloorCatalog.getMachineById("m_leg_press")!!
        val perfectSquat = FloorCatalog.getMachineById("m_perfect_squat")!!
        val plChest = FloorCatalog.getMachineById("m_vert_chest_press")!!
        val bbBench = FloorCatalog.getMachineById("m_bb_bench")!!
        val bbSquat = FloorCatalog.getMachineById("m_bb_squat")!!

        // 1. Only fixed-rail guided carriages enable single-side plates; free barbells & independent-arm machines stay symmetric
        assertTrue(smith.allowSingleSidePlate)
        assertTrue(sled.allowSingleSidePlate)
        assertTrue(perfectSquat.allowSingleSidePlate)
        assertFalse("Independent-arm PL Chest Press must NOT allow asymmetric loading", plChest.allowSingleSidePlate)
        assertFalse("Free Barbell Bench must NOT allow asymmetric loading", bbBench.allowSingleSidePlate)
        assertFalse("Free Barbell Squat must NOT allow asymmetric loading", bbSquat.allowSingleSidePlate)

        // 2. Ladder on Smith: 0, 1.25, 2.5, 3.75, 5.0, 6.25, 7.5, 10.0, 12.5 ... (warm-up mainPinOnly stays symmetric)
        val smithLadder = ScienceEngine.getMachineLoadLadder(smith).take(9).map { it.kg }
        assertEquals(listOf(0.0, 1.25, 2.5, 3.75, 5.0, 6.25, 7.5, 10.0, 12.5), smithLadder)
        val smithWarmupLadder = ScienceEngine.getMachineLoadLadder(smith, mainPinOnly = true).take(5).map { it.kg }
        assertEquals(listOf(0.0, 2.5, 5.0, 7.5, 10.0), smithWarmupLadder)

        // 3. Clear, unambiguous display & setup banner text (never confusing "1.25 kg/side")
        assertEquals("2.5 kg (1 side)", ScienceEngine.formatSetLoadDisplay(smith, 1.25))
        assertEquals("2.5/side + 1×2.5", ScienceEngine.formatSetLoadDisplay(smith, 3.75))
        assertEquals("5/side + 1×2.5", ScienceEngine.formatSetLoadDisplay(smith, 6.25))
        assertEquals("7.5 kg/side", ScienceEngine.formatSetLoadDisplay(smith, 7.5))
        assertEquals("One side only: 2.5 kg · (13.8 kg total)", ScienceEngine.describeMachineSetupLoad(smith, 1.25))
        assertEquals("Each side: 2.5 kg + one extra 2.5 kg · (18.8 kg total)", ScienceEngine.describeMachineSetupLoad(smith, 3.75))
        assertEquals(13.8, ScienceEngine.totalMechanicalKg(smith, 1.25), 0.01)

        // 4. Empty-bar Smith progression (0 kg step_up) progresses cleanly to a single 2.5 kg plate on one side (1.25 effective)
        val athlete = AthleteProfile(
            onboarded = true,
            goals = listOf("hypertrophy"),
            sleepHours = 7.5,
            mesocycle = com.tsuro.weights.model.MesocycleState(week = 2),
            lifts = mapOf(
                "m_smith_incline" to LiftRecord(
                    e1rm = ScienceEngine.estimate1RM(11.3, 12, 2),
                    tareKg = 11.3,
                    lastWeight = 0.0,
                    lastWorkingKg = 0.0,
                    lastRepMax = 12,
                    progressionState = "step_up",
                    calibrated = true,
                    lastReps = listOf(12, 12, 12),
                    lastAt = now - 2 * 86_400_000L,
                ),
            ),
        )
        val meso = ScienceEngine.getMesocyclePhase(athlete)
        val readiness = ScienceEngine.evaluateReadiness(athlete, now)
        val nextStep = PlannerEngine.buildLiftStepForMachine(smith, athlete, meso, readiness)
        val workSet = nextStep.sets.first { it.kind == "work" }
        assertEquals("Crushing empty Smith bar should progress to single 2.5 kg plate on one side (1.25)", 1.25, workSet.weightKg, 0.01)
        assertTrue("Rationale should show +1 step", nextStep.rationale.contains("+1 step"))
    }

    @Test
    fun testProgressAnalyticsVo2MaxAndAiPlanProposals() {
        val zone = java.time.ZoneId.of("UTC")
        // Friday Dec 25, 2026 12:00 UTC
        val now = java.time.ZonedDateTime.of(2026, 12, 25, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val day = 86_400_000L

        val state = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                name = "Stephen",
                age = 38,
                bodyweightKg = 70.0,
                daysPerWeek = 3,
                targetMinutes = 60,
                goals = listOf("max_strength"),
                focusAreas = listOf("pull", "core"),
                cardioGoal = "minimal",
                baselineRhr = 73,
                todayRhr = 70,
                maxHr = 181,
                sleepAvg7d = 5.7,
                rhrHistory = listOf(
                    com.tsuro.weights.model.MetricTrendPoint(date = now - 14 * day, value = 74.0, source = "hc"),
                    com.tsuro.weights.model.MetricTrendPoint(date = now - 7 * day, value = 72.0, source = "hc"),
                    com.tsuro.weights.model.MetricTrendPoint(date = now, value = 70.0, source = "hc"),
                ),
                lifts = mapOf(
                    "m_lat_pull" to LiftRecord(
                        e1rm = 80.0,
                        lastWorkingKg = 63.0,
                        progressionState = "hold",
                        calibrated = true,
                        lastAt = now - 2 * day,
                        history = listOf(
                            com.tsuro.weights.model.LiftHistoryPoint(date = now - 21 * day, e1rm = 60.0, weightKg = 45.0),
                            com.tsuro.weights.model.LiftHistoryPoint(date = now - 10 * day, e1rm = 72.0, weightKg = 55.0),
                            com.tsuro.weights.model.LiftHistoryPoint(date = now - 2 * day, e1rm = 80.0, weightKg = 63.0),
                        ),
                    ),
                    // Includes corrupted legacy pre-tare point (14.2 < 75.7 tareKg) which must be sanitized out!
                    "m_leg_press" to LiftRecord(
                        e1rm = 155.0,
                        tareKg = 75.7,
                        lastWorkingKg = 17.5,
                        progressionState = "step_up",
                        calibrated = true,
                        lastAt = now - 3 * day,
                        history = listOf(
                            com.tsuro.weights.model.LiftHistoryPoint(date = now - 28 * day, e1rm = 14.2, weightKg = 10.0),
                            com.tsuro.weights.model.LiftHistoryPoint(date = now - 14 * day, e1rm = 149.7, weightKg = 15.0),
                            com.tsuro.weights.model.LiftHistoryPoint(date = now - 3 * day, e1rm = 155.0, weightKg = 17.5),
                        ),
                    ),
                ),
                fingerTraining = com.tsuro.weights.model.FingerTrainingState(
                    recentLogs = listOf(
                        com.tsuro.weights.model.HangboardLog(id = "h1", date = now - 10 * day, peak2HandKg = 38.0, meanWorkKg = 33.0),
                        com.tsuro.weights.model.HangboardLog(id = "h2", date = now - 2 * day, peak2HandKg = 42.0, meanWorkKg = 35.0),
                    ),
                ),
            ),
            history = listOf(
                com.tsuro.weights.model.WorkoutHistoryEntry(id = "w1", date = now - 1 * day, splitName = "Upper Pull & Push", durationMin = 55, totalSets = 14, cardioMin = 10),
                com.tsuro.weights.model.WorkoutHistoryEntry(id = "w2", date = now - 3 * day, splitName = "Lower Body", durationMin = 45, totalSets = 10, cardioMin = 0),
                com.tsuro.weights.model.WorkoutHistoryEntry(id = "w3", date = now - 8 * day, splitName = "Full Body + VO₂max", durationMin = 60, totalSets = 14, cardioMin = 15),
                com.tsuro.weights.model.WorkoutHistoryEntry(id = "f1", date = now - 2 * day, isFingerSession = true, splitName = "Tendon 5.5m", durationMin = 6, totalSets = 11),
            ),
        )

        val snap = com.tsuro.weights.domain.ProgressAnalytics.computeSnapshot(state, nowMs = now, zone = zone)

        // 1. Gym weekly frequency buckets (8 weeks, Mon-Sun) — strictly excludes finger/tendon hangs!
        assertEquals(8, snap.frequency.weeks.size)
        assertEquals(2, snap.frequency.thisWeekLifts) // Dec 22 & Dec 24 fall in current Mon Dec 21–Sun Dec 27 week (NOT f1!)
        assertEquals(3, snap.frequency.totalLiftSessions)
        assertEquals(2, snap.frequency.activeWeekStreak)

        // 2. Gym area strength & legacy pre-tare point sanitization (no Beastmaker mixed into gym areas!)
        val pullArea = snap.areas.first { it.areaId == "pull" }
        assertEquals(1, pullArea.lifts.size)
        assertEquals(33.3, pullArea.lifts.first().deltaPct, 0.2) // 60 -> 80 = +33.3%

        val legsArea = snap.areas.first { it.areaId == "legs" }
        val legPressSeries = legsArea.lifts.first { it.stationId == "m_leg_press" }
        assertEquals("Legacy pre-tare 14.2 point must be filtered out", 2, legPressSeries.points.size)
        assertEquals(149.7, legPressSeries.firstValue, 0.1)
        assertTrue("Sanitized Leg Press deltaPct should be realistic (~3.5%), got ${legPressSeries.deltaPct}", legPressSeries.deltaPct in 2.0..6.0)

        val coreArea = snap.areas.first { it.areaId == "core" }
        assertFalse("Finger hangs must NOT be mixed into gym Core or All strength areas", coreArea.lifts.any { it.stationId == "m_beastmaker_2h" })

        // 2b. Dedicated Finger & Tendon tracker captures recentLogs + legacy isFingerSession entries separately
        assertEquals(8, snap.finger.weeks.size)
        assertEquals(3, snap.finger.recentLogs.size) // h1, h2, and legacy f1 unified
        assertEquals(2, snap.finger.thisWeekSessions) // h2 + f1 in current week
        assertEquals(2, snap.finger.peakForcePoints.size)
        assertEquals(4.0, snap.finger.deltaPeakKg ?: 0.0, 0.1) // 38 -> 42 kg

        // 2c. Finalizing a new Beastmaker session must NOT increment gym history
        val (_, hbPlan) = HangboardEngine.buildHangboardPlan(state.athlete, "submax_daily")
        val afterHb = HangboardEngine.finalizeHangboardWorkout(
            state = state,
            protocolId = "submax_daily",
            completedSteps = hbPlan.map { it.copy(done = true, peakKg = 40.0, meanKg = 34.0) },
            nowMs = now,
        )
        assertEquals("Saving hangboard session must NOT add to gym history", state.history.size, afterHb.history.size)
        assertEquals("Saving hangboard session adds to fingerTraining.recentLogs", state.athlete.fingerTraining.recentLogs.size + 1, afterHb.athlete.fingerTraining.recentLogs.size)

        // 3. VO2max falls back cleanly to Uth-Sorensen RHR/MaxHR estimate & builds trend from rhrHistory
        assertEquals("rhr", snap.vo2.sourceCode)
        assertEquals(39.6, snap.vo2.headlineVo2Max ?: 0.0, 0.2) // 15.3 * 181 / 70 = 39.56
        assertEquals(3, snap.vo2.trendPoints.size)
        assertTrue("Lowering RHR from 74 -> 70 should show positive VO2max delta", (snap.vo2.deltaVo2 ?: 0.0) > 1.5)
        assertEquals(1, snap.vo2.vo2Sessions30d)
        assertEquals(25, snap.vo2.cardioMin30d)

        // 4. Gemini progress report JSON parsing & proposal application
        val fakeGeminiBody = """
            {
              "candidates": [{
                "content": {
                  "parts": [{
                    "text": "{\"headline\":\"Strong pulling progress; add cardio & balance legs\",\"grade\":\"A-\",\"summary\":\"Your pull e1RM rose 33%. Adding VO2max blocks will boost cardio fitness.\",\"wins\":[\"Lat pulldown +33%\"],\"watchouts\":[\"Cardio volume is low (25m in 30d)\"],\"proposals\":[{\"id\":\"p1\",\"title\":\"Enable VO2max Cardio\",\"reason\":\"Raises VO2max from 39.6\",\"category\":\"cardio\",\"diffLabel\":\"minimal -> cardio_health\",\"cardioGoal\":\"cardio_health\",\"daysPerWeek\":0,\"targetMinutes\":0,\"focusAreas\":[],\"goals\":[],\"addFavoriteStationIds\":[\"m_hip_thrust\"],\"removeFavoriteStationIds\":[],\"vo2TreadmillKmh\":11.5,\"zone2TreadmillKmh\":0,\"skipDeload\":false,\"triggerDeload\":false,\"todayAddStations\":[],\"todayRemoveStations\":[]}]}"
                  }]
                }
              }]
            }
        """.trimIndent()
        val parsed = com.tsuro.weights.data.GeminiCoachClient.parseProgressReportFromResponse(fakeGeminiBody, nowMs = now)
        assertTrue(parsed.fromGemini)
        assertEquals("A-", parsed.grade)
        assertEquals(1, parsed.proposals.size)
        assertEquals("cardio_health", parsed.proposals.first().cardioGoal)
        assertEquals(null, parsed.proposals.first().daysPerWeek) // sentinel 0 cleaned to null
        assertEquals(11.5, parsed.proposals.first().vo2TreadmillKmh ?: 0.0, 0.01)

        // Applying the proposal updates AthleteProfile & rebuilds active briefing
        val withSession = state.copy(activeSession = PlannerEngine.createDynamicSession(state, nowMs = now))
        val (appliedState, notes) = com.tsuro.weights.domain.ProgressAnalytics.applyPlanProposals(withSession, parsed.proposals, nowMs = now)
        assertEquals("cardio_health", appliedState.athlete.cardioGoal)
        assertEquals(11.5, appliedState.athlete.vo2TreadmillKmh, 0.01)
        assertTrue("m_hip_thrust" in appliedState.athlete.favoriteStationIds)
        assertTrue(notes.isNotEmpty())
    }

    @Test
    fun geminiProgressThinkingCapsAndThoughtPartFilteringTest() {
        val client = com.tsuro.weights.data.GeminiCoachClient()

        // 1. Thinking caps tailored by model family and removable on fallback
        val body25 = client.buildProgressBody("gemini-2.5-pro", "DIGEST", withSchema = true, includeThinkingCap = true)
        assertTrue("gemini-2.5 models should cap thinkingBudget", body25.contains("\"thinkingBudget\":512"))
        assertTrue(body25.contains("\"maxOutputTokens\":4096"))

        val body3 = client.buildProgressBody("gemini-3.8-flash", "DIGEST", withSchema = true, includeThinkingCap = true)
        assertTrue("gemini-3 models should use low thinkingLevel", body3.contains("\"thinkingLevel\":\"low\""))

        val body20 = client.buildProgressBody("gemini-2.0-flash", "DIGEST", withSchema = true, includeThinkingCap = true)
        assertFalse("non-thinking models should omit thinkingConfig", body20.contains("thinkingConfig"))

        val bodyNoCap = client.buildProgressBody("gemini-2.5-pro", "DIGEST", withSchema = true, includeThinkingCap = false)
        assertFalse("fallback body must omit thinkingConfig", bodyNoCap.contains("thinkingConfig"))

        // 2. Thinking parts ("thought": true) with braces must NOT break JSON extraction
        val thinkingProgressResp = """
            {
              "candidates": [{
                "content": {
                  "parts": [
                    { "thought": true, "text": "Let me check {pull: +20%} before answering with JSON..." },
                    { "text": "{\"headline\":\"Consistent pull gains\",\"grade\":\"A\",\"summary\":\"Strong pull progression across 4 weeks.\",\"wins\":[\"Pull +20%\"],\"watchouts\":[\"Add cardio\"],\"proposals\":[{\"id\":\"p1\",\"title\":\"Add VO2\",\"reason\":\"Boost fitness\",\"category\":\"cardio\",\"diffLabel\":\"minimal -> cardio_health\",\"cardioGoal\":\"cardio_health\"}]}" }
                  ]
                }
              }]
            }
        """.trimIndent()
        val parsedReport = com.tsuro.weights.data.GeminiCoachClient.parseProgressReportFromResponse(thinkingProgressResp, nowMs = 1_797_000_000_000L)
        assertEquals("A", parsedReport.grade)
        assertEquals("Consistent pull gains", parsedReport.headline)
        assertEquals(1, parsedReport.proposals.size)
        assertEquals("cardio_health", parsedReport.proposals.first().cardioGoal)

        val thinkingTweakResp = """
            {
              "candidates": [{
                "content": {
                  "parts": [
                    { "thought": true, "text": "User wants {duration: 40} and feels tired." },
                    { "text": "{\"durationMin\":40,\"split\":\"unchanged\",\"tired\":\"on\",\"feelStrong\":\"unchanged\",\"skipCardio\":\"unchanged\",\"cardioMode\":\"unchanged\",\"loadStepDelta\":0,\"reply\":\"Shortened to 40 min.\"}" }
                  ]
                }
              }]
            }
        """.trimIndent()
        val parsedPlan = com.tsuro.weights.data.GeminiCoachClient.parsePlanFromResponse(thinkingTweakResp)
        assertEquals(40, parsedPlan.durationMin)
        assertEquals("on", parsedPlan.tired)

        // 3. Compact digest stays tight even with populated lifts so prompts stay fast
        val sampleState = WeightsState(
            athlete = AthleteProfile(
                name = "Stephen",
                daysPerWeek = 3,
                focusAreas = listOf("pull", "core"),
                lifts = mapOf(
                    "m_lat_pull" to LiftRecord(e1rm = 80.0, lastWorkingKg = 63.0, calibrated = true),
                    "m_low_row" to LiftRecord(e1rm = 61.5, lastWorkingKg = 45.0, calibrated = true),
                    "m_chest_press" to LiftRecord(e1rm = 52.6, lastWorkingKg = 40.5, calibrated = true),
                    "m_leg_press" to LiftRecord(e1rm = 150.0, tareKg = 75.7, lastWorkingKg = 15.0, calibrated = true),
                ),
            ),
        )
        val digest = com.tsuro.weights.domain.ProgressAnalytics.buildProgressAnalysisDigest(sampleState)
        assertTrue("Digest should stay compact (< 2500 chars), got ${digest.length}", digest.length < 2500)
        assertTrue(digest.contains("m_lat_pull"))
    }

    @Test
    fun driveLiveMirrorScopeAndSnapshotTest() {
        assertTrue(com.tsuro.weights.data.GoogleCloudSyncClient.CLOUD_SCOPES.contains("drive.appdata"))
        assertTrue(com.tsuro.weights.data.GoogleCloudSyncClient.CLOUD_SCOPES.contains("drive.file"))

        val oldTok = com.tsuro.weights.model.OAuthTokenState(
            accessToken = "tok1",
            scope = "openid email profile https://www.googleapis.com/auth/drive.appdata",
        )
        val newTok = com.tsuro.weights.model.OAuthTokenState(
            accessToken = "tok2",
            scope = com.tsuro.weights.data.GoogleCloudSyncClient.CLOUD_SCOPES,
        )
        assertFalse(com.tsuro.weights.data.GoogleCloudSyncClient.hasDriveFileScope(oldTok))
        assertTrue(com.tsuro.weights.data.GoogleCloudSyncClient.hasDriveFileScope(newTok))

        val now = 1_798_276_000_000L
        val base = WeightsState(
            cloudSync = com.tsuro.weights.model.CloudSyncState(
                auth = newTok,
                sub = "sub_123",
                email = "stephen@example.com",
                mirrorFolderId = "folder_abc",
                mirrorFileId = "file_xyz",
                mirrorLastSyncedAt = now - 60_000L,
            ),
            athlete = AthleteProfile(onboarded = true, name = "Stephen", daysPerWeek = 3),
            friends = listOf(com.tsuro.weights.model.FriendEntry(id = "f1", name = "Partner", pairSecret = "SUPER_SECRET_KEY")),
            history = listOf(
                com.tsuro.weights.model.WorkoutHistoryEntry(id = "w1", date = now - 86_400_000L, splitName = "Upper Pull, Push & Core", durationMin = 56, totalSets = 9),
                com.tsuro.weights.model.WorkoutHistoryEntry(id = "hist_seed_1", date = 0L, splitName = "Seed"),
            ),
        )
        val withSession = base.copy(activeSession = PlannerEngine.createDynamicSession(base, nowMs = now))
        val client = com.tsuro.weights.data.GoogleCloudSyncClient()
        val snap = client.buildDriveLiveSnapshot(withSession, nowMs = now)
        assertEquals(2, snap.schemaVersion)
        assertNotNull("Live mirror must include activeSession", snap.activeSession)
        assertEquals(1, snap.history.size) // seed excluded
        val encoded = com.tsuro.weights.model.WeightsJson.encodeToString(
            com.tsuro.weights.model.DriveLiveSnapshot.serializer(),
            snap,
        )
        assertFalse("Live mirror must not leak OAuth tokens", encoded.contains("tok2"))
        assertFalse("Live mirror must not leak partner invite secrets", encoded.contains("SUPER_SECRET_KEY"))

        // Same-account merge preserves mirror IDs; switching accounts resets them
        val mergedSame = client.mergeCloudAndLocalState(
            localState = withSession,
            cloudPayload = null,
            userProfile = com.tsuro.weights.data.GoogleUserProfile("sub_123", "stephen@example.com", "Stephen", ""),
        )
        assertEquals("folder_abc", mergedSame.cloudSync.mirrorFolderId)
        assertEquals("file_xyz", mergedSame.cloudSync.mirrorFileId)

        val mergedOther = client.mergeCloudAndLocalState(
            localState = withSession,
            cloudPayload = null,
            userProfile = com.tsuro.weights.data.GoogleUserProfile("sub_999", "other@example.com", "Other", ""),
        )
        assertEquals("", mergedOther.cloudSync.mirrorFolderId)
        assertEquals("", mergedOther.cloudSync.mirrorFileId)
    }

    @Test
    fun consecutiveDayOverlapGuardTest() {
        val now = 1_798_276_464_000L // Sat Dec 26 10:14 Zurich
        val yesterday = now - 23L * 3_600_000L // Fri Dec 25 ~11:14 (23h ago)
        val twoDaysAgo = now - 48L * 3_600_000L

        val upperLiftsYesterday = mapOf(
            "m_ultra_row" to LiftRecord(e1rm = 83.3, lastWorkingKg = 65.3, lastReps = listOf(9, 7, 7), calibrated = true, lastAt = yesterday),
            "m_ultra_lat" to LiftRecord(e1rm = 97.5, lastWorkingKg = 77.0, lastReps = listOf(7, 7, 6), calibrated = true, lastAt = yesterday),
            "m_smith_incline" to LiftRecord(e1rm = 44.8, tareKg = 11.3, lastWorkingKg = 12.5, lastReps = listOf(9, 5, 5), calibrated = true, lastAt = yesterday),
            "m_leg_press" to LiftRecord(e1rm = 180.9, tareKg = 75.7, lastWorkingKg = 30.0, lastReps = listOf(9, 8), calibrated = true, lastAt = now - 5L * 86_400_000L),
            "m_hip_thrust" to LiftRecord(e1rm = 89.2, lastWorkingKg = 65.3, lastReps = listOf(9, 9), calibrated = true, lastAt = now - 5L * 86_400_000L),
            "m_leg_curl" to LiftRecord(e1rm = 59.9, lastWorkingKg = 43.3, lastReps = listOf(8, 8), calibrated = true, lastAt = now - 6L * 86_400_000L),
            "m_shoulder_press" to LiftRecord(e1rm = 43.0, lastWorkingKg = 33.1, lastReps = listOf(7, 7, 7), calibrated = true, lastAt = now - 5L * 86_400_000L),
        )

        val baseAthlete = AthleteProfile(
            onboarded = true,
            name = "Stephen",
            daysPerWeek = 3,
            targetMinutes = 60,
            goal = "max_strength",
            goals = listOf("max_strength"),
            cardioGoal = "cardio_health",
            focusAreas = listOf("pull", "core"),
            todayRhr = 71,
            baselineRhr = 73,
            todayHrv = 21.6,
            baselineHrv = 20.1,
            baselineHrvSd = 2.3,
            sleepHours = 7.4,
            sleepAvg7d = 6.5,
            lastWorkoutAt = yesterday,
            lastSplitId = "upper_push_pull",
            mesocycle = MesocycleState(week = 6, sessionInWeek = 2, totalCompleted = 14),
            lifts = upperLiftsYesterday,
        )

        // 1. Consecutive day (23h after Split A): must switch A -> B instead of A -> C (no back-to-back lats/incline chest!)
        val consecSess = PlannerEngine.createDynamicSession(
            WeightsState(
                athlete = baseAthlete,
                history = listOf(
                    com.tsuro.weights.model.WorkoutHistoryEntry(
                        id = "h_yest",
                        date = yesterday,
                        splitName = "Upper Pull, Push & Core",
                        durationMin = 56,
                        totalSets = 9,
                        cardioMin = 12,
                        peakBpm = 151,
                    ),
                ),
            ),
            nowMs = now,
        )
        assertEquals("Consecutive day after Upper A must switch to Lower B", "finger_safe_lower", consecSess.splitId)
        assertTrue(consecSess.splitReason.contains("back-to-back", ignoreCase = true))
        val liftIds = consecSess.steps.filter { it.type == "lift" }.map { it.stationId }
        assertFalse("Should not schedule Lat Pulldown <40h after Upper A", "m_pullup" in liftIds || "m_lat_pull" in liftIds || "m_ultra_lat" in liftIds)
        assertFalse("Should not schedule Incline/Chest Press <40h after Upper A", "m_smith_incline" in liftIds || "m_db_incline_press" in liftIds || "m_chest_press" in liftIds)
        assertFalse("Shoulder press should be swapped out after 3 heavy incline sets yesterday", "m_shoulder_press" in liftIds)
        assertTrue("Fresh lower-body compounds should be scheduled", "m_leg_press" in liftIds && "m_hip_thrust" in liftIds)
        // Because C was deferred and no VO2max was done in the last 7d, VO2max carries over cleanly
        assertTrue("VO2max should carry over when C is deferred and none logged in 7d", consecSess.steps.any { it.type == "cardio" && it.cardioMode == "vo2_4x3" })
        assertEquals("Lower, Posterior & Shoulders · VO₂max", consecSess.splitName)

        // 2. With a rest day in between (48h after Split A): normal A -> C rotation stays intact!
        val restedLifts = upperLiftsYesterday.mapValues { (id, rec) ->
            if (rec.lastAt == yesterday) rec.copy(lastAt = twoDaysAgo) else rec
        }
        val restedSess = PlannerEngine.createDynamicSession(
            WeightsState(athlete = baseAthlete.copy(lastWorkoutAt = twoDaysAgo, lifts = restedLifts)),
            nowMs = now,
        )
        assertEquals("48h after Upper A should keep normal A -> C rotation", "power_vo2", restedSess.splitId)
    }

    @Test
    fun noDuplicateLegPressOnRebuildOrFavoritesTest() {
        val now = 1_798_276_464_000L
        val ath = AthleteProfile(
            onboarded = true,
            name = "Stephen",
            daysPerWeek = 3,
            targetMinutes = 75,
            climberMode = false, // even without climber leg cap, never schedule 2 leg presses!
            sleepHours = 8.0,
            mesocycle = MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
            favoriteStationIds = listOf("m_leg_press", "m_seated_leg_press"),
            lifts = ScienceEngine.buildSeedLifts(now),
        )

        // 1. Even if both leg presses are favorited, a session must contain at most 1 squat/leg-press station
        val favSess = PlannerEngine.createDynamicSession(
            WeightsState(athlete = ath),
            requestedSplitId = "finger_safe_lower",
            nowMs = now,
        )
        val squatCountFav = favSess.steps.count { st ->
            st.type == "lift" && FloorCatalog.getMachineById(st.stationId)?.movement == "squat"
        }
        assertEquals("Session must never schedule two squat/leg-press stations from favorites", 1, squatCountFav)

        // 2. Completing 45° Sled Leg Press mid-session and tweaking duration must NOT inject Seated Leg Press!
        val baseSess = PlannerEngine.createDynamicSession(
            WeightsState(athlete = ath.copy(favoriteStationIds = emptyList())),
            requestedSplitId = "finger_safe_lower",
            nowMs = now,
        )
        assertTrue(baseSess.steps.any { it.stationId == "m_leg_press" })
        val afterSledDone = baseSess.copy(
            phase = "active",
            startedAt = now - 600_000L,
            steps = baseSess.steps.map { st ->
                if (st.stationId == "m_leg_press") {
                    st.copy(done = true, sets = st.sets.map { s -> s.copy(done = true, actualReps = s.targetReps) })
                } else {
                    st
                }
            },
        )
        val rebuilt = PlannerEngine.rebuildPreservingProgress(
            state = WeightsState(athlete = ath.copy(favoriteStationIds = emptyList()), activeSession = afterSledDone),
            newTweaks = afterSledDone.tweaks.copy(durationMin = 80),
            nowMs = now,
        )
        val rebuiltLiftIds = rebuilt.steps.filter { it.type == "lift" }.map { it.stationId }
        val squatStations = rebuiltLiftIds.filter { FloorCatalog.getMachineById(it)?.movement == "squat" }
        assertEquals(
            "Mid-session rebuild after m_leg_press must NOT add Seated Leg Press or another squat, got $rebuiltLiftIds",
            listOf("m_leg_press"),
            squatStations,
        )

        // 3. Calf press display name clearly identifies calves instead of looking like a second Seated Leg Press
        val calf = FloorCatalog.getMachineById("m_calf")!!
        assertFalse(calf.name.contains("Seated Leg Press", ignoreCase = true))
        assertTrue(calf.name.contains("Calf", ignoreCase = true))
    }

    @Test
    fun editRecordedSetsAndHistoryWorkoutTest() {
        val now = 1_798_300_000_000L
        val machine = FloorCatalog.getMachineById("m_ultra_row")!!

        // 1. Live editing a logged set updates weight, reps, hitFailureEarly, and optionally remaining undone work sets
        val step = WorkoutStep(
            id = "step_edit_row",
            type = "lift",
            stationId = machine.id,
            stationName = machine.name,
            sets = listOf(
                LiftSet(kind = "warmup", warmupIndex = 1, warmupTotal = 1, setIndex = 0, targetReps = 8, repMin = 8, repMax = 8, weightKg = 36.0, done = true, actualReps = 8),
                LiftSet(kind = "work", setIndex = 1, targetReps = 7, repMin = 6, repMax = 8, weightKg = 65.3, rir = 2, done = true, actualReps = 9),
                LiftSet(kind = "work", setIndex = 2, targetReps = 7, repMin = 6, repMax = 8, weightKg = 65.3, rir = 2, done = false),
                LiftSet(kind = "work", setIndex = 3, targetReps = 7, repMin = 6, repMax = 8, weightKg = 65.3, rir = 2, done = false),
            ),
        )
        val sess = com.tsuro.weights.model.WorkoutSession(
            id = "sess_edit_live",
            createdAt = now,
            startedAt = now - 600_000L,
            phase = "resting",
            currentStepIndex = 0,
            steps = listOf(step),
        )

        val edited = PlannerEngine.editLoggedSet(
            session = sess,
            stepIndex = 0,
            setIndex = 1,
            newWeightKg = 70.0,
            newActualReps = 5,
            applyWeightToRemaining = true,
        )
        val editedSets = edited.steps[0].sets
        assertEquals(36.0, editedSets[0].weightKg, 0.01) // warm-up untouched
        assertEquals(70.0, editedSets[1].weightKg, 0.01)
        assertEquals(5, editedSets[1].actualReps)
        assertTrue("5 reps < repMin 6 should set hitFailureEarly", editedSets[1].hitFailureEarly)
        assertEquals(70.0, editedSets[2].weightKg, 0.01)
        assertEquals(70.0, editedSets[3].weightKg, 0.01)

        // 2. Un-logging a set on a completed step re-opens the step and returns session to active at that step
        val completedSess = edited.copy(
            phase = "summary",
            completedAt = now,
            steps = listOf(
                edited.steps[0].copy(
                    done = true,
                    sets = editedSets.map { s -> if (s.done) s else s.copy(done = true, actualReps = 7) },
                ),
            ),
        )
        val unlogged = PlannerEngine.unlogSet(completedSess, stepIndex = 0, setIndex = 3)
        assertEquals("active", unlogged.phase)
        assertEquals(0, unlogged.currentStepIndex)
        assertEquals(null, unlogged.completedAt)
        assertFalse(unlogged.steps[0].done)
        assertFalse(unlogged.steps[0].sets[3].done)
        assertEquals(null, unlogged.steps[0].sets[3].actualReps)
        assertTrue(unlogged.steps[0].sets[2].done)

        // 3. Parsing both legacy summary strings and structured highlights
        val legacyRow = PlannerEngine.parseHighlightForEdit(
            com.tsuro.weights.model.WorkoutHighlight(name = "Ultra Diverging Seated Row", summary = "3×[9,7,7] @ 65.3 kg", e1rmGain = 14.6),
        )
        assertEquals("m_ultra_row", legacyRow.stationId)
        assertEquals(65.3, legacyRow.weightKg, 0.01)
        assertEquals(listOf(9, 7, 7), legacyRow.reps)
        assertFalse(legacyRow.isBodyweight)

        val legacyMicro = PlannerEngine.parseHighlightForEdit(
            com.tsuro.weights.model.WorkoutHighlight(name = "Lat Pulldown · Wide Bar", summary = "3×9 @ 52 + 2×2.3 kg", e1rmGain = 0.0),
        )
        assertEquals("m_lat_pull", legacyMicro.stationId)
        assertEquals(56.6, legacyMicro.weightKg, 0.01)
        assertEquals(listOf(9, 9, 9), legacyMicro.reps)

        val legacySmith = PlannerEngine.parseHighlightForEdit(
            com.tsuro.weights.model.WorkoutHighlight(name = "Smith Incline Press", summary = "3×[9,5,5] @ 12.5 kg/side", e1rmGain = 5.1),
        )
        assertEquals("m_smith_incline", legacySmith.stationId)
        assertEquals(12.5, legacySmith.weightKg, 0.01)
        assertEquals(listOf(9, 5, 5), legacySmith.reps)

        val legacyGhd = PlannerEngine.parseHighlightForEdit(
            com.tsuro.weights.model.WorkoutHighlight(name = "GHD Hip & Back Extension", summary = "3×10/10/9 BW", e1rmGain = 0.0),
        )
        assertEquals("m_ghd", legacyGhd.stationId)
        assertEquals(0.0, legacyGhd.weightKg, 0.01)
        assertEquals(listOf(10, 10, 9), legacyGhd.reps)
        assertFalse("m_ghd supports chest plates (plate_held) so weight can be edited", legacyGhd.isBodyweight)

        val legacyAbs = PlannerEngine.parseHighlightForEdit(
            com.tsuro.weights.model.WorkoutHighlight(name = "Floor Mat · Hollow Leg Lowers", summary = "3×15/12/12 BW", e1rmGain = 0.0),
        )
        assertEquals("m_abs_mat", legacyAbs.stationId)
        assertEquals(0.0, legacyAbs.weightKg, 0.01)
        assertEquals(listOf(15, 12, 12), legacyAbs.reps)
        assertTrue(legacyAbs.isBodyweight)

        val legacyAsym = PlannerEngine.parseHighlightForEdit(
            com.tsuro.weights.model.WorkoutHighlight(name = "Smith Incline Press", summary = "2×[8,8] @ 2.5 kg (1 side)", e1rmGain = 0.0),
        )
        assertEquals(1.25, legacyAsym.weightKg, 0.01)
        assertEquals(listOf(8, 8), legacyAsym.reps)

        // 4. Editing a saved workout in History updates the history entry, recalculates LiftRecord (e1RM, progression,
        //    history point), AND refreshes an unstarted briefing's prescribed loads!
        val histDate = now - 86_400_000L
        val priorDate = now - 6 * 86_400_000L
        val initialRowRec = LiftRecord(
            e1rm = 83.33,
            lastWeight = 65.3,
            lastWorkingKg = 65.3,
            lastRepMax = 8,
            progressionState = "hold",
            calibrated = true,
            lastReps = listOf(7, 7, 6),
            lastAt = histDate,
            history = listOf(
                com.tsuro.weights.model.LiftHistoryPoint(date = priorDate, e1rm = 68.76, weightKg = 50.0),
                com.tsuro.weights.model.LiftHistoryPoint(date = histDate, e1rm = 83.33, weightKg = 65.3),
            ),
        )
        val histEntry = com.tsuro.weights.model.WorkoutHistoryEntry(
            id = "sess_hist_edit",
            date = histDate,
            splitName = "Upper Pull, Push & Core",
            mesoWeek = 6,
            mesoName = "Force W6",
            durationMin = 56,
            totalSets = 3,
            highlights = listOf(
                com.tsuro.weights.model.WorkoutHighlight(
                    name = machine.name,
                    summary = "3×[7,7,6] @ 65.3 kg",
                    e1rmGain = 14.6,
                    stationId = machine.id,
                    weightKg = 65.3,
                    reps = listOf(7, 7, 6),
                    repMin = 6,
                    repMax = 8,
                    rir = 2,
                ),
            ),
        )
        val athlete = AthleteProfile(
            onboarded = true,
            goals = listOf("max_strength"),
            focusAreas = listOf("pull"),
            mesocycle = MesocycleState(week = 6, sessionInWeek = 1, totalCompleted = 14),
            lifts = ScienceEngine.buildSeedLifts(now) + (machine.id to initialRowRec),
        )
        val briefing = PlannerEngine.createDynamicSession(
            WeightsState(athlete = athlete, history = listOf(histEntry)),
            requestedSplitId = "upper_push_pull",
            nowMs = now,
        )
        assertEquals("briefing", briefing.phase)
        assertEquals(null, briefing.startedAt)
        val stateBefore = WeightsState(athlete = athlete, history = listOf(histEntry), activeSession = briefing)

        // User corrects the saved workout: actually lifted 72.5 kg for 4 sets of [8, 8, 8, 8]
        val stateAfter = PlannerEngine.editHistoryWorkout(
            state = stateBefore,
            historyId = histEntry.id,
            editedLifts = listOf(
                PlannerEngine.EditableHistoryLift(
                    stationId = machine.id,
                    name = machine.name,
                    weightKg = 72.5,
                    reps = listOf(8, 8, 8, 8),
                    repMin = 6,
                    repMax = 8,
                    rir = 2,
                    isBodyweight = false,
                ),
            ),
        )

        val updatedEntry = stateAfter.history.first()
        assertEquals(4, updatedEntry.totalSets)
        assertEquals(72.5, updatedEntry.highlights.first().weightKg!!, 0.01)
        assertEquals(listOf(8, 8, 8, 8), updatedEntry.highlights.first().reps)
        assertTrue(updatedEntry.highlights.first().summary.contains("4×[8,8,8,8]"))
        assertTrue(updatedEntry.highlights.first().summary.contains("72.5"))

        val updatedRec = stateAfter.athlete.lifts[machine.id]!!
        assertEquals(72.5, updatedRec.lastWeight, 0.01)
        assertEquals(72.5, updatedRec.lastWorkingKg, 0.01)
        assertEquals(listOf(8, 8, 8, 8), updatedRec.lastReps)
        assertEquals("step_up", updatedRec.progressionState)
        assertTrue("Expected higher e1RM (${updatedRec.e1rm}) > 83.33", updatedRec.e1rm > 83.33)
        assertEquals(72.5, updatedRec.history.last().weightKg, 0.01)
        assertEquals(updatedRec.e1rm, updatedRec.history.last().e1rm, 0.01)

        // Unstarted briefing should reflect the bumped weight automatically!
        val beforeBriefingRow = stateBefore.activeSession?.steps?.firstOrNull { it.stationId == machine.id }
            ?.sets?.firstOrNull { it.kind == "work" }?.weightKg
        val afterBriefingRow = stateAfter.activeSession?.steps?.firstOrNull { it.stationId == machine.id }
            ?.sets?.firstOrNull { it.kind == "work" }?.weightKg
        if (beforeBriefingRow != null && afterBriefingRow != null) {
            assertTrue("Expected briefing load ($afterBriefingRow) > before ($beforeBriefingRow)", afterBriefingRow > beforeBriefingRow)
        }
    }

    @Test
    fun lowerAbsProgrammingAndFingerSafeRotationTest() {
        val now = 1_798_350_000_000L
        val hlr = FloorCatalog.getMachineById("m_hanging_leg_raise")
        val drc = FloorCatalog.getMachineById("m_decline_reverse_crunch")
        assertNotNull(hlr)
        assertNotNull(drc)
        assertEquals("core", hlr!!.movement)
        assertEquals("core", drc!!.movement)
        assertEquals("bodyweight", hlr.loadType)
        assertEquals("bodyweight", drc.loadType)

        // 1. Block 2 (Week 6) Split C (power_vo2) keeps a true lower-ab station (Hanging Leg Raise) instead of Pallof Press
        val block2Ath = AthleteProfile(
            onboarded = true,
            goals = listOf("max_strength"),
            focusAreas = listOf("pull", "core"),
            targetMinutes = 60,
            sleepHours = 7.5,
            mesocycle = MesocycleState(week = 6, sessionInWeek = 1, totalCompleted = 14),
            lifts = ScienceEngine.buildSeedLifts(now),
        )
        val block2Power = PlannerEngine.createDynamicSession(
            WeightsState(athlete = block2Ath),
            requestedSplitId = "power_vo2",
            nowMs = now,
        )
        val b2Ids = block2Power.steps.filter { it.type == "lift" }.map { it.stationId }
        assertTrue("Block 2 power_vo2 should schedule Hanging Leg Raise for lower abs, got $b2Ids", "m_hanging_leg_raise" in b2Ids)

        // 2. When fingers joint flag is active in Block 2, Hanging Leg Raise swaps to a zero-grip core station
        val fingerFlagAth = block2Ath.copy(jointFlags = mapOf("fingers" to now - 12 * 3_600_000L))
        val fingerPower = PlannerEngine.createDynamicSession(
            WeightsState(athlete = fingerFlagAth),
            requestedSplitId = "power_vo2",
            nowMs = now,
        )
        val fpIds = fingerPower.steps.filter { it.type == "lift" }.map { it.stationId }
        assertFalse("Hanging Leg Raise must be swapped out when fingers are flagged", "m_hanging_leg_raise" in fpIds)
        assertTrue(
            "Finger-safe core alternative should still be present on power_vo2, got $fpIds",
            fpIds.any { FloorCatalog.getMachineById(it)?.movement == "core" },
        )

        // 3. Core Focus rotates in Decline Reverse Crunch / lower abs on Split A when Ab Crunch & Rotary Torso were done recently
        val recentUpperAndSides = block2Ath.lifts + mapOf(
            "m_ab_crunch" to LiftRecord(e1rm = 40.0, lastWorkingKg = 27.0, calibrated = true, lastAt = now - 3 * 86_400_000L),
            "m_rotary_torso" to LiftRecord(e1rm = 66.0, lastWorkingKg = 50.0, calibrated = true, lastAt = now - 2 * 86_400_000L),
        )
        val upperCoreFocus = PlannerEngine.createDynamicSession(
            WeightsState(athlete = block2Ath.copy(lifts = recentUpperAndSides)),
            requestedSplitId = "upper_push_pull",
            nowMs = now,
        )
        val upperIds = upperCoreFocus.steps.filter { it.type == "lift" }.map { it.stationId }
        assertTrue(
            "Core focus should rotate in lower abs when upper abs & obliques were trained recently, got $upperIds",
            upperIds.any { it in setOf("m_decline_reverse_crunch", "m_hanging_leg_raise", "m_abs_mat") },
        )
    }

    @Test
    fun auditWave2_templateBackExtensionNotDroppedAndStepUpGuardedAcrossRepBlocks() {
        val now = 1_798_500_000_000L
        val lifts = ScienceEngine.buildSeedLifts(now).toMutableMap()
        // Set m_chest_press to step_up from a heavy 6-rep block (lastRepMax = 6)
        lifts["m_chest_press"] = LiftRecord(
            e1rm = 56.0,
            lastWeight = 45.0,
            lastWorkingKg = 45.0,
            lastRepMax = 6,
            progressionState = "step_up",
            calibrated = true,
            lastReps = listOf(6, 6, 6),
            lastAt = now - 2 * 86_400_000L,
        )

        // 1. Lower split must include BOTH hip thrust AND back extension (both hinge), never duplicate squat
        val baseAth = AthleteProfile(
            onboarded = true,
            goals = listOf("max_strength"),
            focusAreas = listOf("pull", "core"),
            climberMode = true,
            targetMinutes = 60,
            mesocycle = MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
            lifts = lifts,
        )
        val lowerSess = PlannerEngine.createDynamicSession(WeightsState(athlete = baseAth), requestedSplitId = "finger_safe_lower", nowMs = now)
        val lowerIds = lowerSess.steps.filter { it.type == "lift" }.map { it.stationId }
        assertTrue("Lower split should keep back extension alongside hip thrust, got $lowerIds",
            lowerIds.any { it in setOf("m_lower_back", "m_back_ext_45", "m_ghd") })
        assertFalse("Lower split must not schedule both sled & seated leg press",
            "m_leg_press" in lowerIds && "m_seated_leg_press" in lowerIds)

        // 2. step_up from a 6-rep block moving into a 10-rep W2 block must NOT stack +1 step on top of higher reps
        val upperSess = PlannerEngine.createDynamicSession(WeightsState(athlete = baseAth), requestedSplitId = "upper_push_pull", nowMs = now)
        val chest = upperSess.steps.first { it.stationId == "m_chest_press" }
        val chestWork = chest.sets.first { it.kind == "work" }
        assertTrue("W2 chest press should have repMax >= 8, got ${chestWork.repMax}", chestWork.repMax >= 8)
        assertFalse("Should not apply +1 step when transitioning from 6-rep block into higher-rep block: '${chest.rationale}'",
            chest.rationale.contains("+1 step"))
    }

    @Test
    fun auditWave2_repDropAddsRestDirectlyAndDeloadPreservesPreDeloadProgression() {
        val now = 1_798_500_000_000L
        val state = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                goals = listOf("max_strength"),
                climberMode = true,
                mesocycle = MesocycleState(week = 2, sessionInWeek = 1, totalCompleted = 4),
                lifts = ScienceEngine.buildSeedLifts(now),
            ),
        )
        val sess = PlannerEngine.createDynamicSession(state, requestedSplitId = "upper_push_pull", nowMs = now)
        val firstLiftIdx = sess.steps.indexOfFirst { it.type == "lift" }
        val liftStep = sess.steps[firstLiftIdx]
        val firstWorkIdx = liftStep.sets.indexOfFirst { it.kind == "work" }
        val baseRest = liftStep.sets[firstWorkIdx].restSec
        val repMin = liftStep.sets[firstWorkIdx].repMin

        // Advance warmups if any, then log a severe rep drop (repMin - 3)
        var s = sess.copy(currentStepIndex = firstLiftIdx, phase = "active")
        repeat(firstWorkIdx) {
            s = PlannerEngine.recordLiftSetAndAdapt(s, s.steps[firstLiftIdx].sets[it].targetReps).first
        }
        val (afterDrop, loggedSet) = PlannerEngine.recordLiftSetAndAdapt(s, (repMin - 3).coerceAtLeast(1))
        assertNotNull("Logged set should be returned", loggedSet)
        assertTrue("Severe rep drop should add +25s rest to logged set ($baseRest -> ${loggedSet!!.restSec})", loggedSet.restSec >= baseRest + 20)
        assertEquals("Stored set restSec must match returned loggedSet.restSec", loggedSet.restSec, afterDrop.steps[firstLiftIdx].sets[firstWorkIdx].restSec)

        // Deload session finalization must preserve pre-deload progressionState and exclude skipped cardio
        val preDeloadLifts = ScienceEngine.buildSeedLifts(now).toMutableMap()
        val preChest = preDeloadLifts["m_chest_press"]!!.copy(
            e1rm = 60.0,
            lastWorkingKg = 45.0,
            progressionState = "step_up",
            calibrated = true,
        )
        preDeloadLifts["m_chest_press"] = preChest
        val deloadState = WeightsState(
            athlete = state.athlete.copy(
                mesocycle = MesocycleState(week = 4, sessionInWeek = 1, totalCompleted = 9),
                lifts = preDeloadLifts,
            ),
        )
        val deloadSess = PlannerEngine.createDynamicSession(deloadState, requestedSplitId = "upper_push_pull", nowMs = now)
        val completedSteps = deloadSess.steps.map { st ->
            when (st.type) {
                "lift" -> st.copy(
                    done = true,
                    sets = st.sets.map { set -> set.copy(done = true, actualReps = set.targetReps) },
                )
                "cardio" -> st.copy(done = true, completedActualSec = 0) // Skipped cardio!
                else -> st.copy(done = true, completedActualSec = st.durationSec)
            }
        }
        val finalized = PlannerEngine.finalizeSessionToPlan(
            deloadState.copy(activeSession = deloadSess.copy(steps = completedSteps, startedAt = now - 30 * 60_000L)),
            nowMs = now,
        )
        val postChest = finalized.athlete.lifts["m_chest_press"]!!
        assertEquals("Deload must preserve pre-deload step_up progressionState", "step_up", postChest.progressionState)
        assertEquals("Deload must preserve pre-deload lastWorkingKg", 45.0, postChest.lastWorkingKg, 0.01)
        val savedHist = finalized.history.first()
        assertEquals("Skipped cardio (completedActualSec = 0) must log 0 cardioMin", 0, savedHist.cardioMin)
    }

    @Test
    fun auditWave2_partnerSyncPreservesTelemetryAndSessionTweakGuardsPainPhrases() {
        val now = 1_798_500_000_000L
        val state = WeightsState(
            athlete = AthleteProfile(onboarded = true, lifts = ScienceEngine.buildSeedLifts(now)),
        )
        val sess = PlannerEngine.createDynamicSession(state, requestedSplitId = "upper_push_pull", nowMs = now).copy(
            bpmSamples = listOf(132, 140, 148),
            hrSamples = listOf(com.tsuro.weights.model.TimedHrSample(now - 2000L, 140), com.tsuro.weights.model.TimedHrSample(now, 148)),
            busyIds = listOf("m_chest_press"),
            feedbackNote = "shoulder tight",
            lastStepDoneAt = now - 10_000L,
        )
        val stateWithSess = state.copy(activeSession = sess)
        val synced = PlannerEngine.buildSyncedPartnerSession(
            state = stateWithSess,
            partnerName = "Yoshimi",
            pairSecret = "SECRET123456",
            partnerSplitId = "upper_push_pull",
            partnerSplitName = "Upper Pull & Push",
            partnerStationIds = listOf("m_lat_pull", "m_low_row"),
            partnerSetCounts = mapOf("m_lat_pull" to 3, "m_low_row" to 3),
            nowMs = now,
        )
        assertEquals("Partner sync must preserve bpmSamples", listOf(132, 140, 148), synced.bpmSamples)
        assertEquals("Partner sync must preserve hrSamples", 2, synced.hrSamples.size)
        assertEquals("Partner sync must preserve busyIds", listOf("m_chest_press"), synced.busyIds)
        assertEquals("Partner sync must preserve feedbackNote", "shoulder tight", synced.feedbackNote)
        assertEquals("Partner sync must preserve lastStepDoneAt", now - 10_000L, synced.lastStepDoneAt)

        // Offline SessionTweakEngine safety guards
        val backPainPlan = com.tsuro.weights.domain.SessionTweakEngine.parseFeedbackLocally(
            "some lower back pain today", stateWithSess,
        )
        assertTrue("Lower back pain should protect lower_back", "lower_back" in backPainPlan.avoidJoints)
        assertTrue("Pain phrase must NOT add a row station, got ${backPainPlan.addStations}", backPainPlan.addStations.isEmpty())

        val negatedPain = com.tsuro.weights.domain.SessionTweakEngine.parseFeedbackLocally(
            "no knee pain anymore, feeling strong", stateWithSess,
        )
        assertFalse("Negated 'no knee pain' must not add knee to avoidJoints", "knee" in negatedPain.avoidJoints)
        assertEquals("on", negatedPain.feelStrong)

        val skipDeloadPlan = com.tsuro.weights.domain.SessionTweakEngine.parseFeedbackLocally(
            "skip deload today", stateWithSess,
        )
        assertEquals("skip deload must NOT switch into recovery cardio_core split", "unchanged", skipDeloadPlan.split)
    }

    @Test
    fun auditWave2_hangboardPainOverrideAnd14mmIsolationAndMeasuredStreak() {
        val now = 1_798_500_000_000L
        val injuredAth = AthleteProfile(
            onboarded = true,
            bodyweightKg = 70.0,
            jointFlags = mapOf("fingers" to now - 3 * 86_400_000L), // 3 days ago (within 7-day window)
            fingerTraining = FingerTrainingState(
                preferredProtocol = "max_2hand",
                mvc2Hand20mmKg = 80.0,
                calibrated2Hand = true,
            ),
        )
        val rec = HangboardEngine.recommendFingerProtocol(injuredAth, now)
        assertEquals("Active finger pain within 7d must override preferred max_2hand with submax_daily", "submax_daily", rec.protocolId)

        // 14mm max_2hand session must NOT overwrite 20mm MVC, and unmeasured reps (meanKg = null) must NOT advance streak
        val unmeasuredIntervals = listOf(
            com.tsuro.weights.domain.HangboardInterval(
                index = 0, blockLabel = "Max 14mm", kind = "work", hand = "both",
                gripLabel = "Half Crimp", edgeMm = 14, hangSec = 10, restSec = 120,
                targetKg = 70.0, minKg = 66.0, maxKg = 76.0, cue = "Pull hard",
                done = true, peakKg = 92.0, meanKg = null,
            ),
        )
        val afterState = HangboardEngine.finalizeHangboardWorkout(
            WeightsState(athlete = injuredAth.copy(jointFlags = emptyMap())),
            "max_2hand",
            unmeasuredIntervals,
            nowMs = now,
        )
        val after14mm = afterState.athlete.fingerTraining
        val log14mm = after14mm.recentLogs.first()
        assertEquals("14mm peak must never overwrite 20mm MVC", 80.0, after14mm.mvc2Hand20mmKg, 0.01)
        assertEquals("Unmeasured reps (meanKg = null) must not advance 2-hand streak", 0, after14mm.streak2Hand)
        assertEquals("Unmeasured reps must not fabricate meanWorkKg", null, log14mm.meanWorkKg)
    }

    @Test
    fun auditWave1And3_healthConnectMergeMotherboardCalibrationAndCloudTombstones() {
        // 1. HealthConnectManager interval deduplication prevents multi-app double-counting
        val t0 = 1_798_000_000_000L
        val mergedMs = HealthConnectManager.mergeIntervalsDurationMs(
            listOf(
                t0 to (t0 + 60 * 60_000L),              // Garmin: 0..60m
                (t0 + 15 * 60_000L) to (t0 + 75 * 60_000L), // Strava overlap: 15..75m
                (t0 + 120 * 60_000L) to (t0 + 150 * 60_000L), // Separate 30m session
            ),
        )
        assertEquals("Merged duration should be 75m + 30m = 105m", 105L * 60_000L, mergedMs)

        // 2. MotherboardBleManager calibration mirrors around non-zero ADC zero offset & 24-bit signed boundary
        val cal = listOf(
            CalibrationRow(0.0, 0.0, 5000.0),
            CalibrationRow(1.0, 50.0, 55000.0), // 1000 ADC counts per kg above 5000
        )
        assertEquals(+10.0, MotherboardBleManager.applySensorCalibration(15000, cal), 0.01)
        assertEquals(-10.0, MotherboardBleManager.applySensorCalibration(-5000, cal), 0.01)
        assertEquals(-1.0, MotherboardBleManager.applySensorCalibration(4000, cal), 0.01)

        // 24-bit max positive (0x7FFFFF = +8,388,607) must NOT wrap negative!
        val hexMaxPos = "0100" + "6400" + "ffff7f" + "000000" + "000000" + "000000"
        val frameMaxPos = MotherboardBleManager.parseHexPacket(hexMaxPos)
        assertNotNull(frameMaxPos)
        assertTrue("0x7FFFFF must decode as positive force, got ${frameMaxPos!!.rawForces[0]}", frameMaxPos.rawForces[0] > 0.0)

        // 3. GoogleCloudSyncClient OAuth CSRF state nonce & friend deletion tombstones
        val (oauthUrl, nonce) = GoogleCloudSyncClient.buildCloudOAuthUrlWithState()
        assertTrue("Nonce should be >= 20 chars", nonce.length >= 20)
        assertTrue("OAuth URL must carry state=$nonce", oauthUrl.contains("state=$nonce"))

        val fr = com.tsuro.weights.model.FriendEntry(id = "f1", name = "Alex", pairSecret = "SECRET_DEL_1")
        val localState = WeightsState(
            updatedAt = 2000L,
            friends = emptyList(),
            deletedFriendSecrets = listOf("SECRET_DEL_1"),
        )
        val remotePayload = CloudPayload(updatedAt = 1000L, friends = listOf(fr), deletedFriendSecrets = emptyList())
        val merged = GoogleCloudSyncClient().mergeCloudAndLocalState(localState, remotePayload)
        assertTrue("Deleted friend must not resurrect from remote payload", merged.friends.isEmpty())
        assertTrue("Deletion tombstone must persist", "SECRET_DEL_1" in merged.deletedFriendSecrets)
    }

    @Test
    fun auditWave5_safeAlternativeNoCrossBodyAndCycleSafeSwaps() {
        val now = 1_798_600_000_000L
        val legExt = FloorCatalog.getMachineById("m_leg_ext")!!
        val allLowerIds = FloorCatalog.GYM_MACHINES
            .filter { m -> m.muscles.keys.any { it in setOf("quads", "hamstrings", "glutes", "calves", "adductors", "legs") } }
            .map { it.id }
            .toSet()

        // When all lower-body machines are already used or excluded, findSafeAlternative must return null
        // rather than substituting an unrelated upper-body press (zero-similarity fallback).
        val noCrossBody = PlannerEngine.findSafeAlternative(
            current = legExt,
            excludeIds = allLowerIds,
            activePains = setOf("knee"),
        )
        assertEquals("Must not fall back to zero-similarity upper-body machine", null, noCrossBody)

        // Cycle in preferSwapId (m_chest_press <-> m_smith_incline) must terminate safely without stack overflow / hang
        val cyclicAthlete = AthleteProfile(
            onboarded = true,
            goals = listOf("hypertrophy"),
            focusAreas = listOf("push"),
            favoriteStationIds = listOf("m_chest_press"),
            formNotes = mapOf(
                "m_chest_press" to com.tsuro.weights.model.FormNote(preferSwapId = "m_smith_incline"),
                "m_smith_incline" to com.tsuro.weights.model.FormNote(preferSwapId = "m_chest_press"),
            ),
        )
        val sess = PlannerEngine.createDynamicSession(
            WeightsState(athlete = cyclicAthlete),
            requestedSplitId = "upper_push_pull",
            nowMs = now,
        )
        assertTrue("Session should still build cleanly despite cyclic preferSwapId", sess.steps.isNotEmpty())
    }

    @Test
    fun auditWave5_sessionTweakParserNegationUpperBackAndJointFine() {
        val baseState = WeightsState(
            athlete = AthleteProfile(onboarded = true, targetMinutes = 60, goals = listOf("max_strength")),
        )
        val sess = PlannerEngine.createDynamicSession(baseState, requestedSplitId = "upper_push_pull", nowMs = 1_798_600_000_000L)
        val stateWithSess = baseState.copy(activeSession = sess)

        // 1. "upper back hurts" should flag lower_back pain, NOT switch split to upper_push_pull
        val upperBack = com.tsuro.weights.domain.SessionTweakEngine.parseFeedbackLocally("upper back hurts", stateWithSess)
        assertTrue("Should flag lower_back joint pain", "lower_back" in upperBack.avoidJoints)
        assertEquals("Should NOT misread 'upper back' as split=upper", "unchanged", upperBack.split)

        // 2. "no longer tired" must NOT increase duration or mark tired
        val noLonger = com.tsuro.weights.domain.SessionTweakEngine.parseFeedbackLocally("no longer tired", stateWithSess)
        assertEquals("Must not read 'no longer' as longer workout", 0, noLonger.durationMin)
        assertTrue("Must not mark tired on 'no longer tired'", noLonger.tired != "on")

        // 3. "knee feels great" must NOT flag knee pain AND must NOT hijack feelStrong to "on"
        val kneeGreat = com.tsuro.weights.domain.SessionTweakEngine.parseFeedbackLocally("knee feels great", stateWithSess)
        assertTrue("Should not flag knee pain when knee feels great", "knee" !in kneeGreat.avoidJoints)
        assertEquals("Should not turn 'knee feels great' into feelStrong=on", "unchanged", kneeGreat.feelStrong)
    }

    @Test
    fun auditWave5_hangboardExcludesWarmupPeaksAndBlocksNegativeOffsetStepUp() {
        val now = 1_798_600_000_000L
        val ath = AthleteProfile(
            onboarded = true,
            bodyweightKg = 70.0,
            fingerTraining = FingerTrainingState(
                mvc2Hand20mmKg = 80.0,
                calibrated2Hand = true,
                targetOffsetKg = -2.0, // user dialed target down below baseline
                streak2Hand = 2,
            ),
        )
        val intervals = listOf(
            // 35mm jug warmup with high accidental spike (should NOT appear as logged peak2HandKg)
            com.tsuro.weights.domain.HangboardInterval(
                index = 0, blockLabel = "Warmup Jug", kind = "warmup", hand = "both",
                gripLabel = "35mm Jug", edgeMm = 35, hangSec = 10, restSec = 60,
                targetKg = 30.0, minKg = 25.0, maxKg = 35.0, cue = "Easy",
                done = true, peakKg = 95.0, meanKg = 30.0,
            ),
            // Real 20mm work hang
            com.tsuro.weights.domain.HangboardInterval(
                index = 1, blockLabel = "Max 20mm", kind = "work", hand = "both",
                gripLabel = "Half Crimp", edgeMm = 20, hangSec = 10, restSec = 120,
                targetKg = 68.0, minKg = 64.0, maxKg = 74.0, cue = "Pull",
                done = true, peakKg = 72.0, meanKg = 68.0,
            ),
        )
        val after = HangboardEngine.finalizeHangboardWorkout(
            WeightsState(athlete = ath),
            protocolId = "max_2hand",
            completedSteps = intervals,
            nowMs = now,
        )
        val log = after.athlete.fingerTraining.recentLogs.first()
        assertEquals("Warm-up 35mm spike must be excluded from peak2HandKg", 72.0, log.peak2HandKg ?: 0.0, 0.01)
        assertEquals("Negative targetOffsetKg must block streak step-up", false, log.steppedUp)
        assertEquals("MVC should stay at 80.0 kg when offset was negative", 80.0, after.athlete.fingerTraining.mvc2Hand20mmKg, 0.01)
    }

    @Test
    fun auditWave5_zone2CardiacLagGuardAndCeilingAndHistoryTypoEdit() {
        val now = 1_798_600_000_000L
        val ath = AthleteProfile(onboarded = true, age = 38, baselineRhr = 60, maxHr = 185)
        val z2Step = WorkoutStep(
            stationId = "c_treadmill",
            stationName = "Treadmill",
            type = "cardio",
            cardioMode = "zone2",
            durationSec = 900,
            cardioHrTrace = listOf(
                com.tsuro.weights.model.CardioHrPoint(sec = 10, bpm = 138),
                com.tsuro.weights.model.CardioHrPoint(sec = 15, bpm = 165), // above Z2 ceiling -> must NOT bank!
            ),
        )
        val timeline = ScienceEngine.buildCardioTimeline("zone2", totalDurationSec = 900, elapsedSec = 20, restingHr = 60, maxHr = 185)
        // Early in Zone 2 (20s elapsed), low HR (105 bpm) should trigger cardiac-lag ramp hold, NOT "speed_up"
        val earlyGuide = ScienceEngine.evaluateCardioPaceGuidance(
            step = z2Step,
            athlete = ath,
            timeline = timeline,
            liveBpm = 105,
            timerRunning = true,
        )
        assertTrue(
            "Expected cardiac-lag ramp hold in first 60s of Zone 2, got status='${earlyGuide.status}' headline='${earlyGuide.headline}'",
            earlyGuide.status == "hold_ramp" || earlyGuide.status == "ramp" || earlyGuide.headline.contains("ramp", ignoreCase = true) || earlyGuide.headline.contains("hold", ignoreCase = true),
        )
        assertEquals(
            "Zone 2 banked time must cap at workTargetMaxBpm (only sec=10 at 138 bpm counts, not sec=15 at 165 bpm)",
            1,
            earlyGuide.vo2SecondsBanked,
        )

        // First-session typo edit in editHistoryWorkout should directly replace e1RM without 65/35 smoothing
        val chest = FloorCatalog.getMachineById("m_chest_press")!!
        val typoHistId = "sess_typo_1"
        val stateWithTypo = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                lifts = mapOf(
                    chest.id to LiftRecord(
                        e1rm = 130.0, // typo from entering 100 kg instead of 40 kg
                        lastWeight = 100.0,
                        lastWorkingKg = 100.0,
                        lastRepMax = 10,
                        calibrated = true,
                        lastReps = listOf(10, 10),
                        lastAt = now,
                        history = listOf(com.tsuro.weights.model.LiftHistoryPoint(date = now, e1rm = 130.0, weightKg = 100.0)),
                    ),
                ),
            ),
            history = listOf(
                com.tsuro.weights.model.WorkoutHistoryEntry(
                    id = typoHistId,
                    date = now,
                    splitName = "Upper",
                    mesoWeek = 1,
                    mesoName = "Base W1",
                    durationMin = 40,
                    totalSets = 2,
                    highlights = listOf(
                        com.tsuro.weights.model.WorkoutHighlight(
                            stationId = chest.id,
                            name = chest.name,
                            summary = "2×[10,10] @ 100 kg",
                            weightKg = 100.0,
                            reps = listOf(10, 10),
                            repMax = 10,
                        ),
                    ),
                ),
            ),
        )
        val edited = PlannerEngine.editHistoryWorkout(
            state = stateWithTypo,
            historyId = typoHistId,
            editedLifts = listOf(
                PlannerEngine.EditableHistoryLift(
                    stationId = chest.id,
                    name = chest.name,
                    weightKg = 40.0,
                    reps = listOf(10, 10),
                    repMin = 8,
                    repMax = 10,
                    rir = 2,
                    isBodyweight = false,
                ),
            ),
        )
        val expectedE1rm = ScienceEngine.estimate1RM(40.0, 10, 2)
        assertEquals(
            "First-session typo edit should set e1RM directly without 65/35 smoothing toward typo",
            expectedE1rm,
            edited.athlete.lifts[chest.id]!!.e1rm,
            0.25,
        )
    }

    @Test
    fun auditWave5_cloudSyncStripsGroupSecretRejectsFutureAndMergesReadinessHistory() {
        val now = System.currentTimeMillis()
        val client = GoogleCloudSyncClient()
        val state = WeightsState(
            updatedAt = now,
            athlete = AthleteProfile(
                onboarded = true,
                name = "Alex",
                todayRhr = 58,
                todayHrv = 64.5,
                sleepHours = 7.8,
                lastRecoveryAt = now - 1_000L,
                rhrHistory = listOf(com.tsuro.weights.model.MetricTrendPoint(date = now - 86_400_000L, value = 60.0)),
                vo2History = listOf(com.tsuro.weights.model.MetricTrendPoint(date = now - 86_400_000L, value = 46.0)),
            ),
            partner = com.tsuro.weights.model.PartnerProfile(enabled = true, name = "Sam", pairSecret = "SECRET_PAIR_XYZ"),
            activeSession = com.tsuro.weights.model.WorkoutSession(
                id = "sess_1",
                phase = "active",
                splitId = "upper_push_pull",
                splitName = "Upper",
                activeGroupSecret = "TOP_SECRET_PAIR_KEY",
            ),
        )
        // 1. Live snapshot must strip activeGroupSecret
        val snap = client.buildDriveLiveSnapshot(state, nowMs = now)
        assertEquals("Live snapshot must not leak activeGroupSecret", null, snap.activeSession?.activeGroupSecret)

        // 2. Partner snapshot with future timestamp (+10 min) must be rejected
        val fr = com.tsuro.weights.model.FriendEntry(id = "f1", name = "Sam", pairSecret = "SECRET_PAIR_XYZ")
        val futureJson = """{"v":1,"from":"other_dev","split":"Upper","step":0,"ts":${now + 10 * 60_000L},"phase":"active","stationId":"m_lat_pull"}"""
        assertEquals("Future partner snapshot must be rejected", null, client.parsePartnerSnapshotJson(futureJson, fr, "local_dev"))

        // 3. Merging remote with older lastRecoveryAt must preserve fresher local HC readiness & union rhrHistory/vo2History
        val remote = CloudPayload(
            updatedAt = now + 5_000L,
            athlete = AthleteProfile(
                onboarded = true,
                name = "Alex",
                todayRhr = 72,
                todayHrv = 20.0,
                sleepHours = 5.0,
                lastRecoveryAt = now - 3_600_000L,
                rhrHistory = listOf(com.tsuro.weights.model.MetricTrendPoint(date = now - 2 * 86_400_000L, value = 62.0)),
                vo2History = listOf(com.tsuro.weights.model.MetricTrendPoint(date = now - 2 * 86_400_000L, value = 45.0)),
            ),
        )
        val merged = client.mergeCloudAndLocalState(state, remote)
        assertEquals("Fresher local HC todayRhr must win", 58, merged.athlete.todayRhr)
        assertEquals("Fresher local HC todayHrv must win", 64.5, merged.athlete.todayHrv ?: 0.0, 0.01)
        assertEquals("rhrHistory should union both devices", 2, merged.athlete.rhrHistory.size)
        assertEquals("vo2History should union both devices", 2, merged.athlete.vo2History.size)
    }

    @Test
    fun testConsecutiveDayCoreRotatesSubRegionInsteadOfDroppingAbs() {
        val now = 1_798_700_000_000L
        val yesterday = now - 24 * 3_600_000L // 24h ago (<40h consecutive day)

        // 1. Did Seated Ab Crunch (3 sets, upper_flexion) yesterday on Lower/Full -> today's Upper should
        //    NOT replace abs with a non-core exercise; it should rotate to a fresh core plane (lower abs / obliques)!
        val athAfterCrunch = AthleteProfile(
            onboarded = true,
            goals = listOf("max_strength"),
            focusAreas = listOf("pull", "core"),
            climberMode = true,
            targetMinutes = 60,
            sleepHours = 7.5,
            lastWorkoutAt = yesterday,
            lastSplitId = "finger_safe_lower",
            mesocycle = MesocycleState(week = 2, sessionInWeek = 2, totalCompleted = 5),
            lifts = mapOf(
                "m_ab_crunch" to LiftRecord(
                    e1rm = 40.0,
                    lastWeight = 27.0,
                    lastWorkingKg = 27.0,
                    lastRepMax = 12,
                    calibrated = true,
                    lastReps = listOf(12, 12, 12),
                    lastAt = yesterday,
                    history = listOf(com.tsuro.weights.model.LiftHistoryPoint(date = yesterday, e1rm = 40.0, weightKg = 27.0)),
                ),
            ),
        )
        val upperToday = PlannerEngine.createDynamicSession(
            WeightsState(athlete = athAfterCrunch),
            requestedSplitId = "upper_push_pull",
            nowMs = now,
        )
        val coreSteps = upperToday.steps.filter { st ->
            FloorCatalog.getMachineById(st.stationId)?.movement == "core"
        }
        assertTrue(
            "Consecutive-day session after 3 sets of Ab Crunch should still include a fresh-plane core exercise, got ${upperToday.steps.map { it.stationId }}",
            coreSteps.isNotEmpty(),
        )
        assertTrue(
            "Should rotate away from yesterday's Ab Crunch to lower abs or obliques, got ${coreSteps.map { it.stationId }}",
            coreSteps.none { it.stationId == "m_ab_crunch" },
        )

        // 2. Did high direct core volume yesterday (6 sets across 2 core stations: Ab Crunch + Rotary Torso) ->
        //    now direct core IS genuinely fatigued (>= 5.5 sets), so consecutive-day guard should rest core.
        val athHeavyCore = athAfterCrunch.copy(
            lifts = athAfterCrunch.lifts + (
                "m_rotary_torso" to LiftRecord(
                    e1rm = 60.0,
                    lastWeight = 45.0,
                    lastWorkingKg = 45.0,
                    lastRepMax = 12,
                    calibrated = true,
                    lastReps = listOf(12, 12, 12),
                    lastAt = yesterday,
                    history = listOf(com.tsuro.weights.model.LiftHistoryPoint(date = yesterday, e1rm = 60.0, weightKg = 45.0)),
                )
            ),
        )
        val upperAfterHeavyCore = PlannerEngine.createDynamicSession(
            WeightsState(athlete = athHeavyCore),
            requestedSplitId = "upper_push_pull",
            nowMs = now,
        )
        val coreAfterHeavy = upperAfterHeavyCore.steps.filter { st ->
            FloorCatalog.getMachineById(st.stationId)?.movement == "core"
        }
        assertTrue(
            "After 6 direct core sets <40h ago, consecutive-day guard should rest core, got ${coreAfterHeavy.map { it.stationId }}",
            coreAfterHeavy.isEmpty(),
        )
    }

    @Test
    fun testSeedSanitizationFirstExposureCalibrationAndRirDropProtection() {
        val day = 86_400_000L
        val t0 = 1_796_200_000_000L

        // 1. Legacy impossible Hip Thrust seed (27.5 kg -> 113.96 e1RM) + decayed post-seed history
        //    must reconcile cleanly from actual WorkoutHighlights to true upward progress (~+19.6%)!
        val hipThrust = FloorCatalog.getMachineById("m_hip_thrust")!!
        val chestPress = FloorCatalog.getMachineById("m_chest_press")!!
        val state = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                bodyweightKg = 54.0,
                lifts = mapOf(
                    hipThrust.id to LiftRecord(
                        e1rm = 93.07,
                        lastWorkingKg = 69.8,
                        lastReps = listOf(8, 9),
                        calibrated = true,
                        lastAt = t0 + 23 * day,
                        history = listOf(
                            com.tsuro.weights.model.LiftHistoryPoint(date = t0, e1rm = 113.96, weightKg = 27.5),
                            com.tsuro.weights.model.LiftHistoryPoint(date = t0 + 7 * day, e1rm = 101.66, weightKg = 56.3),
                            com.tsuro.weights.model.LiftHistoryPoint(date = t0 + 12 * day, e1rm = 96.55, weightKg = 63.0),
                            com.tsuro.weights.model.LiftHistoryPoint(date = t0 + 23 * day, e1rm = 93.07, weightKg = 69.8),
                        ),
                    ),
                    chestPress.id to LiftRecord(
                        e1rm = 26.69,
                        lastWorkingKg = 23.0,
                        lastReps = listOf(10, 10, 6),
                        calibrated = true,
                        lastAt = t0 + 16 * day,
                        history = listOf(
                            com.tsuro.weights.model.LiftHistoryPoint(date = t0 - day, e1rm = 29.75, weightKg = 18.0), // orphan Dec 1 seed!
                            com.tsuro.weights.model.LiftHistoryPoint(date = t0 + 1 * day, e1rm = 28.16, weightKg = 18.0),
                            com.tsuro.weights.model.LiftHistoryPoint(date = t0 + 16 * day, e1rm = 26.69, weightKg = 23.0),
                        ),
                    ),
                ),
            ),
            history = listOf(
                com.tsuro.weights.model.WorkoutHistoryEntry(
                    id = "h_ht_3", date = t0 + 23 * day, splitName = "Lower", mesoName = "Push W4",
                    highlights = listOf(com.tsuro.weights.model.WorkoutHighlight(name = "Hip Thrust Machine", summary = "2×[8,9] @ 69.8 kg")),
                ),
                com.tsuro.weights.model.WorkoutHistoryEntry(
                    id = "h_cp_2", date = t0 + 16 * day, splitName = "Upper", mesoName = "Progress W3",
                    highlights = listOf(com.tsuro.weights.model.WorkoutHighlight(name = "Seated Chest Press", summary = "3×[10,10,6] @ 23 kg")),
                ),
                com.tsuro.weights.model.WorkoutHistoryEntry(
                    id = "h_ht_2", date = t0 + 12 * day, splitName = "Lower", mesoName = "Build W2",
                    highlights = listOf(com.tsuro.weights.model.WorkoutHighlight(name = "Hip Thrust Machine", summary = "3×[7,8,8] @ 63 kg")),
                ),
                com.tsuro.weights.model.WorkoutHistoryEntry(
                    id = "h_ht_1", date = t0 + 7 * day, splitName = "Lower", mesoName = "Base W1",
                    highlights = listOf(com.tsuro.weights.model.WorkoutHighlight(name = "Hip Thrust Machine", summary = "3×[7,10,10] @ 56.3 kg")),
                ),
                com.tsuro.weights.model.WorkoutHistoryEntry(
                    id = "h_cp_1", date = t0 + 1 * day, splitName = "Upper", mesoName = "Base W1",
                    highlights = listOf(com.tsuro.weights.model.WorkoutHighlight(name = "Seated Chest Press", summary = "3×10 @ 18 kg")),
                ),
            ),
        )
        val areas = com.tsuro.weights.domain.ProgressAnalytics.computeAreaProgress(state, nowMs = t0 + 24 * day)
        val allLifts = areas.first { it.areaId == "all" }.lifts
        val htSeries = allLifts.first { it.stationId == hipThrust.id }
        val cpSeries = allLifts.first { it.stationId == chestPress.id }
        assertTrue("Hip Thrust 56.3->69.8 kg must show strong positive gain (got ${htSeries.deltaPct}%)", htSeries.deltaPct > 15.0)
        assertTrue("Chest Press 18->23 kg must strip Dec 1 orphan seed and show strong gain (got ${cpSeries.deltaPct}%)", cpSeries.deltaPct > 20.0)
        assertTrue("latestWorkingDisplay should include rep summary, got '${htSeries.latestWorkingDisplay}'", htSeries.latestWorkingDisplay.contains("×"))

        // 2. First real exposure on an uncalibrated high seed must snap directly to measured e1RM (no 65% seed drag)
        val uncalState = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                lifts = mapOf(
                    hipThrust.id to LiftRecord(e1rm = 114.0, lastWorkingKg = 80.0, calibrated = false),
                ),
            ),
            activeSession = com.tsuro.weights.model.WorkoutSession(
                id = "sess_first", phase = "active", splitId = "lower_a", splitName = "Lower",
                steps = listOf(
                    WorkoutStep(
                        stationId = hipThrust.id, stationName = hipThrust.name, type = "lift", done = true,
                        sets = listOf(
                            LiftSet(kind = "work", setIndex = 1, targetReps = 10, repMin = 8, repMax = 10, rir = 2, weightKg = 56.3, done = true, actualReps = 10),
                            LiftSet(kind = "work", setIndex = 2, targetReps = 10, repMin = 8, repMax = 10, rir = 2, weightKg = 56.3, done = true, actualReps = 10),
                        ),
                    ),
                ),
            ),
        )
        val afterFirst = PlannerEngine.finalizeSessionToPlan(uncalState, nowMs = t0 + 25 * day)
        val expectedFirst = ScienceEngine.estimate1RM(56.3, 10, 2)
        assertEquals("Uncalibrated first real workout must snap directly to measured e1RM", expectedFirst, afterFirst.athlete.lifts[hipThrust.id]!!.e1rm, 0.2)

        // 3. Doing MORE sets & MORE reps at the same weight in Push W4 (RIR=1) vs Progress W3 (RIR=2) must NOT drop e1RM
        val ultraRow = FloorCatalog.getMachineById("m_ultra_row")!!
        val w4State = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                lifts = mapOf(
                    ultraRow.id to LiftRecord(
                        e1rm = 44.05, lastWorkingKg = 32.0, lastReps = listOf(8, 8, 8), calibrated = true,
                    ),
                ),
            ),
            activeSession = com.tsuro.weights.model.WorkoutSession(
                id = "sess_w4", phase = "active", splitId = "upper_push_pull", splitName = "Upper",
                steps = listOf(
                    WorkoutStep(
                        stationId = ultraRow.id, stationName = ultraRow.name, type = "lift", done = true,
                        sets = listOf(
                            LiftSet(kind = "work", setIndex = 1, targetReps = 8, repMin = 8, repMax = 10, rir = 1, weightKg = 32.0, done = true, actualReps = 8),
                            LiftSet(kind = "work", setIndex = 2, targetReps = 8, repMin = 8, repMax = 10, rir = 1, weightKg = 32.0, done = true, actualReps = 8),
                            LiftSet(kind = "work", setIndex = 3, targetReps = 8, repMin = 8, repMax = 10, rir = 1, weightKg = 32.0, done = true, actualReps = 8),
                            LiftSet(kind = "work", setIndex = 4, targetReps = 8, repMin = 8, repMax = 10, rir = 1, weightKg = 32.0, done = true, actualReps = 9),
                        ),
                    ),
                ),
            ),
        )
        val afterW4 = PlannerEngine.finalizeSessionToPlan(w4State, nowMs = t0 + 26 * day)
        assertTrue(
            "Matching/beating previous load & reps with more sets in W4 (RIR=1) must not reduce e1RM (got ${afterW4.athlete.lifts[ultraRow.id]!!.e1rm})",
            afterW4.athlete.lifts[ultraRow.id]!!.e1rm >= 44.05,
        )
    }

    @Test
    fun testZone2RhrTrackingHrVerificationAndSmartPlannerCoupling() {
        val now = java.time.LocalDate.of(2026, 12, 27)
            .atTime(12, 0)
            .atZone(java.time.ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli() // Sunday 2026-12-27 12:00 (so now - 5d..now are all in this ISO week)
        val day = 86_400_000L

        // 1. HealthConnectManager.computeHrZoneMinutes scores Karvonen Zone 2 (60-70% HRR) & VO2 (>=85% HRR) accurately
        //    RHR=70, MaxHR=180 -> HRR=110 -> Z2 = 136..147 bpm (tolerance 133..151), VO2 >= 164 bpm
        val samples = buildList {
            // 20 min in Zone 2 (142 bpm, 1 sample/min)
            for (m in 0 until 20) add((now - (30 - m) * 60_000L) to 142)
            // 10 min in VO2 (170 bpm, 1 sample/min)
            for (m in 20 until 30) add((now - (30 - m) * 60_000L) to 170)
        }
        val (z2Min, vo2Min, bpmPair) = HealthConnectManager.computeHrZoneMinutes(
            samples = samples,
            durationMin = 30,
            restingHr = 70,
            maxHr = 180,
        )
        assertTrue("Expected ~20m Zone 2 from HR samples, got $z2Min", z2Min in 18..22)
        assertTrue("Expected ~10m VO2 from HR samples, got $vo2Min", vo2Min in 8..11)
        assertNotNull(bpmPair.first)
        assertEquals(170, bpmPair.second)

        // 2. ProgressAnalytics.computeZone2Summary unifies standalone app + HC outside + gym finisher without double-counting
        val stateWithZ2 = WeightsState(
            athlete = AthleteProfile(
                onboarded = true,
                goals = listOf("max_strength"),
                daysPerWeek = 3,
                targetMinutes = 60,
                baselineRhr = 72,
                todayRhr = 68,
                maxHr = 182,
                weeklyZone2TargetMin = 120,
                rhrHistory = listOf(
                    com.tsuro.weights.model.MetricTrendPoint(date = now - 21 * day, value = 73.0, source = "hc"),
                    com.tsuro.weights.model.MetricTrendPoint(date = now - 14 * day, value = 72.0, source = "hc"),
                    com.tsuro.weights.model.MetricTrendPoint(date = now - 7 * day, value = 70.0, source = "hc"),
                    com.tsuro.weights.model.MetricTrendPoint(date = now - 1 * day, value = 68.0, source = "hc"),
                ),
                zone2Logs = listOf(
                    com.tsuro.weights.model.CardioSessionLog(
                        id = "z2_app_1", date = now - 2 * day, durationMin = 45, zone2Min = 42,
                        modality = "treadmill", label = "Incline Walk", source = "app", avgBpm = 140, avgKmh = 6.0,
                    ),
                    com.tsuro.weights.model.CardioSessionLog(
                        id = "z2_app_2", date = now - 1 * day, durationMin = 50, zone2Min = 48,
                        modality = "treadmill", label = "Incline Walk", source = "app", avgBpm = 138, avgKmh = 6.5,
                    ),
                ),
            ),
            wearable = com.tsuro.weights.model.WearablePrefsState(
                googleHealthSummary = com.tsuro.weights.model.HealthSummary(
                    syncedAt = now,
                    recentCardioSessions = listOf(
                        // Duplicate timestamp within 10m of z2_app_1 -> must NOT double-count!
                        com.tsuro.weights.model.CardioSessionLog(
                            id = "hc_dup", date = now - 2 * day + 5 * 60_000L, durationMin = 45, zone2Min = 40,
                            modality = "treadmill", label = "Garmin Run", source = "hc", avgBpm = 140,
                        ),
                        // Distinct outside bike ride -> MUST count!
                        com.tsuro.weights.model.CardioSessionLog(
                            id = "hc_bike", date = now - 3 * day, durationMin = 40, zone2Min = 35,
                            modality = "outdoor_bike", label = "Outdoor Cycling", source = "hc", avgBpm = 141,
                        ),
                    ),
                ),
            ),
            history = listOf(
                com.tsuro.weights.model.WorkoutHistoryEntry(
                    id = "gym_1", date = now - 4 * day, splitName = "Upper Pull, Push & Core", durationMin = 55, totalSets = 12, cardioMin = 15,
                ),
            ),
        )
        val z2Summary = com.tsuro.weights.domain.ProgressAnalytics.computeZone2Summary(stateWithZ2, nowMs = now)
        assertEquals("Should sum 42 + 48 + 35 + 15 = 140m (deduping hc_dup)", 140, z2Summary.thisWeekZone2Min)
        assertTrue("RHR delta should be negative (-3.5 bpm), got ${z2Summary.rhrDeltaBpm}", (z2Summary.rhrDeltaBpm ?: 0.0) < -2.0)
        assertEquals("Efficiency curve should have 2 treadmill points", 2, z2Summary.efficiencyPoints.size)
        assertTrue("Efficiency should improve from 6.0@140 to 6.5@138", (z2Summary.deltaEfficiencyKmh ?: 0.0) > 0.3)

        // 3. When weekly Zone 2 target is met (140/120m), non-VO2 gym day auto-skips Zone 2 finisher, while VO2 day stays intact!
        val upperMet = PlannerEngine.createDynamicSession(stateWithZ2, requestedSplitId = "upper_push_pull", nowMs = now)
        assertTrue("Non-VO2 gym day should skip Z2 finisher once weekly target is met", upperMet.steps.none { it.type == "cardio" })
        assertTrue("Adaptation should explain Zone 2 goal met", upperMet.adaptations.any { it.contains("Zone 2 goal met") })

        val vo2Met = PlannerEngine.createDynamicSession(stateWithZ2, requestedSplitId = "power_vo2", nowMs = now)
        assertTrue("VO2max day MUST keep its VO2max intervals even after Zone 2 target is met", vo2Met.steps.any { it.type == "cardio" && it.cardioMode == "vo2_4x3" })

        // 4. When 3/3 strength sessions are already done this week and Zone 2 still has minutes remaining,
        //    planner proactively proposes dedicated cardio_core Zone 2 (35-45 min) for RHR!
        val threeLiftsDoneState = stateWithZ2.copy(
            athlete = stateWithZ2.athlete.copy(
                zone2Logs = emptyList(),
                lastWorkoutAt = now - 30 * 3_600_000L, // > 20h ago so normal recovery trigger doesn't fire
                sleepHours = 8.0,
            ),
            wearable = com.tsuro.weights.model.WearablePrefsState(),
            history = listOf(
                com.tsuro.weights.model.WorkoutHistoryEntry(id = "g1", date = now - 5 * day, splitName = "Upper", durationMin = 50, totalSets = 12, cardioMin = 15),
                com.tsuro.weights.model.WorkoutHistoryEntry(id = "g2", date = now - 3 * day, splitName = "Lower", durationMin = 50, totalSets = 12, cardioMin = 15),
                com.tsuro.weights.model.WorkoutHistoryEntry(id = "g3", date = now - 2 * day, splitName = "Force & VO₂max", durationMin = 55, totalSets = 12, cardioMin = 15),
            ),
        )
        val fourthDayPlan = PlannerEngine.createDynamicSession(threeLiftsDoneState, nowMs = now)
        assertEquals("4th day after 3/3 lifts with remaining Z2 minutes should propose cardio_core", "cardio_core", fourthDayPlan.splitId)
        val z2CardioStep = fourthDayPlan.steps.firstOrNull { it.type == "cardio" }
        assertNotNull(z2CardioStep)
        assertTrue("Dedicated 4th-day Zone 2 should be >= 30 min (got ${z2CardioStep!!.durationSec / 60}m)", z2CardioStep.durationSec >= 30 * 60)
    }

    @Test
    fun testFingerOverhaulBm2000WarmupAutoregulationBwControlAndRehabMode() {
        val now = 1_798_700_000_000L
        val baseAth = AthleteProfile(
            onboarded = true,
            bodyweightKg = 70.0,
            climberMode = true,
            fingerTraining = FingerTrainingState(
                mvc2Hand20mmKg = 90.0,
                mvcLeft20mmKg = 42.0,
                mvcRight20mmKg = 44.0,
                calibrated2Hand = true,
                calibrated1Arm = true,
                hasWeightBelt = false,
            ),
        )

        // 1. ZERO fake jugs across ALL 5 Beastmaker 2000 protocols
        for (pid in HangboardEngine.PROTOCOLS.keys) {
            val (_, steps) = HangboardEngine.buildHangboardPlan(baseAth, pid, now)
            assertFalse("Protocol $pid must never reference non-existent BM2000 jugs", steps.any { it.edgeMm == 35 || it.holdLabel.contains("jug", ignoreCase = true) || it.gripTitle.contains("jug", ignoreCase = true) })
            assertEquals("Protocol $pid must begin with off-board tendon glides", "glide", steps.first().kind)
        }

        // 2. Effective 1-Arm Max volume & tendon warm-up ladder (~49s high-tension TUT/hand + >= 55s alternating rest -> ~2m same-hand PCr recovery)
        val (_, oneArmPlan) = HangboardEngine.buildHangboardPlan(baseAth, "max_1arm", now)
        val oneArmWarmups = oneArmPlan.filter { it.kind == "glide" || it.kind == "warmup" }
        assertTrue("max_1arm must have progressive tendon warm-up ladder (>= 10 steps, got ${oneArmWarmups.size})", oneArmWarmups.size >= 10)
        val leftWork = oneArmPlan.filter { it.kind == "work" && it.hand == "left" }
        val rightWork = oneArmPlan.filter { it.kind == "work" && it.hand == "right" }
        assertEquals("Left arm should have 5 Half-Crimp + 2 Front-3 Drag = 7 work pulls", 7, leftWork.size)
        assertEquals("Right arm should have 5 Half-Crimp + 2 Front-3 Drag = 7 work pulls", 7, rightWork.size)
        assertTrue("Per-hand high-tension TUT should be >= 45s (got ${leftWork.sumOf { it.hangSec }}s)", leftWork.sumOf { it.hangSec } >= 45)
        assertTrue("Alternating rest should be >= 50s for ~2m same-hand PCr recovery", leftWork.first().restSec >= 50)

        // 3. 100% BW Ceiling Control on 2-Hand Max: No Belt -> 14mm MED (<= BW), Belt ON -> 20mm MAW with exact +beltLoadKg
        val (_, noBelt2H) = HangboardEngine.buildHangboardPlan(baseAth, "max_2hand", now)
        val noBeltWork = noBelt2H.filter { it.kind == "work" }
        assertEquals(5, noBeltWork.size)
        assertEquals("Without belt above BW, max_2hand switches to BM2000 14mm MED", 14, noBeltWork.first().edgeMm)
        assertTrue("Without belt, target must never exceed BW", noBeltWork.all { it.targetKg <= 70.0 && it.beltLoadKg == 0.0 })

        val beltAth = baseAth.copy(fingerTraining = baseAth.fingerTraining.copy(hasWeightBelt = true))
        val (_, belt2H) = HangboardEngine.buildHangboardPlan(beltAth, "max_2hand", now)
        val beltWork = belt2H.filter { it.kind == "work" }
        assertEquals("With weight belt ON, max_2hand stays on 20mm MAW", 20, beltWork.first().edgeMm)
        assertTrue("With weight belt ON above BW, must prescribe positive beltLoadKg (got ${beltWork.first().beltLoadKg})", beltWork.first().beltLoadKg >= 8.0)

        // 4. Live Pull-to-Pull Autoregulation: independent per-hand upward learning & downward fatigue adjustment
        val firstLeftWorkIdx = oneArmPlan.indexOfFirst { it.kind == "work" && it.hand == "left" && it.gripType == "half_crimp" }
        val firstRightWorkIdx = oneArmPlan.indexOfFirst { it.kind == "work" && it.hand == "right" && it.gripType == "half_crimp" }
        val origLeftTarget = oneArmPlan[firstLeftWorkIdx].targetKg
        val origRightTarget = oneArmPlan[firstRightWorkIdx].targetKg

        // Left pulls strongly above maxKg -> remaining Left Half-Crimp sets auto-tune UP, Right stays unchanged!
        val afterStrongLeft = oneArmPlan.toMutableList().also {
            it[firstLeftWorkIdx] = it[firstLeftWorkIdx].copy(done = true, peakKg = origLeftTarget + 6.0, meanKg = origLeftTarget + 5.0)
        }
        val tunedUp = HangboardEngine.autoregulateRemainingIntervals(
            intervals = afterStrongLeft,
            completedIndex = firstLeftWorkIdx,
            isCalibrated1Arm = true,
            isCalibrated2Hand = true,
            bodyweightKg = 70.0,
            hasWeightBelt = false,
        )
        val nextLeftWork = tunedUp.drop(firstLeftWorkIdx + 1).first { it.kind == "work" && it.hand == "left" && it.gripType == "half_crimp" }
        assertTrue("Remaining Left sets must learn upward (${nextLeftWork.targetKg} > $origLeftTarget)", nextLeftWork.targetKg > origLeftTarget)
        assertTrue("Auto-tune note must explain Left bump", nextLeftWork.autoTuneNote.contains("L"))
        assertEquals("Right arm targets must remain unaffected by Left pull", origRightTarget, tunedUp[firstRightWorkIdx].targetKg, 0.01)

        // Right drops > 7% below minKg (fatigue) -> remaining Right sets ease DOWN automatically!
        val afterFatiguedRight = tunedUp.toMutableList().also {
            it[firstRightWorkIdx] = it[firstRightWorkIdx].copy(done = true, peakKg = origRightTarget - 6.0, meanKg = origRightTarget * 0.80)
        }
        val tunedDown = HangboardEngine.autoregulateRemainingIntervals(
            intervals = afterFatiguedRight,
            completedIndex = firstRightWorkIdx,
            isCalibrated1Arm = true,
            isCalibrated2Hand = true,
            bodyweightKg = 70.0,
            hasWeightBelt = false,
        )
        val nextRightWork = tunedDown.drop(firstRightWorkIdx + 1).first { it.kind == "work" && it.hand == "right" && it.gripType == "half_crimp" }
        assertTrue("Remaining Right sets must ease down on fatigue (${nextRightWork.targetKg} < $origRightTarget)", nextRightWork.targetKg < origRightTarget)

        // 5. Asymmetric Injured Finger Mode: Healthy Cross-Education Max (88%) + Injured Baar 3LD Open-Hand (30s @ 40%) + Pain Adaptation
        val injuredAth = baseAth.copy(
            fingerTraining = baseAth.fingerTraining.copy(
                injuredHand = "right",
                injuredFinger = "ring",
                rehabIntensityPct = 0.40,
            ),
        )
        val rehabRec = HangboardEngine.recommendFingerProtocol(injuredAth, now)
        assertEquals("Configured injuredHand should auto-recommend rehab_asymmetric", "rehab_asymmetric", rehabRec.protocolId)

        val (_, rehabPlan) = HangboardEngine.buildHangboardPlan(injuredAth, "rehab_asymmetric", now)
        val healthyWork = rehabPlan.filter { it.kind == "work" }
        val injuredRehab = rehabPlan.filter { it.kind == "rehab" }
        assertEquals("Healthy (left) hand gets 5 cross-education max pulls", 5, healthyWork.size)
        assertTrue("All healthy max pulls must be on left hand Half-Crimp", healthyWork.all { it.hand == "left" && it.gripType == "half_crimp" })
        assertEquals("Injured (right) hand gets 4 Baar 3LD active-recovery holds", 4, injuredRehab.size)
        assertTrue("All injured rehab holds must be 30s open-hand on right hand", injuredRehab.all { it.hand == "right" && it.gripType == "open_hand" && it.hangSec == 30 })

        // Pain >= 4/10 on Rehab Set 1 immediately eases remaining Rehab sets by 15% and lowers rehabIntensityPct on save!
        val firstRehabIdx = rehabPlan.indexOfFirst { it.kind == "rehab" }
        val origRehabKg = rehabPlan[firstRehabIdx].targetKg
        val withPain = HangboardEngine.adjustRehabForPain(rehabPlan, firstRehabIdx, painScore = 5)
        val nextRehabKg = withPain.drop(firstRehabIdx + 1).first { it.kind == "rehab" }.targetKg
        assertTrue("Pain >= 4/10 must immediately lower remaining rehab sets ($nextRehabKg < $origRehabKg)", nextRehabKg < origRehabKg)

        val completedRehabPain = withPain.map { it.copy(done = true, peakKg = it.targetKg, meanKg = it.targetKg) }
        val afterPainSave = HangboardEngine.finalizeHangboardWorkout(WeightsState(athlete = injuredAth), "rehab_asymmetric", completedRehabPain, now)
        assertTrue(
            "Saving a session with pain >= 4/10 must reduce next session's rehabIntensityPct (got ${afterPainSave.athlete.fingerTraining.rehabIntensityPct})",
            afterPainSave.athlete.fingerTraining.rehabIntensityPct < 0.40,
        )

        // Pain-free (<= 2/10) rehab session gently progresses rehabIntensityPct (+2.5%) for next time!
        val completedPainFree = rehabPlan.map {
            it.copy(done = true, peakKg = it.targetKg, meanKg = it.targetKg, painScore = if (it.kind == "rehab") 1 else null)
        }
        val afterPainFreeSave = HangboardEngine.finalizeHangboardWorkout(WeightsState(athlete = injuredAth), "rehab_asymmetric", completedPainFree, now)
        assertTrue(
            "Pain-free 3LD rehab session should gently progress rehabIntensityPct (+2.5%, got ${afterPainFreeSave.athlete.fingerTraining.rehabIntensityPct})",
            afterPainFreeSave.athlete.fingerTraining.rehabIntensityPct > 0.40,
        )
    }

    @Test
    fun testPulleyInjurySeverityTiersAcuteRuptureReloadPartialTearAndSlightPain() {
        val now = 1_798_700_000_000L
        val baseAth = AthleteProfile(
            onboarded = true,
            bodyweightKg = 70.0,
            climberMode = true,
            fingerTraining = FingerTrainingState(
                mvc2Hand20mmKg = 86.0,
                mvcLeft20mmKg = 42.0,
                mvcRight20mmKg = 44.0,
                calibrated2Hand = true,
                calibrated1Arm = true,
                injuredHand = "right",
                injuredFinger = "ring",
            ),
        )

        // 1. FULL RUPTURE · ACUTE (Grade III–IV, Wks 1–6): ZERO board load on injured right hand across ALL protocols!
        val acuteAth = baseAth.copy(
            fingerTraining = baseAth.fingerTraining.copy(
                injurySeverity = "full_rupture_acute",
                injuryOnsetAt = now - 14 * 86_400_000L, // Wk 3
                rehabIntensityPct = 0.40, // must normalize down to 0.0!
            ),
        )
        val normAcute = HangboardEngine.normalizeFingerTraining(acuteAth.fingerTraining, 70.0)
        assertEquals("Acute full rupture must force rehabIntensityPct = 0.0", 0.0, normAcute.rehabIntensityPct, 0.001)

        val (_, acuteRehabPlan) = HangboardEngine.buildHangboardPlan(acuteAth, "rehab_asymmetric", now)
        assertTrue(
            "Acute rupture rehab plan must have ZERO board-loaded steps on injured right hand",
            acuteRehabPlan.none { it.edgeMm > 0 && (it.hand == "right" || it.hand == "both") },
        )
        assertTrue(
            "Acute rupture must still train healthy left hand (5 Half-Crimp + 2 Front-3 Drag cross-education)",
            acuteRehabPlan.count { it.kind == "work" && it.hand == "left" } == 7,
        )
        assertTrue(
            "Acute rupture should include off-board tendon glides for injured right hand",
            acuteRehabPlan.any { it.kind == "glide" && it.edgeMm == 0 && it.hand == "right" },
        )

        val (_, acuteSubmaxPlan) = HangboardEngine.buildHangboardPlan(acuteAth, "submax_daily", now)
        assertTrue(
            "Acute rupture submax_daily must also put ZERO board load on injured right hand",
            acuteSubmaxPlan.none { it.edgeMm > 0 && (it.hand == "right" || it.hand == "both") },
        )

        val (_, acutePeakPlan) = HangboardEngine.buildHangboardPlan(acuteAth, "peak_test", now)
        assertTrue(
            "Peak test with injured right hand must not warm up or test injured right hand",
            acutePeakPlan.none { it.edgeMm > 0 && (it.hand == "right" || it.hand == "both") },
        )

        // 2. FULL RUPTURE · RELOAD (Grade III–IV, Wk 6+): ultra-light 15% open-hand ONLY, strict cap 40%, stricter pain >= 3/10 ease!
        val reloadAth = baseAth.copy(
            fingerTraining = baseAth.fingerTraining.copy(
                injurySeverity = "full_rupture_reloading",
                injuryOnsetAt = now - 49 * 86_400_000L, // Wk 8
                rehabIntensityPct = 0.15,
            ),
        )
        val (_, reloadPlan) = HangboardEngine.buildHangboardPlan(reloadAth, "rehab_asymmetric", now)
        val reloadRehabSteps = reloadPlan.filter { it.kind == "rehab" }
        assertEquals("Rupture Reload prescribes conservative 3×30s open-hand sets", 3, reloadRehabSteps.size)
        assertTrue("Rupture Reload must be strictly open_hand on 20mm", reloadRehabSteps.all { it.gripType == "open_hand" && it.hand == "right" })
        assertTrue("15% of 44 kg should be ~6.5 kg (got ${reloadRehabSteps.first().targetKg})", reloadRehabSteps.first().targetKg in 6.0..7.0)

        // Pain = 3/10 ALREADY eases remaining sets on Rupture Reload (stricter than Slight Pain's >= 4/10!)
        val firstReloadIdx = reloadPlan.indexOfFirst { it.kind == "rehab" }
        val reloadOrigKg = reloadPlan[firstReloadIdx].targetKg
        val reloadEased = HangboardEngine.adjustRehabForPain(reloadPlan, firstReloadIdx, painScore = 3, injurySeverity = "full_rupture_reloading")
        val reloadNextKg = reloadEased.drop(firstReloadIdx + 1).first { it.kind == "rehab" }.targetKg
        assertTrue("On full_rupture_reloading, pain 3/10 must ease remaining rehab sets ($reloadNextKg < $reloadOrigKg)", reloadNextKg < reloadOrigKg)

        // Cap enforcement: even if user passed 0.65 into full_rupture_reloading, normalize clamps to 0.40!
        val clampedReload = HangboardEngine.normalizeFingerTraining(
            reloadAth.fingerTraining.copy(rehabIntensityPct = 0.65),
            70.0,
        )
        assertEquals("Rupture Reload must cap rehabIntensityPct at 40%", 0.40, clampedReload.rehabIntensityPct, 0.001)

        // 3. PARTIAL TEAR (Grade II): open-hand only in submax_daily too (never half-crimp on injured hand!), capped at 50%
        val tearAth = baseAth.copy(
            fingerTraining = baseAth.fingerTraining.copy(
                injurySeverity = "partial_tear",
                rehabIntensityPct = 0.25,
            ),
        )
        val (_, tearSubmax) = HangboardEngine.buildHangboardPlan(tearAth, "submax_daily", now)
        assertTrue(
            "Partial tear submax_daily must never put injured right hand into half_crimp",
            tearSubmax.none { (it.hand == "right" || it.hand == "both") && it.gripType == "half_crimp" },
        )
        val clampedTear = HangboardEngine.normalizeFingerTraining(
            tearAth.fingerTraining.copy(rehabIntensityPct = 0.65),
            70.0,
        )
        assertEquals("Partial tear must cap rehabIntensityPct at 50%", 0.50, clampedTear.rehabIntensityPct, 0.001)
    }
}





