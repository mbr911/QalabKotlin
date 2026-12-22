package com.qalab.hisabat

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.delay

/** Telegram backup relay client. The Worker handles the bot token; the app only sends encrypted bytes. */
object TelegramBackup {
    const val WORKER_URL = "https://qalab-telegram-relay.mbrdev4.workers.dev"

    private fun base(value: String): String {
        val clean = value.trim().trimEnd('/')
        require(clean.startsWith("https://")) { "رابط خادم النسخ لازم يبدأ بـ https://" }
        return clean
    }

    private fun request(
        workerUrl: String,
        path: String,
        email: String? = null,
        token: String? = null,
        method: String = "GET",
        body: ByteArray? = null,
        contentType: String? = null
    ): ByteArray {
        val connection = URL(base(workerUrl) + path).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 20000
        connection.readTimeout = 120000
        connection.setRequestProperty("Accept", "*/*")
        if (!email.isNullOrBlank()) connection.setRequestProperty("X-Qalab-Email", email.trim().lowercase())
        if (!token.isNullOrBlank()) connection.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", contentType ?: "application/octet-stream")
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
        if (code !in 200..299) {
            val message = try { JSONObject(bytes.toString(Charsets.UTF_8)).optString("error") } catch (_: Exception) { "" }
            throw IOException(message.ifBlank { "خادم تيليجرام رجّع الخطأ $code" })
        }
        return bytes
    }

    fun requestLink(workerUrl: String, email: String, authToken: String): String {
        val body = JSONObject().put("email", email.trim().lowercase()).put("authToken", authToken)
            .toString().toByteArray(Charsets.UTF_8)
        val response = request(workerUrl, "/api/link", method = "POST", body = body, contentType = "application/json")
        return JSONObject(response.toString(Charsets.UTF_8)).getString("url")
    }

    fun isLinked(workerUrl: String, email: String, authToken: String): Boolean {
        val response = request(workerUrl, "/api/status", email, authToken)
        return JSONObject(response.toString(Charsets.UTF_8)).optBoolean("linked", false)
    }

    /** Retry briefly while the bot webhook update propagates through KV. */
    suspend fun waitForLink(workerUrl: String, email: String, authToken: String): Boolean {
        repeat(12) { attempt ->
            try {
                if (isLinked(workerUrl, email, authToken)) return true
            } catch (e: IOException) {
                if (!e.message.orEmpty().contains("غير مصرح")) throw e
            }
            if (attempt < 11) delay(10_000)
        }
        return false
    }

    fun hasBackup(workerUrl: String, email: String, authToken: String): Boolean {
        val response = request(workerUrl, "/api/status", email, authToken)
        return !JSONObject(response.toString(Charsets.UTF_8)).isNull("lastBackup")
    }

    fun upload(workerUrl: String, email: String, authToken: String, encryptedBackup: ByteArray): String {
        val response = request(workerUrl, "/api/backup", email, authToken, "POST", encryptedBackup)
        val json = JSONObject(response.toString(Charsets.UTF_8))
        return "✓ تم رفع نسخة تيليجرام (" + (json.optLong("size") / 1024) + " KB)"
    }

    fun download(workerUrl: String, email: String, authToken: String): ByteArray =
        request(workerUrl, "/api/restore", email, authToken)
}
