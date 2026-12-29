package com.example

import com.example.data.InvestmentPlan
import com.example.data.PlanTierRules
import com.example.data.PlanVisualTier
import com.example.ui.screens.SettingsCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3SettingsAndPlansTest {

    private fun plan(id: String, name: String, amount: Double): InvestmentPlan =
        InvestmentPlan(
            id = id,
            name = name,
            amount = amount,
            dailyPercentage = 2.5,
            durationDays = 30,
            description = "Dynamic test plan"
        )

    @Test
    fun resolvePlanTier_mapsFourDistinctPricesToEscalatingTiers() {
        val p1 = plan("1", "Entry", 10.0)
        val p2 = plan("2", "Builder", 50.0)
        val p3 = plan("3", "Vault", 150.0)
        val p4 = plan("4", "Apex", 500.0)
        val all = listOf(p4, p2, p1, p3) // unsorted input

        assertEquals(PlanVisualTier.STARTER, PlanTierRules.resolvePlanTier(p1, all))
        assertEquals(PlanVisualTier.GROWTH, PlanTierRules.resolvePlanTier(p2, all))
        assertEquals(PlanVisualTier.PRO, PlanTierRules.resolvePlanTier(p3, all))
        assertEquals(PlanVisualTier.ELITE, PlanTierRules.resolvePlanTier(p4, all))
    }

    @Test
    fun resolvePlanTier_usesAmountThresholdsWhenSingleDistinctPrice() {
        val starter = plan("1", "Alpha", 10.0)
        val growth = plan("2", "Beta", 50.0)
        val pro = plan("3", "Gamma", 150.0)
        val elite = plan("4", "Delta", 500.0)

        assertEquals(PlanVisualTier.STARTER, PlanTierRules.resolvePlanTier(starter, listOf(starter)))
        assertEquals(PlanVisualTier.GROWTH, PlanTierRules.resolvePlanTier(growth, listOf(growth)))
        assertEquals(PlanVisualTier.PRO, PlanTierRules.resolvePlanTier(pro, listOf(pro)))
        assertEquals(PlanVisualTier.ELITE, PlanTierRules.resolvePlanTier(elite, listOf(elite)))
    }

    @Test
    fun resolvePlanTier_assignsIdenticalTierForDuplicatePrices() {
        val a = plan("1", "Low", 20.0)
        val b = plan("2", "Mid A", 100.0)
        val c = plan("3", "Mid B", 100.0)
        val d = plan("4", "High", 400.0)
        val all = listOf(a, b, c, d)

        assertEquals(
            PlanTierRules.resolvePlanTier(b, all),
            PlanTierRules.resolvePlanTier(c, all)
        )
        assertEquals(PlanVisualTier.STARTER, PlanTierRules.resolvePlanTier(a, all))
        assertEquals(PlanVisualTier.ELITE, PlanTierRules.resolvePlanTier(d, all))
    }

    @Test
    fun resolvePlanTier_isIndependentOfPlanName() {
        val catalogOriginal = listOf(
            plan("1", "Gold Diamond VIP", 15.0),
            plan("2", "Starter Pack", 900.0)
        )
        val catalogRenamed = listOf(
            plan("1", "Renamed Entry", 15.0),
            plan("2", "Renamed Summit", 900.0)
        )

        assertEquals(
            PlanTierRules.resolvePlanTier(catalogOriginal[0], catalogOriginal),
            PlanTierRules.resolvePlanTier(catalogRenamed[0], catalogRenamed)
        )
        assertEquals(
            PlanTierRules.resolvePlanTier(catalogOriginal[1], catalogOriginal),
            PlanTierRules.resolvePlanTier(catalogRenamed[1], catalogRenamed)
        )
        assertEquals(
            PlanVisualTier.STARTER,
            PlanTierRules.resolvePlanTier(catalogOriginal[0], catalogOriginal)
        )
        assertEquals(
            PlanVisualTier.ELITE,
            PlanTierRules.resolvePlanTier(catalogOriginal[1], catalogOriginal)
        )
    }

    @Test
    fun settingsCategories_defineFourDistinctIllustratedSections() {
        val categories = SettingsCategory.entries
        assertEquals(4, categories.size)
        assertEquals(4, categories.map { it.testTag }.toSet().size)
        assertEquals(4, categories.map { it.title }.toSet().size)
        assertTrue(categories.all { it.drawableRes != 0 })
        assertTrue(categories.all { it.subtitle.isNotBlank() })
    }
}
