package com.example.data

object PlanOrderHelper {
    const val PREF_KEY_PLAN_DISPLAY_ORDER = "plan_display_order"

    fun decodePlanOrder(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    fun encodePlanOrder(orderedIds: List<String>): String {
        return orderedIds.map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(",")
    }

    fun sortPlansByOrder(
        plans: List<InvestmentPlan>,
        orderedIds: List<String>
    ): List<InvestmentPlan> {
        if (plans.isEmpty() || orderedIds.isEmpty()) return plans
        val indexById = orderedIds.withIndex().associate { it.value to it.index }
        return plans.sortedWith(compareBy { indexById[it.id] ?: Int.MAX_VALUE })
    }

    fun movePlan(
        orderedIds: List<String>,
        fromIndex: Int,
        toIndex: Int
    ): List<String> {
        if (orderedIds.isEmpty()) return emptyList()
        if (fromIndex !in orderedIds.indices) return orderedIds
        val targetIndex = toIndex.coerceIn(0, orderedIds.lastIndex)
        if (fromIndex == targetIndex) return orderedIds
        val mutable = orderedIds.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(targetIndex, moved)
        return mutable.toList()
    }
}
