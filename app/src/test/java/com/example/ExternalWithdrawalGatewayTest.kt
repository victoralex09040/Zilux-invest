package com.example

import com.example.data.*
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.UUID

/**
 * Pure-JVM integration tests for the live ZLX Pay Withdrawal API contract:
 * - POST /api/v1/withdrawals/create (BANK & CRYPTO, HTTP 201 & 200 retry, X-Idempotency-Key)
 * - GET /api/v1/withdrawals/status/{withdrawal_id} (PENDING_REVIEW, PROCESSING, APPROVED, REJECTED, FAILED)
 * - Error envelopes ({ "error": "...", "message": "..." }), 400, 404, 409, 500
 * - Zero admin credentials or secret headers sent from client
 * - Cloud backup reconciler preservation of gateway-backed withdrawal records
 */
class ExternalWithdrawalGatewayTest {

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
    fun withdrawalEndpointUrlsResolveWithProductionHttpsAndUrlEncoding() {
        val baseUrl = ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL
        assertEquals("https://bank-transfer-gateway-design.vercel.app", baseUrl)

        val client = ExternalPaymentGatewayClient { "$baseUrl/api/v1/" }
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/v1/withdrawals/create",
            client.resolveCreateWithdrawalUrl()
        )
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/v1/withdrawals/status/WTH%2099%2F1",
            client.resolveWithdrawalStatusUrl("WTH 99/1")
        )
    }

    @Test
    fun createBankWithdrawal_sendsExactContractHeadersJsonAndAccepts201And200Retry() = runBlocking {
        val capturedHeaders = mutableListOf<Map<String, String>>()
        val capturedBodies = mutableListOf<String>()
        val capturedPaths = mutableListOf<String>()
        var callIndex = 0

        withMockGatewayServer(
            handler = { method, rawPath, headers, body ->
                capturedPaths.add("$method $rawPath")
                capturedHeaders.add(headers)
                capturedBodies.add(body)
                val code = if (callIndex++ == 0) 201 else 200
                code to """
                    {
                      "withdrawal_id": "WTH_BANK_001",
                      "status": "PENDING_REVIEW",
                      "channel": "BANK",
                      "gross_dollar_amount": 25.00,
                      "tax_percentage": 2.00,
                      "net_dollar_amount": 24.50,
                      "exchange_rate": 1650.00,
                      "local_currency_amount": 40425.00,
                      "local_currency_code": "NGN",
                      "bank_name": "Zenith Bank",
                      "account_number": "0123456789",
                      "account_name": "Victor Alex",
                      "is_auto": false,
                      "created_at": "2026-12-01T10:00:00Z",
                      "updated_at": "2026-12-01T10:00:00Z"
                    }
                """.trimIndent()
            }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }
            val attemptUuid = UUID.randomUUID().toString()
            val req = CreateWithdrawalRequest(
                idempotencyKey = attemptUuid,
                username = "victor_node",
                userId = "victor_node",
                channel = "BANK",
                grossDollarAmount = 25.0,
                taxPercentage = 2.0,
                netDollarAmount = 24.5,
                exchangeRate = 1650.0,
                localCurrencyAmount = 40425.0,
                localCurrencyCode = "NGN",
                bankName = "Zenith Bank",
                accountNumber = "0123456789",
                accountName = "Victor Alex",
                cryptoNetwork = "SHOULD_BE_STRIPPED",
                walletAddress = "T_SHOULD_BE_STRIPPED",
                isAuto = false
            )

            // Initial request -> HTTP 201
            val first = client.createWithdrawal(req)
            assertTrue(first.isSuccess)
            val created = first.getOrThrow()
            assertEquals("WTH_BANK_001", created.withdrawalId)
            assertEquals(ExternalWithdrawalStatus.PENDING_REVIEW, created.status)
            assertEquals("BANK", created.channel)
            assertEquals(40425.0, created.localCurrencyAmount, 0.001)
            assertFalse(created.isAuto)

            // Idempotent retry with SAME UUID -> HTTP 200
            val retry = client.createWithdrawal(req)
            assertTrue(retry.isSuccess)
            assertEquals("WTH_BANK_001", retry.getOrThrow().withdrawalId)

            assertEquals(2, capturedPaths.size)
            assertTrue(capturedPaths.all { it == "POST /api/v1/withdrawals/create" })
            capturedHeaders.forEach { headers ->
                assertEquals(attemptUuid, headers["x-idempotency-key"])
                assertEquals("application/json", headers["accept"])
                assertFalse(headers.containsKey("admin_api_key"))
                assertFalse(headers.containsKey("x-admin-key"))
                assertFalse(headers.containsKey("authorization"))
            }

            val body = capturedBodies.first()
            assertTrue(body.contains(""""idempotency_key":"$attemptUuid""""))
            assertTrue(body.contains(""""channel":"BANK""""))
            assertTrue(body.contains(""""gross_dollar_amount":25.0"""))
            assertTrue(body.contains(""""net_dollar_amount":24.5"""))
            assertTrue(body.contains(""""local_currency_amount":40425.0"""))
            assertTrue(body.contains(""""bank_name":"Zenith Bank""""))
            assertTrue(body.contains(""""account_number":"0123456789""""))
            assertTrue(body.contains(""""account_name":"Victor Alex""""))
            assertTrue(body.contains(""""is_auto":false"""))
            assertFalse(body.contains("crypto_network"))
            assertFalse(body.contains("wallet_address"))
        }
    }

    @Test
    fun createCryptoWithdrawal_omitsBankFieldsAndPreservesAutoFlag() = runBlocking {
        var capturedBody = ""
        withMockGatewayServer(
            handler = { _, _, _, body ->
                capturedBody = body
                201 to """
                    {
                      "withdrawal_id": "WTH_CRYPTO_002",
                      "status": "PENDING_REVIEW",
                      "channel": "CRYPTO",
                      "gross_dollar_amount": 50.0,
                      "tax_percentage": 2.0,
                      "net_dollar_amount": 49.0,
                      "exchange_rate": 1.0,
                      "local_currency_amount": 49.0,
                      "local_currency_code": "USDT",
                      "crypto_network": "USDT_TRC20",
                      "wallet_address": "TQn9Y2khEsLJW1ChVWFMSMeRDow5KcbLSE",
                      "is_auto": true
                    }
                """.trimIndent()
            }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }
            val key = UUID.randomUUID().toString()
            val res = client.createWithdrawal(
                CreateWithdrawalRequest(
                    idempotencyKey = key,
                    username = "victor_node",
                    userId = "victor_node",
                    channel = "CRYPTO",
                    grossDollarAmount = 50.0,
                    taxPercentage = 2.0,
                    netDollarAmount = 49.0,
                    exchangeRate = 1.0,
                    localCurrencyAmount = 49.0,
                    localCurrencyCode = "USDT",
                    bankName = "SHOULD_BE_STRIPPED",
                    accountNumber = "0000000000",
                    accountName = "SHOULD_BE_STRIPPED",
                    cryptoNetwork = "USDT_TRC20",
                    walletAddress = "TQn9Y2khEsLJW1ChVWFMSMeRDow5KcbLSE",
                    isAuto = true
                )
            )
            assertTrue(res.isSuccess)
            val parsed = res.getOrThrow()
            assertEquals("CRYPTO", parsed.channel)
            assertTrue(parsed.isAuto)
            assertEquals("USDT_TRC20", parsed.cryptoNetwork)

            assertTrue(capturedBody.contains(""""channel":"CRYPTO""""))
            assertTrue(capturedBody.contains(""""crypto_network":"USDT_TRC20""""))
            assertTrue(capturedBody.contains(""""wallet_address":"TQn9Y2khEsLJW1ChVWFMSMeRDow5KcbLSE""""))
            assertTrue(capturedBody.contains(""""is_auto":true"""))
            assertFalse(capturedBody.contains("bank_name"))
            assertFalse(capturedBody.contains("account_number"))
            assertFalse(capturedBody.contains("account_name"))
        }
    }

    @Test
    fun checkWithdrawalStatus_parsesAllLifecycleStatesAndErrorCodes() = runBlocking {
        val statusResponses = ArrayDeque(
            listOf(
                200 to """{"withdrawal_id":"WTH_1","status":"PENDING_REVIEW","gross_dollar_amount":25.0,"net_dollar_amount":24.5,"local_currency_amount":40425.0,"local_currency_code":"NGN"}""",
                200 to """{"withdrawal_id":"WTH_1","status":"PROCESSING","gross_dollar_amount":25.0,"net_dollar_amount":24.5}""",
                200 to """{"withdrawal_id":"WTH_1","status":"APPROVED","payout_reference":"NIP-88492011","updated_at":"2026-12-01T10:15:00Z"}""",
                200 to """{"withdrawal_id":"WTH_2","status":"REJECTED","rejection_reason":"Name mismatch on receiving bank account"}""",
                200 to """{"withdrawal_id":"WTH_3","status":"FAILED","rejection_reason":"Bank switch timeout"}""",
                404 to """{"error":"NOT_FOUND","message":"Withdrawal ID was not found"}""",
                409 to """{"error":"IDEMPOTENCY_CONFLICT","message":"Key already used with different amount"}""",
                400 to """{"error":"VALIDATION_ERROR","message":"net_dollar_amount does not match gross minus tax"}""",
                500 to """{"error":"INTERNAL_ERROR","message":"Database temporarily unavailable"}"""
            )
        )

        withMockGatewayServer(
            handler = { _, _, _, _ -> statusResponses.removeFirst() }
        ) { baseUrl ->
            val client = ExternalPaymentGatewayClient { baseUrl }

            val s1 = client.checkWithdrawalStatus("WTH_1").getOrThrow()
            assertEquals(ExternalWithdrawalStatus.PENDING_REVIEW, s1.status)
            assertFalse(s1.status.isTerminal)

            val s2 = client.checkWithdrawalStatus("WTH_1").getOrThrow()
            assertEquals(ExternalWithdrawalStatus.PROCESSING, s2.status)
            assertFalse(s2.status.isTerminal)

            val s3 = client.checkWithdrawalStatus("WTH_1").getOrThrow()
            assertEquals(ExternalWithdrawalStatus.APPROVED, s3.status)
            assertTrue(s3.status.isTerminal)
            assertEquals("NIP-88492011", s3.payoutReference)

            val s4 = client.checkWithdrawalStatus("WTH_2").getOrThrow()
            assertEquals(ExternalWithdrawalStatus.REJECTED, s4.status)
            assertTrue(s4.status.isTerminal)
            assertTrue(s4.status.isFailureOrRejected)
            assertEquals("Name mismatch on receiving bank account", s4.rejectionReason)

            val s5 = client.checkWithdrawalStatus("WTH_3").getOrThrow()
            assertEquals(ExternalWithdrawalStatus.FAILED, s5.status)
            assertTrue(s5.status.isTerminal)
            assertTrue(s5.status.isFailureOrRejected)

            // HTTP 404
            val err404 = client.checkWithdrawalStatus("MISSING")
            assertTrue(err404.isFailure)
            val ex404 = err404.exceptionOrNull() as? GatewayHttpException
            assertEquals(404, ex404?.statusCode)
            assertTrue(err404.exceptionOrNull()?.message?.contains("404") == true)
            assertTrue(err404.exceptionOrNull()?.message?.contains("Withdrawal ID was not found") == true)

            val sampleReq = CreateWithdrawalRequest(
                idempotencyKey = UUID.randomUUID().toString(),
                username = "victor_node",
                userId = "victor_node",
                channel = "BANK",
                grossDollarAmount = 25.0,
                taxPercentage = 2.0,
                netDollarAmount = 24.5,
                exchangeRate = 1650.0,
                localCurrencyAmount = 40425.0,
                localCurrencyCode = "NGN",
                bankName = "Zenith Bank",
                accountNumber = "0123456789",
                accountName = "Victor Alex"
            )

            // HTTP 409 Idempotency Conflict
            val err409 = client.createWithdrawal(sampleReq)
            assertTrue(err409.isFailure)
            val ex409 = err409.exceptionOrNull() as? GatewayHttpException
            assertEquals(409, ex409?.statusCode)
            assertTrue(err409.exceptionOrNull()?.message?.contains("Key already used with different amount") == true)

            // HTTP 400 Validation Error
            val err400 = client.createWithdrawal(sampleReq)
            assertTrue(err400.isFailure)
            assertEquals(400, (err400.exceptionOrNull() as? GatewayHttpException)?.statusCode)
            assertEquals("net_dollar_amount does not match gross minus tax", err400.exceptionOrNull()?.message)

            // HTTP 500 Server Error
            val err500 = client.createWithdrawal(sampleReq)
            assertTrue(err500.isFailure)
            assertEquals(500, (err500.exceptionOrNull() as? GatewayHttpException)?.statusCode)
            assertEquals("Database temporarily unavailable", err500.exceptionOrNull()?.message)
        }
    }

    @Test
    fun backupReconciler_preservesLocalGatewayApprovedWithdrawalOverStaleCloudPendingSnapshot() {
        val localUser = User(
            username = "victor_node",
            passwordHash = "hash",
            fullName = "Victor Alex",
            email = "victor@example.com",
            cashBalance = 75.0
        )
        val localApprovedWithdrawal = InvestmentTransaction(
            id = 42,
            username = "victor_node",
            planId = "GATEWAY_APPROVED",
            planName = "Bank Withdrawal Settlement • Payout Ref: NIP-9901",
            type = "WITHDRAWAL",
            totalAmount = 25.0,
            timestamp = 1_700_000_000_000L,
            status = "APPROVED",
            paymentTransactionId = "WTH_LOCAL_1",
            depositMethod = "BANK",
            adminAccountNumber = "NIP-9901"
        )
        val staleCloudPending = localApprovedWithdrawal.copy(
            planId = "GATEWAY_PENDING_REVIEW",
            status = "PENDING",
            adminAccountNumber = null
        )

        val result = GatewayBackupReconciler.reconcile(
            targetUsername = "victor_node",
            backup = UserBackup(
                user = localUser,
                investments = emptyList(),
                transactions = listOf(staleCloudPending),
                portfolioHistory = emptyList()
            ),
            existingUser = localUser,
            existingTxs = listOf(localApprovedWithdrawal)
        )

        val merged = result.mergedTransactions.single { it.paymentTransactionId == "WTH_LOCAL_1" }
        assertEquals("APPROVED", merged.status)
        assertEquals("GATEWAY_APPROVED", merged.planId)
        assertEquals("NIP-9901", merged.adminAccountNumber)
    }
}
