package com.example.data

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class SupportAgent(
    val id: String,                 // Auto-generated ID
    val name: String,               // Agent's display name
    val role: String,               // Service role e.g. Senior Lead Agent
    val nodeAddress: String,        // E.g. NODE-001@AUTH
    val status: String,             // ONLINE, OFFLINE, BUSY
    val rating: Double = 4.9,       // Customer satisfaction rating
    val completedTickets: Int = 120 // Historical ticket resolved count
)

@JsonClass(generateAdapter = true)
data class SystemFaq(
    val id: String,                 // Unique FAQ ID
    val question: String,           // Question text
    val answer: String,             // Answer text
    val category: String = "GENERAL" // Category tab
)

@JsonClass(generateAdapter = true)
data class AdminPrefBankAccount(
    val id: String,                 // Unique ID
    val bankName: String,           // Bank Name
    val accountNumber: String,      // Account Number
    val accountName: String,        // Account Name
    val isActive: Boolean = true    // Active flag
)

@JsonClass(generateAdapter = true)
data class ChronoSlice(
    val id: Int,                    // 1 to 12
    val label: String,              // Display label, e.g. "$100 Cash"
    val rewardType: String,         // "CASH", "TICKET", "NONE", "SHOWCASE"
    val rewardValue: Double,        // Cash reward value or 0.0
    val probability: Double,        // Probability percentage (e.g. 10.0 for 10%)
    val hexColor: String            // Custom hex color (e.g. "#FF4500")
)

