package com.example.data

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class Badge(
    val id: String,
    val name: String,
    val targetVariable: String, // "total_capital" or "referrals"
    val targetValue: Double,
    val usdReward: Double,
    val themeColorHex: String = "#FFD700", // Hex color representation for the visual badge theme
    val iconName: String = "Star" // Material Icon name (Star, Favorite, CheckCircle, etc.)
)
