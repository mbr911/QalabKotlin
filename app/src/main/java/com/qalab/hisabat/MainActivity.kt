package com.qalab.hisabat

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresPermission
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var repo: Repo
    private lateinit var prefs: Prefs
    private var bioShowing = false
    private var installLaunchPath: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        repo = Repo(applicationContext)
        prefs = Prefs(applicationContext)
        prefs.applyFeatureGlobals()
        updateMoneyCurrency(prefs.stCurrency)
        AppFont.load(applicationContext, prefs.useCustomFont)
        AutoBackup.schedule(applicationContext, prefs, afterRun = false, replace = false)
        ReminderScheduler.refresh(applicationContext, prefs)
        setContent {
            QalabTheme(prefs.theme, prefs.materialEnabled, prefs.amoledDark, prefs.accent) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize()) {
                            App(repo, prefs, this@MainActivity)
                            UpdatePrompt()
                        }
                    }
                }
            }
        }
    }


    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            AppUpdater.cleanupInstalledUpdate(applicationContext)
            val info = withContext(kotlinx.coroutines.Dispatchers.IO) {
                androidx.work.WorkManager.getInstance(applicationContext)
                    .getWorkInfosForUniqueWork(AppUpdateWorker.WORK_NAME).get().firstOrNull()
            }
            if (info?.state == androidx.work.WorkInfo.State.SUCCEEDED && AppUpdater.canInstallPackages(this@MainActivity)) {
                val path = info.outputData.getString(AppUpdateWorker.KEY_FILE_PATH)
                val attemptedPath = getSharedPreferences("qalab_update_install", MODE_PRIVATE)
                    .getString("attempted_path", null)
                if (!path.isNullOrBlank() && path != installLaunchPath && path != attemptedPath) {
                    installLaunchPath = path
                    getSharedPreferences("qalab_update_install", MODE_PRIVATE)
                        .edit().putString("attempted_path", path).apply()
                    try {
                        AppUpdater.installDownloaded(this@MainActivity, path)
                    } catch (error: Exception) {
                        toast(this@MainActivity, error.message ?: "تعذر فتح مثبت التحديث")
                    }
                }
            }
        }
    }

    private var stoppedAt = 0L

    override fun onStart() {
        super.onStart()
        val mins = prefs.autoLockMin
        if (mins > 0 && stoppedAt > 0L && AppState.loggedIn &&
            System.currentTimeMillis() - stoppedAt > mins * 60_000L
        ) {
            AppState.loggedIn = false
        }
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = System.currentTimeMillis()
        // نضمن كتابة آخر تعديل قبل مغادرة التطبيق
        repo.flush()
    }

    @RequiresPermission(Manifest.permission.USE_BIOMETRIC)
    @Suppress("DEPRECATION")
    fun canBio(): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        if (Build.VERSION.SDK_INT >= 30) {
            val m = getSystemService(BiometricManager::class.java)
            return m != null && m.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val m = getSystemService(BiometricManager::class.java)
            return m != null && m.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        }
        return packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
    }

    @RequiresPermission(Manifest.permission.USE_BIOMETRIC)
    fun askBio(
        title: String = "فتح التطبيق",
        subtitle: String = "استخدم بصمتك",
        negative: String = "استخدم الرمز",
        onOk: () -> Unit
    ) {
        if (Build.VERSION.SDK_INT < 28 || bioShowing) return
        bioShowing = true
        try {
            val prompt = BiometricPrompt.Builder(this)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButton(negative, mainExecutor) { _, _ -> bioShowing = false }
                .build()
            prompt.authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    bioShowing = false
                    onOk()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    bioShowing = false
                }
            })
        } catch (_: Exception) {
            bioShowing = false
        }
    }
}

private class NavItem(val label: String, val icon: ImageVector)

private val navItems = listOf(
    NavItem("الرئيسية", Icons.Filled.Home),
    NavItem("السجلات", Icons.Filled.People),
    NavItem("المصروفات", Icons.Filled.Receipt),
    NavItem("الإعدادات", Icons.Filled.Settings)
)

@Composable
fun App(repo: Repo, prefs: Prefs, act: MainActivity) {
    var tab by remember { mutableIntStateOf(0) }
    CompositionLocalProvider(
        LocalDensity provides Density(LocalDensity.current.density * (if (prefs.compactUi) 0.9f else 1f), fontScale = prefs.fontScale)
    ) {
        CloudHost(repo, prefs) { cloud ->
            val snackbarState = remember { SnackbarHostState() }
            LaunchedEffect(repo.undoSeq) {
                val msg = repo.undoMessage ?: return@LaunchedEffect
                val result = snackbarState.showSnackbar(msg, actionLabel = "تراجع", duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) repo.undoLast() else repo.clearUndo()
            }
            when {
                // 1) لا يوجد حساب: بوابة التسجيل
                !prefs.registered -> RegisterScreen(prefs, act)
                // 2) يوجد حساب ولم يتم تسجيل الدخول في هذه الجلسة
                !AppState.loggedIn -> LoginScreen(prefs, act)
                else -> Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(snackbarState) },
                    bottomBar = { NavBar(tab, { tab = it }, prefs) }
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = {
                                fadeIn(animationSpec = tween(150, easing = LinearOutSlowInEasing)) togetherWith
                                        fadeOut(animationSpec = tween(100, easing = FastOutLinearInEasing))
                            },
                            label = "tabScreenTransition"
                        ) { targetTab ->
                            when (targetTab) {
                                0 -> HomeScreen(repo, prefs) { tab = 3 }
                                1 -> RecordsScreen(repo, prefs) { tab = 3 }
                                2 -> DieselScreen(repo) { tab = 3 }
                                else -> SettingsScreen(repo, prefs, act, cloud)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** شريط التنقل: قياسي أو "حبة" عائمة، مع خيار الأيقونات بدون أسماء */
@Composable
fun NavBar(sel: Int, onSel: (Int) -> Unit, prefs: Prefs) {
    val iconsOnly = prefs.iconsOnly
    val cs = MaterialTheme.colorScheme
    if (prefs.navStyle == "pill") {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Surface(shape = CircleShape, color = cs.surfaceContainerHigh, tonalElevation = 6.dp, shadowElevation = 0.dp) {
                Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    navItems.forEachIndexed { i, item ->
                        val on = i == sel
                        val bgAnim by animateColorAsState(
                            targetValue = if (on) cs.primaryContainer else Color.Transparent,
                            animationSpec = tween(100),
                            label = "tabBg"
                        )
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(bgAnim)
                                .clickable { onSel(i) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(item.icon, item.label, tint = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant)
                            AnimatedVisibility(
                                visible = on && !iconsOnly,
                                enter = expandHorizontally(animationSpec = tween(150)) + fadeIn(animationSpec = tween(150)),
                                exit = shrinkHorizontally(animationSpec = tween(150)) + fadeOut(animationSpec = tween(150))
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(item.label, style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        NavigationBar {
            navItems.forEachIndexed { i, item ->
                if (iconsOnly) {
                    NavigationBarItem(
                        selected = i == sel,
                        onClick = { onSel(i) },
                        icon = { Icon(item.icon, item.label) },
                        alwaysShowLabel = false
                    )
                } else {
                    NavigationBarItem(
                        selected = i == sel,
                        onClick = { onSel(i) },
                        icon = { Icon(item.icon, item.label) },
                        label = { Text(item.label, fontSize = 11.sp, maxLines = 1) }
                    )
                }
            }
        }
    }
}

/** إطار موحّد لشاشتي التسجيل والدخول بنفس هوية التطبيق */
@Composable
private fun AuthScaffold(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val ctx = LocalContext.current
    val version = remember {
        try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.0"
        } catch (e: Exception) {
            "1.0"
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            LogoImage(Modifier.size(84.dp))
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
            // مساحة سفلية حتى لا يتداخل المحتوى مع التذييل عند التمرير
            Spacer(Modifier.height(56.dp))
        }
        // تذييل الشاشة: اسم التطبيق + رقم الإصدار فقط
        Text(
            "قلاب  |  $version",
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** بوابة التسجيل: الاسم + البريد الإلكتروني + رمز الدخول (محلي على الجهاز) */
@Composable
fun RegisterScreen(prefs: Prefs, act: MainActivity) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(prefs.ownerName) }
    var email by remember { mutableStateOf(prefs.ownerEmail) }
    var code by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val bioOk = act.canBio()
    var enableBio by remember { mutableStateOf(bioOk) }
    val scope = rememberCoroutineScope()

    AuthScaffold("إنشاء حساب", "سجّل بيانات صاحب الشاحنة للبدء") {
        Field("اسم صاحب الشاحنة", name, { name = it })
        Field("البريد الإلكتروني", email, { email = it }, email = true)
        PinField("رمز الدخول (4 إلى 6 أرقام)", code) { code = it }
        PinField("تأكيد رمز الدخول", confirm) { confirm = it }
        if (bioOk) {
            SwitchRow("تسجيل الدخول بالبصمة", enableBio) { enableBio = it }
        }
        Button(
            onClick = {
                if (busy) return@Button
                when {
                    name.isBlank() -> toast(ctx, "اكتب اسم صاحب الشاحنة")
                    !validEmail(email) -> toast(ctx, "البريد الإلكتروني غير صحيح")
                    !Regex("\\d{4,6}").matches(code) -> toast(ctx, "رمز الدخول من 4 إلى 6 أرقام")
                    code != confirm -> toast(ctx, "الرمزين ما متطابقين")
                    else -> {
                        busy = true
                        scope.launch {
                            prefs.updateProfile(name, email)
                            prefs.setCodeAsync(code) // PBKDF2 خارج خيط الواجهة
                            prefs.updateBioLogin(bioOk && enableBio)
                            busy = false
                            AppState.loggedIn = true
                        }
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "جارٍ التسجيل..." else "تسجيل") }
    }
}

/** بوابة تسجيل الدخول: البريد الإلكتروني + رمز الدخول (مع خيار البصمة) */
@Composable
fun LoginScreen(prefs: Prefs, act: MainActivity) {
    var email by remember { mutableStateOf(prefs.ownerEmail) }
    var code by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val bioOk = prefs.bioLogin && act.canBio()
    val loginOk: () -> Unit = {
        AppState.loggedIn = true
    }
    val askFingerprint = {
        act.askBio(
            title = "تسجيل الدخول",
            subtitle = "استخدم بصمتك للدخول",
            negative = "استخدم رمز الدخول"
        ) { loginOk() }
    }

    // محاولة الدخول بالبصمة تلقائياً عند ظهور الشاشة (إذا كان الخيار مفعّلاً)
    LaunchedEffect(bioOk) {
        if (bioOk) askFingerprint()
    }

    AuthScaffold("تسجيل الدخول", "أهلاً " + prefs.ownerName) {
        Field("البريد الإلكتروني", email, { email = it; err = "" }, email = true)
        PinField("رمز الدخول", code) { code = it; err = "" }
        if (err.isNotEmpty()) {
            Text(err, color = badColor(), style = MaterialTheme.typography.bodySmall)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    if (busy) return@Button
                    when {
                        !validEmail(email) -> err = "البريد الإلكتروني غير صحيح"
                        !email.trim().equals(prefs.ownerEmail, true) -> err = "البريد الإلكتروني غير مسجّل على هذا الجهاز"
                        prefs.pinLockRemainingMs() > 0 -> err = "محاولات كثيرة. حاول بعد ${(prefs.pinLockRemainingMs() + 999) / 1000} ثانية"
                        code.length < 4 -> err = "اكتب رمز الدخول"
                        else -> {
                            busy = true
                            err = ""
                            scope.launch {
                                val ok = prefs.checkCodeAsync(code)
                                busy = false
                                if (ok) prefs.onPinOk() else prefs.onPinFailed()
                                if (ok) loginOk() else {
                                    err = "رمز الدخول غير صحيح"
                                    code = ""
                                }
                            }
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.weight(1f)
            ) { Text(if (busy) "جارٍ التحقق..." else "دخول") }
            // الدخول بالبصمة: أيقونة فقط بجانب زر الدخول
            if (bioOk) {
                OutlinedButton(
                    onClick = { if (!busy) askFingerprint() },
                    enabled = !busy,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.width(56.dp).height(40.dp)
                ) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = "الدخول بالبصمة", modifier = Modifier.size(22.dp))
                }
            }
        }
        TextButton(onClick = { showReset = true }) { Text("نسيت رمز الدخول؟") }
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text("نسيت رمز الدخول؟") },
            text = {
                Text(
                    "رمز الدخول محفوظ على هذا الجهاز فقط. إعادة إنشاء الحساب تحذف الاسم والبريد والرمز، " +
                        "أما بيانات الشحنات والزبائن والمصروفات فتبقى كما هي."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showReset = false
                    prefs.clearAccount()
                    AppState.loggedIn = false
                }) { Text("إعادة إنشاء الحساب") }
            },
            dismissButton = { TextButton(onClick = { showReset = false }) { Text("إلغاء") } }
        )
    }
}
