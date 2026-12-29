package com.example

import com.example.data.InvestmentRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ReferralCodeFormatTest {

    @Test
    fun generateAlphanumericReferralCode_produces8CharUppercaseAlphanumericWithLettersAndDigits() {
        val alphaNumRegex = Regex("^[A-Z0-9]{8}$")
        val rng = Random(42)

        repeat(100) {
            val code = InvestmentRepository.generateAlphanumericReferralCode(random = rng)
            assertTrue("Expected 8-char alphanumeric code, got: $code", alphaNumRegex.matches(code))
            assertTrue("Expected at least one letter in $code", code.any { it in 'A'..'Z' })
            assertTrue("Expected at least one digit in $code", code.any { it in '0'..'9' })
            assertFalse("Code should not contain hyphens: $code", code.contains('-'))
        }
    }

    @Test
    fun generateAlphanumericReferralCode_avoidsCollisionsWithExistingCodes() {
        val seedCodes = mutableSetOf<String>()
        val rng = Random(123)
        repeat(50) {
            val code = InvestmentRepository.generateAlphanumericReferralCode(existingCodes = seedCodes, random = rng)
            assertFalse("Generated duplicate code $code", seedCodes.any { it.equals(code, ignoreCase = true) })
            seedCodes.add(code)
        }
    }
}
