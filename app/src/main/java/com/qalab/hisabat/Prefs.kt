package com.qalab.hisabat

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** إعدادات التطبيق (المظهر، شكل التنقل، الحساب) */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    init {
        // تنظيف بيانات قفل التطبيق القديمة (أُزيل خيار القفل نهائياً)
        if (sp.contains("pin")) {
            sp.edit().remove("pin").remove("pinLen").remove("pinVer").remove("pinIter")
                .remove("salt").remove("bio").apply()
        }
    }

    var theme by mutableStateOf(
        (sp.getString("theme", "system") ?: "system").let { stored ->
            if (stored == "material") sp.getString("themeBeforeMaterial", "system") ?: "system" else stored
        }.let { it.takeIf { mode -> mode in setOf("system", "light", "dark") } ?: "system" }
    ) // system | light | dark
    var materialEnabled by mutableStateOf(sp.getBoolean("materialEnabled", sp.getString("theme", "system") == "material"))
    var amoledDark by mutableStateOf(sp.getBoolean("amoledDark", false))
    var accent by mutableStateOf(sp.getString("accent", "teal") ?: "teal")
    var navStyle by mutableStateOf(sp.getString("nav", "bar") ?: "bar")        // bar | pill
    var iconsOnly by mutableStateOf(sp.getBoolean("iconsOnly", false))
    // الدخول بالبصمة من شاشة تسجيل الدخول
    var bioLogin by mutableStateOf(sp.getBoolean("bioLogin", false))

    // ---- تنسيق كشف الحساب ----
    var stFooter by mutableStateOf(sp.getString("stFooter", "") ?: "")
    var stCurrency by mutableStateOf(sp.getString("stCurrency", "") ?: "")
    var stFont by mutableStateOf(sp.getInt("stFont", 2))
    var stShowBalance by mutableStateOf(true)
    var stShowImages by mutableStateOf(true)
    var countryCode by mutableStateOf(sp.getString("cc", "249") ?: "249")
    var lastBackup by mutableStateOf(sp.getString("lastBackup", "") ?: "")
    var fontScale by mutableStateOf(sp.getFloat("fontScale", 1.0f))
    fun saveFontScale(v: Float) { fontScale = v; sp.edit().putFloat("fontScale", v).apply() }

    var stShowPhone by mutableStateOf(true)
    var stShowIssueDate by mutableStateOf(true)
    var stShowSummary by mutableStateOf(true)
    var stStriped by mutableStateOf(true)
    var stGrid by mutableStateOf(true)
    var stRecCols by mutableStateOf(3)
    var showTimeInCards by mutableStateOf(sp.getBoolean("showTimeInCards", true))

    var hideMoney by mutableStateOf(sp.getBoolean("hideMoney", false))
    var autoLockMin by mutableStateOf(sp.getInt("autoLockMin", 0))
    var overdueDays by mutableStateOf(sp.getInt("overdueDays", 0))
    var backupReminder by mutableStateOf(sp.getBoolean("backupReminder", false))
    var unfinishedReminder by mutableStateOf(sp.getBoolean("unfinishedReminder", false))
    var dateYmd by mutableStateOf(sp.getBoolean("dateYmd", false))
    var defaultThisMonth by mutableStateOf(sp.getBoolean("defaultThisMonth", false))
    var reminderTemplate by mutableStateOf(sp.getString("reminderTpl", DEFAULT_REMINDER_TEMPLATE) ?: DEFAULT_REMINDER_TEMPLATE)

    fun saveFeatures() {
        sp.edit()
            .putBoolean("hideMoney", hideMoney).putInt("autoLockMin", autoLockMin)
            .putInt("overdueDays", overdueDays).putBoolean("backupReminder", backupReminder)
            .putBoolean("unfinishedReminder", unfinishedReminder)
            .putBoolean("dateYmd", dateYmd).putBoolean("defaultThisMonth", defaultThisMonth)
            .putString("reminderTpl", reminderTemplate)
            .apply()
        applyFeatureGlobals()
    }

    fun applyFeatureGlobals() {
        moneyHidden = hideMoney
        dateYmdOrder = dateYmd
    }

    /** مرة واحدة: يثبّت لون السمة الحالي بعد أن صار خيار الألوان الديناميكية فعّالاً */
    fun migrateColors() {
        if (sp.getBoolean("colorsMigrated", false)) return
        if (materialEnabled) updateMaterialColors(false)
        sp.edit().putBoolean("colorsMigrated", true).apply()
    }

    fun saveGeneral() {
        sp.edit().putBoolean("showTimeInCards", showTimeInCards).apply()
    }

    fun saveStatement() {
        sp.edit().putString("stFooter", stFooter)
            .putString("stCurrency", stCurrency).putInt("stFont", stFont)
            .putString("cc", countryCode).apply()
    }

    fun markBackup() {
        lastBackup = nowStr().replace('T', ' ')
        sp.edit().putString("lastBackup", lastBackup).apply()
    }

    // ---- النسخ السحابي والتلقائي والخط ----
    var cloudEmail by mutableStateOf(sp.getString("cloudEmail", "") ?: "")
    var cloudStatus by mutableStateOf(sp.getString("cloudStatus", "") ?: "")
    var autoBackup by mutableStateOf(sp.getBoolean("autoBackup", false))
    var telegramWorkerUrl by mutableStateOf(sp.getString("telegramWorkerUrl", TelegramBackup.WORKER_URL)?.takeIf { it.isNotBlank() } ?: TelegramBackup.WORKER_URL)
    var telegramLinked by mutableStateOf(sp.getBoolean("telegramLinked", false))
    var telegramStatus by mutableStateOf(sp.getString("telegramStatus", "") ?: "")
    // هل تم استرجاع النسخة السحابية على هذا الجهاز؟ (بعدها يختفي خيار الاسترجاع)
    var restoreDone by mutableStateOf(sp.getBoolean("restoreDone", false))
    var restoreAsked by mutableStateOf(sp.getBoolean("restoreAsked", false))
    var localDir by mutableStateOf(sp.getString("localDir", "") ?: "")
    var localDirName by mutableStateOf(sp.getString("localDirName", "") ?: "")
    var useCustomFont by mutableStateOf(sp.getBoolean("useCustomFont", true))

    val cloudLinked: Boolean get() = cloudEmail.isNotEmpty()

    fun updateCloudEmail(e: String) { cloudEmail = e; sp.edit().putString("cloudEmail", e).apply() }
    fun setStatus(s: String) { cloudStatus = s; sp.edit().putString("cloudStatus", s).apply() }
    fun clearCloud() { cloudEmail = ""; cloudStatus = ""; sp.edit().remove("cloudEmail").remove("cloudStatus").apply() }
    fun updateAutoBackup(v: Boolean) {
        autoBackup = v
        sp.edit().putBoolean("autoBackup", v).apply()
    }
    fun updateTelegramWorkerUrl(v: String) {
        val next = v.trim().trimEnd('/')
        if (next != telegramWorkerUrl) {
            telegramLinked = false
            telegramStatus = ""
            sp.edit().putBoolean("telegramLinked", false).remove("telegramStatus").apply()
        }
        telegramWorkerUrl = next
        sp.edit().putString("telegramWorkerUrl", telegramWorkerUrl).apply()
    }
    fun updateTelegramLinked(v: Boolean) {
        telegramLinked = v
        sp.edit().putBoolean("telegramLinked", v).apply()
    }
    fun updateTelegramStatus(v: String) {
        telegramStatus = v
        sp.edit().putString("telegramStatus", v).apply()
    }
    fun markRestoreAsked() {
        restoreAsked = true
        sp.edit().putBoolean("restoreAsked", true).apply()
    }
    fun markRestored() {
        restoreDone = true
        sp.edit().putBoolean("restoreDone", true).apply()
    }
    fun setLocalDir(uri: String, name: String) {
        localDir = uri; localDirName = name
        sp.edit().putString("localDir", uri).putString("localDirName", name).apply()
    }
    fun saveFont() { sp.edit().putBoolean("useCustomFont", useCustomFont).apply() }
    /** يعيد قراءة الحالة (لأن العامل الخلفي بيكتب في نفس الملف) */
    fun reloadCloud() {
        cloudEmail = sp.getString("cloudEmail", "") ?: ""
        cloudStatus = sp.getString("cloudStatus", "") ?: ""
        telegramWorkerUrl = sp.getString("telegramWorkerUrl", TelegramBackup.WORKER_URL)?.takeIf { it.isNotBlank() } ?: TelegramBackup.WORKER_URL
        telegramLinked = sp.getBoolean("telegramLinked", false)
        telegramStatus = sp.getString("telegramStatus", "") ?: ""
        restoreDone = sp.getBoolean("restoreDone", false)
        restoreAsked = sp.getBoolean("restoreAsked", false)
    }

    fun updateTheme(v: String) {
        val mode = v.takeIf { it in setOf("system", "light", "dark") } ?: "system"
        theme = mode
        sp.edit().putString("theme", mode).apply()
    }

    fun updateAccent(v: String) {
        accent = v
        sp.edit().putString("accent", v).apply()
    }

    fun updateMaterialColors(enabled: Boolean) {
        materialEnabled = enabled
        sp.edit().putBoolean("materialEnabled", enabled).apply()
    }

    fun updateAmoledDark(enabled: Boolean) {
        amoledDark = enabled
        sp.edit().putBoolean("amoledDark", enabled).apply()
    }
    fun updateNav(v: String) { navStyle = v; sp.edit().putString("nav", v).apply() }
    fun updateIconsOnly(v: Boolean) { iconsOnly = v; sp.edit().putBoolean("iconsOnly", v).apply() }
    fun updateBioLogin(v: Boolean) { bioLogin = v; sp.edit().putBoolean("bioLogin", v).apply() }

    fun pinLockRemainingMs(): Long = maxOf(0L, sp.getLong("pinLockUntil", 0L) - System.currentTimeMillis())

    fun onPinFailed() {
        val n = sp.getInt("pinFails", 0) + 1
        val wait = when {
            n < 5 -> 0L
            n < 8 -> 30_000L
            n < 12 -> 5 * 60_000L
            else -> 60 * 60_000L
        }
        sp.edit().putInt("pinFails", n).putLong("pinLockUntil", System.currentTimeMillis() + wait).apply()
    }

    fun onPinOk() {
        sp.edit().putInt("pinFails", 0).putLong("pinLockUntil", 0L).apply()
    }

    private fun pbkdf2(p: String, saltBytes: ByteArray, iter: Int): String {
        val spec = PBEKeySpec(p.toCharArray(), saltBytes, iter, 256)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return Base64.encodeToString(skf.generateSecret(spec).encoded, Base64.NO_WRAP)
    }

    // ---- حساب صاحب الشاحنة (تسجيل / تسجيل دخول) ----
    var ownerName by mutableStateOf(sp.getString("ownerName", "") ?: "")
    var ownerEmail by mutableStateOf(sp.getString("ownerEmail", "") ?: "")
    var codeLen by mutableStateOf(sp.getInt("codeLen", 4))
    private var codeHash = sp.getString("codeHash", "") ?: ""
    private var codeSalt = sp.getString("codeSalt", "") ?: ""
    private var codeIter = sp.getInt("codeIter", 120000)

    /** هل يوجد حساب مسجّل على الجهاز؟ */
    val registered: Boolean get() = ownerEmail.isNotEmpty() && codeHash.isNotEmpty()

    fun checkCode(p: String): Boolean {
        if (codeHash.isEmpty()) return false
        val saltBytes = try { Base64.decode(codeSalt, Base64.NO_WRAP) } catch (_: Exception) { ByteArray(0) }
        return pbkdf2(p, saltBytes, codeIter) == codeHash
    }

    /** التحقق من رمز الدخول خارج خيط الواجهة */
    suspend fun checkCodeAsync(p: String): Boolean = withContext(Dispatchers.Default) { checkCode(p) }

    fun setCode(p: String) {
        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        codeSalt = Base64.encodeToString(saltBytes, Base64.NO_WRAP)
        codeIter = 120000
        codeHash = pbkdf2(p, saltBytes, codeIter)
        codeLen = p.length
        sp.edit()
            .putString("codeSalt", codeSalt)
            .putString("codeHash", codeHash)
            .putInt("codeIter", codeIter)
            .putInt("codeLen", codeLen)
            .apply()
    }

    /** إنشاء/تغيير رمز الدخول خارج خيط الواجهة (PBKDF2 ثقيل) */
    suspend fun setCodeAsync(p: String) = withContext(Dispatchers.Default) { setCode(p) }

    fun updateProfile(name: String, email: String) {
        val newEmail = email.trim()
        val emailChanged = ownerEmail.isNotEmpty() && newEmail != ownerEmail
        ownerName = name.trim()
        ownerEmail = newEmail
        val e = sp.edit().putString("ownerName", ownerName).putString("ownerEmail", ownerEmail)
        if (emailChanged) {
            // تغيير بريد الحساب يعني تغيير الحساب المرتبط بالنسخ السحابي
            autoBackup = false
            cloudEmail = ""
            restoreDone = false
            restoreAsked = false
            telegramLinked = false
            telegramStatus = ""
            e.putBoolean("autoBackup", false).remove("cloudEmail")
                .putBoolean("restoreDone", false).putBoolean("restoreAsked", false)
                .putBoolean("telegramLinked", false).remove("telegramStatus")
        }
        e.apply()
    }

    /** حذف الحساب فقط (تبقى بيانات الشحنات) لإعادة التسجيل عند نسيان رمز الدخول */
    fun clearAccount() {
        ownerName = ""; ownerEmail = ""; codeHash = ""; codeSalt = ""; codeLen = 4
        bioLogin = false
        autoBackup = false
        cloudEmail = ""
        cloudStatus = ""
        restoreDone = false
        restoreAsked = false
        telegramLinked = false
        telegramStatus = ""
        sp.edit()
            .remove("ownerName").remove("ownerEmail")
            .remove("codeHash").remove("codeSalt").remove("codeIter").remove("codeLen")
            .putBoolean("bioLogin", false)
            .putBoolean("autoBackup", false)
            .remove("cloudEmail").remove("cloudStatus").remove("telegramStatus")
            .putBoolean("telegramLinked", false)
            .putBoolean("restoreDone", false).putBoolean("restoreAsked", false)
            .apply()
    }
}
