package com.example

import com.example.ui.components.ZELOX_SKELETON_MIN_DURATION_MS
import com.example.ui.components.ZELOX_SKELETON_SWEEP_DURATION_MS
import com.example.ui.components.ZeloxSkeletonKind
import com.example.ui.components.resolveSkeletonKindForRoute
import com.example.ui.components.shouldDisplaySkeleton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkeletonLoadersStateTest {

    @Test
    fun `deliberate skeleton duration and sweep cadence match calibrated values`() {
        assertEquals(850L, ZELOX_SKELETON_MIN_DURATION_MS)
        assertEquals(900, ZELOX_SKELETON_SWEEP_DURATION_MS)
    }

    @Test
    fun `shouldDisplaySkeleton enforces deliberate window even when data is ready`() {
        assertTrue(shouldDisplaySkeleton(dataReady = true, minWindowElapsed = false, isRefreshing = false))
        assertTrue(shouldDisplaySkeleton(dataReady = false, minWindowElapsed = true, isRefreshing = false))
        assertTrue(shouldDisplaySkeleton(dataReady = true, minWindowElapsed = true, isRefreshing = true))
        assertFalse(shouldDisplaySkeleton(dataReady = true, minWindowElapsed = true, isRefreshing = false))
    }

    @Test
    fun `resolveSkeletonKindForRoute maps every main route and plan detail cleanly`() {
        assertEquals(ZeloxSkeletonKind.DASHBOARD, resolveSkeletonKindForRoute(null))
        assertEquals(ZeloxSkeletonKind.DASHBOARD, resolveSkeletonKindForRoute("dashboard"))
        assertEquals(ZeloxSkeletonKind.DASHBOARD, resolveSkeletonKindForRoute("auth_lock"))
        assertEquals(ZeloxSkeletonKind.MY_PLANS, resolveSkeletonKindForRoute("my_plans"))
        assertEquals(ZeloxSkeletonKind.MARKET, resolveSkeletonKindForRoute("market"))
        assertEquals(ZeloxSkeletonKind.HISTORY, resolveSkeletonKindForRoute("transactions"))
        assertEquals(ZeloxSkeletonKind.PLAN_DETAIL, resolveSkeletonKindForRoute("plan_detail/{planId}"))
        assertEquals(ZeloxSkeletonKind.PLAN_DETAIL, resolveSkeletonKindForRoute("plan_detail/plan_1"))
    }
}
