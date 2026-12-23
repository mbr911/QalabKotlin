package com.qalab.hisabat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

data class AppUpdate(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val fileName: String,
    val sha256: String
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
                        "تعذّر فحص التحديثات الآن. تأكد من الإنترنت وحاول لاحقاً."
                    HttpURLConnection.HTTP_FORBIDDEN ->
                        "تعذّر فحص التحديثات الآن. حاول لاحقاً."
                    else -> "تعذّر فحص التحديثات الآن ($code)"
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
            var sha256 = ""
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url")
                    fileName = name
                    sha256 = asset.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.trim().orEmpty()
                    break
                }
            }
            if (apkUrl.isBlank()) throw IllegalStateException("الإصدار الجديد ما مرفق معاه ملف APK")
            AppUpdate(tag, json.optString("body"), apkUrl, fileName, sha256)
        } finally {
            connection.disconnect()
        }
    }

    private const val CACHE_PREFS = "qalab_update_cache"
    private const val CACHE_UPDATE = "latest_update"
    const val CACHE_CHECKED_AT = "checked_at"

    fun cacheUpdate(context: Context, latest: AppUpdate?) {
        val prefs = context.applicationContext.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
        if (latest == null) {
            prefs.edit().remove(CACHE_UPDATE).putLong(CACHE_CHECKED_AT, System.currentTimeMillis()).apply()
        } else {
            val json = JSONObject().apply {
                put("version", latest.version)
                put("notes", latest.notes)
                put("apkUrl", latest.apkUrl)
                put("fileName", latest.fileName)
                put("sha256", latest.sha256)
            }
            prefs.edit()
                .putString(CACHE_UPDATE, json.toString())
                .putLong(CACHE_CHECKED_AT, System.currentTimeMillis())
                .apply()
        }
    }

    suspend fun checkAndCache(context: Context) {
        try {
            cacheUpdate(context, check(context))
        } catch (_: Exception) {
            // Keep the last successful result when the network is unavailable.
        }
    }

    private const val DEFER_PREFS = "qalab_update_defer"
    private const val DEFERRED_VERSION = "version"
    private const val DEFERRED_UNTIL = "until"
    private const val DEFER_DURATION_MS = 24L * 60L * 60L * 1000L

    fun isDeferred(context: Context, version: String): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(DEFER_PREFS, Context.MODE_PRIVATE)
        val deferredVersion = prefs.getString(DEFERRED_VERSION, null)
        val until = prefs.getLong(DEFERRED_UNTIL, 0L)
        return deferredVersion == version && System.currentTimeMillis() < until
    }

    fun deferUpdate(context: Context, version: String) {
        context.applicationContext.getSharedPreferences(DEFER_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(DEFERRED_VERSION, version)
            .putLong(DEFERRED_UNTIL, System.currentTimeMillis() + DEFER_DURATION_MS)
            .apply()
    }

    fun clearDeferred(context: Context) {
        context.applicationContext.getSharedPreferences(DEFER_PREFS, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    fun cachedUpdate(context: Context): AppUpdate? {
        val raw = context.applicationContext
            .getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
            .getString(CACHE_UPDATE, null) ?: return null
        return try {
            val json = JSONObject(raw)
            val cached = AppUpdate(
                version = json.getString("version"),
                notes = json.optString("notes"),
                apkUrl = json.getString("apkUrl"),
                fileName = json.getString("fileName"),
                sha256 = json.optString("sha256")
            )
            val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
            if (compareVersions(installed, cached.version) >= 0) {
                cacheUpdate(context, null)
                null
            } else {
                cached
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun cleanupInstalledUpdate(context: Context): Boolean = withContext(Dispatchers.IO) {
        val manager = WorkManager.getInstance(context.applicationContext)
        val info = manager.getWorkInfosForUniqueWork(AppUpdateWorker.WORK_NAME).get().firstOrNull()
            ?: return@withContext false
        if (info.state != androidx.work.WorkInfo.State.SUCCEEDED) return@withContext false

        val targetVersion = info.outputData.getString(AppUpdateWorker.KEY_VERSION).orEmpty()
        if (targetVersion.isBlank()) return@withContext false
        val installedVersion = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        } catch (_: Exception) {
            return@withContext false
        }
        val path = info.outputData.getString(AppUpdateWorker.KEY_FILE_PATH).orEmpty()
        val installPrefs = context.getSharedPreferences("qalab_update_install", Context.MODE_PRIVATE)
        val attemptedPath = installPrefs.getString("attempted_path", null)

        if (compareVersions(installedVersion, targetVersion) >= 0) {
            if (path.isNotBlank()) {
                File(path).delete()
                File(path + ".part").delete()
            }
            cacheUpdate(context, null)
            clearDeferred(context)
            installPrefs.edit().remove("attempted_path").apply()
            manager.pruneWork().result.get()
            return@withContext true
        }

        // A completed installer launch that returned without updating means the user cancelled it.
        // Remove the stale APK/work record so the installer cannot reopen on every app launch.
        if (path.isNotBlank() && attemptedPath == path) {
            File(path).delete()
            File(path + ".part").delete()
            installPrefs.edit().remove("attempted_path").apply()
            manager.pruneWork().result.get()
        }
        false
    }

    /** يلغي التنزيل ويحذف الملفات وبيانات الإصدار المخزنة للبدء من الصفر */
    suspend fun reset(context: Context): Unit = withContext(Dispatchers.IO) {
        val manager = WorkManager.getInstance(context.applicationContext)
        manager.cancelUniqueWork(AppUpdateWorker.WORK_NAME).result.get()
        manager.pruneWork().result.get()
        File(context.applicationContext.filesDir, "updates").listFiles()?.forEach { it.delete() }
        cacheUpdate(context, null)
    }

    fun download(context: Context, update: AppUpdate) {
        val request = OneTimeWorkRequestBuilder<AppUpdateWorker>()
            .setInputData(workDataOf(
                AppUpdateWorker.KEY_URL to update.apkUrl,
                AppUpdateWorker.KEY_FILE_NAME to update.fileName,
                AppUpdateWorker.KEY_VERSION to update.version,
                AppUpdateWorker.KEY_SHA256 to update.sha256
            ))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            AppUpdateWorker.WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun installDownloaded(context: Context, filePath: String) {
        val file = File(filePath)
        require(file.exists() && file.length() > 0L) { "ملف التحديث غير موجود" }
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            context.startActivity(
                Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    internal fun compareVersions(first: String, second: String): Int {
        val a = first.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val b = second.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val diff = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
            if (diff != 0) return diff
        }
        return 0
    }
}
