package com.example

import com.example.data.EmailOtpClient
import com.example.data.EmailOtpConfig
import com.example.data.ExternalPaymentGatewayConfig
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailOtpClientTest {

    @Test
    fun configUrls_normalizeGatewayBaseUrl() {
        val base = ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/v1/auth/send-otp",
            EmailOtpConfig.sendOtpUrl("$base/")
        )
        assertEquals(
            "https://bank-transfer-gateway-design.vercel.app/api/v1/auth/verify-otp",
            EmailOtpConfig.verifyOtpUrl("https://bank-transfer-gateway-design.vercel.app")
        )
    }

    @Test
    fun validatorsAndMaskEmail_behaveCorrectly() {
        assertTrue(EmailOtpConfig.isValidOtpFormat("123456"))
        assertTrue(EmailOtpConfig.isValidOtpFormat(" 049281 "))
        assertFalse(EmailOtpConfig.isValidOtpFormat("12345"))
        assertFalse(EmailOtpConfig.isValidOtpFormat("12345a"))

        assertTrue(EmailOtpConfig.isValidEmailFormat("alice@gmail.com"))
        assertFalse(EmailOtpConfig.isValidEmailFormat("alice"))
        assertFalse(EmailOtpConfig.isValidEmailFormat("alice@.com"))
        assertFalse(EmailOtpConfig.isValidEmailFormat("@gmail.com"))

        assertEquals("al***@gmail.com", EmailOtpConfig.maskEmail("alice@gmail.com"))
        assertEquals("a***@yahoo.com", EmailOtpConfig.maskEmail("ab@yahoo.com"))
    }

    @Test
    fun sendOtp_success_serializesNormalizedPayload() = runBlocking {
        var capturedUrl = ""
        var capturedBody = ""
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUrl = req.url.toString()
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedBody = buf.readUtf8()

                val json = """
                    {
                      "success": true,
                      "message": "Verification code sent to al***@gmail.com",
                      "expiresInSeconds": 600,
                      "cooldownSeconds": 60
                    }
                """.trimIndent()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            })
            .build()

        val client = EmailOtpClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            client = mockHttp
        )

        val result = client.sendOtp(
            email = "  Alice@Gmail.com ",
            purpose = EmailOtpConfig.OtpPurpose.SIGNUP,
            username = " @Alice99 ",
            fullName = " Alice Trader "
        )

        assertTrue(result.isSuccess)
        assertEquals("https://bank-transfer-gateway-design.vercel.app/api/v1/auth/send-otp", capturedUrl)
        assertTrue(capturedBody.contains("\"email\":\"alice@gmail.com\""))
        assertTrue(capturedBody.contains("\"purpose\":\"SIGNUP\""))
        assertTrue(capturedBody.contains("\"username\":\"@alice99\"") || capturedBody.contains("\"username\":\"alice99\""))
        assertEquals(60, result.getOrThrow().cooldownSeconds)
    }

    @Test
    fun sendOtp_rateLimited_surfacesCooldownRemaining() = runBlocking {
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val json = """
                    {
                      "success": false,
                      "error": "Too many requests.",
                      "cooldownRemainingSeconds": 42
                    }
                """.trimIndent()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            })
            .build()

        val client = EmailOtpClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            client = mockHttp
        )

        val result = client.sendOtp(
            email = "alice@gmail.com",
            purpose = EmailOtpConfig.OtpPurpose.LOGIN_NEW_DEVICE
        )

        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(msg.contains("Too many requests."))
        assertTrue(msg.contains("42s"))
    }

    @Test
    fun verifyOtp_handlesValidAndInvalidResponses() = runBlocking {
        var shouldVerify = true
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val (code, body) = if (shouldVerify) {
                    200 to """{"success":true,"verified":true,"message":"Verified"}"""
                } else {
                    400 to """{"success":false,"verified":false,"error":"Incorrect code. 4 attempts left."}"""
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (shouldVerify) "OK" else "Bad Request")
                    .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            })
            .build()

        val client = EmailOtpClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            client = mockHttp
        )

        val okRes = client.verifyOtp(
            email = "alice@gmail.com",
            purpose = EmailOtpConfig.OtpPurpose.SIGNUP,
            code = "482910"
        )
        assertTrue(okRes.isSuccess)
        assertTrue(okRes.getOrThrow().verified)

        shouldVerify = false
        val badRes = client.verifyOtp(
            email = "alice@gmail.com",
            purpose = EmailOtpConfig.OtpPurpose.SIGNUP,
            code = "000000"
        )
        assertTrue(badRes.isFailure)
        assertEquals("Incorrect code. 4 attempts left.", badRes.exceptionOrNull()?.message)
    }
}
