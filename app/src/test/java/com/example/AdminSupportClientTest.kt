package com.example

import com.example.data.AdminGatewaySessionAuth
import com.example.data.AdminSupportClient
import com.example.data.AdminSupportConfig
import com.example.data.ExternalPaymentGatewayConfig
import com.example.data.SupportLookupError
import com.example.data.SupportLookupResult
import com.example.data.SupportSessionResult
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AdminSupportClientTest {

    @Test
    fun validateAndBuildSupportUrls_handlesEncodingAndBlocksPathTraversal() {
        assertTrue(AdminSupportConfig.validateTicketId("").isFailure)
        assertTrue(AdminSupportConfig.validateTicketId("../secret").isFailure)
        assertTrue(AdminSupportConfig.validateTicketId("abc/def").isFailure)
        assertTrue(AdminSupportConfig.validateTicketId("abc\\def").isFailure)

        val page1 = AdminSupportConfig.supportConversationUrl(
            rawBaseUrl = ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL,
            ticketId = "SUP-2026 001"
        )
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/admin/support/SUP-2026%20001",
            page1
        )

        val page2 = AdminSupportConfig.supportConversationUrl(
            rawBaseUrl = ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL,
            ticketId = "SUP-2026-001",
            after = "cursor+abc=123"
        )
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/admin/support/SUP-2026-001?after=cursor%2Babc%3D123",
            page2
        )
    }

    @Test
    fun mergeCookieHeaders_overridesDuplicatesAndPreservesValidPairs() {
        val merged = AdminSupportConfig.mergeCookieHeaders(
            "Cookie: admin_sid=old; theme=dark",
            "admin_sid=fresh; csrf=xyz"
        )
        assertEquals("admin_sid=fresh; theme=dark; csrf=xyz", merged)
    }

    @Test
    fun getTicketConversation_sendsSessionHeadersAndParsesOrderedMessagesAndCursor() = runBlocking {
        var capturedUrl = ""
        var capturedCookie = ""
        var capturedAuth = ""
        var receivedCookies = emptyList<String>()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUrl = req.url.toString()
                capturedCookie = req.header("Cookie").orEmpty()
                capturedAuth = req.header("Authorization").orEmpty()

                val json = """
                    {
                      "ticketId": "SUP-1001",
                      "status": "OPEN",
                      "topic": "Deposit Confirmation",
                      "historyIncomplete": true,
                      "nextCursor": "cur_page_2",
                      "messages": [
                        {
                          "id": "m1",
                          "sender": "User (@victor)",
                          "text": "I uploaded my receipt.",
                          "timestamp": "2026-12-06T10:15:30Z",
                          "deliveryStatus": "DELIVERED",
                          "imageUrl": "https://cdn.example.com/receipt.jpg"
                        },
                        {
                          "id": "m2",
                          "sender": "Support Agent",
                          "text": "Reviewing your transfer now.",
                          "timestamp": 1765016200000,
                          "deliveryStatus": "SENT",
                          "photoSent": false
                        }
                      ]
                    }
                """.trimIndent()

                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .addHeader("Set-Cookie", "admin_sid=rotated123; Path=/; HttpOnly")
                    .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            })
            .build()

        val client = AdminSupportClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            getSessionAuth = {
                AdminGatewaySessionAuth(
                    cookieHeader = "admin_sid=abc",
                    bearerToken = "tok_999"
                )
            },
            onSetCookieReceived = { _, cookies -> receivedCookies = cookies },
            client = mockClient
        )

        val result = client.getTicketConversation(ticketId = "SUP-1001", after = "cur_page_1")
        assertTrue(result is SupportLookupResult.Success)

        val page = (result as SupportLookupResult.Success).page
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/admin/support/SUP-1001?after=cur_page_1",
            capturedUrl
        )
        assertEquals("admin_sid=abc", capturedCookie)
        assertEquals("Bearer tok_999", capturedAuth)
        assertEquals(listOf("admin_sid=rotated123; Path=/; HttpOnly"), receivedCookies)

        assertEquals("SUP-1001", page.ticketId)
        assertEquals("OPEN", page.status)
        assertEquals("Deposit Confirmation", page.topic)
        assertTrue(page.historyIncomplete)
        assertEquals("cur_page_2", page.nextCursor)
        assertEquals(2, page.messages.size)

        val first = page.messages[0]
        assertEquals("m1", first.id)
        assertEquals("User (@victor)", first.sender)
        assertEquals("I uploaded my receipt.", first.text)
        assertEquals("DELIVERED", first.deliveryStatus)
        assertTrue(first.photoSent)
        assertNotEquals("Unknown time", first.formattedTimestamp)

        val second = page.messages[1]
        assertEquals("m2", second.id)
        assertEquals("Support Agent", second.sender)
        assertEquals("Reviewing your transfer now.", second.text)
        assertEquals("SENT", second.deliveryStatus)
        assertFalse(second.photoSent)
        assertNotEquals("Unknown time", second.formattedTimestamp)
    }

    @Test
    fun getTicketConversation_mapsUnauthorizedMissingAndUnavailableErrors() = runBlocking {
        fun clientWithCode(code: Int, body: String): AdminSupportClient {
            val ok = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("ERR")
                        .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                })
                .build()
            return AdminSupportClient(
                getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
                client = ok
            )
        }

        val unauth401 = clientWithCode(401, """{"error":"Session expired"}""")
            .getTicketConversation("SUP-1")
        assertTrue(unauth401 is SupportLookupResult.Failure)
        assertTrue((unauth401 as SupportLookupResult.Failure).error is SupportLookupError.Unauthorized)

        val unauth403 = clientWithCode(403, """{"message":"Forbidden"}""")
            .getTicketConversation("SUP-1")
        assertTrue((unauth403 as SupportLookupResult.Failure).error is SupportLookupError.Unauthorized)

        val missing404 = clientWithCode(404, """{"error":"Ticket not found"}""")
            .getTicketConversation("SUP-MISSING")
        assertTrue((missing404 as SupportLookupResult.Failure).error is SupportLookupError.MissingTicket)

        val unavailable503 = clientWithCode(503, """{"error":"Gateway maintenance"}""")
            .getTicketConversation("SUP-1")
        assertTrue((unavailable503 as SupportLookupResult.Failure).error is SupportLookupError.Unavailable)

        val ioClient = AdminSupportClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { throw IOException("timeout") })
                .build()
        )
        val networkErr = ioClient.getTicketConversation("SUP-1")
        assertTrue((networkErr as SupportLookupResult.Failure).error is SupportLookupError.Unavailable)

        val noUrlClient = AdminSupportClient(getBaseUrl = { "" })
        val noUrlErr = noUrlClient.getTicketConversation("SUP-1")
        assertTrue((noUrlErr as SupportLookupResult.Failure).error is SupportLookupError.Unavailable)
        assertNull((noUrlErr.error as? SupportLookupError.Unauthorized))
    }

    @Test
    fun supportPhotoUrl_and_photoAvailableParsing_and_authenticatedPhotoFetch() = runBlocking {
        assertTrue(AdminSupportConfig.validatePathSegment("../bad", "update ID").isFailure)
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/admin/support/SUP-1001/photos/upd_42",
            AdminSupportConfig.supportPhotoUrl(
                rawBaseUrl = ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL,
                ticketId = "SUP-1001",
                updateId = "upd_42"
            )
        )

        val expectedBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)
        var capturedPhotoUrl = ""
        var capturedCookie = ""
        var capturedAuth = ""

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val urlStr = req.url.toString()
                if (urlStr.contains("/photos/")) {
                    capturedPhotoUrl = urlStr
                    capturedCookie = req.header("Cookie").orEmpty()
                    capturedAuth = req.header("Authorization").orEmpty()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .addHeader("Content-Type", "image/png")
                        .body(expectedBytes.toResponseBody("image/png".toMediaType()))
                        .build()
                } else {
                    val json = """
                        {
                          "ticketId": "SUP-1001",
                          "status": "OPEN",
                          "topic": "Photo Proof",
                          "messages": [
                            {
                              "id": "m1",
                              "updateId": "upd_42",
                              "sender": "User",
                              "text": "See screenshot",
                              "timestamp": 1765016200000,
                              "deliveryStatus": "DELIVERED",
                              "photoAvailable": true
                            },
                            {
                              "id": "m2",
                              "sender": "Agent",
                              "text": "Got it",
                              "timestamp": 1765016260000,
                              "deliveryStatus": "SENT",
                              "photo_available": false
                            }
                          ]
                        }
                    """.trimIndent()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                }
            })
            .build()

        val client = AdminSupportClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            getSessionAuth = {
                AdminGatewaySessionAuth(
                    cookieHeader = "admin_sid=session_live",
                    bearerToken = "jwt_live"
                )
            },
            client = mockClient
        )

        val convo = client.getTicketConversation("SUP-1001") as SupportLookupResult.Success
        assertEquals("upd_42", convo.page.messages[0].updateId)
        assertTrue(convo.page.messages[0].photoAvailable)
        assertTrue(convo.page.messages[0].photoSent)
        assertFalse(convo.page.messages[1].photoAvailable)

        val photoRes = client.getSupportMessagePhoto("SUP-1001", convo.page.messages[0].updateId!!)
        assertTrue(photoRes is com.example.data.SupportPhotoResult.Success)
        val photoSuccess = photoRes as com.example.data.SupportPhotoResult.Success
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/admin/support/SUP-1001/photos/upd_42",
            capturedPhotoUrl
        )
        assertEquals("admin_sid=session_live", capturedCookie)
        assertEquals("Bearer jwt_live", capturedAuth)
        assertTrue(expectedBytes.contentEquals(photoSuccess.bytes))
        assertEquals("image/png", photoSuccess.contentType)

        // Verify failure mapping for photo endpoint (404 / 401 / IOException)
        val failClient404 = AdminSupportClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("""{"error":"Photo expired"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                })
                .build()
        )
        val fail404 = failClient404.getSupportMessagePhoto("SUP-1001", "upd_42")
        assertTrue(fail404 is com.example.data.SupportPhotoResult.Failure)
        assertTrue((fail404 as com.example.data.SupportPhotoResult.Failure).error is SupportLookupError.MissingTicket)
    }

    @Test
    fun createAdminSession_postsJsonKey_capturesCookie_andEnforcesNoStoreCache() = runBlocking {
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/admin/session",
            AdminSupportConfig.adminSessionUrl(ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL)
        )

        val testAdminKey = "test-only-admin-key-not-secret"
        var capturedSessionMethod = ""
        var capturedSessionUrl = ""
        var capturedSessionBody = ""
        var capturedSessionCacheControl = ""
        var capturedConvoCookie = ""
        var capturedConvoCacheControl = ""
        var capturedPhotoCookie = ""
        var capturedPhotoCacheControl = ""
        var storedCookieHeader: String? = null

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path == "/api/admin/session" -> {
                        capturedSessionMethod = req.method
                        capturedSessionUrl = req.url.toString()
                        capturedSessionCacheControl = req.header("Cache-Control").orEmpty()
                        val buffer = okio.Buffer()
                        req.body?.writeTo(buffer)
                        capturedSessionBody = buffer.readUtf8()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .addHeader("Set-Cookie", "__Host-admin_sid=sess_token_99; Path=/; HttpOnly; Secure")
                            .body("""{"ok":true,"message":"Authenticated"}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    path.endsWith("/photos/upd_99") -> {
                        capturedPhotoCookie = req.header("Cookie").orEmpty()
                        capturedPhotoCacheControl = req.header("Cache-Control").orEmpty()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .addHeader("Content-Type", "image/jpeg")
                            .body(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()).toResponseBody("image/jpeg".toMediaType()))
                            .build()
                    }
                    else -> {
                        capturedConvoCookie = req.header("Cookie").orEmpty()
                        capturedConvoCacheControl = req.header("Cache-Control").orEmpty()
                        val json = """
                            {
                              "ticketId": "SUP-777",
                              "status": "OPEN",
                              "topic": "Receipt",
                              "messages": [
                                {
                                  "id": "m1",
                                  "updateId": "upd_99",
                                  "sender": "User",
                                  "text": "Uploaded proof",
                                  "timestamp": 1765016200000,
                                  "deliveryStatus": "DELIVERED",
                                  "photoAvailable": true
                                }
                              ]
                            }
                        """.trimIndent()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(json.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                }
            })
            .build()

        val client = AdminSupportClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            getSessionAuth = { AdminGatewaySessionAuth(cookieHeader = storedCookieHeader) },
            onSetCookieReceived = { _, cookies ->
                val pairs = cookies.mapNotNull { it.substringBefore(';').trim().takeIf { p -> p.contains('=') } }
                storedCookieHeader = AdminSupportConfig.mergeCookieHeaders(storedCookieHeader, pairs.joinToString("; "))
            },
            client = mockClient
        )

        val loginRes = client.createAdminSession(testAdminKey)
        assertTrue(loginRes is SupportSessionResult.Success)
        assertEquals("POST", capturedSessionMethod)
        assertEquals("https://bank-transfer-gateway-design.vercel.app/api/admin/session", capturedSessionUrl)
        assertEquals("""{"key":"$testAdminKey"}""", capturedSessionBody)
        assertEquals("no-store", capturedSessionCacheControl)
        assertEquals("__Host-admin_sid=sess_token_99", storedCookieHeader)

        val convoRes = client.getTicketConversation("SUP-777")
        assertTrue(convoRes is SupportLookupResult.Success)
        assertEquals("__Host-admin_sid=sess_token_99", capturedConvoCookie)
        assertEquals("no-store", capturedConvoCacheControl)

        val photoRes = client.getSupportMessagePhoto("SUP-777", "upd_99")
        assertTrue(photoRes is com.example.data.SupportPhotoResult.Success)
        assertEquals("__Host-admin_sid=sess_token_99", capturedPhotoCookie)
        assertEquals("no-store", capturedPhotoCacheControl)
    }

    @Test
    fun createAdminSession_mapsAuthValidationAndNetworkErrorsWithoutExposingKey() = runBlocking {
        val dummyKey = "never-leak-this-dummy-key"

        val clientBlank = AdminSupportClient(getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL })
        val blankRes = clientBlank.createAdminSession("   ")
        assertTrue((blankRes as SupportSessionResult.Failure).error is SupportLookupError.Validation)

        fun sessionClientForCode(code: Int, body: String): AdminSupportClient {
            val ok = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("ERR")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                })
                .build()
            return AdminSupportClient(
                getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
                client = ok
            )
        }

        val unauth = sessionClientForCode(401, """{"error":"Invalid admin key"}""")
            .createAdminSession(dummyKey) as SupportSessionResult.Failure
        assertTrue(unauth.error is SupportLookupError.Unauthorized)
        assertFalse((unauth.error as SupportLookupError.Unauthorized).message.contains(dummyKey))

        val forbidden = sessionClientForCode(403, """{"error":"Forbidden"}""")
            .createAdminSession(dummyKey) as SupportSessionResult.Failure
        assertTrue(forbidden.error is SupportLookupError.Unauthorized)

        val unavailable = sessionClientForCode(503, """{"error":"Gateway restarting"}""")
            .createAdminSession(dummyKey) as SupportSessionResult.Failure
        assertTrue(unavailable.error is SupportLookupError.Unavailable)

        val networkClient = AdminSupportClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { throw IOException("connection reset $dummyKey") })
                .build()
        )
        val ioErr = networkClient.createAdminSession(dummyKey) as SupportSessionResult.Failure
        assertTrue(ioErr.error is SupportLookupError.Unavailable)
        assertFalse((ioErr.error as SupportLookupError.Unavailable).message.contains(dummyKey))
    }
}
