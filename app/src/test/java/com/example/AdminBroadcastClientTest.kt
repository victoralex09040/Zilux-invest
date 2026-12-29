package com.example

import com.example.data.AdminBroadcastClient
import com.example.data.AdminBroadcastConfig
import com.example.data.BroadcastRecipient
import com.example.data.ExternalPaymentGatewayConfig
import com.example.data.User
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminBroadcastClientTest {

    @Test
    fun deduplicateValidRecipients_filtersInvalidAndAdminPlaceholder() {
        val users = listOf(
            User(username = "admin", passwordHash = "1", fullName = "Admin", email = "admin@zelox.com"),
            User(username = "alice", passwordHash = "1", fullName = "Alice A", email = " Alice@Gmail.com "),
            User(username = "alice2", passwordHash = "1", fullName = "Alice Dup", email = "alice@gmail.com"),
            User(username = "legacy", passwordHash = "1", fullName = "No Email", email = ""),
            User(username = "bob", passwordHash = "1", fullName = "Bob B", email = "bob@yahoo.com")
        )

        val recipients = AdminBroadcastConfig.deduplicateValidRecipients(users)
        assertEquals(2, recipients.size)
        assertEquals("alice@gmail.com", recipients[0].email)
        assertEquals("Alice A", recipients[0].fullName)
        assertEquals("bob@yahoo.com", recipients[1].email)
    }

    @Test
    fun chunkAndPersonalize_workProperly() {
        val list = (1..32).map { BroadcastRecipient(email = "u$it@test.com", username = "u$it", fullName = "User $it") }
        val batches = AdminBroadcastConfig.chunkRecipients(list, batchSize = 15)
        assertEquals(3, batches.size)
        assertEquals(15, batches[0].size)
        assertEquals(15, batches[1].size)
        assertEquals(2, batches[2].size)

        val text = AdminBroadcastConfig.personalizeTemplate(
            template = "Hello {name}, welcome {username}!",
            fullName = "Victor Alex",
            username = "valex"
        )
        assertEquals("Hello Victor Alex, welcome @valex!", text)
    }

    @Test
    fun sendBroadcastBatch_postsExpectedPayloadAndParsesCounts() = runBlocking {
        var capturedUrl = ""
        var capturedBody = ""
        var capturedAdminHeader = ""
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedUrl = req.url.toString()
                capturedAdminHeader = req.header("x-admin-code").orEmpty()
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedBody = buf.readUtf8()

                val json = """
                    {
                      "success": true,
                      "sentCount": 2,
                      "failedCount": 0,
                      "message": "Dispatched 2 personalized emails."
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

        val client = AdminBroadcastClient(
            getBaseUrl = { ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL },
            client = mockHttp
        )

        val result = client.sendBroadcastBatch(
            subject = "Bonus Alert",
            message = "Hi {name}, check your account!",
            ctaLabel = "Open Telegram",
            ctaUrl = "ttps://bit.ly/4knxgBl",
            adminCode = "791379",
            adminUsername = "admin",
            recipients = listOf(
                BroadcastRecipient(email = "a@test.com", username = "alice", fullName = "Alice"),
                BroadcastRecipient(email = "b@test.com", username = "bob", fullName = "Bob")
            )
        )

        assertTrue(result.isSuccess)
        assertEquals("https://bank-transfer-gateway-design.vercel.app/api/v1/admin/broadcast-email", capturedUrl)
        assertEquals("791379", capturedAdminHeader)
        assertTrue(capturedBody.contains("\"subject\":\"Bonus Alert\""))
        assertTrue(capturedBody.contains("\"ctaLabel\":\"Open Telegram\""))
        assertTrue(capturedBody.contains("\"ctaUrl\":\"https://bit.ly/4knxgBl\""))
        assertTrue(capturedBody.contains("\"adminCode\":\"791379\""))
        assertEquals(2, result.getOrThrow().sentCount)
    }
}
