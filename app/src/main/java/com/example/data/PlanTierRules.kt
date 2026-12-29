package com.example.data

enum class PlanVisualTier(
    val tierNumber: Int,
    val label: String,
    val badgeText: String,
    val tagline: String
) {
    STARTER(1, "Starter", "TIER 1 • STARTER", "Accessible entry plan"),
    GROWTH(2, "Growth", "TIER 2 • GROWTH", "Steady daily compounding"),
    PRO(3, "Pro Vault", "TIER 3 • PRO VAULT", "Higher-value capital tier"),
    ELITE(4, "Elite Apex", "TIER 4 • ELITE APEX", "Flagship premier tier")
}

/**
 * Pure Kotlin helper that maps dynamic admin-created InvestmentPlans to one of
 * 4 escalating Zelox visual tiers based on price rank (never hardcoded plan names),
 * so renaming, adding, or deleting plans always keeps the catalog cohesive.
 */
object PlanTierRules {
    fun resolvePlanTier(
        plan: InvestmentPlan,
        allPlans: List<InvestmentPlan>
    ): PlanVisualTier {
        val distinctPrices = allPlans
            .map { it.amount }
            .filter { it.isFinite() && it >= 0.0 }
            .distinct()
            .sorted()

        if (distinctPrices.size <= 1) {
            return when {
                plan.amount >= 250.0 -> PlanVisualTier.ELITE
                plan.amount >= 100.0 -> PlanVisualTier.PRO
                plan.amount >= 25.0 -> PlanVisualTier.GROWTH
                else -> PlanVisualTier.STARTER
            }
        }

        val rankIndex = distinctPrices.indexOfFirst { it >= plan.amount - 1e-6 }.coerceAtLeast(0)
        val normalized = rankIndex.toDouble() / (distinctPrices.size - 1).toDouble()
        return when {
            normalized >= 0.75 -> PlanVisualTier.ELITE
            normalized >= 0.45 -> PlanVisualTier.PRO
            normalized >= 0.20 -> PlanVisualTier.GROWTH
            else -> PlanVisualTier.STARTER
        }
    }
}
