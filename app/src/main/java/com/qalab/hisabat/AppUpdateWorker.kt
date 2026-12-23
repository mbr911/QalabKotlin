package com.qalab.hisabat

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

class AppUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork() = withContext(Dispatchers.IO) {
        val url = inputData.getString(KEY_URL) ?: return@withContext Result.failure()
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "qalab-update.apk"
        val version = inputData.getString(KEY_VERSION) ?: ""
        val expectedSha256 = inputData.getString(KEY_SHA256).orEmpty()
        if (expectedSha256.isBlank()) {
            return@withContext Result.failure(workDataOf(KEY_ERROR to "لا يوجد بصمة SHA-256 للتحقق من التحديث، تم إلغاء التثبيت"))
        }
        val safeFileName = File(fileName).name
        val directory = File(applicationContext.filesDir, "updates").apply { mkdirs() }
        val partFile = File(directory, "$safeFileName.part")
        val finalFile = File(directory, safeFileName)

        try {
            setForeground(foregroundInfo(version, 0, -1L, "جارٍ الاتصال"))
            val existingBytes = if (partFile.exists()) partFile.length() else 0L
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Qalab-Android-Updater")
                setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream")
                if (existingBytes > 0L) setRequestProperty("Range", "bytes=$existingBytes-")
            }

            try {
                val response = connection.responseCode
                if (response == 416) {
                    partFile.delete()
                    return@withContext Result.retry()
                }
                if (response !in 200..299) {
                    if (response == 408 || response == 429 || response >= 500) {
                        throw IOException("HTTP $response")
                    }
                    return@withContext Result.failure(workDataOf(KEY_ERROR to "خادم التحديث رفض التنزيل ($response)"))
                }

                val append = existingBytes > 0L && response == HttpURLConnection.HTTP_PARTIAL
                if (existingBytes > 0L && !append) partFile.delete()
                val startBytes = if (append) existingBytes else 0L
                val responseLength = connection.contentLengthLong
                val totalBytes = if (responseLength > 0L) startBytes + responseLength else -1L
                var downloaded = startBytes
                var lastNotification = 0L

                connection.inputStream.use { input ->
                    FileOutputStream(partFile, append).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            setProgress(workDataOf(
                                KEY_DOWNLOADED to downloaded,
                                KEY_TOTAL to totalBytes,
                                KEY_VERSION to version
                            ))
                            if (downloaded - lastNotification >= 256 * 1024 || (totalBytes > 0L && downloaded >= totalBytes)) {
                                val percent = if (totalBytes > 0L) ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
                                setForeground(foregroundInfo(version, percent, totalBytes, "جارٍ تنزيل التحديث"))
                                lastNotification = downloaded
                            }
                        }
                        output.fd.sync()
                    }
                }

                if (!partFile.exists() || partFile.length() == 0L) {
                    return@withContext Result.failure(workDataOf(KEY_ERROR to "ملف التحديث فارغ"))
                }
                if (totalBytes > 0L && partFile.length() != totalBytes) {
                    if (partFile.length() > totalBytes) partFile.delete()
                    throw IOException("Incomplete update file")
                }
                // APK files are ZIP archives and must start with the ZIP signature.
                partFile.inputStream().use { input ->
                    val signature = ByteArray(4)
                    if (input.read(signature) != 4 ||
                        signature[0] != 0x50.toByte() || signature[1] != 0x4b.toByte()) {
                        partFile.delete()
                        return@withContext Result.failure(workDataOf(KEY_ERROR to "الملف المستلم ليس ملف APK صالحاً"))
                    }
                }
                val apkInfo = applicationContext.packageManager.getPackageArchiveInfo(partFile.absolutePath, 0)
                if (apkInfo == null) {
                    partFile.delete()
                    return@withContext Result.failure(workDataOf(KEY_ERROR to "ملف التحديث لا يحتوي على بيانات APK صالحة"))
                }
                val apkVersion = apkInfo.versionName.orEmpty()
                if (apkInfo.packageName != applicationContext.packageName ||
                    apkVersion.isBlank() || AppUpdater.compareVersions(apkVersion, version) != 0
                ) {
                    partFile.delete()
                    return@withContext Result.failure(workDataOf(
                        KEY_ERROR to "نسخة ملف التحديث لا تطابق الإصدار المطلوب. المطلوب " + version + "، والملف يحتوي " + apkVersion.ifBlank { "نسخة غير معروفة" } + "."
                    ))
                }
                run {
                    val digest = MessageDigest.getInstance("SHA-256")
                    partFile.inputStream().use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            digest.update(buffer, 0, count)
                        }
                    }
                    val actualSha256 = digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
                    if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                        partFile.delete()
                        finalFile.delete()
                        // إعادة تلقائية واحدة من الصفر، ثم إظهار الخطأ
                        if (runAttemptCount == 0) return@withContext Result.retry()
                        return@withContext Result.failure(workDataOf(KEY_ERROR to "فشل التحقق من سلامة ملف التحديث، وتم حذف الملف"))
                    }
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                setProgress(workDataOf(KEY_DOWNLOADED to finalFile.length(), KEY_TOTAL to finalFile.length(), KEY_VERSION to version))
                setForeground(foregroundInfo(version, 100, finalFile.length(), "اكتمل تنزيل التحديث"))
                Result.success(workDataOf(KEY_FILE_PATH to finalFile.absolutePath, KEY_VERSION to version, KEY_DOWNLOADED to finalFile.length(), KEY_TOTAL to finalFile.length()))
            } finally {
                connection.disconnect()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (io: IOException) {
            Result.retry()
        } catch (error: Exception) {
            Result.failure(workDataOf(KEY_ERROR to (error.message ?: "فشل تنزيل التحديث")))
        }
    }

    private fun foregroundInfo(version: String, percent: Int, total: Long, status: String): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "تحديثات قلاب", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openIntent = PendingIntent.getActivity(
            applicationContext,
            4102,
            Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (version.isBlank()) "تحديث قلاب" else "تنزيل تحديث قلاب $version")
            .setContentText(if (percent in 1..99) "$status • $percent%" else status)
            .setContentIntent(openIntent)
            .setOngoing(percent < 100)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), total <= 0L)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(4102, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(4102, notification)
        }
    }

    companion object {
        const val WORK_NAME = "qalab_app_update_download"
        const val KEY_URL = "update_url"
        const val KEY_FILE_NAME = "update_file_name"
        const val KEY_VERSION = "update_version"
        const val KEY_SHA256 = "update_sha256"
        const val KEY_DOWNLOADED = "downloaded_bytes"
        const val KEY_TOTAL = "total_bytes"
        const val KEY_FILE_PATH = "downloaded_file_path"
        const val KEY_ERROR = "download_error"
        private const val CHANNEL_ID = "qalab_update_downloads"
    }
}
