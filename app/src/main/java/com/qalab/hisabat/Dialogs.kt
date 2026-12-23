package com.qalab.hisabat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------- نوافذ: إضافة/تعديل، دفعة، كشف حساب ----------------
@Composable
fun PartyDialog(repo: Repo, kind: String, id: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val isLoader = kind == "loader"
    val d = repo.data
    val existing: Pair<String, String>? =
        if (id.isEmpty()) null
        else if (isLoader) d.loaders.firstOrNull { it.id == id }?.let { it.name to it.phone }
        else d.customers.firstOrNull { it.id == id }?.let { it.name to it.phone }
    var name by remember { mutableStateOf(existing?.first ?: "") }
    var phone by remember { mutableStateOf(existing?.second ?: "") }
    AppDialog(onDismiss = onClose) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (id.isEmpty()) (if (isLoader) "إضافة لودر" else "إضافة زبون") else "تعديل البيانات", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Field(if (isLoader) "اسم اللودر / المحجر" else "اسم الزبون", name, { name = it })
            Field("رقم الواتساب (مثال 0912345678)", phone, { phone = it }, phone = true)
            if (id.isNotEmpty()) {
                DelBtn {
                    val used = d.trips.any { (if (isLoader) it.loader else it.customer) == id } ||
                            d.pays.any { it.type == kind && it.who == id }
                    if (used) {
                        toast(ctx, "عنده شحنات أو دفعات، ما بينحذف. تقدر تعدّل اسمو بس.")
                    } else {
                        repo.edit { l ->
                            if (isLoader) l.copy(loaders = l.loaders.filter { it.id != id })
                            else l.copy(customers = l.customers.filter { it.id != id })
                        }
                        onClose()
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onClose) { Text("إلغاء") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (name.isBlank()) {
                        toast(ctx, "اكتب الاسم")
                    } else {
                        val n = name.trim()
                        val p = phone.trim()
                        repo.edit { l ->
                            if (isLoader) {
                                if (id.isEmpty()) l.copy(loaders = l.loaders + Loader(newId(), n, p))
                                else l.copy(loaders = l.loaders.map { if (it.id == id) it.copy(name = n, phone = p) else it })
                            } else {
                                if (id.isEmpty()) l.copy(customers = l.customers + Customer(newId(), n, p))
                                else l.copy(customers = l.customers.map { if (it.id == id) it.copy(name = n, phone = p) else it })
                            }
                        }
                        onClose()
                    }
                }, shape = MaterialTheme.shapes.medium) {
                    Text("حفظ")
                }
            }
        }
    }
}







@Composable
fun PayDialog(repo: Repo, kind: String, who: String, trip: Trip? = null, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val d = repo.data
    val isLoader = kind == "loader"
    val expected = if (!isLoader && trip != null) trip.qty * trip.sell else null
    val defaultAmount = if (isLoader) {
        val rem = d.due(kind, who) - d.paid(kind, who)
        if (rem > 0) numStr(rem) else ""
    } else if (trip != null) {
        numStr(trip.qty * trip.sell)
    } else {
        ""
    }
    var amount by remember { mutableStateOf(defaultAmount) }
    var ts by remember { mutableStateOf(nowStr().replace('T', ' ')) }
    var note by remember { mutableStateOf(if (trip != null) "دفع شحنة: ${d.productName(trip.product)}" else "") }
    var settle by remember { mutableStateOf(false) } // تسوية؟
    var picked by remember { mutableStateOf<Uri?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // عند تفعيل التسوية: حذف سعر الشحنة الافتراضي من حقل الإدخال
    LaunchedEffect(settle) {
        if (!isLoader && trip != null) {
            amount = if (settle) "" else numStr(trip.qty * trip.sell)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) picked = u
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (isLoader) "تسجيل دفعة للودر" else "تسجيل مبلغ مستلم من الزبون") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isLoader) {
                    if (!settle) {
                        Text("في حالة تعديل المبلغ سيتم حساب الفرق في كشف الحساب", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Field("المبلغ المستلم", amount, { amount = it }, true)
                    SwitchRow("تسوية؟", settle) { settle = it }
                    if (settle) {
                        Text("سيتم اعتبار حساب الشحنة خالصاً وتسوية الباقي تلقائياً.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    Field("المبلغ", amount, { amount = it }, true)
                }
                DateTimeField(ts) { ts = it }
                Field("ملاحظة (اختياري)", note, { note = it })
                if (isLoader) {
                    OutlinedButton(onClick = {
                        pick.launch("image/*")
                    }) {
                        Icon(Icons.Filled.AttachFile, null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (picked != null) "تم اختيار الصورة" else "إرفاق صورة الإشعار")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                if (saving) return@TextButton
                val a = amount.num()
                if (a == null || a <= 0) {
                    toast(ctx, "اكتب المبلغ")
                } else {
                    saving = true
                    scope.launch {
                        // ضغط الصورة وكتابتها خارج خيط الواجهة
                        val img = if (isLoader) picked?.let { withContext(Dispatchers.IO) { repo.saveImage(it) } } else null
                        repo.edit { l ->
                            val newPays = l.pays + Pay(newId(), normTs(ts), kind, who, a, img, note.trim())
                            var newAdjustments = l.adjustments

                            if (!isLoader && settle) {
                                val exp = expected ?: (l.due("customer", who) - l.paid("customer", who))
                                val diff = exp - a
                                if (diff > 0) {
                                    val adjNote = "تسوية - حساب خالص" + (if (note.isNotBlank()) " - ${note.trim()}" else "")
                                    newAdjustments = newAdjustments + Adjustment(
                                        id = newId(),
                                        ts = normTs(ts),
                                        type = "customer",
                                        who = who,
                                        amount = diff,
                                        isDebit = false, // credit discount
                                        note = adjNote
                                    )
                                }
                            }

                            l.copy(pays = newPays, adjustments = newAdjustments)
                        }
                        saving = false
                        toast(ctx, if (!isLoader && settle) "تم تسليم المبلغ واعتبار الحساب خالصاً" else "تم حفظ المبلغ بنجاح")
                        onClose()
                    }
                }
            }) { Text(if (saving) "جارٍ الحفظ..." else "حفظ") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("إلغاء") } }
    )
}







@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatementDialog(repo: Repo, prefs: Prefs, kind: String, who: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val d = repo.data
    val isLoader = kind == "loader"
    val name = if (isLoader) d.loaderName(who) else d.customerName(who)
    val phone = (if (isLoader) d.loaders.firstOrNull { it.id == who }?.phone else d.customers.firstOrNull { it.id == who }?.phone) ?: ""
    
    var fromDate by remember { mutableStateOf(if (prefs.defaultThisMonth) java.time.LocalDate.now().withDayOfMonth(1).toString() else "") }
    var toDate by remember { mutableStateOf("") }
    var showFromPicker by remember { mutableStateOf(false) }
    var showToPicker by remember { mutableStateOf(false) }

    val lines = remember(d.trips, d.pays, d.adjustments, fromDate, toDate) {
        d.statement(kind, who, showOther = true, fromDate = fromDate, toDate = toDate)
    }
    val due = remember(lines) { lines.sumOf { it.debit } }
    val paid = remember(lines) { lines.sumOf { it.credit } }
    val rem = due - paid
    val plusColor = if (isLoader) badColor() else MaterialTheme.colorScheme.onSurface
    var viewImg by remember { mutableStateOf<String?>(null) }
    var attachFor by remember { mutableStateOf<String?>(null) }
    val attach = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        val p = attachFor
        attachFor = null
        if (u != null && p != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { repo.attachImage(p, u) }
                if (!ok) toast(ctx, "ما قدرت أحفظ الصورة")
            }
        }
    }

    AppDialog(onDismiss = onClose) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                    Text(" كشف حساب $name", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (phone.isNotBlank()) Text(phone, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onClose) { Text("إغلاق") }
            }
            HorizontalDivider()
            // شريط تحديد الفترة
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = fromDate,
                            placeholder = { Text("اختر التاريخ") },
                            onValueChange = {},
                            readOnly = true,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("من") },
                            trailingIcon = { Icon(Icons.Filled.CalendarMonth, null, modifier = Modifier.size(18.dp)) }
                        )
                        Box(Modifier.matchParentSize().clickable { showFromPicker = true })
                    }
                    Box(Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = toDate,
                            placeholder = { Text("اختر التاريخ") },
                            onValueChange = {},
                            readOnly = true,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("إلى") },
                            trailingIcon = { Icon(Icons.Filled.CalendarMonth, null, modifier = Modifier.size(18.dp)) }
                        )
                        Box(Modifier.matchParentSize().clickable { showToPicker = true })
                    }
                    if (fromDate.isNotBlank() || toDate.isNotBlank()) {
                        IconButton(onClick = { fromDate = ""; toDate = "" }) {
                            Icon(Icons.Filled.Clear, "مسح التحديد", tint = badColor())
                        }
                    }
                }
                HorizontalDivider()
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Stat(if (isLoader) "المستحقات" else "المطلوب", fmtc(due), Modifier.weight(1f))
                            Stat(if (isLoader) "المدفوع" else "المستلم", fmtc(paid), Modifier.weight(1f))
                            Stat("الباقي", if (rem == 0.0) "مسدّد" else fmtFullc(rem), Modifier.weight(1f), if (rem > 0) badColor() else goodColor())
                        }
                    }
                    item {
                        Text(
                            "الترتيب من الأقدم للأحدث لحساب الرصيد",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isLoader) {
                        item {
                            var showAdjDialog by remember { mutableStateOf(false) }
                            OutlinedButton(
                                onClick = { showAdjDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.AddCircle, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("إضافة مستحقات أو تسوية")
                            }
                            if (showAdjDialog) {
                                AdjustmentDialog(repo, kind, who) { showAdjDialog = false }
                            }
                        }
                    }
                    if (lines.isEmpty()) item { Text("لا توجد حركات في هذه الفترة") }
                    itemsIndexed(lines) { _, e ->
                        Panel {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatTsWithDay(e.ts, prefs.showTimeInCards), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "\u200E" + (if (e.debit > 0) "+" + shownMoney(fmtFullc(e.debit)) else "-" + shownMoney(fmtFullc(e.credit))),
                                    color = if (e.debit > 0) plusColor else goodColor(), fontWeight = FontWeight.Bold
                                )
                            }
                            Text(e.text, style = MaterialTheme.typography.bodyMedium)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("الرصيد ${shownMoney(fmtFullc(e.balance))}", style = MaterialTheme.typography.labelMedium)
                                val tid = e.tripId
                                val pid = e.payId
                                val adjId = e.adjId
                                val img = e.img
                                if (isLoader) {
                                    if (tid != null) {
                                        val tr = d.trips.firstOrNull { it.id == tid }
                                        var showEditTrip by remember { mutableStateOf(false) }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                            if (tr != null) {
                                                IconButton(onClick = { showEditTrip = true }) {
                                                    Icon(Icons.Filled.Edit, "تعديل", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                                }
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            IconDelBtn {
                                                repo.edit { l ->
                                                    val tObj = l.trips.firstOrNull { it.id == tid }
                                                    l.copy(
                                                        trips = l.trips.filter { it.id != tid },
                                                        deletedTrips = if (tObj != null) l.deletedTrips + tObj else l.deletedTrips
                                                    )
                                                }
                                            }
                                        }
                                        if (showEditTrip && tr != null) {
                                            EditTripDialog(repo, tr) { showEditTrip = false }
                                        }
                                    } else if (pid != null) {
                                        val pr = d.pays.firstOrNull { it.id == pid }
                                        var showEditPay by remember { mutableStateOf(false) }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                            if (img != null) {
                                                IconButton(onClick = { viewImg = img }) {
                                                    Icon(Icons.Filled.Image, "عرض الإشعار", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                                }
                                            } else {
                                                IconButton(onClick = {
                                                    attachFor = pid
                                                    attach.launch("image/*")
                                                }) {
                                                    Icon(Icons.Filled.AttachFile, "إرفاق", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                                }
                                            }
                                            if (pr != null) {
                                                IconButton(onClick = { showEditPay = true }) {
                                                    Icon(Icons.Filled.Edit, "تعديل", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                                }
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            IconDelBtn {
                                                repo.edit { l ->
                                                    val pr = l.pays.firstOrNull { it.id == pid }
                                                    val newPays = l.pays.filter { it.id != pid }
                                                    val newAdjustments = if (pr != null) {
                                                        l.adjustments.filter { !(it.who == pr.who && it.ts == pr.ts && it.note.contains("تسوية سعر جديد")) }
                                                    } else {
                                                        l.adjustments
                                                    }
                                                    l.copy(pays = newPays, adjustments = newAdjustments)
                                                }
                                            }
                                        }
                                        if (showEditPay && pr != null) {
                                            EditPayDialog(repo, pr) { showEditPay = false }
                                        }
                                    } else if (adjId != null) {
                                        val adj = d.adjustments.firstOrNull { it.id == adjId }
                                        var showEditAdj by remember { mutableStateOf(false) }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                            if (img != null) {
                                                IconButton(onClick = { viewImg = img }) {
                                                    Icon(Icons.Filled.Image, "عرض الإشعار", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                                }
                                            }
                                            if (adj != null) {
                                                IconButton(onClick = { showEditAdj = true }) {
                                                    Icon(Icons.Filled.Edit, "تعديل", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                                }
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            IconDelBtn { repo.edit { l -> l.copy(adjustments = l.adjustments.filter { it.id != adjId }) } }
                                        }
                                        if (showEditAdj && adj != null) {
                                            AdjustmentDialog(repo, kind, who, adj) { showEditAdj = false }
                                        }
                                    }
                                } else {
                                    if (tid != null) {
                                        val tr = d.trips.firstOrNull { it.id == tid }
                                        var showPayForTrip by remember { mutableStateOf(false) }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                            if (tr != null && rem > 0.5) {
                                                IconButton(onClick = { showPayForTrip = true }) {
                                                    Icon(Icons.Filled.Payments, "دفعية الشحنة", tint = goodColor(), modifier = Modifier.size(20.dp))
                                                }
                                            }
                                        }
                                        if (showPayForTrip && tr != null && rem > 0.5) {
                                            PayDialog(repo, "customer", who, trip = tr) { showPayForTrip = false }
                                        }
                                    } else if (pid != null) {
                                        val pr = d.pays.firstOrNull { it.id == pid }
                                        var showEditPay by remember { mutableStateOf(false) }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                            if (pr != null) {
                                                IconButton(onClick = { showEditPay = true }) {
                                                    Icon(Icons.Filled.Edit, "تعديل", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                                }
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            IconDelBtn {
                                                repo.edit { l ->
                                                    val pr = l.pays.firstOrNull { it.id == pid }
                                                    val newPays = l.pays.filter { it.id != pid }
                                                    val newAdjustments = if (pr != null) {
                                                        l.adjustments.filter { !(it.who == pr.who && it.ts == pr.ts && it.note.contains("تسوية سعر جديد")) }
                                                    } else {
                                                        l.adjustments
                                                    }
                                                    l.copy(pays = newPays, adjustments = newAdjustments)
                                                }
                                            }
                                        }
                                        if (showEditPay && pr != null) {
                                            EditPayDialog(repo, pr) { showEditPay = false }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.Center) {
                    var showPreviewDialog by remember { mutableStateOf(false) }
                    Button(
                        onClick = { showPreviewDialog = true },
                    ) {
                        Icon(Icons.Filled.Visibility, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("معاينة وتصدير")
                    }
                    if (showPreviewDialog) {
                        StatementPreviewDialog(ctx, repo, prefs, kind, who, fromDate, toDate) {
                            showPreviewDialog = false
                        }
                    }
                }
            }
            viewImg?.let { ImageDialog(repo, it) { viewImg = null } }

        if (showFromPicker) {
            val initMs: Long? = try {
                if (fromDate.isNotBlank()) java.time.LocalDate.parse(fromDate).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() else System.currentTimeMillis()
            } catch (_: Exception) { System.currentTimeMillis() }
            val st = rememberDatePickerState(initialSelectedDateMillis = initMs)
            DatePickerDialog(
                onDismissRequest = { showFromPicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        val ms = st.selectedDateMillis
                        if (ms != null) {
                            val ld = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                            fromDate = ld.toString()
                        }
                        showFromPicker = false
                    }) { Text("تم") }
                },
                dismissButton = { TextButton(onClick = { showFromPicker = false }) { Text("إلغاء") } }
            ) { DatePicker(state = st) }
        }

        if (showToPicker) {
            val initMs: Long? = try {
                if (toDate.isNotBlank()) java.time.LocalDate.parse(toDate).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() else System.currentTimeMillis()
            } catch (_: Exception) { System.currentTimeMillis() }
            val st = rememberDatePickerState(initialSelectedDateMillis = initMs)
            DatePickerDialog(
                onDismissRequest = { showToPicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        val ms = st.selectedDateMillis
                        if (ms != null) {
                            val ld = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                            toDate = ld.toString()
                        }
                        showToPicker = false
                    }) { Text("تم") }
                },
                dismissButton = { TextButton(onClick = { showToPicker = false }) { Text("إلغاء") } }
            ) { DatePicker(state = st) }
        }
      }
    }
}

@Composable
fun EditTripDialog(repo: Repo, t: Trip, onDismiss: () -> Unit) {
    val d = repo.data
    val ctx = LocalContext.current
    var ts by remember { mutableStateOf(t.ts.replace('T', ' ')) }
    var loader by remember { mutableStateOf(t.loader) }
    var customer by remember { mutableStateOf(t.customer) }
    var product by remember { mutableStateOf(t.product) }
    var qty by remember { mutableStateOf(numStr(t.qty)) }
    var buy by remember { mutableStateOf(numStr(t.buy)) }
    var sell by remember { mutableStateOf(numStr(t.sell)) }

    AppDialog(onDismiss = onDismiss) {
        Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("تعديل بيانات الشحنة", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            DateTimeField(ts) { ts = it }
            Pick("اللودر", d.loaders.map { it.id to it.name }, loader) { loader = it }
            Pick("الزبون", d.customers.map { it.id to it.name }, customer) { customer = it }
            Pick("الصنف", d.products.map { it.id to it.name }, product) { id -> product = id }
            Field("عدد الشحنات", qty, { qty = it }, true)
            Field("سعر الشراء", buy, { buy = it }, true)
            Field("سعر البيع", sell, { sell = it }, true)

            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("إلغاء") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    val q = qty.num()
                    val b = buy.num()
                    val s = sell.num()
                    if (q == null || q <= 0 || loader.isEmpty() || customer.isEmpty() || product.isEmpty()) {
                        toast(ctx, "كمّل البيانات: اللودر، الزبون، الصنف والعدد")
                    } else {
                        repo.edit { l ->
                            l.copy(
                                trips = l.trips.map {
                                    if (it.id == t.id) it.copy(
                                        ts = normTs(ts),
                                        loader = loader,
                                        customer = customer,
                                        product = product,
                                        qty = q,
                                        buy = b ?: 0.0,
                                        sell = s ?: 0.0
                                    ) else it
                                }
                            )
                        }
                        toast(ctx, "تم تعديل الشحنة بنجاح")
                        onDismiss()
                    }
                }, shape = MaterialTheme.shapes.medium) { Text("حفظ التعديلات") }
            }
        }
    }
}



@Composable
fun EditPayDialog(repo: Repo, p: Pay, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var amount by remember { mutableStateOf(numStr(p.amount)) }
    var ts by remember { mutableStateOf(p.ts.replace('T', ' ')) }
    var note by remember { mutableStateOf(p.note) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعديل الدفعة") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("المبلغ", amount, { amount = it }, true)
                DateTimeField(ts) { ts = it }
                Field("ملاحظة (اختياري)", note, { note = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = amount.num()
                if (a == null || a <= 0) {
                    toast(ctx, "اكتب المبلغ")
                } else {
                    repo.edit { l ->
                        l.copy(
                            pays = l.pays.map {
                                if (it.id == p.id) it.copy(
                                    amount = a,
                                    ts = normTs(ts),
                                    note = note.trim()
                                ) else it
                            }
                        )
                    }
                    toast(ctx, "تم تعديل الدفعة بنجاح")
                    onDismiss()
                }
            }) { Text("حفظ التعديلات") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun ProductDialog(repo: Repo, id: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val d = repo.data
    val existing = if (id.isEmpty()) null else d.products.firstOrNull { it.id == id }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var buy by remember { mutableStateOf(if (existing != null) numStr(existing.buy) else "") }
    var sell by remember { mutableStateOf(if (existing != null) numStr(existing.sell) else "") }

    AppDialog(onDismiss = onClose) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (id.isEmpty()) "إضافة صنف" else "تعديل أسعار الصنف", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (id.isNotEmpty()) {
                Text("تنبيه: تعديل الأسعار يسري من لحظة إدخال السعر الجديد ولن يؤثر على الشحنات السابقة المسجلة أسعارها القديمة.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Field("اسم الصنف (ردم، سن، رمل...)", name, { name = it })
            Field("سعر الشراء (للودر)", buy, { buy = it }, true)
            Field("سعر البيع (للزبون)", sell, { sell = it }, true)
            if (id.isNotEmpty()) {
                DelBtn {
                    val used = d.trips.any { it.product == id }
                    if (used) {
                        toast(ctx, "الصنف مستخدم في شحنات، ما بينحذف. تقدر تعدّل اسمه وسعره بس.")
                    } else {
                        repo.edit { l -> l.copy(products = l.products.filter { it.id != id }) }
                        onClose()
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onClose) { Text("إلغاء") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (name.isBlank()) {
                        toast(ctx, "اكتب اسم الصنف")
                    } else {
                        val n = name.trim()
                        val b = buy.num() ?: 0.0
                        val s = sell.num() ?: 0.0
                        repo.edit { l ->
                            if (id.isEmpty()) {
                                l.copy(products = l.products + Product(newId(), n, b, s))
                            } else {
                                l.copy(products = l.products.map { if (it.id == id) it.copy(name = n, buy = b, sell = s) else it })
                            }
                        }
                        onClose()
                    }
                }) { Text("حفظ") }
            }
        }
    }
}



@Composable
fun AdjustmentDialog(repo: Repo, kind: String, who: String, adj: Adjustment? = null, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val isLoader = kind == "loader"
    var amount by remember { mutableStateOf(if (adj != null) numStr(adj.amount) else "") }
    var ts by remember { mutableStateOf(if (adj != null) adj.ts.replace('T', ' ') else nowStr().replace('T', ' ')) }
    var isDebit by remember { mutableStateOf(adj?.isDebit ?: true) }
    var note by remember { mutableStateOf(adj?.note ?: "") }
    var picked by remember { mutableStateOf<Uri?>(null) }
    var currentImg by remember { mutableStateOf(adj?.img) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) picked = u
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (adj == null) (if (isLoader) "إضافة مستحقات أو تسوية للودر" else "إضافة تسوية") else "تعديل التسوية") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { isDebit = true },
                        colors = ButtonDefaults.buttonColors(containerColor = if (isDebit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("مستحقات", color = if (isDebit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = { isDebit = false },
                        colors = ButtonDefaults.buttonColors(containerColor = if (!isDebit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("تسوية", color = if (!isDebit) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Field("المبلغ", amount, { amount = it }, true)
                DateTimeField(ts) { ts = it }
                Field("الملاحظة (مثلاً: حساب قديم، عايز منو قروش...)", note, { note = it })
                OutlinedButton(onClick = {
                    pick.launch("image/*")
                }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.AttachFile, null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (picked != null) "تم اختيار صورة جديدة" else if (currentImg != null) "تغيير صورة الإشعار المرفقة" else "إرفاق صورة الإشعار")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                if (saving) return@TextButton
                val a = amount.num()
                if (a == null || a <= 0) {
                    toast(ctx, "اكتب المبلغ")
                } else if (note.isBlank()) {
                    toast(ctx, "اكتب ملاحظة توضح السبب")
                } else {
                    saving = true
                    scope.launch {
                        // ضغط الصورة وكتابتها خارج خيط الواجهة
                        val finalImg = picked?.let { withContext(Dispatchers.IO) { repo.saveImage(it) } } ?: currentImg
                        repo.edit { l ->
                            if (adj == null) {
                                l.copy(adjustments = l.adjustments + Adjustment(newId(), normTs(ts), kind, who, a, isDebit, note.trim(), finalImg))
                            } else {
                                l.copy(adjustments = l.adjustments.map { if (it.id == adj.id) it.copy(amount = a, ts = normTs(ts), isDebit = isDebit, note = note.trim(), img = finalImg) else it })
                            }
                        }
                        saving = false
                        toast(ctx, "تم الحفظ بنجاح")
                        onClose()
                    }
                }
            }) { Text(if (saving) "جارٍ الحفظ..." else "حفظ") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("إلغاء") } }
    )
}

@Composable
fun StatementPreviewDialog(
    ctx: Context,
    repo: Repo,
    prefs: Prefs,
    kind: String,
    who: String,
    fromDate: String,
    toDate: String,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val d = repo.data
    val isLoader = kind == "loader"
    val name = if (isLoader) d.loaderName(who) else d.customerName(who)
    val phone = (if (isLoader) d.loaders.firstOrNull { it.id == who }?.phone else d.customers.firstOrNull { it.id == who }?.phone) ?: ""

    var busy by remember { mutableStateOf(true) }
    var pdfFile by remember { mutableStateOf<java.io.File?>(null) }
    var pageFiles by remember { mutableStateOf<List<java.io.File>>(emptyList()) }

    LaunchedEffect(fromDate, toDate) {
        busy = true
        withContext(Dispatchers.IO) {
            val f = try {
                StatementPdf.build(ctx, repo, d, prefs, kind, who, fromDate, toDate)
            } catch (_: Exception) { null }
            pdfFile = f
            pageFiles = f?.let { ImageExport.buildPages(ctx, it) } ?: emptyList()
        }
        busy = false
    }

    AppDialog(onDismiss = onDismiss) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("معاينة كشف الحساب: $name", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "إغلاق") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

                Box(
                    Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small),
                    contentAlignment = Alignment.Center
                ) {
                    if (busy) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(8.dp))
                            Text("جاري تحضير المعاينة...", style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (pageFiles.isNotEmpty()) {
                        LazyColumn(
                            Modifier.fillMaxSize().padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            items(pageFiles.size) { index ->
                                val path = pageFiles[index].path
                                // نفك ضغط الصفحة عند ظهورها فقط، مع تصغير المعاينة لتقليل الذاكرة
                                val bmp by produceState<Bitmap?>(initialValue = null, path) {
                                    value = withContext(Dispatchers.IO) {
                                        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                                        android.graphics.BitmapFactory.decodeFile(path, opts)
                                    }
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (pageFiles.size > 1) {
                                        Text("صفحة ${index + 1} من ${pageFiles.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.height(4.dp))
                                    }
                                    val shown = bmp
                                    if (shown != null) {
                                        Image(
                                            bitmap = shown.asImageBitmap(),
                                            contentDescription = "صفحة ${index + 1}",
                                            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                                            contentScale = ContentScale.FillWidth
                                        )
                                    } else {
                                        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator()
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Text("فشل تجهيز معاينة الكشف", color = badColor())
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            pdfFile?.let { f -> PdfShare.share(ctx, f, d.summaryText(kind, who)) }
                        },
                        enabled = !busy && pdfFile != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("PDF", style = MaterialTheme.typography.labelMedium)
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                val csv = withContext(Dispatchers.IO) {
                                    try { ExcelExport.build(ctx, d, prefs, kind, who, fromDate, toDate) } catch (_: Exception) { null }
                                }
                                if (csv != null) PdfShare.share(ctx, csv, d.summaryText(kind, who))
                                else toast(ctx, "فشل تصدير اكسل")
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Filled.Description, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("اكسل", style = MaterialTheme.typography.labelMedium)
                    }

                    Button(
                        onClick = {
                            if (pageFiles.isNotEmpty()) {
                                PdfShare.shareMultiple(ctx, pageFiles, d.summaryText(kind, who))
                            }
                        },
                        enabled = !busy && pageFiles.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Filled.Image, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("صورة", style = MaterialTheme.typography.labelMedium)
                    }

                    Button(
                        onClick = {
                            if (phone.isBlank()) toast(ctx, "لا يوجد رقم واتساب مسجّل لهذا الشخص")
                            pdfFile?.let { f -> PdfShare.whatsapp(ctx, f, phone, prefs.countryCode, renderReminder(prefs, d, kind, who)) }
                        },
                        enabled = !busy && pdfFile != null,
                        colors = ButtonDefaults.buttonColors(containerColor = goodColor()),
                        modifier = Modifier.weight(1.2f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Filled.Share, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("واتساب", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }



