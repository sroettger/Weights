package com.tsuro.weights

import com.tsuro.weights.data.GeminiCoachClient
import com.tsuro.weights.domain.PlannerEngine
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.domain.SessionTweakEngine
import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.SessionTweaks
import com.tsuro.weights.model.WeightsJson
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.model.WorkoutSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SessionTweakTest {
    private val now = 1_700_000_000_000L

    private fun baseState(climber: Boolean = true, splitLast: String = "finger_safe_lower"): WeightsState = WeightsState(
        athlete = AthleteProfile(
            onboarded = true,
            name = "Stephen",
            goals = listOf("max_strength"),
            climberMode = climber,
            lifts = ScienceEngine.buildSeedLifts(now),
            lastWorkoutAt = now - 48 * 3_600_000L,
            lastSplitId = splitLast,
        ),
    )

    private fun workSets(s: WorkoutSession) = s.steps.sumOf { st -> st.sets.count { it.kind == "work" } }
    private fun lifts(s: WorkoutSession) = s.steps.filter { it.type == "lift" }

    @Test
    fun durationReallyChangesThePlanAndLandsNearTarget() {
        val st = baseState()
        val results = listOf(20, 30, 45, 60, 75, 90).associateWith { m ->
            PlannerEngine.createDynamicSession(st, requestedSplitId = "upper_push_pull", nowMs = now, tweaks = SessionTweaks(durationMin = m))
        }
        results.forEach { (m, s) ->
            println("upper_push_pull $m min → est ${s.estimatedMin} min, ${lifts(s).size} lifts, ${workSets(s)} sets, cardio ${s.steps.filter { it.type == "cardio" }.sumOf { it.durationSec } / 60}m")
        }
        for (m in listOf(30, 45, 60, 75)) {
            val s = results.getValue(m)
            assertTrue("$m min target, estimate ${s.estimatedMin}", abs(s.estimatedMin - m) <= 7)
        }
        val s30 = results.getValue(30)
        val s45 = results.getValue(45)
        val s60 = results.getValue(60)
        assertTrue(s30.estimatedMin < s45.estimatedMin && s45.estimatedMin < s60.estimatedMin)
        assertTrue(workSets(s30) < workSets(s45))
        assertTrue(workSets(s45) < workSets(s60))
    }

    @Test
    fun tiredSwapsVo2ForZone2ShortensAndKeepsLoads() {
        val st = baseState()
        val normal = PlannerEngine.createDynamicSession(st, requestedSplitId = "power_vo2", nowMs = now)
        val tired = PlannerEngine.createDynamicSession(st, requestedSplitId = "power_vo2", nowMs = now, tweaks = SessionTweaks(tired = true))
        assertEquals("vo2_4x3", normal.steps.last { it.type == "cardio" }.cardioMode)
        assertEquals("zone2", tired.steps.last { it.type == "cardio" }.cardioMode)
        assertTrue("tired ${tired.estimatedMin} < normal ${normal.estimatedMin}", tired.estimatedMin < normal.estimatedMin)
        assertTrue(tired.durationTargetMin < normal.durationTargetMin)
        // Same station → same working load (tired does not discount weights)
        for (t in lifts(tired)) {
            val n = lifts(normal).firstOrNull { it.stationId == t.stationId } ?: continue
            assertEquals(n.sets.first { it.kind == "work" }.weightKg, t.sets.first { it.kind == "work" }.weightKg, 0.001)
        }
        assertTrue(tired.adaptations.any { it.startsWith("Tired") && it.contains("Zone 2") })
    }

    @Test
    fun tweaksSurviveHealthConnectStyleRebuildAndSerialization() {
        val st = baseState()
        val first = PlannerEngine.createDynamicSession(st, nowMs = now)
        val removeId = lifts(first).last().stationId
        val tweaks = SessionTweaks(
            durationMin = 30,
            avoidJoints = listOf("knee"),
            skipCardio = true,
            removedStationIds = listOf(removeId),
            addedStationIds = listOf("m_hip_thrust"),
        )
        val tweaked = PlannerEngine.rebuildPreservingProgress(st.copy(activeSession = first), tweaks, now)
        // Round-trip through persistence JSON
        val restored = WeightsJson.decodeFromString(WorkoutSession.serializer(), WeightsJson.encodeToString(WorkoutSession.serializer(), tweaked))
        assertEquals(tweaks, restored.tweaks)

        // Simulate Health Connect refresh: new readiness, rebuild from the stored tweaks
        val synced = st.copy(athlete = st.athlete.copy(todayRhr = 63), activeSession = restored)
        val rebuilt = PlannerEngine.rebuildPreservingProgress(synced, restored.tweaks, now + 60_000)
        assertEquals(restored.tweaks, rebuilt.tweaks)
        assertTrue(rebuilt.steps.none { it.type == "cardio" })
        assertTrue(rebuilt.steps.none { it.stationId == removeId })
        assertTrue(rebuilt.steps.any { it.stationId == "m_hip_thrust" })
        assertTrue(abs(rebuilt.estimatedMin - 30) <= 7)
    }

    @Test
    fun rebuildKeepsCompletedWork() {
        val st = baseState()
        val sess = PlannerEngine.createDynamicSession(st, nowMs = now)
        val liftIdx = sess.steps.indexOfFirst { it.type == "lift" }
        val done = sess.steps.mapIndexed { i, step ->
            when {
                step.type == "warmup" -> step.copy(done = true)
                i == liftIdx -> step.copy(sets = step.sets.mapIndexed { j, s -> if (j == 0) s.copy(done = true, actualReps = 8) else s })
                else -> step
            }
        }
        val active = sess.copy(steps = done, phase = "active", startedAt = now, currentStepIndex = liftIdx)
        val rebuilt = PlannerEngine.rebuildPreservingProgress(st.copy(activeSession = active), SessionTweaks(tired = true), now)
        assertEquals(active.id, rebuilt.id)
        assertEquals("active", rebuilt.phase)
        assertEquals(1, rebuilt.steps.count { it.type == "warmup" })
        assertTrue(rebuilt.steps.first { it.type == "warmup" }.done)
        val keptLift = rebuilt.steps.first { it.stationId == done[liftIdx].stationId }
        assertTrue(keptLift.sets.first().done)
        assertEquals(1, rebuilt.steps.count { it.stationId == done[liftIdx].stationId })
        assertEquals(keptLift.id, rebuilt.steps[rebuilt.currentStepIndex].id)
    }

    @Test
    fun localParserHandlesCompoundNote() {
        val st = baseState()
        val sess = PlannerEngine.createDynamicSession(st, nowMs = now)
        val s2 = st.copy(activeSession = sess)
        val plan = SessionTweakEngine.parseFeedbackLocally("Only 30 min today, my knee hurts and skip cardio", s2)
        assertEquals(30, plan.durationMin)
        assertEquals("on", plan.skipCardio)
        assertTrue("knee" in plan.avoidJoints)
        assertEquals("unchanged", plan.tired)
        assertTrue(plan.understood)

        val grip = SessionTweakEngine.parseFeedbackLocally("grip is tired from climbing", s2)
        assertTrue("fingers" in grip.avoidJoints)
        assertEquals("unchanged", grip.tired)

        val tired = SessionTweakEngine.parseFeedbackLocally("slept badly, add glutes, no leg curl", s2)
        assertEquals("on", tired.tired)
        assertTrue("m_hip_thrust" in tired.addStations)
        assertTrue("m_leg_curl" in tired.removeStations)

        val swap = SessionTweakEngine.parseFeedbackLocally("swap chest press for shoulder press", s2)
        assertEquals("m_chest_press", swap.swaps.single().from)
        assertEquals("m_shoulder_press", swap.swaps.single().to)

        val backPain = SessionTweakEngine.parseFeedbackLocally("lower back is tight", s2)
        assertTrue("lower_back" in backPain.avoidJoints)
        assertEquals("unchanged", backPain.split)

        val nonsense = SessionTweakEngine.parseFeedbackLocally("banana", s2)
        assertFalse(nonsense.understood)
    }

    @Test
    fun feedbackPipelineAppliesAndPersists() {
        val st = baseState()
        val sess = PlannerEngine.createDynamicSession(st, requestedSplitId = "power_vo2", nowMs = now)
        val next = PlannerEngine.applyPreWorkoutFeedback(st.copy(activeSession = sess), "exhausted, knee hurts")
        val out = next.activeSession!!
        assertTrue(out.tweaks.tired)
        assertTrue("knee" in out.tweaks.avoidJoints)
        assertEquals("zone2", out.steps.last { it.type == "cardio" }.cardioMode)
        assertEquals("power_vo2", out.splitId)
        val pains = PlannerEngine.activePainJoints(st.athlete, now) + "knee"
        val unsafe = lifts(out).mapNotNull { com.tsuro.weights.domain.FloorCatalog.getMachineById(it.stationId) }
            .filterNot { PlannerEngine.isJointSafe(it, pains) }
        assertTrue("knee-unsafe stations left: ${unsafe.map { it.id }}", unsafe.isEmpty())
    }

    @Test
    fun swapAndExtensionAreRememberedAcrossRebuilds() {
        val st = baseState()
        val sess = PlannerEngine.createDynamicSession(st, requestedSplitId = "upper_push_pull", nowMs = now)
        val idx = sess.steps.indexOfFirst { it.stationId == "m_chest_press" }
        assertTrue(idx >= 0)
        var state = PlannerEngine.swapStepToMachine(st.copy(activeSession = sess), idx, "m_shoulder_press")
        state = PlannerEngine.appendExtensionStep(state, "m_calf")
        val rebuilt = PlannerEngine.rebuildPreservingProgress(state, state.activeSession!!.tweaks.copy(durationMin = 60), now)
        assertTrue(rebuilt.steps.none { it.stationId == "m_chest_press" })
        assertTrue(rebuilt.steps.any { it.stationId == "m_shoulder_press" })
        assertTrue(rebuilt.steps.any { it.stationId == "m_calf" })
    }

    @Test
    fun applyPlanMergesAndResets() {
        val base = SessionTweaks(durationMin = 45, tired = true, avoidJoints = listOf("knee"))
        val plan = com.tsuro.weights.domain.AiTweakPlan(
            feelStrong = "on",
            clearJoints = listOf("knee"),
            addStations = listOf("m_hip_thrust", "bogus"),
            cardioMode = "vo2_4x3",
        )
        val merged = SessionTweakEngine.applyPlan(base, plan)
        assertTrue(merged.feelStrong)
        assertFalse(merged.tired)
        assertTrue(merged.avoidJoints.isEmpty())
        assertEquals(listOf("m_hip_thrust"), merged.addedStationIds)
        assertEquals("vo2_4x3", merged.cardioMode)
        assertEquals(45, merged.durationMin)
        val reset = SessionTweakEngine.applyPlan(merged, com.tsuro.weights.domain.AiTweakPlan(reset = true))
        assertTrue(reset.isDefault)
    }

    @Test
    fun geminiResponseParsingToleratesFences() {
        val body = """
            {"candidates":[{"content":{"parts":[{"text":"```json\n{\"durationMin\":35,\"split\":\"unchanged\",\"tired\":\"on\",\"feelStrong\":\"unchanged\",\"skipCardio\":\"unchanged\",\"cardioMode\":\"unchanged\",\"loadStepDelta\":0,\"avoidJoints\":[\"shoulder\"],\"reply\":\"Shorter and shoulder-safe.\"}\n```"}]}}]}
        """.trimIndent()
        val plan = GeminiCoachClient.parsePlanFromResponse(body)
        assertEquals(35, plan.durationMin)
        assertEquals("on", plan.tired)
        assertEquals(listOf("shoulder"), plan.avoidJoints)
        assertEquals("Shorter and shoulder-safe.", plan.reply)
    }

    @Test
    fun geminiModelsListFiltersNonTextAndSortsNewestFirst() {
        val body = """
            {
              "models": [
                {"name":"models/gemini-2.5-pro","displayName":"Gemini 2.5 Pro","supportedGenerationMethods":["generateContent","countTokens"]},
                {"name":"models/gemini-3.5-flash-lite","displayName":"Gemini 3.5 Flash-Lite","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-3.8-flash","displayName":"Gemini 3.8 Flash","description":"Fast multimodal model","supportedGenerationMethods":["generateContent","countTokens"]},
                {"name":"models/gemini-3.8-flash-001","displayName":"Gemini 3.8 Flash 001","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-4-neon","displayName":"Gemini 4 Neon","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemma-4-31b-it","displayName":"Gemma 4 31B IT","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-3.8-flash-tts","displayName":"Gemini 3.8 Flash TTS","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-embedding-2","displayName":"Gemini Embedding 2","supportedGenerationMethods":["embedContent"]},
                {"name":"models/imagen-4.0-generate-001","displayName":"Imagen 4.0","supportedGenerationMethods":["predict"]},
                {"name":"models/gemini-3.5-flash-image","displayName":"Gemini 3.5 Flash Image","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-3.8-flash","displayName":"Gemini 3.8 Flash Dup","supportedGenerationMethods":["generateContent"]}
              ],
              "nextPageToken": "page_2_tok"
            }
        """.trimIndent()

        val (rawPage, token) = GeminiCoachClient.parseModelsListPage(body)
        assertEquals("page_2_tok", token)
        assertTrue(rawPage.none { it.id.contains("tts") || it.id.contains("embedding") || it.id.contains("imagen") || it.id.contains("image") })

        val sorted = GeminiCoachClient.parseModelsListResponse(body)
        assertEquals(
            listOf(
                "gemini-4-neon",
                "gemini-3.8-flash",
                "gemini-3.8-flash-001",
                "gemini-3.5-flash-lite",
                "gemini-2.5-pro",
                "gemma-4-31b-it",
            ),
            sorted.map { it.id },
        )
        assertEquals("Gemini 3.8 Flash", sorted.first { it.id == "gemini-3.8-flash" }.displayName)
        assertEquals("Fast multimodal model", sorted.first { it.id == "gemini-3.8-flash" }.description)
    }

    @Test
    fun addAndRemoveSetPersistsAcrossRebuilds() {
        val st = baseState()
        val sess = PlannerEngine.createDynamicSession(st, requestedSplitId = "upper_push_pull", nowMs = now)
        val liftIdx = sess.steps.indexOfFirst { it.type == "lift" }
        assertTrue(liftIdx >= 0)
        val origStep = sess.steps[liftIdx]
        val origWorkCount = origStep.sets.count { it.kind == "work" }
        val lastWorkWeight = origStep.sets.last { it.kind == "work" }.weightKg

        val afterAdd = PlannerEngine.addSetToStep(st.copy(activeSession = sess), liftIdx)
        val addedSess = afterAdd.activeSession!!
        val addedStep = addedSess.steps[liftIdx]
        val addedWork = addedStep.sets.filter { it.kind == "work" }
        assertEquals(origWorkCount + 1, addedWork.size)
        assertEquals(lastWorkWeight, addedWork.last().weightKg, 0.001)
        assertEquals(origWorkCount + 1, addedWork.last().setIndex)
        assertFalse(addedWork.last().done)
        assertEquals(origWorkCount + 1, addedSess.tweaks.setCountOverrides[origStep.stationId])

        // Survives rebuildPreservingProgress (e.g. Health Connect refresh)
        val rebuilt = PlannerEngine.rebuildPreservingProgress(afterAdd, addedSess.tweaks, now + 60_000)
        val rebuiltStep = rebuilt.steps.first { it.stationId == origStep.stationId }
        assertEquals(origWorkCount + 1, rebuiltStep.sets.count { it.kind == "work" })

        // Removing an undone set trims back cleanly, and never removes below 1 undone work set
        val afterRemove = PlannerEngine.removeUndoneSetFromStep(afterAdd, liftIdx)
        val removedStep = afterRemove.activeSession!!.steps[liftIdx]
        assertEquals(origWorkCount, removedStep.sets.count { it.kind == "work" })

        var shrunk = afterRemove
        repeat(10) { shrunk = PlannerEngine.removeUndoneSetFromStep(shrunk, liftIdx) }
        assertEquals(1, shrunk.activeSession!!.steps[liftIdx].sets.count { it.kind == "work" && !it.done })
    }

    @Test
    fun describeDiffIsHonest() {
        val st = baseState()
        val a = PlannerEngine.createDynamicSession(st, nowMs = now)
        assertEquals("No change to the plan", SessionTweakEngine.describeDiff(a, a))
        val b = PlannerEngine.rebuildPreservingProgress(st.copy(activeSession = a), SessionTweaks(durationMin = 30), now)
        assertNotEquals("No change to the plan", SessionTweakEngine.describeDiff(a, b))
    }
}
