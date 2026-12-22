package com.qalab.hisabat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppDialogContent(
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(
            initialScale = 0.85f,
            animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f)
        ) + fadeIn(animationSpec = tween(150)),
        exit = scaleOut(
            targetScale = 0.85f,
            animationSpec = spring(dampingRatio = 0.8f, stiffness = 350f)
        ) + fadeOut(animationSpec = tween(100))
    ) {
        content()
    }
}

@Composable
fun AppDialog(
    onDismiss: () -> Unit,
    fillMax: Boolean = false,
    content: @Composable () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AppDialogContent {
            Surface(
                modifier = if (fillMax) Modifier.fillMaxSize().padding(16.dp) else Modifier.fillMaxWidth().padding(20.dp).wrapContentHeight(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 0.dp
            ) {
                content()
            }
        }
    }
}

// ---------------- عناصر مشتركة ----------------
@Composable
fun goodColor() = MaterialTheme.colorScheme.tertiary

@Composable
fun badColor() = MaterialTheme.colorScheme.error

fun dayOfWeekName(dateStr: String): String {
    return try {
        val ld = java.time.LocalDate.parse(dateStr.trim().take(10))
        when (ld.dayOfWeek) {
            java.time.DayOfWeek.SATURDAY -> "السبت"
            java.time.DayOfWeek.SUNDAY -> "الأحد"
            java.time.DayOfWeek.MONDAY -> "الإثنين"
            java.time.DayOfWeek.TUESDAY -> "الثلاثاء"
            java.time.DayOfWeek.WEDNESDAY -> "الأربعاء"
            java.time.DayOfWeek.THURSDAY -> "الخميس"
            java.time.DayOfWeek.FRIDAY -> "الجمعة"
            else -> ""
        }
    } catch (_: Exception) { "" }
}

fun formatDateWithDay(dateStr: String): String {
    val datePart = dateStr.trim().take(10)
    if (datePart.isBlank()) return ""
    val day = dayOfWeekName(datePart)
    val dmy = datePart.split("-").let { if (it.size == 3 && !dateYmdOrder) "${it[2]}-${it[1]}-${it[0]}" else datePart }
    return localDigits(if (day.isNotBlank()) "$day $dmy" else dmy)
}

fun formatTsWithDay(ts: String, showTime: Boolean = true): String {
    val clean = ts.trim().replace('T', ' ')
    if (clean.isBlank()) return ""
    val datePart = clean.take(10)
    val timePart = if (showTime && clean.length >= 16) {
        val t = clean.substring(11, 16)
        val parts = t.split(":")
        val h = parts[0].toIntOrNull() ?: 0
        val m = parts[1]
        val h12 = if (h == 0) 12 else if (h > 12) h - 12 else h
        val ampm = if (h < 12) "ص" else "م"
        " $h12:$m $ampm"
    } else ""
    val day = dayOfWeekName(datePart)
    return if (day.isNotBlank()) "$day  $datePart$timePart" else "$datePart$timePart"
}

@Composable
fun Page(
    modifier: Modifier = Modifier,
    topPadding: Dp = 16.dp,
    content: LazyListScope.() -> Unit
) {
    val state = rememberLazyListState()
    val scrolling = state.isScrollInProgress
    val scaleAnim by animateFloatAsState(
        targetValue = if (scrolling) 1.008f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium),
        label = "pageStretch"
    )
    LazyColumn(
        state = state,
        modifier = modifier.fillMaxSize().graphicsLayer {
            scaleY = scaleAnim
        },
        contentPadding = PaddingValues(start = 16.dp, top = topPadding, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Card(
        modifier,
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color)
        }
    }
}

@Composable
fun KV(k: String, v: String, color: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, style = MaterialTheme.typography.bodyMedium)
        Text(v, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, number: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth(), phone: Boolean = false, email: Boolean = false) {
    OutlinedTextField(
        value = if (email) englishDigits(value) else value,
        onValueChange = { input -> onChange(if (email) englishDigits(input) else input) },
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = when {
            number -> ArNumberDigits
            phone -> ArDigits
            else -> androidx.compose.ui.text.input.VisualTransformation.None
        },
        keyboardOptions = when {
            email -> KeyboardOptions(keyboardType = KeyboardType.Email)
            number -> KeyboardOptions(keyboardType = KeyboardType.Decimal)
            phone -> KeyboardOptions(keyboardType = KeyboardType.Phone)
            else -> KeyboardOptions.Default
        }
    )
}

fun englishDigits(value: String): String = value
    .replace('٠', '0').replace('١', '1').replace('٢', '2').replace('٣', '3').replace('٤', '4')
    .replace('٥', '5').replace('٦', '6').replace('٧', '7').replace('٨', '8').replace('٩', '9')
    .replace('۰', '0').replace('۱', '1').replace('۲', '2').replace('۳', '3').replace('۴', '4')
    .replace('۵', '5').replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')

@Composable
fun PinField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { s -> onChange(s.filter { c -> c.isDigit() }.take(6)) },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
    )
}

@Composable
fun Pick(label: String, optionsIn: List<Pair<String, String>>, value: String, onChange: (String) -> Unit) {
    val options = remember(optionsIn) {
        val collator = java.text.Collator.getInstance(java.util.Locale("ar"))
        optionsIn.sortedWith { a, b -> collator.compare(a.second, b.second) }
    }
    var open by remember { mutableStateOf(false) }
    val text = options.firstOrNull { it.first == value }?.second ?: ""
    Box {
        OutlinedTextField(
            value = ar(text),
            onValueChange = {},
            readOnly = true,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) }
        )
        Box(Modifier.matchParentSize().clickable { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(o.second) }, onClick = { onChange(o.first); open = false })
            }
        }
    }
}

@Composable
fun DelBtn(onDelete: () -> Unit) {
    var arm by remember { mutableStateOf(false) }
    TextButton(onClick = {
        if (arm) onDelete() else arm = true
    }) {
        Text(if (arm) "تأكيد الحذف؟" else "حذف", color = badColor())
    }
}

@Composable
fun IconDelBtn(onDelete: () -> Unit) {
    var arm by remember { mutableStateOf(false) }
    IconButton(onClick = {
        if (arm) onDelete() else arm = true
    }) {
        Icon(
            Icons.Filled.Delete,
            contentDescription = if (arm) "تأكيد الحذف" else "حذف",
            tint = if (arm) badColor() else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun Radio(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun ImageDialog(repo: Repo, id: String, onClose: () -> Unit) {
    var loaded by remember(id) { mutableStateOf(false) }
    val bmp by produceState<android.graphics.Bitmap?>(initialValue = null, id) {
        value = withContext(Dispatchers.IO) { repo.loadBitmap(id) }
        loaded = true
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).clickable { onClose() },
            contentAlignment = Alignment.Center
        ) {
            when {
                bmp != null -> bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit) }
                !loaded -> CircularProgressIndicator(color = Color.White)
                else -> Text("الصورة غير موجودة", color = Color.White)
            }
        }
    }
}


@Composable
fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        val thumbOffset by animateDpAsState(
            targetValue = if (checked) 25.dp else 3.dp,
            animationSpec = spring(stiffness = Spring.StiffnessMedium),
            label = "switchThumbOffset"
        )
        Box(
            Modifier
                .width(48.dp)
                .height(28.dp)
                .clip(CircleShape)
                .background(if (checked) colors.primary.copy(alpha = 0.22f) else colors.surfaceVariant.copy(alpha = 0.55f))
                .border(0.6.dp, if (checked) colors.primary else colors.outlineVariant, CircleShape)
                .toggleable(value = checked, onValueChange = onChange, role = Role.Switch)
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = thumbOffset)
                    .size(20.dp)
                    .background(if (checked) colors.primary else colors.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (checked) Icons.Filled.Check else Icons.Filled.Remove,
                    contentDescription = null,
                    modifier = Modifier.size(11.dp),
                    tint = if (checked) colors.onPrimary else colors.surface
                )
            }
        }
    }
}

/** حقل تاريخ ووقت: بيفتح تقويم لاختيار التاريخ وساعة لاختيار الوقت (القيمة "yyyy-MM-dd HH:mm") */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeField(value: String, onChange: (String) -> Unit) {
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    val v = value.trim().replace('T', ' ')
    val datePart = v.take(10)
    val timePart = if (v.length >= 16) v.substring(11, 16) else "00:00"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1.5f)) {
            OutlinedTextField(
                value = ar(formatDateWithDay(datePart)), onValueChange = {}, readOnly = true, singleLine = true,
                label = { Text("التاريخ") }, modifier = Modifier.fillMaxWidth(),
                trailingIcon = { Icon(Icons.Filled.CalendarMonth, null) }
            )
            Box(Modifier.matchParentSize().clickable { showDate = true })
        }
        Box(Modifier.weight(1f)) {
            OutlinedTextField(
                value = ar(timePart), onValueChange = {}, readOnly = true, singleLine = true,
                label = { Text("الوقت") }, modifier = Modifier.fillMaxWidth(),
                trailingIcon = { Icon(Icons.Filled.Schedule, null) }
            )
            Box(Modifier.matchParentSize().clickable { showTime = true })
        }
    }
    if (showDate) {
        val initMs: Long? = try {
            java.time.LocalDate.parse(datePart).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        } catch (e: Exception) { null }
        val st = rememberDatePickerState(initialSelectedDateMillis = initMs)
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = st.selectedDateMillis
                    if (ms != null) {
                        val ld = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                        onChange("$ld $timePart")
                    }
                    showDate = false
                }) { Text("تم") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("إلغاء") } }
        ) {
            Column {
                val curMs = st.selectedDateMillis
                val curDateStr = curMs?.let { ms ->
                    java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                } ?: datePart
                val dayName = dayOfWeekName(curDateStr)
                if (dayName.isNotBlank()) {
                    Text(
                        text = "اليوم المحدد: $dayName ($curDateStr)",
                        modifier = Modifier.padding(start = 24.dp, top = 12.dp, end = 24.dp),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                DatePicker(state = st)
            }
        }
    }
    if (showTime) {
        val hh = timePart.substringBefore(':').toIntOrNull() ?: 0
        val mm = timePart.substringAfter(':').toIntOrNull() ?: 0
        val ts = rememberTimePickerState(initialHour = hh, initialMinute = mm, is24Hour = false)
        AlertDialog(
            onDismissRequest = { showTime = false },
            confirmButton = {
                TextButton(onClick = {
                    val h2 = ts.hour.toString().padStart(2, '0')
                    val m2 = ts.minute.toString().padStart(2, '0')
                    onChange("$datePart $h2:$m2")
                    showTime = false
                }) { Text("تم") }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text("إلغاء") } },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state = ts) } }
        )
    }
}

fun loadTransparentLogoBitmap(context: Context, width: Int = 400, height: Int = 400, isDark: Boolean = false): android.graphics.Bitmap {
    // ذاكرة مؤقتة لنسختي الثيم (فاتح/داكن) حتى لا تتكرر معالجة الشعار مع كل شاشة
    return synchronized(logoCache) { LogoCache.bitmap[if (isDark) 1 else 0] } ?: run {
        val drawable = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_logo)
        val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        drawable?.setBounds(0, 0, canvas.width, canvas.height)
        drawable?.draw(canvas)

        // معالجة البكسلات دفعة واحدة (أسرع بكثير من getPixel/setPixel لكل نقطة)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val alpha = android.graphics.Color.alpha(pixel)
            if (alpha < 10) continue
            val red = android.graphics.Color.red(pixel)
            val green = android.graphics.Color.green(pixel)
            val blue = android.graphics.Color.blue(pixel)
            if (red >= 240 && green >= 240 && blue >= 240) {
                pixels[i] = android.graphics.Color.TRANSPARENT
            } else if (isDark && red <= 40 && green <= 40 && blue <= 40) {
                pixels[i] = android.graphics.Color.argb(alpha, 255, 255, 255)
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        synchronized(logoCache) { LogoCache.bitmap[if (isDark) 1 else 0] = bitmap }
        bitmap
    }
}

private object LogoCache {
    val bitmap = arrayOfNulls<android.graphics.Bitmap>(2)
}

private val emailRegex = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")

/** تحقق بسيط من صيغة البريد الإلكتروني (يستخدم في التسجيل والدخول وتعديل البيانات) */
fun validEmail(s: String): Boolean = emailRegex.matches(s.trim())
private val logoCache = Any()

@Composable
fun LogoImage(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, isDark) {
        value = withContext(Dispatchers.Default) {
            loadTransparentLogoBitmap(context, 400, 400, isDark).asImageBitmap()
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Fit
        )
    } else {
        Box(modifier)
    }
}
