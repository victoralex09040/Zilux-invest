package com.example.data

enum class BankCategory(val label: String) {
    COMMERCIAL("Commercial Bank"),
    FINTECH("Fintech / Neo-Bank"),
    MICROFINANCE("Microfinance Bank"),
    MERCHANT("Non-Interest / Merchant Bank")
}

data class NigerianBank(
    val name: String,
    val code: String = "",
    val category: BankCategory = BankCategory.COMMERCIAL,
    val isPopular: Boolean = false
)

object NigerianBankData {
    val banks: List<NigerianBank> = listOf(
        // Popular Fintechs & Digital Neo-Banks
        NigerianBank("OPay Digital Services (Paycom)", "999992", BankCategory.FINTECH, isPopular = true),
        NigerianBank("PalmPay", "999991", BankCategory.FINTECH, isPopular = true),
        NigerianBank("Moniepoint Microfinance Bank", "50515", BankCategory.FINTECH, isPopular = true),
        NigerianBank("Kuda Bank (Kuda MFB)", "50211", BankCategory.FINTECH, isPopular = true),
        NigerianBank("FairMoney Microfinance Bank", "51318", BankCategory.FINTECH, isPopular = true),
        NigerianBank("Carbon (One Finance)", "565", BankCategory.FINTECH, isPopular = true),
        NigerianBank("VFD Microfinance Bank (VBank)", "566", BankCategory.FINTECH, isPopular = true),
        NigerianBank("Raven Bank (RavenPay)", "50931", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Gomoney", "100022", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Pocket by Piggyvest", "100033", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Dot Microfinance Bank", "50160", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Sparkle Microfinance Bank", "51310", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Rubies Bank", "125", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Paga", "327", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Chipper Cash", "100032", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Eyowo", "50126", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Mint Finex MFB", "50304", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Safe Haven Microfinance Bank", "51113", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Branch International MFB", "50875", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Rex Microfinance Bank", "50767", BankCategory.FINTECH, isPopular = false),
        NigerianBank("Mkobo Microfinance Bank", "50584", BankCategory.FINTECH, isPopular = false),

        // Commercial & Traditional Banks
        NigerianBank("Access Bank", "044", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("Access Bank (Diamond)", "063", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Citibank Nigeria", "023", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Ecobank Nigeria", "050", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("Fidelity Bank", "070", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("First Bank of Nigeria", "011", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("First City Monument Bank (FCMB)", "214", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("Globus Bank", "00103", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Guaranty Trust Bank (GTBank)", "058", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("Heritage Bank", "030", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Jaiz Bank", "301", BankCategory.MERCHANT, isPopular = false),
        NigerianBank("Keystone Bank", "082", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Lotus Bank", "303", BankCategory.MERCHANT, isPopular = false),
        NigerianBank("Optimus Bank", "107", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Parallex Bank", "526", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Polaris Bank", "076", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("Premium Trust Bank", "105", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Providus Bank", "101", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Signature Bank", "106", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Stanbic IBTC Bank", "221", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("Standard Chartered Bank", "068", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Sterling Bank", "232", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("SunTrust Bank", "100", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("TAJ Bank", "302", BankCategory.MERCHANT, isPopular = false),
        NigerianBank("Titan Trust Bank", "102", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Union Bank of Nigeria", "032", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("United Bank for Africa (UBA)", "033", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("Unity Bank", "215", BankCategory.COMMERCIAL, isPopular = false),
        NigerianBank("Wema Bank", "035", BankCategory.COMMERCIAL, isPopular = true),
        NigerianBank("Zenith Bank", "057", BankCategory.COMMERCIAL, isPopular = true),

        // Prominent Microfinance Institutions
        NigerianBank("LAPO Microfinance Bank", "50400", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("AB Microfinance Bank", "50001", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Accion Microfinance Bank", "50005", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Alert Microfinance Bank", "50021", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Amju Unique MFB", "50025", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Empire Trust MFB", "50117", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Fina Trust Microfinance Bank", "50130", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Hackney Microfinance Bank", "50155", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Infinity Microfinance Bank", "50170", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Mainstreet Microfinance Bank", "50201", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Mutual Trust Microfinance Bank", "50220", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Peace Microfinance Bank", "50250", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("Renmoney Microfinance Bank", "50280", BankCategory.MICROFINANCE, isPopular = false),
        NigerianBank("TCFC MFB", "50320", BankCategory.MICROFINANCE, isPopular = false)
    ).sortedWith(compareByDescending<NigerianBank> { it.isPopular }.thenBy { it.name })
}

@com.squareup.moshi.JsonClass(generateAdapter = true)
data class BankFraudClashRecord(
    val id: String = java.util.UUID.randomUUID().toString(),
    val bankName: String,
    val accountNumber: String,
    val primaryUsername: String,      // User who already holds the bank account
    val attemptingUsername: String,   // User who attempted to reuse or bind it
    val timestamp: Long = System.currentTimeMillis(),
    val isResolved: Boolean = false,
    val notes: String = "Prohibited duplicate bank account usage attempt"
)

data class BankClashAuditGroup(
    val bankName: String,
    val accountNumber: String,
    val primaryUser: User?,
    val secondaryUser: User?,
    val allInvolvedUsernames: List<String>,
    val latestTimestamp: Long,
    val isAttemptOnly: Boolean, // true if blocked on attempt, false if active duplicate in DB
    val clashRecordId: String? = null
)
