package com.example

import com.example.ui.face.BlinkPhase
import com.example.ui.face.BlinkStateMachine
import com.example.ui.face.FaceMatchDecision
import com.example.ui.face.FaceSignatureCodec
import com.example.ui.face.LivenessCommand
import com.example.ui.face.LivenessCommandGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FaceVerificationModelsTest {

    @Test
    fun registrationReturnsAllSixUniqueCommands() {
        val cmds = LivenessCommandGenerator.forRegistration(Random(42))
        assertEquals(6, cmds.size)
        assertEquals(LivenessCommand.entries.toSet(), cmds.toSet())
    }

    @Test
    fun verificationReturnsTwoDistinctRandomCommands() {
        val seen = mutableSetOf<List<LivenessCommand>>()
        repeat(15) { seed ->
            val cmds = LivenessCommandGenerator.forVerification(random = Random(seed))
            assertEquals(2, cmds.size)
            assertEquals(2, cmds.toSet().size)
            seen.add(cmds)
        }
        assertTrue("Expected randomized pairs across sessions", seen.size > 1)
    }

    @Test
    fun blinkStateMachineRejectsStaticPhotoAndAcceptsFullBlinkCycle() {
        val sm = BlinkStateMachine()
        assertEquals(BlinkPhase.WAITING_FOR_OPEN, sm.phase)

        // Static photo with eyes always open never passes
        repeat(10) {
            assertFalse(sm.update(0.95f, 0.92f))
        }
        assertEquals(BlinkPhase.WAITING_FOR_CLOSE, sm.phase)

        // Eyes close -> transitions to WAITING_FOR_REOPEN (still not complete)
        assertFalse(sm.update(0.12f, 0.15f))
        assertEquals(BlinkPhase.WAITING_FOR_REOPEN, sm.phase)

        // Static closed-eyes photo stays incomplete
        assertFalse(sm.update(0.10f, 0.10f))

        // Eyes reopen -> completes full blink
        assertTrue(sm.update(0.88f, 0.90f))
        assertEquals(BlinkPhase.COMPLETE, sm.phase)
    }

    @Test
    fun signatureCodecEncodesDecodesAndAveragesReliably() {
        val s1 = floatArrayOf(1f, 0.2f, -0.3f, 0.5f, 0.1f, -0.6f, 0.4f, 0.2f)
        val s2 = floatArrayOf(0.98f, 0.22f, -0.28f, 0.48f, 0.12f, -0.58f, 0.42f, 0.18f)
        val avg = FaceSignatureCodec.average(listOf(s1, s2))
        assertNotNull(avg)
        val encoded = FaceSignatureCodec.encode(avg!!)
        assertTrue(encoded.startsWith("v1:"))

        val decoded = FaceSignatureCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(s1.size, decoded!!.size)
        val selfScore = FaceSignatureCodec.cosineSimilarity(avg, decoded)
        assertTrue("Expected near-1.0 self similarity, got $selfScore", selfScore > 0.999f)
    }

    @Test
    fun signatureCodecRejectsInvalidOrBlankData() {
        assertNull(FaceSignatureCodec.decode(""))
        assertNull(FaceSignatureCodec.decode("v1:1,2,3"))
        assertNull(FaceSignatureCodec.decode("v1:1,2,NaN,4,5,6,7,8"))
    }

    @Test
    fun matchThresholdDefaultsTo75AndClampsMinimumTo75() {
        assertEquals(0.75f, FaceSignatureCodec.DEFAULT_MIN_MATCH_THRESHOLD, 0.0001f)
        assertEquals(0.75f, FaceSignatureCodec.clampThreshold(0.50f), 0.0001f)
        assertEquals(0.75f, FaceSignatureCodec.clampThreshold(0.65f), 0.0001f)
        assertEquals(0.85f, FaceSignatureCodec.clampThreshold(0.85f), 0.0001f)
        assertEquals(0.95f, FaceSignatureCodec.clampThreshold(1.00f), 0.0001f)
    }

    @Test
    fun evaluateMatchAcceptsAtOrAbove75AndRejectsBelow75() {
        val base = FaceSignatureCodec.normalize(floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))
        val encoded = FaceSignatureCodec.encode(base)

        // Exact 0.80 cosine similarity -> accepted at 0.75 threshold
        val strongMatch = FaceSignatureCodec.normalize(floatArrayOf(0.80f, 0.60f, 0f, 0f, 0f, 0f, 0f, 0f))
        val (d1, score1) = FaceSignatureCodec.evaluateMatch(encoded, strongMatch, 0.75f)
        assertEquals(FaceMatchDecision.ACCEPTED, d1)
        assertTrue(score1 >= 0.75f)

        // 0.60 cosine similarity -> rejected at 0.75 threshold
        val weakMatch = FaceSignatureCodec.normalize(floatArrayOf(0.60f, 0.80f, 0f, 0f, 0f, 0f, 0f, 0f))
        val (d2, score2) = FaceSignatureCodec.evaluateMatch(encoded, weakMatch, 0.75f)
        assertEquals(FaceMatchDecision.REJECTED, d2)
        assertTrue(score2 < 0.75f)

        // Even if caller passes 0.50, floor is enforced at 0.75
        val (d3, _) = FaceSignatureCodec.evaluateMatch(encoded, weakMatch, 0.50f)
        assertEquals(FaceMatchDecision.REJECTED, d3)
    }

    @Test
    fun crossReferenceDetectsDuplicateFaceAndExcludesSameAccount() {
        val mrAFace = FaceSignatureCodec.encode(floatArrayOf(1f, 0.1f, 0f, 0f, 0f, 0f, 0f, 0f))
        val mrBFace = FaceSignatureCodec.encode(floatArrayOf(0f, 1f, 0f, 0f, 0f, 0f, 0f, 0f))
        val mrACopy = FaceSignatureCodec.encode(floatArrayOf(0.95f, 0.25f, 0f, 0f, 0f, 0f, 0f, 0f))

        val registry = listOf(
            com.example.ui.face.FaceRegistryRecord(username = "mr_a", signature = mrAFace, enrolledAt = 100L),
            com.example.ui.face.FaceRegistryRecord(username = "mr_b", signature = mrBFace, enrolledAt = 200L)
        )

        // New fraud account trying Mr. A's face is caught
        val match = FaceSignatureCodec.findDuplicateFaceMatch(
            candidateEncoded = mrACopy,
            existingProfiles = registry,
            excludeUsername = "mr_a_fake",
            minThreshold = 0.75f
        )
        assertNotNull(match)
        assertEquals("mr_a", match!!.matchedUsername)
        assertTrue(match.similarity >= 0.75f)
        assertEquals("m***a", match.maskedUsername)

        // Re-enrolling same username after admin reset excludes self
        val selfCheck = FaceSignatureCodec.findDuplicateFaceMatch(
            candidateEncoded = mrACopy,
            existingProfiles = registry,
            excludeUsername = "mr_a",
            minThreshold = 0.75f
        )
        assertNull(selfCheck)

        // Distinct face (Mr. B) passes cross-reference cleanly
        val distinctCheck = FaceSignatureCodec.findDuplicateFaceMatch(
            candidateEncoded = mrBFace,
            existingProfiles = listOf(
                com.example.ui.face.FaceRegistryRecord(username = "mr_a", signature = mrAFace, enrolledAt = 100L)
            ),
            excludeUsername = "mr_b",
            minThreshold = 0.75f
        )
        assertNull(distinctCheck)
    }

    @Test
    fun bannedEmailCodecNormalizesEncodesDecodesAndMatches() {
        val raw = setOf(" Fraud@Gmail.com ", "BAD@yahoo.com", "fraud@gmail.com")
        val encoded = com.example.ui.face.BannedEmailCodec.encode(raw)
        val decoded = com.example.ui.face.BannedEmailCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertTrue(com.example.ui.face.BannedEmailCodec.isBanned("FRAUD@gmail.com", decoded))
        assertTrue(com.example.ui.face.BannedEmailCodec.isBanned("bad@yahoo.com ", decoded))
        assertFalse(com.example.ui.face.BannedEmailCodec.isBanned("honest@gmail.com", decoded))
    }

    @Test
    fun voiceScriptDefinesClearPromptForEveryCommandAndFourSecondRepeat() {
        assertEquals(4_000L, com.example.ui.face.FaceVoiceScript.REPEAT_INTERVAL_MS)
        assertTrue(com.example.ui.face.FaceVoiceScript.TARGET_VOLUME_FRACTION >= 0.80f)
        LivenessCommand.entries.forEach { cmd ->
            val prompt = com.example.ui.face.FaceVoiceScript.spokenPromptFor(cmd)
            assertTrue("Expected non-blank spoken prompt for $cmd", prompt.isNotBlank())
        }
        assertEquals("Turn left", com.example.ui.face.FaceVoiceScript.spokenPromptFor(LivenessCommand.LOOK_LEFT))
        assertEquals("Turn right", com.example.ui.face.FaceVoiceScript.spokenPromptFor(LivenessCommand.LOOK_RIGHT))
        assertEquals("Look up", com.example.ui.face.FaceVoiceScript.spokenPromptFor(LivenessCommand.LOOK_UP))
        assertEquals("Look down", com.example.ui.face.FaceVoiceScript.spokenPromptFor(LivenessCommand.LOOK_DOWN))
        assertEquals("Blink your eyes", com.example.ui.face.FaceVoiceScript.spokenPromptFor(LivenessCommand.BLINK))
        assertEquals("Open your mouth", com.example.ui.face.FaceVoiceScript.spokenPromptFor(LivenessCommand.OPEN_MOUTH))
    }
}
