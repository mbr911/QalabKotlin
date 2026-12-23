package com.qalab.hisabat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CloudActions {
    var busy by mutableStateOf(false)
    /** تشغيل/إيقاف النسخ التلقائي اليومي (يطلب صلاحية قوقل عند التشغيل) */
    var setAuto: (Boolean) -> Unit = {}
    /** استرجاع آخر نسخة سحابية (يطلب صلاحية قوقل) */
    var restore: () -> Unit = {}
    var reauthorizeGoogle: () -> Unit = {}
    var configureBackup: () -> Unit = {}
    var backupNow: () -> Unit = {}
}

/**
 * يدير صلاحية قوقل والنسخ التلقائي والاسترجاع.
 * الحساب المستخدم هو نفسه بريد التسجيل، فلا يوجد ربط/فك ربط أو نسخ يدوي.
 */
@Composable
fun CloudHost(repo: Repo, prefs: Prefs, content: @Composable (CloudActions) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val actions = remember { CloudActions() }
    var pending by remember { mutableStateOf<Pending?>(null) }
    // auto = تفعيل النسخ التلقائي، restore = استرجاع نسخة
    var purpose by remember { mutableStateOf("") }
    var askRestore by remember { mutableStateOf(false) }
    var encryptedRestore by remember { mutableStateOf<ByteArray?>(null) }
    var passwordMode by remember { mutableStateOf("") }
    var backupPassword by remember { mutableStateOf("") }
    var backupPasswordConfirm by remember { mutableStateOf("") }
    // العملية التي تُستكمل بعد ضبط كلمة المرور
    var afterSetup by remember { mutableStateOf("") }

    fun handleToken(t: String) {
        val job = purpose
        scope.launch {
            actions.busy = true
            try {
                if (prefs.ownerEmail.isNotBlank()) prefs.updateCloudEmail(prefs.ownerEmail)
                if (job != "restore" && (!SecureBackup.isConfigured(ctx) || !SecureBackup.hasCachedKey(ctx))) {
                    if (!SecureBackup.isConfigured(ctx)) {
                        afterSetup = job
                        passwordMode = "setup"
                        prefs.setStatus("اضبط كلمة مرور النسخ لإكمال النسخ")
                    } else {
                        prefs.setStatus("⚠ استعد مفتاح النسخ بكلمة المرور الأصلية من خيار استعادة Telegram.")
                    }
                } else when (job) {
                    "auto", "reauth", "backup" -> {
                        val result = withContext(Dispatchers.IO) { CloudBackup.backup(ctx, repo, t) }
                        if (result.startsWith("✓")) prefs.markBackup()
                        if (job != "backup") prefs.updateAutoBackup(true)
                        AutoBackup.schedule(ctx, prefs, afterRun = false, replace = true)
                        prefs.setStatus(result)
                        toast(ctx, result)
                    }
                    "restore" -> {
                        val list = withContext(Dispatchers.IO) { CloudBackup.list(t) }
                        if (list.isEmpty()) {
                            prefs.setStatus("لا توجد نسخة سحابية في حسابك")
                            toast(ctx, "لا توجد نسخة سحابية في حسابك")
                        } else {
                            val bytes = withContext(Dispatchers.IO) { CloudBackup.download(t, list.first().id) }
                            if (SecureBackup.isEncrypted(bytes) && !SecureBackup.canDecryptWithCachedKey(ctx, bytes)) {
                                encryptedRestore = bytes
                                passwordMode = "restore"
                            } else {
                                val p = withContext(Dispatchers.IO) {
                                    val compressed = if (SecureBackup.isEncrypted(bytes)) SecureBackup.decrypt(ctx, bytes) else bytes
                                    repo.parseBackup(CloudBackup.gunzip(compressed))
                                }
                                if (p == null) toast(ctx, "النسخة السحابية غير صالحة") else pending = p
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (job == "auto") prefs.updateAutoBackup(false)
                prefs.setStatus("⚠ " + (e.message ?: "فشل"))
            }
            purpose = ""
            actions.busy = false
        }
    }

    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        try {
            val r = Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(res.data)
            val t = r.accessToken
            if (t != null) {
                handleToken(t)
            } else {
                if (purpose == "auto") prefs.updateAutoBackup(false)
                purpose = ""
                actions.busy = false
                prefs.setStatus("⚠ Google ما رجّع صلاحية Drive. أعد اختيار الحساب ووافق على الوصول.")
            }
        } catch (e: Exception) {
            if (purpose == "auto") prefs.updateAutoBackup(false)
            purpose = ""
            actions.busy = false
            val apiEx = e as? com.google.android.gms.common.api.ApiException
            val msg = when (apiEx?.statusCode) {
                10 -> "تعذّر الربط مع Google (رمز 10): بصمة التطبيق غير مسجلة في Google Cloud."
                12500 -> "تعذّر الربط مع Google (رمز 12500): تأكد من تفعيل Google Drive API وإضافة بريدك في Test Users."
                else -> (apiEx?.statusCode?.let { "(رمز $it) " } ?: "") + (e.message ?: e.toString())
            }
            prefs.setStatus("⚠ ما اكتملت الصلاحية: $msg")
        }
    }

    fun startAuth(p: String) {
        purpose = p
        actions.busy = true
        Identity.getAuthorizationClient(ctx).authorize(CloudBackup.request())
            .addOnSuccessListener { r ->
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) {
                    authLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                } else {
                    val t = r.accessToken
                    if (t != null) {
                        handleToken(t)
                    } else {
                        if (p == "auto") prefs.updateAutoBackup(false)
                        purpose = ""
                        actions.busy = false
                        prefs.setStatus("⚠ Google ما رجّع صلاحية Drive. أعد اختيار الحساب ووافق على الوصول.")
                    }
                }
            }
            .addOnFailureListener { e ->
                if (p == "auto") prefs.updateAutoBackup(false)
                purpose = ""
                actions.busy = false
                val apiEx = e as? com.google.android.gms.common.api.ApiException
                val msg = when (apiEx?.statusCode) {
                    10 -> "تعذّر الربط مع Google (رمز 10): بصمة التطبيق غير مسجلة في Google Cloud."
                    12500 -> "تعذّر الربط مع Google (رمز 12500): تأكد من تفعيل Google Drive API وإضافة بريدك في Test Users."
                    else -> (apiEx?.statusCode?.let { "(رمز $it) " } ?: "") + (e.message ?: e.toString())
                }
                prefs.setStatus("⚠ فشل الاتصال بقوقل: $msg")
            }
    }

    SideEffect {
        actions.setAuto = { on ->
            if (on && !SecureBackup.isConfigured(ctx)) {
                afterSetup = "auto"
                passwordMode = "setup"
                prefs.setStatus("اضبط كلمة مرور النسخ لإكمال التفعيل")
            } else if (on && !SecureBackup.hasCachedKey(ctx)) {
                prefs.setStatus("استعد مفتاح النسخ بكلمة المرور الأصلية قبل تفعيل النسخ التلقائي")
            } else if (on && prefs.telegramLinked && !prefs.cloudLinked) {
                prefs.updateAutoBackup(true)
                AutoBackup.schedule(ctx, prefs, afterRun = false, replace = true)
                prefs.setStatus("✓ النسخ اليومي إلى Telegram مفعّل — الساعة 9 صباحاً")
            } else if (on) {
                startAuth("auto")
            } else {
                prefs.updateAutoBackup(false)
                AutoBackup.cancel(ctx)
                prefs.setStatus("تم إيقاف النسخ التلقائي")
            }
        }
        actions.restore = { startAuth("restore") }
        actions.backupNow = { startAuth("backup") }
        actions.reauthorizeGoogle = { startAuth("reauth") }
        actions.configureBackup = { passwordMode = "setup"; backupPassword = ""; backupPasswordConfirm = "" }
    }

    // عند الدخول من جهاز جديد (بيانات فاضية) نعرض خيار الاسترجاع مرة واحدة فقط
    LaunchedEffect(AppState.loggedIn, prefs.restoreAsked, prefs.restoreDone) {
        if (!AppState.loggedIn) {
            askRestore = false
        } else if (!prefs.restoreDone && !prefs.restoreAsked && repo.data.isEmpty()) {
            askRestore = true
            prefs.markRestoreAsked()
        }
    }

    content(actions)

    if (askRestore) {
        AlertDialog(
            onDismissRequest = { askRestore = false },
            title = { Text("استرجاع النسخة السحابية") },
            text = {
                Text(
                    "يبدو أن هذا جهاز جديد. هل تريد استرجاع بياناتك من النسخة السحابية المرتبطة ببريدك؟\n\n" +
                        prefs.ownerEmail
                )
            },
            confirmButton = {
                TextButton(onClick = { askRestore = false; actions.restore() }) { Text("استرجاع") }
            },
            dismissButton = { TextButton(onClick = { askRestore = false }) { Text("لاحقاً") } }
        )
    }

    pending?.let { p ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("قبول استعادة النسخة السحابية") },
            text = {
                Text(
                    "تم العثور على نسخة احتياطية في حسابك تحتوي على: " +
                        "${p.ledger.trips.size} شحنة، ${p.ledger.loaders.size} لودر، ${p.ledger.customers.size} زبون، " +
                        "${p.ledger.products.size} صنف، ${p.ledger.diesel.size} سجل مصروفات، ${p.images.size} صورة.\n\n" +
                        "هل ترغب في استعادتها الآن؟ (الاستعادة ستستبدل البيانات الحالية)."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        // الاستعادة (كتابة الصور + البيانات) خارج خيط الواجهة
                        withContext(Dispatchers.IO) { repo.restore(p) }
                        prefs.markRestored()
                        pending = null
                        prefs.setStatus("✓ تم الاسترجاع بنجاح")
                        toast(ctx, "تمت الاستعادة بنجاح")
                    }
                }) { Text("قبول الاستعادة") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("عدم الاستعادة") } }
        )
    }

    if (passwordMode == "setup") {
        AlertDialog(
            onDismissRequest = { passwordMode = ""; backupPassword = ""; backupPasswordConfirm = "" },
            title = { Text("حماية النسخ الاحتياطي") },
            text = {
                androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    Text("حدد كلمة مرور مستقلة من 10 أحرف أو أكثر. حتحتاجها عند استعادة النسخة على جهاز جديد، وما حنطلبها في النسخ اليومية على الجهاز الحالي.")
                    OutlinedTextField(value = backupPassword, onValueChange = { backupPassword = it }, label = { Text("كلمة مرور النسخ") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = backupPasswordConfirm, onValueChange = { backupPasswordConfirm = it }, label = { Text("تأكيد كلمة المرور") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (backupPassword != backupPasswordConfirm) {
                        toast(ctx, "كلمتا المرور غير متطابقتين")
                    } else {
                        val chosenPassword = backupPassword
                        scope.launch {
                            try {
                                withContext(Dispatchers.Default) { SecureBackup.setPassword(ctx, chosenPassword) }
                                prefs.setStatus("✓ تم تفعيل تشفير النسخ الاحتياطي")
                                passwordMode = ""
                                backupPassword = ""
                                backupPasswordConfirm = ""
                                toast(ctx, "تم تفعيل حماية النسخ")
                                val next = afterSetup
                                afterSetup = ""
                                if (next.isNotEmpty()) startAuth(next)
                            } catch (e: Exception) {
                                toast(ctx, e.message ?: "تعذر إعداد كلمة المرور")
                            }
                        }
                    }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { passwordMode = "" }) { Text("إلغاء") } }
        )
    }

    if (passwordMode == "restore" && encryptedRestore != null) {
        AlertDialog(
            onDismissRequest = { passwordMode = ""; encryptedRestore = null; backupPassword = "" },
            title = { Text("كلمة مرور النسخة") },
            text = {
                androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    Text("أدخل كلمة المرور التي استخدمتها عند تفعيل النسخ الاحتياطي. لو نسيتها، ما حنقدر نفك تشفير النسخة.")
                    OutlinedTextField(value = backupPassword, onValueChange = { backupPassword = it }, label = { Text("كلمة مرور النسخ") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val bytes = encryptedRestore
                    if (bytes != null) scope.launch {
                        actions.busy = true
                        try {
                            val parsed = withContext(Dispatchers.IO) {
                                val compressed = SecureBackup.decrypt(ctx, bytes, backupPassword)
                                repo.parseBackup(CloudBackup.gunzip(compressed))
                            }
                            if (parsed == null) toast(ctx, "النسخة السحابية غير صالحة") else pending = parsed
                            encryptedRestore = null
                            passwordMode = ""
                            backupPassword = ""
                        } catch (_: Exception) {
                            toast(ctx, "كلمة المرور غير صحيحة أو النسخة تالفة")
                        } finally {
                            actions.busy = false
                        }
                    }
                }) { Text("فك التشفير") }
            },
            dismissButton = { TextButton(onClick = { passwordMode = ""; encryptedRestore = null; backupPassword = "" }) { Text("إلغاء") } }
        )
    }

}
