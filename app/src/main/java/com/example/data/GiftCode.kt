package com.example.data

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class GiftCode(
    val code: String,             // 7-character alphanumeric code
    val amount: Double,           // Cash reward value ($)
    val maxClaimsTotal: Int,      // Total limit of claims for this code
    val maxClaimsPerUser: Int,    // Limit of claims per single user
    val expiryDate: String,       // Optional expiry date or description
    val claimsCount: Int = 0,     // Total count of times claimed
    val batchId: String = "",     // Unique ID for the batch
    val userClaims: List<String> = emptyList() // List of usernames who have claimed this code
)
