package com.example

import com.example.data.*
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * End-to-end integration tests for ZLX Pay (Local Deposits 2) client, URL builder,
 * idempotency, error handling, proof submission (data URL <= 3 MB & duplicate prevention),
 * admin approval/rejection, expiry, and foreground resume status polling.
 */
class ExternalPaymentGatewayIntegrationTest {

    private inline fun withMockGatewayServer(
        crossinline handler: (method: String, rawPathAndQuery: String, headers: Map<String, String>, body: String) -> Pair<Int, String>,
        block: (baseUrl: String) -> Unit
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val method = exchange.requestMethod
            val rawUri = exchange.requestURI.rawPath +
                (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            val headers = exchange.requestHeaders.entries.associate { (k, v) ->
                k.lowercase() to v.joinToString(",")
            }
            val requestBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()

            val (statusCode, responseBody) = handler(method, rawUri, headers, requestBody)
            val responseBytes = responseBody.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(statusCode, responseBytes.size.toLong())
            exchange.responseBody.use { it.write(responseBytes) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            block(baseUrl)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun testProductionBaseUrlHttpsEnforcementAndUrlEncoding() {
        val baseUrl = ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL
        assertEquals("https://bank-transfer-gateway-design.vercel.app", baseUrl)

        // Non-loopback http:// must upgrade to https://
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app",
            ExternalPaymentGatewayConfig.normalizeBaseUrl("http://bank-transfer-gateway-design.vercel.app/api/v1/")
        )

        val specialPaymentId = "PAY/TEST 9912+abc&foo"
        val client = ExternalPaymentGatewayClient { "$baseUrl/api/v1/" }
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/v1/payments/create",
            client.resolveCreatePaymentUrl()
        )
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/v1/payments/submit-proof",
            client.resolveSubmitProofUrl()
        )
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/v1/payments/status/PAY%2FTEST%209912%2Babc%26foo",
            client.resolvePaymentStatusUrl(specialPaymentId)
        )

        val checkoutUrl = ExternalPaymentGatewayConfig.hostedCheckoutUrl(baseUrl, specialPaymentId)
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/?payment_id=PAY%2FTEST%209912%2Babc%26foo",
            checkoutUrl
        )
        assertFalse(checkoutUrl.contains("dollar_amount="))
        assertFalse(checkoutUrl.contains("username="))
    }

    @Test
    fun testSuccessfulDepositCreateRequestAndCheckoutUrl() = runBlocking {
        val capturedHeaders = mutableListOf<Map<String, String>>()
        val capturedBodies = mutableListOf<String>()
        val capturedPaths = mutableListOf<String>()

        withMockGatewayServer(
            handler = { method, rawPath, headers, body ->
                capturedPaths.add("$method $rawPath")
                capturedHeaders.add(headers)
                capturedBodies.add(body)
                200 to """
                    {
                      "payment_id": "PAY_ZLX 001",
                      "unique_code": "ZLX-884210",
                      "username": "alice_trader",
                      "dollar_amount": 15.0,
                      "exchange_rate": 1650.0,
                      "naira_amount": 24750.0,
                      "assigned_bank_name": "Kuda Bank",
                      "assigned_account_number": "2087371381",
                      "assigned_account_name": "ZLX PAY COLLECTIONS",
                      "expires_at_timestamp": 1795999999000,
                      "countdown_seconds": 1800,
                      "status": "PAYMENT_DETAILS_SHOWN"
                    }
                """.trimIndent()
            }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }
            val attempt1Uuid = UUID.randomUUID().toString()
            val attempt2Uuid = UUID.randomUUID().toString()
            assertNotEquals(attempt1Uuid, attempt2Uuid)

            val res = client.createPayment(
                CreatePaymentRequest(
                    username = "alice_trader",
                    userId = "alice_trader",
                    dollarAmount = 15.0,
                    idempotencyKey = attempt1Uuid
                )
            )
            assertTrue(res.isSuccess)
            val payment = res.getOrThrow()
            assertEquals("PAY_ZLX 001", payment.paymentId)
            assertEquals(24750.0, payment.nairaAmount, 0.001)
            assertEquals(ExternalPaymentStatus.PAYMENT_DETAILS_SHOWN, payment.status)

            assertEquals("POST /api/v1/payments/create", capturedPaths.single())
            val reqHeaders = capturedHeaders.single()
            assertEquals(attempt1Uuid, reqHeaders["x-idempotency-key"])
            assertFalse(reqHeaders.containsKey("x-admin-key"))
            assertFalse(reqHeaders.containsKey("admin_api_key"))

            val reqBody = capturedBodies.single()
            assertTrue(reqBody.contains(""""username":"alice_trader""""))
            assertTrue(reqBody.contains(""""user_id":"alice_trader""""))
            assertTrue(reqBody.contains(""""dollar_amount":15.0"""))
            assertTrue(reqBody.contains(""""idempotency_key":"$attempt1Uuid""""))

            // Checkout URL uses URL-encoded payment_id on production base URL
            val checkoutUrl = ExternalPaymentGatewayConfig.hostedCheckoutUrl(
                ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL,
                payment.paymentId
            )
            assertEquals(
                "https://bank-transfer-gateway-design.vercel.app/?payment_id=PAY_ZLX%20001",
                checkoutUrl
            )
        }
    }

    @Test
    fun testFailedCreateRequestReturnsFailureWithoutCheckout() = runBlocking {
        withMockGatewayServer(
            handler = { _, _, _, _ ->
                400 to """{"error":"Minimum deposit is $3.00"}"""
            }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }
            val result = client.createPayment(
                CreatePaymentRequest(
                    username = "alice_trader",
                    userId = "alice_trader",
                    dollarAmount = 1.0,
                    idempotencyKey = UUID.randomUUID().toString()
                )
            )
            assertTrue(result.isFailure)
            assertEquals("Minimum deposit is $3.00", result.exceptionOrNull()?.message)
            assertNull(result.getOrNull())
        }
    }

    @Test
    fun testProofSubmissionDataUrlValidationSizeLimitAndDuplicatePrevention() = runBlocking {
        val samplePngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val formattedPng = ExternalPaymentGatewayConfig.formatProofImageDataUrl("image/png", samplePngBytes)
        assertTrue(formattedPng.isSuccess)
        assertTrue(formattedPng.getOrThrow().startsWith("data:image/png;base64,"))

        val formattedWebp = ExternalPaymentGatewayConfig.formatProofImageDataUrl("image/webp", samplePngBytes)
        assertTrue(formattedWebp.isSuccess)
        assertTrue(formattedWebp.getOrThrow().startsWith("data:image/webp;base64,"))

        // Reject unsupported format (GIF / SVG)
        val invalidMime = ExternalPaymentGatewayConfig.formatProofImageDataUrl("image/gif", samplePngBytes)
        assertTrue(invalidMime.isFailure)

        // Reject > 3 MB image payload
        val oversizedBytes = ByteArray(ExternalPaymentGatewayConfig.MAX_PROOF_IMAGE_BYTES + 1024) { 1 }
        val oversized = ExternalPaymentGatewayConfig.formatProofImageDataUrl("image/jpeg", oversizedBytes)
        assertTrue(oversized.isFailure)

        val submitCallCount = CopyOnWriteArrayList<String>()
        withMockGatewayServer(
            handler = { method, rawPath, _, body ->
                submitCallCount.add("$method $rawPath -> $body")
                200 to """
                    {
                      "payment_id": "PAY_PROOF_1",
                      "unique_code": "ZLX-111222",
                      "status": "PENDING_REVIEW",
                      "status_message": "Receipt queued for admin review.",
                      "dollar_amount": 10.0,
                      "naira_amount": 16500.0,
                      "credited_to_balance": false,
                      "proof_submitted": true
                    }
                """.trimIndent()
            }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }
            val jpgDataUrl = ExternalPaymentGatewayConfig.formatProofImageDataUrl("image/jpeg", samplePngBytes).getOrThrow()

            // First submission with non-data-URL raw base64 must be rejected client-side
            val badFormatRes = client.submitProof(
                SubmitPaymentProofRequest(
                    paymentId = "PAY_PROOF_1",
                    uniqueCode = "ZLX-111222",
                    senderFullName = "Alice Trader",
                    senderAccountNumber = "0123456789",
                    senderBankName = "OPay",
                    proofImageBase64 = "aGVsbG8="
                )
            )
            assertTrue(badFormatRes.isFailure)
            assertEquals(0, submitCallCount.size)

            // Valid data URL submission succeeds once
            val validRequest = SubmitPaymentProofRequest(
                paymentId = "PAY_PROOF_1",
                uniqueCode = "ZLX-111222",
                senderFullName = "Alice Trader",
                senderAccountNumber = "0123456789",
                senderBankName = "OPay",
                proofImageBase64 = jpgDataUrl
            )
            val firstSubmit = client.submitProof(validRequest)
            assertTrue(firstSubmit.isSuccess)
            assertEquals(ExternalPaymentStatus.PENDING_REVIEW, firstSubmit.getOrThrow().status)
            assertTrue(client.hasSubmittedProofFor("PAY_PROOF_1"))
            assertEquals(1, submitCallCount.size)

            // Duplicate submission for same payment_id must be blocked without sending a second HTTP POST
            val duplicateSubmit = client.submitProof(validRequest)
            assertTrue(duplicateSubmit.isFailure)
            assertEquals(1, submitCallCount.size)
        }
    }

    @Test
    fun testAdminApprovalRejectionExpiryAndForegroundResumeSync() = runBlocking {
        val requestedUrls = CopyOnWriteArrayList<String>()
        val statusQueue = ArrayDeque(
            listOf(
                """{"payment_id":"PAY SYNC+1","unique_code":"ZLX-1","status":"PAYMENT_DETAILS_SHOWN","dollar_amount":20.0,"naira_amount":33000.0,"credited_to_balance":false}""",
                """{"payment_id":"PAY SYNC+1","unique_code":"ZLX-1","status":"CUSTOMER_SUBMITTED_PROOF","dollar_amount":20.0,"naira_amount":33000.0,"credited_to_balance":false}""",
                """{"payment_id":"PAY SYNC+1","unique_code":"ZLX-1","status":"PENDING_REVIEW","dollar_amount":20.0,"naira_amount":33000.0,"credited_to_balance":false}""",
                """{"payment_id":"PAY SYNC+1","unique_code":"ZLX-1","status":"APPROVED","status_message":"Approved by admin","dollar_amount":20.0,"naira_amount":33000.0,"credited_to_balance":true}""",
                """{"payment_id":"PAY_REJ","unique_code":"ZLX-2","status":"REJECTED","status_message":"Receipt mismatch","dollar_amount":20.0,"naira_amount":33000.0,"credited_to_balance":false}""",
                """{"payment_id":"PAY_EXP","unique_code":"ZLX-3","status":"EXPIRED","status_message":"30-minute timer expired","dollar_amount":20.0,"naira_amount":33000.0,"credited_to_balance":false}"""
            )
        )

        withMockGatewayServer(
            handler = { method, rawPath, _, _ ->
                requestedUrls.add("$method $rawPath")
                val nextJson = statusQueue.removeFirstOrNull()
                    ?: return@withMockGatewayServer 404 to """{"error":"Payment not found."}"""
                200 to nextJson
            }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }

            // 1. Active while on website
            val s1 = client.checkStatus("PAY SYNC+1").getOrThrow()
            assertEquals(ExternalPaymentStatus.PAYMENT_DETAILS_SHOWN, s1.status)
            assertTrue(s1.status.isActive)
            assertFalse(s1.status.isTerminal)

            // 2. User submits proof on ZLX Pay website, then returns to Zelox (foreground ON_RESUME sync)
            val s2 = client.checkStatus("PAY SYNC+1").getOrThrow()
            assertEquals(ExternalPaymentStatus.CUSTOMER_SUBMITTED_PROOF, s2.status)
            assertTrue(s2.status.isActive)

            val s3 = client.checkStatus("PAY SYNC+1").getOrThrow()
            assertEquals(ExternalPaymentStatus.PENDING_REVIEW, s3.status)
            assertTrue(s3.status.isActive)

            // 3. Admin approves -> terminal state stops polling
            val s4 = client.checkStatus("PAY SYNC+1").getOrThrow()
            assertEquals(ExternalPaymentStatus.APPROVED, s4.status)
            assertTrue(s4.status.isTerminal)
            assertTrue(s4.creditedToBalance)

            // Verify URL-encoded payment_id in GET path
            assertTrue(requestedUrls.all { it.startsWith("GET /api/v1/payments/status/PAY%20SYNC%2B1") || it.contains("PAY_") })

            // 4. Admin rejection ("REJECTED" -> INVALID) -> terminal state stops polling
            val rejected = client.checkStatus("PAY_REJ").getOrThrow()
            assertEquals(ExternalPaymentStatus.INVALID, rejected.status)
            assertTrue(rejected.status.isTerminal)

            // 5. Expiry ("EXPIRED") -> terminal state stops polling
            val expired = client.checkStatus("PAY_EXP").getOrThrow()
            assertEquals(ExternalPaymentStatus.EXPIRED, expired.status)
            assertTrue(expired.status.isTerminal)
        }
    }

    @Test
    fun testPartialStatusResponseWithoutAmountsParsesSafely() = runBlocking {
        withMockGatewayServer(
            handler = { _, _, _, _ ->
                200 to """{"payment_id":"PAY_MIN","unique_code":"ZLX-MIN","status":"approved"}"""
            }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }
            val res = client.checkStatus("PAY_MIN")
            assertTrue(res.isSuccess)
            val status = res.getOrThrow()
            assertEquals(ExternalPaymentStatus.APPROVED, status.status)
            assertEquals(0.0, status.dollarAmount, 0.001)
            assertEquals(0.0, status.nairaAmount, 0.001)
        }
    }

    @Test
    fun testStatusResponseParsesSenderBankAndAssignedAccountDetails() = runBlocking {
        withMockGatewayServer(
            handler = { _, _, _, _ ->
                200 to """
                    {
                      "payment_id": "PAY_SENDER_1",
                      "unique_code": "ZLX-7722",
                      "status": "PENDING_REVIEW",
                      "dollar_amount": 25.0,
                      "naira_amount": 41250.0,
                      "credited_to_balance": false,
                      "proof_submitted": true,
                      "sender_full_name": "Chinedu Okafor",
                      "sender_account_number": "9012345678",
                      "sender_bank_name": "Moniepoint",
                      "proof_reference": "NIP-REF-8812",
                      "assigned_bank_name": "Kuda Bank",
                      "assigned_account_number": "2087371381",
                      "assigned_account_name": "ZLX PAY COLLECTIONS"
                    }
                """.trimIndent()
            }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }
            val status = client.checkStatus("PAY_SENDER_1").getOrThrow()
            assertEquals(ExternalPaymentStatus.PENDING_REVIEW, status.status)
            assertEquals("Chinedu Okafor", status.resolvedSenderName)
            assertEquals("9012345678", status.senderAccountNumber)
            assertEquals("Moniepoint", status.senderBankName)
            assertEquals("NIP-REF-8812", status.proofReference)
            assertEquals("Kuda Bank", status.assignedBankName)
            assertEquals("2087371381", status.assignedAccountNumber)
        }
    }

    @Test
    fun testHttp401And403ErrorMessagesAreClear() = runBlocking {
        var nextStatus = 401
        var nextBody = "<html><body>Authentication Required</body></html>"

        withMockGatewayServer(
            handler = { _, _, _, _ -> nextStatus to nextBody }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }

            val res401 = client.createPayment(
                CreatePaymentRequest(
                    username = "alice",
                    userId = "alice",
                    dollarAmount = 10.0,
                    idempotencyKey = UUID.randomUUID().toString()
                )
            )
            assertTrue(res401.isFailure)
            val msg401 = res401.exceptionOrNull()?.message.orEmpty()
            assertTrue(msg401.contains("401"))
            assertTrue(msg401.contains("Unauthorized", ignoreCase = true))

            nextStatus = 403
            nextBody = """{"error":"API access denied for origin"}"""
            val res403 = client.checkStatus("PAY_403")
            assertTrue(res403.isFailure)
            val msg403 = res403.exceptionOrNull()?.message.orEmpty()
            assertTrue(msg403.contains("403"))
            assertTrue(msg403.contains("API access denied for origin"))
        }
    }
}
