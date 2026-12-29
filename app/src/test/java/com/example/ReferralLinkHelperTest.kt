package com.example

import com.example.data.ReferralLinkHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReferralLinkHelperTest {

    @Test
    fun extractReferralCode_parsesCustomSchemeQueryAndPathFormats() {
        assertEquals("ZLX8K4M2", ReferralLinkHelper.extractReferralCode("zelox://signup?ref=zlx8k4m2"))
        assertEquals("ZLX8K4M2", ReferralLinkHelper.extractReferralCode("zelox://signup?utm_source=wa&code=ZLX8K4M2"))
        assertEquals("ZLX8K4M2", ReferralLinkHelper.extractReferralCode("zelox://invite/zlx8k4m2"))
        assertEquals("ZLX8K4M2", ReferralLinkHelper.extractReferralCode("zelox://ref/ZLX8K4M2"))
        assertEquals("ZLX8K4M2", ReferralLinkHelper.extractReferralCode("zelox://signup/zlx8k4m2"))
    }

    @Test
    fun extractReferralCode_parsesZeloxMobileVercelAndLegacyHttpsDomains() {
        assertEquals("ADA2026", ReferralLinkHelper.extractReferralCode("https://v0-zelox-mobile.vercel.app/invite/ada2026"))
        assertEquals("ADA2026", ReferralLinkHelper.extractReferralCode("https://v0-zelox-mobile.vercel.app/invite?ref=ada2026"))
        assertEquals("ADA2026", ReferralLinkHelper.extractReferralCode("https://v0-zelox-mobile.vercel.app/signup?ref=ada2026"))
        assertEquals("ADA2026", ReferralLinkHelper.extractReferralCode("https://zelox.com/signup?ref=ada2026"))
        assertEquals("ADA2026", ReferralLinkHelper.extractReferralCode("https://www.zelox.app/signup?referral=ADA2026"))
    }

    @Test
    fun extractReferralCode_ignoresPlaceholdersSyncronAndUnrelatedHosts() {
        assertNull(ReferralLinkHelper.extractReferralCode("zelox://signup?ref=ZEL-OFFLINE"))
        assertNull(ReferralLinkHelper.extractReferralCode("zelox://signup?ref=ZEL-CODE-OFFLINE"))
        assertNull(ReferralLinkHelper.extractReferralCode("zilox://wallet/deposit?status=success"))
        assertNull(ReferralLinkHelper.extractReferralCode("https://v0-syncron-checkout.vercel.app/invite/ADA2026"))
        assertNull(ReferralLinkHelper.extractReferralCode("https://evil.example.com/signup?ref=ABC123"))
        assertNull(ReferralLinkHelper.extractReferralCode("https://v0-zelox-mobile.vercel.app/login"))
        assertNull(ReferralLinkHelper.extractReferralCode(""))
    }

    @Test
    fun buildLinks_formatsSanitizedDeepAndZeloxMobileWebLinks() {
        assertEquals("zelox://signup?ref=ZLX8K4M2", ReferralLinkHelper.buildAppDeepLink("  zlx8k4m2 "))
        assertEquals("https://v0-zelox-mobile.vercel.app/invite/ZLX8K4M2", ReferralLinkHelper.buildWebInviteLink("zlx8k4m2"))
        assertEquals("https://v0-zelox-mobile.vercel.app", ReferralLinkHelper.buildWebInviteLink("ZEL-OFFLINE"))
    }
}
