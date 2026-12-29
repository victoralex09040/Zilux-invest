package com.example

import com.example.ui.face.FaceMatchDecision
import com.example.ui.face.FaceRegistryRecord
import com.example.ui.face.FaceSignatureCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class MobileFaceNetCodecTest {

    private fun makeVector(size: Int, seed: Double): FloatArray =
        FaceSignatureCodec.normalize(FloatArray(size) { i -> sin(seed + i * 0.17).toFloat() })

    private fun makeNearVector(base: FloatArray, angleRad: Double): FloatArray {
        val ortho = FaceSignatureCodec.normalize(FloatArray(base.size) { i ->
            if (i % 2 == 0) base[i + 1] else -base[i]
        })
        val c = cos(angleRad).toFloat()
        val s = sin(angleRad).toFloat()
        return FaceSignatureCodec.normalize(FloatArray(base.size) { i -> base[i] * c + ortho[i] * s })
    }

    @Test
    fun encodeAndDecodeMobileFaceNet_roundTrips192Dimensions() {
        val vec = makeVector(FaceSignatureCodec.MFN_EMBEDDING_SIZE, 1.3)
        val encoded = FaceSignatureCodec.encodeMobileFaceNet(vec)
        assertTrue(encoded.startsWith(FaceSignatureCodec.PREFIX_MFN1))
        assertTrue(FaceSignatureCodec.isMobileFaceNet(encoded))
        assertEquals(FaceSignatureCodec.PREFIX_MFN1, FaceSignatureCodec.signatureVersion(encoded))

        val decoded = FaceSignatureCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(FaceSignatureCodec.MFN_EMBEDDING_SIZE, decoded!!.size)
        assertTrue(FaceSignatureCodec.cosineSimilarity(vec, decoded) > 0.999f)
    }

    @Test
    fun encodeMobileFaceNet_rejectsWrongDimension() {
        assertEquals("", FaceSignatureCodec.encodeMobileFaceNet(FloatArray(128) { 0.1f }))
        assertNull(FaceSignatureCodec.decode("${FaceSignatureCodec.PREFIX_MFN1}0.1,0.2,0.3,0.4,0.5,0.6,0.7,0.8"))
    }

    @Test
    fun findDuplicateFaceMatch_neverCrossComparesMfnAndLegacyV1() {
        val mfnVec = makeVector(192, 2.0)
        val mfnEncoded = FaceSignatureCodec.encodeMobileFaceNet(mfnVec)
        val legacyEncoded = FaceSignatureCodec.encode(makeVector(88, 2.0))

        val result = FaceSignatureCodec.findDuplicateFaceMatch(
            candidateEncoded = mfnEncoded,
            existingProfiles = listOf(FaceRegistryRecord("legacy_user", legacyEncoded, 100L)),
            excludeUsername = "new_user"
        )
        assertNull(result)
    }

    @Test
    fun findDuplicateFaceMatch_detectsSamePersonWithMfnAndIgnoresDistinctFace() {
        val personA = makeVector(192, 0.5)
        val personASame = makeNearVector(personA, 0.45) // cos ~ 0.90
        val personB = makeVector(192, 7.2) // unrelated

        val match = FaceSignatureCodec.findDuplicateFaceMatch(
            candidateEncoded = FaceSignatureCodec.encodeMobileFaceNet(personASame),
            existingProfiles = listOf(
                FaceRegistryRecord("alice", FaceSignatureCodec.encodeMobileFaceNet(personA), 100L),
                FaceRegistryRecord("bob", FaceSignatureCodec.encodeMobileFaceNet(personB), 200L)
            ),
            excludeUsername = "charlie"
        )
        assertNotNull(match)
        assertEquals("alice", match!!.matchedUsername)
        assertFalse(FaceSignatureCodec.isMobileFaceNet(FaceSignatureCodec.encode(makeVector(88, 1.0))))
    }

    @Test
    fun evaluateMatch_usesCalibratedMfnThreshold() {
        val enrolled = makeVector(192, 3.1)
        val stored = FaceSignatureCodec.encodeMobileFaceNet(enrolled)
        // cos(0.75) ~ 0.73 -> ACCEPTED for mfn1 (0.62 threshold), would be REJECTED for legacy v1 (0.75)
        val live = makeNearVector(enrolled, 0.75)
        val (decision, score) = FaceSignatureCodec.evaluateMatch(stored, live, minThreshold = 0.75f)
        assertEquals(FaceMatchDecision.ACCEPTED, decision)
        assertTrue(score > 0.68f && score < 0.76f)
    }
}
