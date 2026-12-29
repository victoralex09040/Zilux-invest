package com.example

import com.example.data.InvestmentPlan
import com.example.data.PlanOrderHelper
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanOrderingTest {

    private fun plan(id: String, name: String = id) = InvestmentPlan(
        id = id,
        name = name,
        amount = 100.0,
        dailyPercentage = 2.0,
        durationDays = 30,
        description = "Test plan $name"
    )

    @Test
    fun encodeAndDecodePlanOrder_handlesWhitespaceEmptyAndDuplicates() {
        val encoded = PlanOrderHelper.encodePlanOrder(listOf(" P3 ", "P1", "", "P3", "P2 "))
        assertEquals("P3,P1,P2", encoded)
        assertEquals(listOf("P3", "P1", "P2"), PlanOrderHelper.decodePlanOrder(encoded))
        assertEquals(emptyList<String>(), PlanOrderHelper.decodePlanOrder("  ,  "))
        assertEquals(emptyList<String>(), PlanOrderHelper.decodePlanOrder(null))
    }

    @Test
    fun sortPlansByOrder_ordersRankedPlansFirstToLastAndAppendsUnrankedAtEnd() {
        val plans = listOf(plan("P1"), plan("P2"), plan("P3"), plan("P4"), plan("P5"))
        val ordered = PlanOrderHelper.sortPlansByOrder(plans, listOf("P4", "P1", "P3"))
        assertEquals(listOf("P4", "P1", "P3", "P2", "P5"), ordered.map { it.id })
    }

    @Test
    fun movePlan_supportsAdjacentSwapsAndFirstToLastJumps() {
        val initial = listOf("P1", "P2", "P3", "P4")

        // Move P3 up to P2
        val movedUp = PlanOrderHelper.movePlan(initial, fromIndex = 2, toIndex = 1)
        assertEquals(listOf("P1", "P3", "P2", "P4"), movedUp)

        // Move P4 directly to first (#1)
        val movedToFirst = PlanOrderHelper.movePlan(movedUp, fromIndex = 3, toIndex = 0)
        assertEquals(listOf("P4", "P1", "P3", "P2"), movedToFirst)

        // Move P4 directly to last (#4)
        val movedToLast = PlanOrderHelper.movePlan(movedToFirst, fromIndex = 0, toIndex = 3)
        assertEquals(listOf("P1", "P3", "P2", "P4"), movedToLast)
    }
}
