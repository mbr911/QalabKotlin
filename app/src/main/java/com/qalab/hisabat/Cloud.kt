package com.qalab.hisabat

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.Scopes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

fun Ledger.isEmpty(): Boolean =
    loaders.isEmpty() && customers.isEmpty() && products.isEmpty() && trips.isEmpty() && pays.isEmpty() && diesel.isEmpty()

class DriveAuthorizationRequiredException : IOException("Google Drive authorization required")

/** نسخ احتياطي في قوقل درايف (مجلد التطبيق الخاص appDataFolder) عبر Drive REST */
object CloudBackup {
    private const val API = "https://www.googleapis.com"

    data class Info(val id: String, val name: String, val created: String, val size: Long) {
        fun label(): String {
            val t = try {
                java.time.Instant.parse(created).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString().replace('T', ' ').take(16)
            } catch (e: Exception) { created }
            return t + "  •  " + (size / 1024) + " KB"
        }
    }

    /** طلب صلاحية درايف (مجلد التطبيق الخاص) */
    fun request(): AuthorizationRequest =
        AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(Scopes.DRIVE_APPFOLDER)))
            .build()


    /** Returns a silent Drive token or signals that interactive user authorization is required. */
    fun silentToken(ctx: Context): String {
        val r = try {
            Tasks.await(Identity.getAuthorizationClient(ctx).authorize(request()), 30, TimeUnit.SECONDS)
        } catch (e: com.google.android.gms.common.api.ApiException) {
            if (e.statusCode == 4 || e.statusCode == 6) throw DriveAuthorizationRequiredException()
            throw e
        }
        if (r.hasResolution() || r.accessToken.isNullOrBlank()) {
            throw DriveAuthorizationRequiredException()
        }
        return r.accessToken ?: throw java.io.IOException("لم يُرجع Google رمز الوصول")
    }

    private fun call(method: String, url: String, token: String, body: ByteArray? = null, ctype: String? = null): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20000
        c.readTimeout = 120000
        c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            if (ctype != null) c.setRequestProperty("Content-Type", ctype)
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
        if (code == 401 || (code == 403 && bytes.toString(Charsets.UTF_8).let { it.contains("authError", true) || it.contains("insufficientPermissions", true) })) {
            throw DriveAuthorizationRequiredException()
        }
        if (code !in 200..299) throw IOException("Drive $code " + bytes.toString(Charsets.UTF_8).take(160))
        return bytes
    }

    fun list(token: String): List<Info> {
        val url = "$API/drive/v3/files?spaces=appDataFolder&orderBy=" + URLEncoder.encode("createdTime desc", "UTF-8") +
            "&pageSize=30&fields=" + URLEncoder.encode("files(id,name,createdTime,size)", "UTF-8")
        val j = JSONObject(call("GET", url, token).toString(Charsets.UTF_8))
        val a = j.optJSONArray("files") ?: JSONArray()
        return (0 until a.length()).map { a.getJSONObject(it) }
            .filter { it.optString("name").startsWith("qalab-") }
            .map { Info(it.optString("id"), it.optString("name"), it.optString("createdTime"), it.optString("size", "0").toLongOrNull() ?: 0L) }
    }

    private fun upload(token: String, name: String, data: ByteArray) {
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put("appDataFolder")).toString().toByteArray(Charsets.UTF_8)
        val c = URL("$API/upload/drive/v3/files?uploadType=resumable").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 20000
        c.readTimeout = 60000
        c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        c.setRequestProperty("X-Upload-Content-Type", "application/octet-stream")
        c.setRequestProperty("X-Upload-Content-Length", data.size.toString())
        c.doOutput = true
        c.setFixedLengthStreamingMode(meta.size)
        c.outputStream.use { it.write(meta) }
        if (c.responseCode !in 200..299) throw IOException("Drive " + c.responseCode)
        val loc = c.getHeaderField("Location") ?: throw IOException("Drive: no upload location")
        call("PUT", loc, token, data, "application/octet-stream")
    }

    fun download(token: String, id: String): ByteArray = call("GET", "$API/drive/v3/files/$id?alt=media", token)

    private fun delete(token: String, id: String) { call("DELETE", "$API/drive/v3/files/$id", token) }

    fun gunzip(b: ByteArray): String = GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }.toString(Charsets.UTF_8)

    fun encryptedPayload(ctx: Context, repo: Repo): ByteArray {
        check(SecureBackup.isConfigured(ctx)) { "اضبط كلمة مرور النسخ الاحتياطي أولاً" }
        val raw = repo.exportJson().toByteArray(Charsets.UTF_8)
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(raw) }
        return SecureBackup.encrypt(ctx, bos.toByteArray())
    }

    /** يرفع نسخة جديدة ويحتفظ بآخر نسخة واحدة سحابية. يرجّع رسالة الحالة */
    fun backup(ctx: Context, repo: Repo, token: String): String {
        val existing = list(token)
        if (repo.data.isEmpty() && existing.isNotEmpty()) {
            return "⚠ تخطّيت النسخ: بيانات الجهاز فاضية وفي نسخة سابقة (استرجعها أول)"
        }
        val encrypted = encryptedPayload(ctx, repo)
        val name = "qalab-" + nowStr().replace("T", "-").replace(":", "") + ".qbackup"
        upload(token, name, encrypted)
        try {
            val files = list(token)
            files.filter { it.name != name }.forEach { delete(token, it.id) }
        } catch (e: Exception) { }
        return "✓ آخر نسخة سحابية: " + nowStr().replace('T', ' ')
    }
}

/** نسخ محلي في مجلد يختاره المستخدم (أو Downloads) */
object LocalBackup {
    fun save(ctx: Context, repo: Repo, prefs: Prefs, auto: Boolean): Boolean {
        val json = repo.exportJson()
        val dir = prefs.localDir
        if (dir.isEmpty()) {
            if (auto) return false
            return repo.saveToDownloads(repo.backupName(), json)
        }
        return try {
            val name = if (auto) "qalab-auto-" + java.time.LocalDate.now().dayOfWeek.value + ".json" else repo.backupName()
            val resolver = ctx.contentResolver
            val tree = Uri.parse(dir)
            val docId = DocumentsContract.getTreeDocumentId(tree)
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
            if (auto) {
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
                resolver.query(
                    children,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        if (c.getString(1) == name) {
                            DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)))
                        }
                    }
                }
            }
            val doc = DocumentsContract.createDocument(resolver, parent, "application/json", name) ?: return false
            (resolver.openOutputStream(doc) ?: throw java.io.IOException("تعذّر الكتابة")).use { it.write(json.toByteArray(Charsets.UTF_8)) }
            true
        } catch (e: Exception) { false }
    }
}

/** جدولة النسخ التلقائي السحابي: يومياً الساعة 9:00 صباحاً */
object AutoBackup {
    private const val HOUR = 9
    private const val MINUTE = 0

    fun cancel(ctx: Context) {
        WorkManager.getInstance(ctx).apply {
            cancelUniqueWork("auto_backup")
            // تنظيف أي عمل قديم من النسخة السابقة (نسخ عند الخروج)
            cancelUniqueWork("auto_backup_exit")
        }
    }

    /**
     * يجدول نسخة الغد (أو اليوم إذا لم يمضِ وقت 9:00 بعد).
     * afterRun = true تعني أن النسخة الحالية نجحت، فننتقل لليوم التالي.
     */
    fun schedule(ctx: Context, p: Prefs, afterRun: Boolean, replace: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        if (p.autoBackup && (!SecureBackup.isConfigured(ctx) || !SecureBackup.hasCachedKey(ctx))) {
            p.updateAutoBackup(false)
            p.setStatus("⚠ النسخ التلقائي متوقف لحد إعداد كلمة مرور النسخ الاحتياطي")
            cancel(ctx)
            return
        }
        if (!p.autoBackup || (!p.cloudLinked && !p.telegramLinked)) { cancel(ctx); return }
        val now = java.time.LocalDateTime.now()
        var t = now.withHour(HOUR).withMinute(MINUTE).withSecond(0).withNano(0)
        if (afterRun || !t.isAfter(now)) t = t.plusDays(1)
        var delay = java.time.Duration.between(now, t).toMinutes()
        if (delay < 1) delay = 1
        val req = OneTimeWorkRequestBuilder<BackupWorker>()
            .setInitialDelay(delay, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            // لو فشل الرفع (شبكة ضعيفة/انقطاع) يعيد المحاولة بفواصل متزايدة حتى ينجح
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniqueWork("auto_backup", if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req)
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val p = Prefs(app)
        if (!p.autoBackup) return Result.success()
        if (!SecureBackup.isConfigured(app) || !SecureBackup.hasCachedKey(app)) {
            p.updateAutoBackup(false)
            p.setStatus("⚠ أوقفنا النسخ التلقائي: إعداد كلمة مرور النسخ الاحتياطي مطلوب من الإعدادات")
            return Result.success()
        }
        val repo = Repo(app)
        var retry = false
        var googleNeedsReauth = false

        if (p.cloudLinked) {
            try {
                val token = withContext(Dispatchers.IO) { CloudBackup.silentToken(app) }
                val message = withContext(Dispatchers.IO) { CloudBackup.backup(app, repo, token) }
                p.setStatus(message)
                if (message.startsWith("✓")) p.markBackup()
            } catch (e: DriveAuthorizationRequiredException) {
                googleNeedsReauth = true
                p.setStatus("⚠ GOOGLE_REAUTH_REQUIRED: صلاحية Google Drive انتهت. افتح إعدادات النسخ واضغط إعادة ربط Google Drive.")
            } catch (e: Exception) {
                p.setStatus("⚠ فشل نسخ Google Drive: " + (e.message ?: "تحقق من الاتصال"))
                retry = true
            }
        }

        // Google authorization failures must not prevent the independent Telegram backup.
        if (p.telegramLinked) {
            try {
                val telegramToken = SecureBackup.cachedTelegramAuthToken(app, p.ownerEmail)
                if (telegramToken == null) {
                    p.updateTelegramStatus("⚠ أعد ربط تيليجرام من الإعدادات")
                } else {
                    val result = withContext(Dispatchers.IO) {
                        if (repo.data.isEmpty() && TelegramBackup.hasBackup(TelegramBackup.WORKER_URL, p.ownerEmail, telegramToken)) {
                            "⚠ تخطّينا نسخة Telegram: بيانات الجهاز فاضية وفي نسخة سابقة محفوظة"
                        } else {
                            val payload = CloudBackup.encryptedPayload(app, repo)
                            if (payload.size > 20_000_000) {
                                "⚠ نسخة تيليجرام تخطّت 20 MB؛ تجاوزنا الرفع لأن الاستعادة عبر Bot API محدودة بالحجم ده"
                            } else {
                                TelegramBackup.upload(TelegramBackup.WORKER_URL, p.ownerEmail, telegramToken, payload)
                            }
                        }
                    }
                    p.updateTelegramStatus(result)
                    if (result.startsWith("✓")) p.markBackup()
                }
            } catch (e: Exception) {
                p.updateTelegramStatus("⚠ فشل نسخ Telegram: " + (e.message ?: "تحقق من الاتصال"))
                retry = true
            }
        }

        if (retry) return Result.retry()
        // Keep Telegram's daily schedule alive while Google waits for user re-authorization.
        if (googleNeedsReauth && !p.telegramLinked) return Result.success()
        // Reload preferences in case the user changed backup settings while this worker was running.
        AutoBackup.schedule(app, Prefs(app), afterRun = true, replace = true)
        return Result.success()
    }
}
