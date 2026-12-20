package com.qalab.hisabat

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdate(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val fileName: String
)

object AppUpdater {
    private const val RELEASE_API = "https://api.github.com/repos/mbr911/QalabKotlin/releases/latest"

    suspend fun check(context: Context): AppUpdate? = withContext(Dispatchers.IO) {
        val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 12000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "Qalab-Android-Updater")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                val code = connection.responseCode
                val message = when (code) {
                    HttpURLConnection.HTTP_NOT_FOUND ->
                        "مستودع GitHub خاص أو غير موجود. حوّل QalabKotlin إلى Public عشان التطبيق يقدر يفحص التحديثات."
                    HttpURLConnection.HTTP_FORBIDDEN ->
                        "GitHub رفض طلب الفحص مؤقتاً (403). جرّب بعد شوية."
                    else -> "تعذر الوصول لإصدارات GitHub ($code)"
                }
                throw IllegalStateException(message)
            }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name").removePrefix("v").trim()
            val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
            if (tag.isBlank() || compareVersions(tag, current) <= 0) return@withContext null

            val assets = json.optJSONArray("assets") ?: return@withContext null
            var apkUrl = ""
            var fileName = ""
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url")
                    fileName = name
                    break
                }
            }
            if (apkUrl.isBlank()) throw IllegalStateException("الإصدار الجديد ما مرفق معاه ملف APK")
            AppUpdate(tag, json.optString("body"), apkUrl, fileName)
        } finally {
            connection.disconnect()
        }
    }

    fun download(context: Context, update: AppUpdate): Long {
        val request = DownloadManager.Request(Uri.parse(update.apkUrl)).apply {
            setTitle("تحديث قلاب ${update.version}")
            setDescription("جارٍ تنزيل تحديث التطبيق")
            setMimeType("application/vnd.android.package-archive")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setAllowedOverMetered(true)
            setAllowedOverRoaming(false)
            setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, update.fileName)
        }
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        return manager.enqueue(request)
    }

    fun canInstallPackages(context: Context): Boolean =
        android.os.Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            context.startActivity(
                Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun compareVersions(first: String, second: String): Int {
        val a = first.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val b = second.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val diff = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
            if (diff != 0) return diff
        }
        return 0
    }
}
