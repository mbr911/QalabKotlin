package com.qalab.hisabat

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun AppHeader(title: String, onSettingsClick: (() -> Unit)? = null, subtitle: String? = null, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val today = remember {
        java.time.LocalDate.now().format(
            java.time.format.DateTimeFormatter.ofPattern("EEEE، d MMMM yyyy", java.util.Locale("ar"))
        )
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Keep the title/date on the right and the app icon on the left in RTL layout.
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = cs.onBackground,
                textAlign = TextAlign.Right,
                maxLines = 1
            )
            Text(
                subtitle ?: today,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                textAlign = TextAlign.Right,
                maxLines = 1
            )
        }
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(MaterialTheme.shapes.small)
                .background(cs.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            LogoImage(Modifier.size(30.dp))
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    SwitchRow(label, checked, onCheckedChange)
}

@Composable
fun SectionHeader(
    icon: ImageVector,
    title: String,
    badgeText: String,
    tintColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, null, tint = tintColor)
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Surface(
            shape = CircleShape,
            color = tintColor,
            modifier = Modifier.height(22.dp)
        ) {
            Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text(
                    badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}

// ---------------- الرئيسية ----------------
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(repo: Repo, prefs: Prefs, onSettingsClick: () -> Unit = {}) {
    LaunchedEffect(Unit) { prefs.reloadCloud() }
    val d = repo.data
    val ctx = LocalContext.current

    val sales = remember(d.trips) { d.trips.sumOf { it.qty * it.sell } }
    val cost = remember(d.trips) { d.trips.sumOf { it.qty * it.buy } }
    val dz = remember(d.diesel) { d.diesel.sumOf { it.amount } }
    val net = sales - cost - dz
    val toCollect = remember(d.customers, d.trips, d.pays, d.adjustments) {
        d.customers.map { it.name to (d.due("customer", it.id) - d.paid("customer", it.id)) }
            .filter { it.second > 0.5 }.sortedByDescending { it.second }
    }
    val toPay = remember(d.loaders, d.trips, d.pays, d.adjustments) {
        d.loaders.map { it.name to (d.due("loader", it.id) - d.paid("loader", it.id)) }
            .filter { it.second > 0.5 }.sortedByDescending { it.second }
    }
    // طلبات غير مكتملة أسعارها القديمة مختلفة عن سعر الصنف الحالي
    val staleOrders = remember(d.orders, d.products) {
        d.orders.filter { o ->
            d.products.firstOrNull { it.id == o.product }?.let { p ->
                p.buy != o.buy || p.sell != o.sell
            } ?: false
        }
    }

    var editingOrder by remember { mutableStateOf<String?>(null) }
    var showAllTrips by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var selectedHomePanel by remember { mutableStateOf<String?>(null) }

    val today = java.time.LocalDate.now()
    val dayOfWeek = today.dayOfWeek
    val daysSinceSaturday = (dayOfWeek.value - java.time.DayOfWeek.SATURDAY.value + 7) % 7
    val saturday = today.minusDays(daysSinceSaturday.toLong()).toString()
    val friday = today.minusDays(daysSinceSaturday.toLong()).plusDays(6).toString()

    val currentWeekTrips = remember(d.trips) {
        d.trips.filter { t ->
            val datePart = t.ts.take(10)
            datePart in saturday..friday
        }.sortedByDescending { t -> t.ts }
    }
    val groupedTrips = remember(currentWeekTrips) {
        currentWeekTrips.groupBy { it.ts.take(10) }.entries.sortedByDescending { it.key }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(16.dp))
        AppHeader("الرئيسية", onSettingsClick, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f)) {
            Page(topPadding = 0.dp) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Stat("إجمالي المبيعات", fmtc(sales), Modifier.weight(1f))
                        Stat("تكلفة اللوادر", fmtc(cost), Modifier.weight(1f))
                        Stat("صافي الأرباح", fmtc(net), Modifier.weight(1f), if (net < 0) badColor() else goodColor())
                    }
                    Text(
                        "صافي الربح = المبيعات − اللوادر − المصاريف",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                if (prefs.autoBackup && prefs.cloudStatus.startsWith("⚠")) {
                    item {
                        Panel {
                            val needsGoogleReauth = prefs.cloudStatus.contains("GOOGLE_REAUTH_REQUIRED")
                            Text(
                                if (needsGoogleReauth) "النسخ اليومي لقوقل محتاج تجديد الصلاحية من إعدادات النسخ."
                                else "النسخ التلقائي: " + prefs.cloudStatus,
                                color = badColor(),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                // كروت المستحقات ومصاريف التشغيل (مثبّتة تحت الهيدر)
                stickyHeader {
                    Column(
                        Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(bottom = 8.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Card(
                                modifier = Modifier.weight(1f).clickable { selectedHomePanel = if (selectedHomePanel == "customers") null else "customers" },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("مستحق من الزبائن", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                        Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, null, Modifier.size(10.dp), tint = goodColor())
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(fmtc(toCollect.sumOf { it.second }), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = goodColor(), maxLines = 1)
                                    Text("${toCollect.size} زبون", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Card(
                                modifier = Modifier.weight(1f).clickable { selectedHomePanel = if (selectedHomePanel == "loaders") null else "loaders" },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("مستحق للوادر", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                        Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, null, Modifier.size(10.dp), tint = badColor())
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(fmtc(toPay.sumOf { it.second }), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = badColor(), maxLines = 1)
                                    Text("${toPay.size} لودر", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Card(
                                modifier = Modifier.weight(1f).clickable { selectedHomePanel = if (selectedHomePanel == "expenses") null else "expenses" },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("مصاريف التشغيل", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                        Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, null, Modifier.size(10.dp), tint = badColor())
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(fmtc(dz), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = badColor(), maxLines = 1)
                                    Text("${d.diesel.size} عملية", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                if (selectedHomePanel != null) {
                    item(key = "home-inline-details") {
                        when (selectedHomePanel) {
                            "customers" -> ToCollectDialog(repo, prefs) { selectedHomePanel = null }
                            "loaders" -> ToPayDialog(repo, prefs) { selectedHomePanel = null }
                            "expenses" -> OperatingExpensesDialog(repo) { selectedHomePanel = null }
                        }
                    }
                }

                // قسم غير مكتملة مع زر "+ شحنة"
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { editingOrder = "" },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("شحنة")
                        }
                        SectionHeader(Icons.Filled.Notifications, "غير مكتملة", "${d.orders.size}", badColor())
                    }
                }

                // تنبيه أحمر: طلبات غير مكتملة أسعارها القديمة مختلفة عن سعر الصنف الحالي
                if (staleOrders.isNotEmpty()) {
                    item {
                        Surface(
                            color = badColor().copy(alpha = 0.12f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.Warning, null, tint = badColor(), modifier = Modifier.size(18.dp))
                                Text(
                                    "تغيّرت أسعار ${staleOrders.size} طلبية غير مكتملة",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = badColor(),
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        repo.edit { l ->
                                            l.copy(orders = l.orders.map { o ->
                                                val p = l.products.firstOrNull { it.id == o.product }
                                                if (p != null && (p.buy != o.buy || p.sell != o.sell)) {
                                                    o.copy(buy = p.buy, sell = p.sell)
                                                } else o
                                            })
                                        }
                                        toast(ctx, "تمت مزامنة أسعار الطلبات")
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("مزامنة الان", color = badColor(), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (d.orders.isEmpty()) {
                    item {
                        Panel {
                            Text("لا توجد طلبات مسجلة حالياً", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    items(d.orders.sortedByDescending { it.ts }, key = { it.id }) { o ->
                        OrderCard(repo, o, prefs)
                    }
                }

                // قسم آخر الشحنات مع أزرار "السابقة" و "المحذوفات"
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader(Icons.Filled.LocalShipping, "آخر الشحنات (هذا الأسبوع)", "${currentWeekTrips.size}", MaterialTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { showAllTrips = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ListAlt, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("شحنات سابقة (${d.trips.size})")
                            }
                            OutlinedButton(
                                onClick = { showTrash = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Filled.DeleteSweep, null, tint = badColor(), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("المحذوفات", color = badColor())
                            }
                        }
                    }
                }

                if (currentWeekTrips.isEmpty()) {
                    item {
                        Panel {
                            Text("لا توجد شحنات هذا الأسبوع (من السبت للجمعة)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    groupedTrips.forEach { (dateStr, tripsForDate) ->
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            ) {
                                Text(
                                    text = formatDateWithDay(dateStr),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        items(tripsForDate, key = { it.id }) { t ->
                            TripCard(repo, t, prefs = prefs)
                        }
                    }
                }
            }
        }
    }

        }

    editingOrder?.let { eid -> OrderDialog(repo, eid) { editingOrder = null } }
    if (showAllTrips) {
        AllTripsDialog(repo, prefs) { showAllTrips = false }
    }
    if (showTrash) {
        TrashDialog(repo, prefs) { showTrash = false }
    }
}

@Composable
fun OperatingExpensesDialog(repo: Repo, onDismiss: () -> Unit) {
    val d = repo.data
    val ctx = LocalContext.current
    var showAddFuel by remember { mutableStateOf(false) }
    var showAddOther by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<Diesel?>(null) }

    val totalFuel = remember(d.diesel) { d.diesel.filter { it.isDiesel }.sumOf { it.amount } }
    val totalOther = remember(d.diesel) { d.diesel.filter { !it.isDiesel }.sumOf { it.amount } }
    val total = totalFuel + totalOther

    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("مصاريف التشغيل", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("الإجمالي: ${fmtc(total)}", style = MaterialTheme.typography.bodyMedium, color = badColor(), fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "إغلاق") }
                    }
                    Spacer(Modifier.height(12.dp))

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showAddFuel = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.LocalGasStation, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("+ وقود/جاز", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(onClick = { showAddOther = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("+ مصروف آخر", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    if (d.diesel.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            Text("لا يوجد مصاريف تشغيل مسجلة", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            d.diesel.sortedByDescending { it.ts }.forEach { x ->
                                Panel {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                if (x.isDiesel) "وقود / جاز" + (if (x.note.isNotBlank() && x.note != "وقود / جاز") " - ${x.note}" else "") else x.note,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(formatTsWithDay(x.ts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(fmtc(x.amount), fontWeight = FontWeight.Bold, color = badColor())
                                            IconButton(onClick = { editingExpense = x }) {
                                                Icon(Icons.Filled.Edit, "تعديل المصروف", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                            }
                                            IconDelBtn {
                                                repo.edit { l ->
                                                    l.copy(
                                                        diesel = l.diesel.filter { it.id != x.id },
                                                        deletedDiesel = l.deletedDiesel + x
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
    }

    if (showAddFuel) {
        AddFuelDialog(repo) { showAddFuel = false }
    }
    if (showAddOther) {
        AddOtherExpenseDialog(repo) { showAddOther = false }
    }
    editingExpense?.let { x ->
        EditExpenseDialog(repo, x) { editingExpense = null }
    }
}

@Composable
fun EditExpenseDialog(repo: Repo, x: Diesel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var ts by remember { mutableStateOf(x.ts.replace('T', ' ')) }
    var amount by remember { mutableStateOf(numStr(x.amount)) }
    var note by remember { mutableStateOf(x.note) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (x.isDiesel) "تعديل مصروف وقود / جاز" else "تعديل مصروف آخر", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateTimeField(ts) { ts = it }
                Field("المبلغ", amount, { amount = it }, number = true)
                Field("ملاحظة / البيان", note, { note = it })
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
                            diesel = l.diesel.map {
                                if (it.id == x.id) it.copy(
                                    ts = normTs(ts),
                                    amount = a,
                                    note = note.trim()
                                ) else it
                            }
                        )
                    }
                    toast(ctx, "تم تعديل المصروف بنجاح")
                    onDismiss()
                }
            }) { Text("حفظ التعديلات") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
fun ToCollectDialog(repo: Repo, prefs: Prefs, onDismiss: () -> Unit) {
    val d = repo.data
    val ctx = LocalContext.current
    val toCollect = remember(d.customers, d.trips, d.pays) {
        d.customers.map { c ->
            val due = d.due("customer", c.id)
            val paid = d.paid("customer", c.id)
            val rem = due - paid
            Triple(c, rem, due)
        }.filter { it.second > 0.5 }.sortedByDescending { it.second }
    }
    var payForCustomer by remember { mutableStateOf<String?>(null) }
    var stmtForCustomer by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("العايزين منهم (الزبائن)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("الإجمالي: ${fmtc(toCollect.sumOf { it.second })}", style = MaterialTheme.typography.bodyMedium, color = goodColor(), fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "إغلاق") }
                    }
                    Spacer(Modifier.height(12.dp))

                    if (toCollect.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            Text("لا يوجد مستحقات على الزبائن", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            toCollect.forEach { (c, rem, _) ->
                                Panel(modifier = Modifier.clickable { stmtForCustomer = c.id }) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            if (c.phone.isNotBlank()) Text(c.phone, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(fmtc(rem), fontWeight = FontWeight.Bold, color = goodColor())
                                            IconButton(onClick = { payForCustomer = c.id }) {
                                                Icon(Icons.Filled.Payments, "تسجيل استلام", tint = goodColor())
                                            }
                                            if (c.phone.isNotBlank()) {
                                                IconButton(onClick = {
                                                    try {
                                                        ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${c.phone}")))
                                                    } catch (_: Exception) {}
                                                }) {
                                                    Icon(Icons.Filled.Call, "اتصال", tint = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
    }

    payForCustomer?.let { cid -> PayDialog(repo, "customer", cid) { payForCustomer = null } }
    stmtForCustomer?.let { cid -> StatementDialog(repo, prefs, "customer", cid) { stmtForCustomer = null } }
}

@Composable
fun ToPayDialog(repo: Repo, prefs: Prefs, onDismiss: () -> Unit) {
    val d = repo.data
    val ctx = LocalContext.current
    val toPay = remember(d.loaders, d.trips, d.pays) {
        d.loaders.map { ldr ->
            val due = d.due("loader", ldr.id)
            val paid = d.paid("loader", ldr.id)
            val rem = due - paid
            Triple(ldr, rem, due)
        }.filter { it.second > 0.5 }.sortedByDescending { it.second }
    }
    var payForLoader by remember { mutableStateOf<String?>(null) }
    var stmtForLoader by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("العايزين مني (اللوادر)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("الإجمالي: ${fmtc(toPay.sumOf { it.second })}", style = MaterialTheme.typography.bodyMedium, color = badColor(), fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "إغلاق") }
                    }
                    Spacer(Modifier.height(12.dp))

                    if (toPay.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            Text("لا يوجد مستحقات للوادر", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            toPay.forEach { (ldr, rem, _) ->
                                Panel(modifier = Modifier.clickable { stmtForLoader = ldr.id }) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(ldr.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            if (ldr.phone.isNotBlank()) Text(ldr.phone, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(fmtc(rem), fontWeight = FontWeight.Bold, color = badColor())
                                            IconButton(onClick = { payForLoader = ldr.id }) {
                                                Icon(Icons.Filled.Payments, "تسجيل دفعة", tint = badColor())
                                            }
                                            if (ldr.phone.isNotBlank()) {
                                                IconButton(onClick = {
                                                    try {
                                                        ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${ldr.phone}")))
                                                    } catch (_: Exception) {}
                                                }) {
                                                    Icon(Icons.Filled.Call, "اتصال", tint = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
    }

    payForLoader?.let { lid -> PayDialog(repo, "loader", lid) { payForLoader = null } }
    stmtForLoader?.let { lid -> StatementDialog(repo, prefs, "loader", lid) { stmtForLoader = null } }
}

@Composable
fun AllTripsDialog(repo: Repo, prefs: Prefs, onDismiss: () -> Unit) {
    val d = repo.data
    var monthStr by remember { mutableStateOf(java.time.LocalDate.now().toString().take(7)) } // yyyy-MM
    var showMonthPicker by remember { mutableStateOf(false) }

    val filteredTrips = remember(d.trips, monthStr) {
        d.trips.filter { it.ts.take(10).startsWith(monthStr) }.sortedByDescending { it.ts }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AppDialogContent {
            Surface(Modifier.fillMaxSize().padding(16.dp), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("شحنات الشهر المحدد (${filteredTrips.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "إغلاق") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = formatMonthName(monthStr),
                                onValueChange = {},
                                readOnly = true,
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("حدد شهر") },
                                trailingIcon = { Icon(Icons.Filled.CalendarMonth, null) }
                            )
                            Box(Modifier.matchParentSize().clickable { showMonthPicker = true })
                        }
                        Button(onClick = { showMonthPicker = true }) {
                            Text("تصفية")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (filteredTrips.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("لا توجد شحنات في هذا الشهر", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxWidth().weight(1f),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredTrips, key = { it.id }) { t ->
                                TripCard(repo, t, prefs = prefs)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMonthPicker) {
        MonthPickerDialog(monthStr, onDismiss = { showMonthPicker = false }) { ym ->
            monthStr = ym
            showMonthPicker = false
        }
    }
}

@Composable
fun TripCard(repo: Repo, t: Trip, prefs: Prefs? = null) {
    val d = repo.data
    val tripNum = d.tripNumber(t)
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${d.productName(t.product)} × ${numStr(t.qty)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    if (t.restored) {
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text("مستعادة", modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                    }
                }
                if (tripNum > 0) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "شحنة #$tripNum",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
            Text("من: ${d.loaderName(t.loader)}  ←  إلى: ${d.customerName(t.customer)}", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("شراء ${fmtc(t.qty * t.buy)}    بيع ${fmtc(t.qty * t.sell)}", style = MaterialTheme.typography.bodySmall)
                Text(formatTsWithDay(t.ts, prefs?.showTimeInCards ?: true), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun OrderCard(repo: Repo, o: Order, prefs: Prefs) {
    val d = repo.data
    val ctx = LocalContext.current
    var showDetails by remember { mutableStateOf(false) }
    val custPhone = d.customers.firstOrNull { it.id == o.customer }?.phone ?: ""

    Panel(modifier = Modifier.clickable { showDetails = true }) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${d.productName(o.product)} × ${numStr(o.qty)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "الزبون: ${d.customerName(o.customer)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    formatDateWithDay(o.ts.take(10)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (custPhone.isNotBlank()) {
                IconButton(onClick = {
                    try {
                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$custPhone"))
                        ctx.startActivity(intent)
                    } catch (_: Exception) {}
                }) {
                    Icon(Icons.Filled.Call, "اتصال بالزبون", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }

    if (showDetails) {
        OrderDetailsDialog(repo, o, prefs) { showDetails = false }
    }
}

@Composable
fun OrderDetailsDialog(repo: Repo, o: Order, prefs: Prefs, onDismiss: () -> Unit) {
    val d = repo.data
    val ctx = LocalContext.current
    var edit by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(false) }
    var actLoader by remember { mutableStateOf(o.loader) }
    val custPhone = d.customers.firstOrNull { it.id == o.customer }?.phone ?: ""

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("تفاصيل الشحنة", fontWeight = FontWeight.Bold)
                IconButton(onClick = { edit = true }) {
                    Icon(Icons.Filled.Edit, "تعديل الطلبية", tint = MaterialTheme.colorScheme.primary)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KV("الصنف والكمية", "${d.productName(o.product)} × ${numStr(o.qty)}")
                KV("الزبون", d.customerName(o.customer))
                if (custPhone.isNotBlank()) KV("الهاتف", custPhone)
                if (o.loader.isNotEmpty()) KV("اللودر المقترح", d.loaderName(o.loader))
                if (o.note.isNotBlank()) KV("ملاحظة", o.note)
                KV("شراء / بيع", "شراء ${fmtc(o.qty * o.buy)}  |  بيع ${fmtc(o.qty * o.sell)}")
                
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("التاريخ والوقت", style = MaterialTheme.typography.bodyMedium)
                    Text(formatTsWithDay(o.ts, prefs.showTimeInCards), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            Button(onClick = { active = true }) { Text("تأكيد الشحنة") }
        },
        dismissButton = {
            TextButton(onClick = {
                val action = {
                    repo.edit { l -> l.copy(orders = l.orders.filter { it.id != o.id }) }
                    toast(ctx, "تم حذف الطلبية نهائياً")
                    onDismiss()
                }
                action()
            }) { Text("إلغاء الطلب", color = badColor()) }
        }
    )

    if (edit) OrderDialog(repo, o.id) { edit = false; onDismiss() }
    if (active) {
        AlertDialog(
            onDismissRequest = { active = false },
            title = { Text("تأكيد الطلبية") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الزبون: ${d.customerName(o.customer)}", style = MaterialTheme.typography.bodyMedium)
                    Text("الصنف: ${d.productName(o.product)} × ${numStr(o.qty)}", style = MaterialTheme.typography.bodyMedium)
                    Text("سيتم نقل الطلبية إلى الشحنات وإضافة مستحقات اللودر.")
                    Text("اختر اللودر", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Pick("اختر اللودر", d.loaders.map { it.id to it.name }, actLoader) { actLoader = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (actLoader.isEmpty()) {
                        toast(ctx, "اختر اللودر")
                    } else {
                        repo.edit { l ->
                            val trip = Trip(newId(), nowStr(), actLoader, o.customer, o.product, o.qty, o.buy, o.sell)
                            l.copy(trips = l.trips + trip, orders = l.orders.filter { it.id != o.id })
                        }
                        active = false
                        toast(ctx, "تم تأكيد الطلبية ونقلها للشحنات")
                        onDismiss()
                    }
                }) { Text("تأكيد") }
            },
            dismissButton = { TextButton(onClick = { active = false }) { Text("إلغاء") } }
        )
    }
}

@Composable
fun OrderDialog(repo: Repo, id: String, onDismiss: () -> Unit) {
    val d = repo.data
    val ctx = LocalContext.current
    val isNew = id.isEmpty()
    val existing = if (!isNew) d.orders.firstOrNull { it.id == id } else null
    var ts by remember { mutableStateOf(existing?.ts?.replace('T', ' ') ?: nowStr().replace('T', ' ')) }
    var loader by remember { mutableStateOf(existing?.loader ?: "") }
    var customer by remember { mutableStateOf(existing?.customer ?: "") }
    var product by remember { mutableStateOf(existing?.product ?: "") }
    var qty by remember { mutableStateOf(existing?.qty?.let { numStr(it) } ?: "1") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var custAdd by remember { mutableStateOf(false) }
    var newCust by remember { mutableStateOf("") }
    var newCustPhone by remember { mutableStateOf("") }
    var qtyOpen by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "إضافة طلبية" else "تعديل طلبية") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateTimeField(ts) { ts = it }
                if (custAdd) {
                    Field("اسم الزبون", newCust, { newCust = it })
                    Field("رقم الهاتف", newCustPhone, { newCustPhone = it }, phone = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            if (newCust.isNotBlank()) {
                                val cid = newId()
                                repo.edit { l -> l.copy(customers = l.customers + Customer(cid, newCust.trim(), newCustPhone.trim())) }
                                customer = cid
                                custAdd = false
                                newCust = ""
                                newCustPhone = ""
                                toast(ctx, "تم إضافة الزبون")
                            }
                        }) { Text("حفظ الزبون") }
                        TextButton(onClick = { custAdd = false; newCust = ""; newCustPhone = "" }) { Text("إلغاء") }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("الزبون", style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { custAdd = true }) { Text("+ إضافة جديد") }
                    }
                    Pick("", d.customers.map { it.id to it.name }, customer) { customer = it }
                }
                Text("الصنف", style = MaterialTheme.typography.labelMedium)
                Pick("", d.products.map { it.id to it.name }, product) { pid ->
                    product = pid
                }
                Text("عدد الشحنات", style = MaterialTheme.typography.labelMedium)
                OutlinedButton(onClick = { qtyOpen = true }, modifier = Modifier.fillMaxWidth()) { Text(qty) }
                if (qtyOpen) {
                    AlertDialog(
                        onDismissRequest = { qtyOpen = false },
                        title = { Text("عدد الشحنات") },
                        text = {
                            LazyColumn {
                                items((1..9).toList()) { n ->
                                    Text("$n", Modifier.fillMaxWidth().clickable { qty = "$n"; qtyOpen = false }.padding(10.dp))
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { qtyOpen = false }) { Text("إلغاء") } }
                    )
                }
                Field("ملاحظة (اختياري)", note, { note = it })
                if (d.products.isEmpty()) {
                    Text("ضيف الصنف أول من تبويب السجلات.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val q = qty.num() ?: 1.0
                if (customer.isEmpty() && newCust.isBlank()) {
                    toast(ctx, "أضف اسم الزبون")
                } else {
                    if (custAdd && newCust.isNotBlank()) {
                        val cid = newId()
                        repo.edit { l -> l.copy(customers = l.customers + Customer(cid, newCust.trim(), newCustPhone.trim())) }
                        customer = cid
                        custAdd = false
                        newCust = ""
                        newCustPhone = ""
                    }
                    val pid = if (product.isEmpty()) d.products.firstOrNull()?.id ?: "" else product
                    val pObj = d.products.firstOrNull { it.id == pid }
                    val b = pObj?.buy ?: 0.0
                    val s = pObj?.sell ?: 0.0
                    repo.edit { l ->
                        val ldr = loader
                        if (isNew) {
                            l.copy(orders = l.orders + Order(newId(), normTs(ts), ldr, customer, pid, q, b, s, note.trim()))
                        } else {
                            l.copy(orders = l.orders.map { if (it.id == id) it.copy(ts = normTs(ts), loader = ldr, customer = customer, product = pid, qty = q, buy = b, sell = s, note = note.trim()) else it })
                        }
                    }
                    onDismiss()
                }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

// ---------------- شحنة جديدة ----------------
@Composable
fun TripScreen(repo: Repo, onSaved: () -> Unit) {
    val d = repo.data
    val ctx = LocalContext.current
    var ts by remember { mutableStateOf(nowStr().replace('T', ' ')) }
    var loader by remember { mutableStateOf("") }
    var customer by remember { mutableStateOf("") }
    var product by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("") }
    var buy by remember { mutableStateOf("") }
    var sell by remember { mutableStateOf("") }
    Page {
        item { Text("شحنة جديدة", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item {
            Panel {
                DateTimeField(ts) { ts = it }
                Pick("اللودر", d.loaders.map { it.id to it.name }, loader) { loader = it }
                Pick("الزبون", d.customers.map { it.id to it.name }, customer) { customer = it }
                Pick("الصنف", d.products.map { it.id to it.name }, product) { id ->
                    product = id
                    d.products.firstOrNull { it.id == id }?.let { buy = numStr(it.buy); sell = numStr(it.sell) }
                }
                Field("عدد الشحنات", qty, { qty = it }, true)
                Field("سعر الشراء للشحنة (للودر)", buy, { buy = it }, true)
                Field("سعر البيع للشحنة (للزبون)", sell, { sell = it }, true)
                Button(
                    onClick = {
                        val q = qty.num()
                        if (q == null || q <= 0 || loader.isEmpty() || customer.isEmpty() || product.isEmpty()) {
                            toast(ctx, "كمّل البيانات: اللودر، الزبون، الصنف والعدد")
                        } else {
                            repo.edit { l ->
                                l.copy(trips = l.trips + Trip(newId(), normTs(ts), loader, customer, product, q, buy.num() ?: 0.0, sell.num() ?: 0.0))
                            }
                            qty = ""
                            ts = nowStr().replace('T', ' ')
                            onSaved()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("حفظ الشحنة") }
                if (d.loaders.isEmpty() || d.customers.isEmpty() || d.products.isEmpty()) {
                    Text("ضيف اللودر والزبون والصنف أول من تبويب السجلات.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

// ---------------- السجلات: لوادر / زبائن / أصناف ----------------
@Composable
fun RecordsScreen(repo: Repo, prefs: Prefs, onSettingsClick: () -> Unit = {}) {
    var seg by remember { mutableIntStateOf(0) }
    val titles = listOf("اللوادر", "الزبائن", "الأصناف")
    val icons = listOf(Icons.Filled.LocalShipping, Icons.Filled.Person, Icons.Filled.Category)
    val cs = MaterialTheme.colorScheme
    val iconsOnly = prefs.iconsOnly

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(16.dp))
        AppHeader("السجلات", onSettingsClick, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        if (prefs.navStyle == "pill") {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Surface(shape = CircleShape, color = cs.surfaceContainerHigh, tonalElevation = 6.dp, shadowElevation = 0.dp) {
                    Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        titles.forEachIndexed { i, t ->
                            val on = i == seg
                            val bgAnim by animateColorAsState(
                                targetValue = if (on) cs.primaryContainer else Color.Transparent,
                                animationSpec = tween(100),
                                label = "recordsPillBg"
                            )
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(bgAnim)
                                    .clickable { seg = i }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(icons[i], t, tint = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant)
                                AnimatedVisibility(
                                    visible = !iconsOnly,
                                    enter = expandHorizontally(animationSpec = tween(150)) + fadeIn(animationSpec = tween(150)),
                                    exit = shrinkHorizontally(animationSpec = tween(150)) + fadeOut(animationSpec = tween(150))
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(t, style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = MaterialTheme.shapes.medium, color = cs.surfaceContainer) {
                Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    titles.forEachIndexed { i, t ->
                        val on = i == seg
                        TextButton(
                            onClick = { seg = i },
                            colors = ButtonDefaults.textButtonColors(contentColor = if (on) cs.primary else cs.onSurfaceVariant)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(icons[i], null)
                                if (!iconsOnly) Text(t, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f)) {
            AnimatedContent(
                targetState = seg,
                transitionSpec = {
                    fadeIn(animationSpec = tween(150, easing = LinearOutSlowInEasing)) togetherWith
                            fadeOut(animationSpec = tween(100, easing = FastOutLinearInEasing))
                },
                label = "recordsTabTransition"
            ) { targetSeg ->
                when (targetSeg) {
                    0 -> PartyList(repo, prefs, "loader")
                    1 -> PartyList(repo, prefs, "customer")
                    else -> ProductList(repo)
                }
            }
        }
    }
}

@Composable
fun PartyList(repo: Repo, prefs: Prefs, kind: String) {
    val d = repo.data
    val isLoader = kind == "loader"
    var editing by remember(kind) { mutableStateOf<String?>(null) }   // "" = new, otherwise edit ID
    var stmtFor by remember(kind) { mutableStateOf<String?>(null) }
    var query by remember(kind) { mutableStateOf("") }
    val collator = remember { java.text.Collator.getInstance(java.util.Locale("ar")) }
    val q = query.trim()
    val parties = (if (isLoader) d.loaders.map { Triple(it.id, it.name, it.phone) }
                   else d.customers.map { Triple(it.id, it.name, it.phone) })
        .filter { q.isEmpty() || it.second.contains(q, ignoreCase = true) || it.third.contains(q) }
        .sortedWith { a, b -> collator.compare(a.second, b.second) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("بحث بالاسم أو الهاتف") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        // Keep the add action in the fixed header, outside the scrolling records.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Button(
                onClick = { editing = "" },
                modifier = Modifier.wrapContentWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("إضافة")
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (parties.isEmpty()) item {
                Text(
                    if (q.isEmpty()) "لا يوجد أحد بعد. اضغط إضافة لتبدأ." else "لا توجد نتائج للبحث",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp)
                )
            }
            items(parties, key = { it.first }) { x ->
                PartyCard(repo, kind, x.first, x.second, x.third, { editing = x.first }, { stmtFor = x.first })
            }
        }
    }
    editing?.let { eid -> PartyDialog(repo, kind, eid) { editing = null } }
    stmtFor?.let { sid -> StatementDialog(repo, prefs, kind, sid) { stmtFor = null } }
}

@Composable
fun PartyCard(
    repo: Repo, kind: String, id: String, name: String, phone: String,
    onEdit: () -> Unit, onStatement: () -> Unit
) {
    val d = repo.data
    val isLoader = kind == "loader"
    val due = remember(d.trips, d.adjustments, kind, id) { d.due(kind, id) }
    val paid = remember(d.pays, d.adjustments, kind, id) { d.paid(kind, id) }
    val rem = due - paid
    Panel(modifier = Modifier.clickable { onStatement() }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (phone.isNotBlank()) Text(phone, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "تعديل") }
        }
        KV(if (isLoader) "مستحقاتهم" else "المطلوب منه", fmtc(due))
        KV(if (isLoader) "المدفوع" else "المستلم", fmtc(paid))
        KV("الباقي", if (rem == 0.0) "مسدّد" else fmtFullc(rem), if (rem > 0) badColor() else goodColor())
    }
}

@Composable
fun ProductList(repo: Repo) {
    val d = repo.data
    var editingProduct by remember { mutableStateOf<String?>(null) } // "" = new, otherwise edit ID

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        // Keep the add action in the fixed header, outside the scrolling records.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Button(
                onClick = { editingProduct = "" },
                modifier = Modifier.wrapContentWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("إضافة")
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(d.products, key = { it.id }) { p ->
                Panel(modifier = Modifier.clickable { editingProduct = p.id }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = { editingProduct = p.id }) { Icon(Icons.Filled.Edit, "تعديل") }
                    }
                    KV("سعر الشراء (للودر)", fmtc(p.buy))
                    KV("سعر البيع (للزبون)", fmtc(p.sell))
                }
            }
        }
    }

    editingProduct?.let { pid ->
        ProductDialog(repo, pid) { editingProduct = null }
    }
}

// ---------------- حساب الأرباح والمصاريف (كرت تفاعلي) ----------------
@Composable
fun ProfitCalcDialog(repo: Repo, onDismiss: () -> Unit) {
    val d = repo.data
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf("range") } // "range" or "month"
    var startDate by remember { mutableStateOf("") }
    var endDate by remember { mutableStateOf("") }
    var monthStr by remember { mutableStateOf(java.time.LocalDate.now().toString().take(7)) } // yyyy-MM
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    var showMonthPicker by remember { mutableStateOf(false) }

    var showAddFuel by remember { mutableStateOf(false) }
    var showAddOther by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("حساب الأرباح والمصاريف", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onDismiss) { Text("إغلاق") }
                }
                HorizontalDivider()
                LazyColumn(
                    Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { showAddFuel = true }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Filled.Add, null)
                                Spacer(Modifier.width(4.dp))
                                Text("إضافة وقود")
                            }
                            Button(onClick = { showAddOther = true }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Filled.Add, null)
                                Spacer(Modifier.width(4.dp))
                                Text("مصروف آخر")
                            }
                        }
                    }
                    item {
                        Panel {
                            Text("حساب الأرباح لفترة أو شهر", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { mode = "range" },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = if (mode == "range") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Text("بين تاريخين", color = if (mode == "range") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Button(
                                    onClick = { mode = "month" },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = if (mode == "month") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Text("شهر محدد", color = if (mode == "month") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }

                            if (mode == "range") {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.weight(1f)) {
                                        OutlinedTextField(
                                            value = startDate,
                                            placeholder = { Text("اختر التاريخ") },
                                            onValueChange = {},
                                            readOnly = true,
                                            modifier = Modifier.fillMaxWidth(),
                                            label = { Text("من تاريخ") },
                                            trailingIcon = { Icon(Icons.Filled.CalendarMonth, null) }
                                        )
                                        Box(Modifier.matchParentSize().clickable { showStartPicker = true })
                                    }
                                    Box(Modifier.weight(1f)) {
                                        OutlinedTextField(
                                            value = endDate,
                                            placeholder = { Text("اختر التاريخ") },
                                            onValueChange = {},
                                            readOnly = true,
                                            modifier = Modifier.fillMaxWidth(),
                                            label = { Text("إلى تاريخ") },
                                            trailingIcon = { Icon(Icons.Filled.CalendarMonth, null) }
                                        )
                                        Box(Modifier.matchParentSize().clickable { showEndPicker = true })
                                    }
                                }
                            } else {
                                Box(Modifier.fillMaxWidth()) {
                                    OutlinedTextField(
                                        value = formatMonthName(monthStr),
                                        onValueChange = {},
                                        readOnly = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("الشهر المحدد") },
                                        trailingIcon = { Icon(Icons.Filled.CalendarMonth, null) }
                                    )
                                    Box(Modifier.matchParentSize().clickable { showMonthPicker = true })
                                }
                            }
                        }
                    }

                    item {
                        val filteredTrips = d.trips.filter { t ->
                            val datePart = t.ts.take(10)
                            if (mode == "range") {
                                if (startDate.isBlank() || endDate.isBlank()) true else datePart in startDate..endDate
                            } else {
                                datePart.startsWith(monthStr)
                            }
                        }
                        val filteredExpenses = d.diesel.filter { x ->
                            val datePart = x.ts.take(10)
                            if (mode == "range") {
                                if (startDate.isBlank() || endDate.isBlank()) true else datePart in startDate..endDate
                            } else {
                                datePart.startsWith(monthStr)
                            }
                        }

                        val sales = filteredTrips.sumOf { it.qty * it.sell }
                        val cost = filteredTrips.sumOf { it.qty * it.buy }
                        val expenses = filteredExpenses.sumOf { it.amount }
                        val net = sales - cost - expenses

                        Panel {
                            Text("نتيجة الحساب", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            KV("إجمالي المبيعات", fmtc(sales))
                            KV("تكلفة اللوادر", fmtc(cost))
                            KV("مصاريف التشغيل", fmtc(expenses))
                            HorizontalDivider()
                            KV("صافي الأرباح", fmtc(net), if (net < 0) badColor() else goodColor())
                        }
                    }

                    item {
                        Text("سجل المصروفات (${d.diesel.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    if (d.diesel.isEmpty()) {
                        item { Text("لا توجد مصروفات مسجلة", style = MaterialTheme.typography.bodySmall) }
                    } else {
                        items(d.diesel.sortedByDescending { it.ts }, key = { it.id }) { x ->
                            Panel {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(formatTsWithDay(x.ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(fmtc(x.amount), color = badColor(), fontWeight = FontWeight.Bold)
                                }
                                Text(if (x.isDiesel) "وقود / جاز" + (if (x.note.isNotBlank() && x.note != "وقود / جاز") " - ${x.note}" else "") else x.note, style = MaterialTheme.typography.bodyMedium)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    DelBtn { repo.edit { l -> l.copy(diesel = l.diesel.filter { it.id != x.id }) } }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddFuel) {
        AddFuelDialog(repo) { showAddFuel = false }
    }
    if (showAddOther) {
        AddOtherExpenseDialog(repo) { showAddOther = false }
    }
    if (showStartPicker) {
        val st = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = st.selectedDateMillis
                    if (ms != null) {
                        startDate = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showStartPicker = false
                }) { Text("تم") }
            },
            dismissButton = { TextButton(onClick = { showStartPicker = false }) { Text("إلغاء") } }
        ) { DatePicker(state = st) }
    }
    if (showEndPicker) {
        val st = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showEndPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = st.selectedDateMillis
                    if (ms != null) {
                        endDate = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showEndPicker = false
                }) { Text("تم") }
            },
            dismissButton = { TextButton(onClick = { showEndPicker = false }) { Text("إلغاء") } }
        ) { DatePicker(state = st) }
    }
    if (showMonthPicker) {
        MonthPickerDialog(monthStr, onDismiss = { showMonthPicker = false }) { ym ->
            monthStr = ym
            showMonthPicker = false
        }
    }
}

@Composable
fun AddFuelDialog(repo: Repo, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var ts by remember { mutableStateOf(nowStr().replace('T', ' ')) }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة مصروف وقود / جاز", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateTimeField(ts) { ts = it }
                Field("المبلغ", amount, { amount = it }, number = true)
                Field("ملاحظة (اختياري)", note, { note = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = amount.num()
                if (a == null || a <= 0) {
                    toast(ctx, "اكتب المبلغ")
                } else {
                    val n = if (note.isBlank()) "وقود / جاز" else note.trim()
                    repo.edit { l -> l.copy(diesel = l.diesel + Diesel(newId(), normTs(ts), a, 0.0, n, isDiesel = true)) }
                    toast(ctx, "تم حفظ مصروف الوقود")
                    onDismiss()
                }
            }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
fun AddOtherExpenseDialog(repo: Repo, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var ts by remember { mutableStateOf(nowStr().replace('T', ' ')) }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة مصروف آخر", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateTimeField(ts) { ts = it }
                Field("المبلغ", amount, { amount = it }, number = true)
                Field("بيان المصروف (إجباري: صيانة، زيوت، ترحيل...)", note, { note = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = amount.num()
                if (a == null || a <= 0) {
                    toast(ctx, "اكتب المبلغ")
                } else if (note.isBlank()) {
                    toast(ctx, "اكتب بيان المصروف")
                } else {
                    repo.edit { l -> l.copy(diesel = l.diesel + Diesel(newId(), normTs(ts), a, 0.0, note.trim(), isDiesel = false)) }
                    toast(ctx, "تم حفظ المصروف")
                    onDismiss()
                }
            }) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

fun formatMonthName(ym: String): String {
    return try {
        val parts = ym.split("-")
        val y = parts[0]
        val m = parts[1].toInt()
        val mNames = listOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")
        val mName = mNames.getOrNull(m - 1) ?: m.toString()
        "$y - $mName"
    } catch (_: Exception) { ym }
}

@Composable
fun MonthPickerDialog(
    initialYearMonth: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val currentParts = initialYearMonth.split("-")
    var selectedYear by remember { mutableStateOf(currentParts.getOrNull(0)?.toIntOrNull() ?: java.time.LocalDate.now().year) }
    var selectedMonth by remember { mutableStateOf(currentParts.getOrNull(1)?.toIntOrNull() ?: java.time.LocalDate.now().monthValue) }

    val months = listOf(
        "يناير" to 1, "فبراير" to 2, "مارس" to 3, "أبريل" to 4,
        "مايو" to 5, "يونيو" to 6, "يوليو" to 7, "أغسطس" to 8,
        "سبتمبر" to 9, "أكتوبر" to 10, "نوفمبر" to 11, "ديسمبر" to 12
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اختر الشهر والعام", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    IconButton(onClick = { selectedYear-- }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "السابق") }
                    Text("$selectedYear", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { selectedYear++ }) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "التالي") }
                }
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    months.chunked(3).forEach { rowMonths ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowMonths.forEach { (name, mNum) ->
                                val selected = mNum == selectedMonth
                                Button(
                                    onClick = { selectedMonth = mNum },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                ) {
                                    Text(name, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val mFormatted = selectedMonth.toString().padStart(2, '0')
                onConfirm("$selectedYear-$mFormatted")
            }) { Text("تم") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
fun AllExpensesDialog(repo: Repo, onDismiss: () -> Unit) {
    val d = repo.data
    var dateFilter by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }

    val filtered = remember(d.diesel, dateFilter) {
        if (dateFilter.isBlank()) {
            d.diesel.sortedByDescending { it.ts }
        } else {
            d.diesel.filter { it.ts.startsWith(dateFilter) }.sortedByDescending { it.ts }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AppDialogContent {
            Surface(Modifier.fillMaxSize().padding(16.dp), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("جميع المصروفات (${d.diesel.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "إغلاق") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = if (dateFilter.isBlank()) "كل التواريخ" else dateFilter,
                                onValueChange = {},
                                readOnly = true,
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("تصفية حسب التاريخ") },
                                trailingIcon = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (dateFilter.isNotBlank()) {
                                            IconButton(onClick = { dateFilter = "" }) { Icon(Icons.Filled.Clear, "مسح") }
                                        }
                                        Icon(Icons.Filled.CalendarMonth, null)
                                    }
                                }
                            )
                            Box(Modifier.matchParentSize().clickable { showDatePicker = true })
                        }
                        Button(onClick = { showDatePicker = true }) {
                            Text("اختر تاريخ")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("لا توجد مصروفات في هذه الفترة", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxWidth().weight(1f),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filtered, key = { it.id }) { x ->
                                Panel {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(fmtc(x.amount), fontWeight = FontWeight.Bold)
                                        Text(x.ts.replace('T', ' '), style = MaterialTheme.typography.labelMedium)
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        val desc = if (x.liters > 0) {
                                            "${numStr(x.liters)} لتر" + (if (x.note.isNotBlank()) " - ${x.note}" else "")
                                        } else {
                                            x.note.ifBlank { "مصروف آخر" }
                                        }
                                        Text(desc, style = MaterialTheme.typography.bodySmall)
                                        DelBtn { repo.edit { s -> s.copy(diesel = s.diesel.filter { it.id != x.id }) } }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val initMs: Long? = try {
            if (dateFilter.isNotBlank()) java.time.LocalDate.parse(dateFilter).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() else System.currentTimeMillis()
        } catch (_: Exception) { System.currentTimeMillis() }
        val st = rememberDatePickerState(initialSelectedDateMillis = initMs)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = st.selectedDateMillis
                    if (ms != null) {
                        val ld = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                        dateFilter = ld.toString()
                    }
                    showDatePicker = false
                }) { Text("تم") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("إلغاء") } }
        ) { DatePicker(state = st) }
    }
}

@Composable
private fun SettingsGroupTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp)
    )
}

@Composable
private fun AboutCard() {
    val ctx = LocalContext.current
    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
    }
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text("قِلاب", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "الإصدار " + version,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CloudSubCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun CloudChip(text: String, ok: Boolean) {
    val bg = if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
    val fg = if (ok) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
    Surface(shape = CircleShape, color = bg) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = fg
        )
    }
}

@Composable
fun SettingsSection(
    title: String,
    sectionKey: String,
    expandedSection: String,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val expanded = expandedSection == sectionKey
    val cs = MaterialTheme.colorScheme
    val titleColor = if (expanded) cs.primary else cs.onSurface
    val iconColor = if (expanded) cs.primary else cs.onSurfaceVariant

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
      Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .padding(vertical = 16.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (expanded) FontWeight.Bold else FontWeight.Medium,
                color = titleColor
            )
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "طي" else "اسدال",
                tint = iconColor
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
            Spacer(Modifier.height(8.dp))
        }
        HorizontalDivider(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            color = cs.outlineVariant.copy(alpha = 0.55f),
            thickness = 1.dp
        )
      }
    }
}

// ---------------- الإعدادات ----------------
@Composable
fun SettingsScreen(repo: Repo, prefs: Prefs, act: MainActivity, cloud: CloudActions) {
    LaunchedEffect(Unit) { prefs.reloadCloud() }
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<Pending?>(null) }
    var expandedSection by remember { mutableStateOf("appearance") }
    var showProfile by remember { mutableStateOf(false) }
    var telegramPassword by remember { mutableStateOf("") }
    var showTelegramPasswordDialog by remember { mutableStateOf(false) }
    var telegramPasswordForRestore by remember { mutableStateOf(false) }
    var telegramBusy by remember { mutableStateOf(false) }
    val can = act.canBio()
    val scope = rememberCoroutineScope()
    val d = repo.data

    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            scope.launch {
                // قراءة وتحليل ملف النسخة خارج خيط الواجهة (قد يكون كبيراً)
                val p = withContext(Dispatchers.IO) {
                    val text = try {
                        ctx.contentResolver.openInputStream(u)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    } catch (e: Exception) { null }
                    text?.let { repo.parseBackup(it) }
                }
                if (p == null) toast(ctx, "الملف غير صالح") else pending = p
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(16.dp))
        AppHeader("الإعدادات", modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f)) {
            Page(topPadding = 0.dp) {
        item {
            SettingsGroupTitle("الحساب والأمان")
        }
                item {
                    AccountHeader(
                prefs,
                canBio = can,
                onEdit = { showProfile = true },
                onLogout = { AppState.loggedIn = false }
                    )
                }
                item {
                    SettingsSection("الأمان وقفل التطبيق", "security", expandedSection, onToggle = { expandedSection = if (expandedSection == "security") "" else "security" }) {
                        if (can) {
                            SettingsSwitchRow("تسجيل الدخول بالبصمة", prefs.bioLogin) { prefs.updateBioLogin(it) }
                        } else {
                            Text("البصمة غير متاحة على هذا الجهاز.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Text("القفل التلقائي بعد الخروج", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        listOf(0 to "إيقاف", 1 to "بعد دقيقة", 5 to "بعد 5 دقائق", 15 to "بعد 15 دقيقة").forEach { (m, t) ->
                            Radio(t, prefs.autoLockMin == m) { prefs.autoLockMin = m; prefs.saveFeatures() }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        SettingsSwitchRow("إخفاء المبالغ في الشاشات", prefs.hideMoney) { prefs.hideMoney = it; prefs.saveFeatures() }
                    }
                }
        
        
        item {
            SettingsGroupTitle("المظهر والتنقل")
        }
        item {
            SettingsSection("المظهر والخط", "appearance", expandedSection, onToggle = { expandedSection = if (expandedSection == "appearance") "" else "appearance" }) {
                listOf("system" to "حسب النظام", "light" to "فاتح", "dark" to "داكن")
                    .forEach { (k, t) -> Radio(t, prefs.theme == k) { prefs.updateTheme(k) } }
                SettingsSwitchRow(
                    label = "ألوان Material الديناميكية",
                    checked = prefs.materialEnabled
                ) { prefs.updateMaterialColors(it) }
                val darkAppearance = prefs.theme == "dark" ||
                    (prefs.theme == "system" && isSystemInDarkTheme())
                if (darkAppearance) {
                    SettingsSwitchRow(
                        label = "الوضع الداكن AMOLED",
                        checked = prefs.amoledDark
                    ) { prefs.updateAmoledDark(it) }
                }
                if (!(prefs.materialEnabled && Build.VERSION.SDK_INT >= 31)) {
                Text("سمة اللون", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                val accentOptions = listOf(
                    "teal" to Color(0xFF006D78),
                    "blue" to Color(0xFF3566A8),
                    "sage" to Color(0xFF527C70),
                    "slate" to Color(0xFF64748B),
                    "lavender" to Color(0xFF786B9A)
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    accentOptions.forEach { (key, color) ->
                        Box(
                            Modifier.size(38.dp).clip(CircleShape).background(color)
                                .border(2.dp, if (prefs.accent == key) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                                .clickable { prefs.updateAccent(key) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (prefs.accent == key) Text("✓", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                }
                if (Build.VERSION.SDK_INT < 31) {
                    Text("نمط Material الديناميكي يحتاج أندرويد 12 أو أحدث، وفي الأقدم بيستخدم ألوان التطبيق العادية.", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SettingsSwitchRow(
                    label = if (prefs.useCustomFont) "خط التطبيق" else "خط الهاتف",
                    checked = prefs.useCustomFont
                ) {
                    prefs.useCustomFont = it
                    prefs.saveFont()
                    AppFont.load(ctx, it)
                }
                Spacer(Modifier.height(4.dp))
                Text("حجم الخط (${"%.2f".format(prefs.fontScale)}x)", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = prefs.fontScale,
                    onValueChange = { prefs.saveFontScale(it) },
                    valueRange = 0.85f..1.35f,
                    steps = 3
                )
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SettingsSwitchRow("التاريخ: سنة-شهر-يوم", prefs.dateYmd) { prefs.dateYmd = it; prefs.saveFeatures() }
            }
        }

        item {
            SettingsSection("شكل التنقل وعرض البطاقات", "nav", expandedSection, onToggle = { expandedSection = if (expandedSection == "nav") "" else "nav" }) {
                Radio("شريط تنقل قياسي", prefs.navStyle == "bar") { prefs.updateNav("bar") }
                Radio("حبة (شريط عائم)", prefs.navStyle == "pill") { prefs.updateNav("pill") }
                SettingsSwitchRow(
                    label = "عرض وقت المعاملة في البطاقات",
                    checked = prefs.showTimeInCards
                ) {
                    prefs.showTimeInCards = it
                    prefs.saveGeneral()
                }
            }
        }

        item {
            SettingsGroupTitle("النسخ الاحتياطي والاسترجاع")
        }
        item {
            SettingsSection("النسخ السحابي", "backup", expandedSection, onToggle = { expandedSection = if (expandedSection == "backup") "" else "backup" }) {
                val encryptionOn = SecureBackup.hasCachedKey(ctx)
                val destinations = listOfNotNull(
                    if (prefs.cloudLinked) "Google Drive" else null,
                    if (prefs.telegramLinked) "Telegram" else null
                )
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {

                    CloudSubCard("الحالة") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CloudChip(if (encryptionOn) "التشفير مفعّل" else "التشفير غير مفعّل", encryptionOn)
                            Text(
                                if (destinations.isEmpty()) "اربط Google Drive أو Telegram للنسخ السحابي" else "الوجهات: " + destinations.joinToString(" + "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "آخر نسخة: " + (if (prefs.lastBackup.isEmpty()) "لم تُنفَّذ بعد" else prefs.lastBackup),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!SecureBackup.isConfigured(ctx)) {
                            Button(onClick = { cloud.configureBackup() }, enabled = !cloud.busy, modifier = Modifier.fillMaxWidth()) {
                                Text("إعداد كلمة مرور النسخ")
                            }
                        } else if (!encryptionOn) {
                            Text(
                                "استعد مفتاح النسخ بكلمة المرور الأصلية من خيار استعادة Telegram.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    CloudSubCard("النسخ التلقائي") {
                        SwitchRow("نسخ تلقائي يومياً — 9 صباحاً", prefs.autoBackup) { cloud.setAuto(it) }
                    }

                    CloudSubCard("Google Drive") {
                        Text(
                            if (prefs.cloudLinked) "✓ مربوط" else "غير مربوط",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (prefs.cloudLinked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (prefs.cloudStatus.isNotEmpty()) {
                            Text(
                                prefs.cloudStatus.removePrefix("⚠ GOOGLE_REAUTH_REQUIRED: "),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (prefs.cloudStatus.startsWith("⚠")) badColor() else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (prefs.cloudLinked) {
                            Button(onClick = { cloud.backupNow() }, enabled = !cloud.busy, modifier = Modifier.fillMaxWidth()) {
                                Text(if (cloud.busy) "جارٍ النسخ..." else "نسخ الآن")
                            }
                        }
                        OutlinedButton(
                            onClick = { cloud.reauthorizeGoogle() },
                            enabled = !cloud.busy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (cloud.busy) "جارٍ فتح صلاحية Google..."
                                else if (prefs.cloudLinked) "إعادة ربط Google Drive" else "ربط Google Drive"
                            )
                        }
                        if (!prefs.restoreDone) {
                            TextButton(onClick = { cloud.restore() }, enabled = !cloud.busy, modifier = Modifier.fillMaxWidth()) {
                                Text(if (cloud.busy) "جارٍ العمل..." else "استرجاع من Google Drive")
                            }
                        }
                    }

                    CloudSubCard("Telegram") {
                        Text(
                            "نسخة مشفّرة في محادثة البوت — الحد 20 MB.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                if (!prefs.telegramLinked) {
                    Button(
                        enabled = !telegramBusy,
                        onClick = { telegramPasswordForRestore = false; showTelegramPasswordDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("ربط Telegram") }
                } else {
                    Text("✓ Telegram مربوط بالحساب", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                if (showTelegramPasswordDialog) {
                    AlertDialog(
                        onDismissRequest = { if (!telegramBusy) showTelegramPasswordDialog = false },
                        title = { Text(if (telegramPasswordForRestore) "استعادة نسخة Telegram" else "ربط Telegram") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(if (telegramPasswordForRestore) "أدخل كلمة مرور النسخة المشفّرة المحفوظة في Telegram." else "أدخل كلمة مرور النسخ الاحتياطي لربط حسابك.")
                                OutlinedTextField(
                                    value = telegramPassword,
                                    onValueChange = { telegramPassword = it },
                                    label = { Text("كلمة مرور النسخ") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(
                                enabled = !telegramBusy && telegramPassword.length >= 10,
                                onClick = {
                                    telegramBusy = true
                                    scope.launch {
                                        try {
                                            val email = prefs.ownerEmail
                                            val token = withContext(Dispatchers.Default) {
                                                SecureBackup.ensurePassword(ctx, telegramPassword)
                                                SecureBackup.deriveTelegramAuthToken(email, telegramPassword).also {
                                                    SecureBackup.cacheTelegramAuthToken(ctx, email, telegramPassword)
                                                }
                                            }
                                            if (telegramPasswordForRestore) {
                                                showTelegramPasswordDialog = false
                                                prefs.updateTelegramStatus("تم تجهيز كلمة المرور. اضغط استعادة من Telegram.")
                                            } else {
                                                val link = withContext(Dispatchers.IO) {
                                                    TelegramBackup.requestLink(TelegramBackup.WORKER_URL, email, token)
                                                }
                                                telegramPassword = ""
                                                showTelegramPasswordDialog = false
                                                prefs.updateTelegramStatus("افتح بوت Telegram واضغط Start، ثم ارجع واضغط تحقق من الربط.")
                                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                                            }
                                        } catch (e: Exception) {
                                            prefs.updateTelegramStatus("⚠ " + (e.message ?: "تعذر إنشاء رابط الربط"))
                                        } finally {
                                            telegramBusy = false
                                        }
                                    }
                                }
                            ) { Text(if (telegramBusy) "جارٍ التنفيذ..." else if (telegramPasswordForRestore) "تأكيد" else "متابعة") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showTelegramPasswordDialog = false }) { Text("إلغاء") }
                        }
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !telegramBusy && true && (SecureBackup.cachedTelegramAuthToken(ctx, prefs.ownerEmail) != null || telegramPassword.length >= 10),
                        onClick = {
                            telegramBusy = true
                            scope.launch {
                                try {
                                    val email = prefs.ownerEmail
                                    val token = SecureBackup.cachedTelegramAuthToken(ctx, email)
                                        ?: withContext(Dispatchers.Default) {
                                            SecureBackup.cacheTelegramAuthToken(ctx, email, telegramPassword)
                                            SecureBackup.deriveTelegramAuthToken(email, telegramPassword)
                                        }
                                    prefs.updateTelegramStatus("تم تأكيد البوت. انتظر دقيقة أو دقيقتين لمزامنة الربط...")
                                    val linked = withContext(Dispatchers.IO) {
                                        TelegramBackup.waitForLink(TelegramBackup.WORKER_URL, email, token)
                                    }
                                    prefs.updateTelegramLinked(linked)
                                    prefs.updateTelegramStatus(
                                        if (linked) "✓ Telegram مربوط وجاهز للنسخ"
                                        else "تأخر ظهور الربط. انتظر دقيقة أو دقيقتين ثم أعد التحقق."
                                    )
                                } catch (e: Exception) {
                                    prefs.updateTelegramLinked(false)
                                    prefs.updateTelegramStatus("⚠ " + (e.message ?: "فشل التحقق"))
                                } finally {
                                    telegramBusy = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("تحقق من الربط") }

                    Button(
                        enabled = !telegramBusy && prefs.telegramLinked && true,
                        onClick = {
                            telegramBusy = true
                            scope.launch {
                                try {
                                    val token = SecureBackup.cachedTelegramAuthToken(ctx, prefs.ownerEmail)
                                        ?: throw IllegalStateException("أدخل كلمة مرور النسخ أولاً")
                                    val status = withContext(Dispatchers.IO) {
                                        if (repo.data.isEmpty() && TelegramBackup.hasBackup(TelegramBackup.WORKER_URL, prefs.ownerEmail, token)) {
                                            "⚠ تخطّينا النسخ: بيانات الجهاز فاضية وفي نسخة Telegram سابقة"
                                        } else {
                                            val payload = CloudBackup.encryptedPayload(ctx, repo)
                                            if (payload.size > 20_000_000) {
                                                "⚠ حجم النسخة أكبر من 20 MB؛ ما حنرفع نسخة غير قابلة للاستعادة"
                                            } else {
                                                TelegramBackup.upload(TelegramBackup.WORKER_URL, prefs.ownerEmail, token, payload)
                                            }
                                        }
                                    }
                                    prefs.updateTelegramStatus(status)
                                } catch (e: Exception) {
                                    prefs.updateTelegramStatus("⚠ " + (e.message ?: "فشل النسخ"))
                                } finally {
                                    telegramBusy = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("نسخ الآن") }
                }

                    }

                    CloudSubCard("الاسترجاع") {
                if (!SecureBackup.hasCachedKey(ctx)) {
                    TextButton(onClick = { telegramPasswordForRestore = true; showTelegramPasswordDialog = true }) {
                        Text("إدخال كلمة مرور النسخة للاستعادة على هذا الجهاز")
                    }
                }
                OutlinedButton(
                    enabled = !telegramBusy && true &&
                        ((SecureBackup.cachedTelegramAuthToken(ctx, prefs.ownerEmail) != null && SecureBackup.hasCachedKey(ctx)) || telegramPassword.length >= 10),
                    onClick = {
                        telegramBusy = true
                        scope.launch {
                            try {
                                val email = prefs.ownerEmail
                                val token = SecureBackup.cachedTelegramAuthToken(ctx, email)
                                    ?: withContext(Dispatchers.Default) {
                                        SecureBackup.cacheTelegramAuthToken(ctx, email, telegramPassword)
                                        SecureBackup.deriveTelegramAuthToken(email, telegramPassword)
                                    }
                                val encrypted = withContext(Dispatchers.IO) {
                                    TelegramBackup.download(TelegramBackup.WORKER_URL, email, token)
                                }
                                val compressed = withContext(Dispatchers.Default) {
                                    if (SecureBackup.canDecryptWithCachedKey(ctx, encrypted)) SecureBackup.decrypt(ctx, encrypted)
                                    else SecureBackup.decrypt(ctx, encrypted, telegramPassword)
                                }
                                val parsed = withContext(Dispatchers.IO) {
                                    repo.parseBackup(CloudBackup.gunzip(compressed))
                                }
                                if (parsed == null) throw IllegalStateException("النسخة غير صالحة")
                                pending = parsed
                                prefs.updateTelegramStatus("تم تنزيل النسخة؛ راجع تفاصيلها وأكد الاستعادة.")
                            } catch (e: Exception) {
                                prefs.updateTelegramStatus("⚠ " + (e.message ?: "تعذر استعادة نسخة Telegram"))
                            } finally {
                                telegramBusy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (telegramBusy) "جارٍ تنفيذ العملية..." else "استعادة من Telegram") }

                if (prefs.telegramStatus.isNotEmpty()) {
                    Text(prefs.telegramStatus, style = MaterialTheme.typography.bodySmall, color = if (prefs.telegramStatus.startsWith("⚠")) badColor() else MaterialTheme.colorScheme.onSurfaceVariant)
                }

                    }
                }
            }
        }
        item {
            SettingsSection("النسخ الاحتياطي المحلي", "local", expandedSection, onToggle = { expandedSection = if (expandedSection == "local") "" else "local" }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    var savingBackup by remember { mutableStateOf(false) }
                    Button(enabled = !savingBackup, onClick = {
                        if (savingBackup) return@Button
                        savingBackup = true
                        scope.launch {
                            // قراءة الصور وضغطها في الخلفية (كانت تسبب تجمد/ANR مع الصور)
                            val ok = withContext(Dispatchers.IO) { LocalBackup.save(ctx, repo, prefs, false) }
                            if (ok) prefs.markBackup()
                            savingBackup = false
                            toast(ctx, if (ok) "تم حفظ النسخة في مجلد Downloads" else "فشل الحفظ")
                        }
                    }, modifier = Modifier.weight(1f)) { Text(if (savingBackup) "جارٍ النسخ..." else "عمل نسخة") }
                    OutlinedButton(onClick = {
                        openDoc.launch(arrayOf("*/*"))
                    }, modifier = Modifier.weight(1f)) { Text("استعادة") }
                }
                Text("آخر نسخة محلية: " + (if (prefs.lastBackup.isEmpty()) "لا توجد" else prefs.lastBackup), style = MaterialTheme.typography.bodySmall)
            }
        }

        item {
            SettingsGroupTitle("الكشوف والتقارير")
        }
        item {
            SettingsSection("تنسيق كشف الحساب (PDF)", "pdf", expandedSection, onToggle = { expandedSection = if (expandedSection == "pdf") "" else "pdf" }) {
                Field("ملاحظة أسفل الكشف", prefs.stFooter, { prefs.stFooter = it; prefs.saveStatement() })
                Field("العملة (مثلا ج.س)", prefs.stCurrency, { prefs.stCurrency = it; prefs.saveStatement(); updateMoneyCurrency(it) })
                Field(
                    "رمز الدولة لأرقام الواتساب (مثلا 249)", prefs.countryCode,
                    { prefs.countryCode = it.filter { c -> c.isDigit() }; prefs.saveStatement() }, phone = true
                )
                OutlinedButton(
                    onClick = {
                        val l = d.loaders.firstOrNull()
                        val c = d.customers.firstOrNull()
                        val target: Pair<String, String>? =
                            if (l != null) "loader" to l.id else if (c != null) "customer" to c.id else null
                        if (target == null) {
                            toast(ctx, "ضيف لودر أو زبون أول")
                        } else {
                            val ledger = repo.data
                            scope.launch {
                                val f = try {
                                    withContext(Dispatchers.IO) { StatementPdf.build(ctx, repo, ledger, prefs, target.first, target.second) }
                                } catch (e: Exception) { null }
                                if (f == null) toast(ctx, "ما قدرت أجهز المعاينة") else PdfShare.open(ctx, f)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.PictureAsPdf, null)
                    Spacer(Modifier.width(6.dp))
                    Text("معاينة الكشف")
                }
                OutlinedButton(
                    onClick = {
                        if (exportFullCsv(repo)) toast(ctx, "تم الحفظ في Downloads") else toast(ctx, "فشل التصدير")
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Download, null)
                    Spacer(Modifier.width(6.dp))
                    Text("تصدير الدفتر (Excel)")
                }
                SettingsSwitchRow("الكشف يبدأ من أول الشهر", prefs.defaultThisMonth) { prefs.defaultThisMonth = it; prefs.saveFeatures() }
                Field("نص رسالة التذكير (يدعم {name} و{amount})", prefs.reminderTemplate, { prefs.reminderTemplate = it; prefs.saveFeatures() })
            }
        }

        item {
            SettingsGroupTitle("الإشعارات والتذكير")
        }
        item {
            SettingsSection("التذكيرات", "reminders", expandedSection, onToggle = { expandedSection = if (expandedSection == "reminders") "" else "reminders" }) {
                Text("مستحقات متأخرة", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                listOf(0 to "إيقاف", 7 to "7 أيام", 15 to "15 يوماً", 30 to "30 يوماً").forEach { (n, t) ->
                    Radio(t, prefs.overdueDays == n) {
                        prefs.overdueDays = n
                        prefs.saveFeatures()
                        if (n > 0) requestNotifyPermission(act)
                        ReminderScheduler.refresh(ctx, prefs)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SettingsSwitchRow("تذكير أسبوعي بعمل نسخة احتياطية", prefs.backupReminder) {
                    prefs.backupReminder = it
                    prefs.saveFeatures()
                    if (it) requestNotifyPermission(act)
                    ReminderScheduler.refresh(ctx, prefs)
                }
                SettingsSwitchRow("تذكير بالطلبات غير المكتملة", prefs.unfinishedReminder) {
                    prefs.unfinishedReminder = it
                    prefs.saveFeatures()
                    if (it) requestNotifyPermission(act)
                    ReminderScheduler.refresh(ctx, prefs)
                }
            }
        }
        item {
            SettingsGroupTitle("التطبيق")
        }
        item {
            UpdateSettingsCard()
        }
        item {
            AboutCard()
        }
            }
        }
    }
    pending?.let { p ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("تم قراءة النسخة") },
            text = {
                Text(
                    "${p.ledger.trips.size} شحنة، ${p.ledger.loaders.size} لودر، ${p.ledger.customers.size} زبون، " +
                        "${p.ledger.products.size} صنف، ${p.ledger.diesel.size} سجل جاز، ${p.images.size} صورة\n" +
                        "الاستعادة بتستبدل كل البيانات الحالية."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        // كتابة الصور والبيانات في الخلفية ثم إغلاق الحوار
                        withContext(Dispatchers.IO) { repo.restore(p) }
                        pending = null
                        toast(ctx, "تمت الاستعادة")
                    }
                }) { Text("تأكيد الاستعادة") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("إلغاء") } }
        )
    }

    if (showProfile) {
        EditProfileDialog(prefs) { showProfile = false }
    }
}


/** Check GitHub Releases and manage a persistent in-app APK download. */
@Composable
fun UpdateSettingsCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var update by remember {
        mutableStateOf(AppUpdater.cachedUpdate(ctx)?.takeUnless { AppUpdater.isDeferred(ctx, it.version) })
    }
    var message by remember { mutableStateOf("تحقق من وجود إصدار جديد") }
    var error by remember { mutableStateOf(false) }
    var downloadState by remember { mutableStateOf<WorkInfo.State?>(null) }
    var downloadedBytes by remember { mutableStateOf(0L) }
    var totalBytes by remember { mutableStateOf(-1L) }
    var downloadedFilePath by remember { mutableStateOf<String?>(null) }
    var pendingUpdate by remember { mutableStateOf<AppUpdate?>(null) }
    val currentVersion = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.2" }
        catch (_: Exception) { "1.2" }
    }

    fun checkUpdate() {
        if (checking) return
        checking = true
        error = false
        message = "جارٍ البحث عن تحديثات..."
        scope.launch {
            try {
                AppUpdater.clearDeferred(ctx)
                val latest = AppUpdater.check(ctx)
                AppUpdater.cacheUpdate(ctx, latest)
                update = latest
                message = if (latest == null) "التطبيق محدّث — الإصدار $currentVersion" else "يتوفر إصدار جديد: ${latest.version}"
            } catch (e: Exception) {
                update = null
                error = true
                message = e.message ?: "تعذر فحص التحديثات"
            } finally {
                checking = false
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val selected = pendingUpdate
        pendingUpdate = null
        if (granted && selected != null) {
            AppUpdater.download(ctx, selected)
            downloadState = WorkInfo.State.ENQUEUED
            downloadedBytes = 0L
            totalBytes = -1L
            downloadedFilePath = null
            error = false
            message = "بدأ تنزيل التحديث في الخلفية"
        } else if (!granted) {
            error = true
            message = "لازم تسمح بإشعارات قلاب عشان يظهر إشعار التنزيل ومتابعته"
        }
    }

    fun beginDownload(selected: AppUpdate) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            pendingUpdate = selected
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            AppUpdater.download(ctx, selected)
            downloadState = WorkInfo.State.ENQUEUED
            downloadedBytes = 0L
            totalBytes = -1L
            downloadedFilePath = null
            error = false
            message = "بدأ تنزيل التحديث في الخلفية"
        }
    }

    fun restartDownload() {
        downloadState = null
        downloadedFilePath = null
        downloadedBytes = 0L
        totalBytes = -1L
        error = false
        message = "جارٍ البدء من جديد..."
        scope.launch {
            try {
                AppUpdater.reset(ctx)
                val latest = AppUpdater.check(ctx)
                AppUpdater.cacheUpdate(ctx, latest)
                update = latest
                if (latest != null) beginDownload(latest)
                else message = "التطبيق محدّث — الإصدار $currentVersion"
            } catch (e: Exception) {
                error = true
                message = e.message ?: "تعذر فحص التحديثات"
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val pendingUpdate = update
            if (pendingUpdate != null && AppUpdater.isDeferred(ctx, pendingUpdate.version)) {
                update = null
            }
            val info = withContext(Dispatchers.IO) {
                WorkManager.getInstance(ctx)
                    .getWorkInfosForUniqueWork(AppUpdateWorker.WORK_NAME)
                    .get()
                    .firstOrNull()
            }
            if (info == null && downloadState == WorkInfo.State.SUCCEEDED) {
                downloadState = null
                downloadedFilePath = null
                downloadedBytes = 0L
                totalBytes = -1L
                update = AppUpdater.cachedUpdate(ctx)?.takeUnless { AppUpdater.isDeferred(ctx, it.version) }
                message = "تم تثبيت التحديث بنجاح — يمكنك مراجعة التحديثات"
                error = false
            }
            if (info != null) {
                downloadState = info.state
                downloadedBytes = info.progress.getLong(AppUpdateWorker.KEY_DOWNLOADED, 0L)
                totalBytes = info.progress.getLong(AppUpdateWorker.KEY_TOTAL, -1L)
                when (info.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                        message = "التنزيل محفوظ وسيستأنف تلقائياً عند توفر الاتصال"
                    WorkInfo.State.RUNNING ->
                        message = "جارٍ تنزيل التحديث في الخلفية"
                    WorkInfo.State.SUCCEEDED -> {
                        downloadedFilePath = info.outputData.getString(AppUpdateWorker.KEY_FILE_PATH)
                        downloadedBytes = info.outputData.getLong(AppUpdateWorker.KEY_DOWNLOADED, downloadedBytes)
                        totalBytes = info.outputData.getLong(AppUpdateWorker.KEY_TOTAL, totalBytes)
                        message = "اكتمل التنزيل وتم التحقق من ملف التحديث"
                        error = downloadedFilePath.isNullOrBlank()
                    }
                    WorkInfo.State.FAILED -> {
                        message = info.outputData.getString(AppUpdateWorker.KEY_ERROR) ?: "فشل تنزيل التحديث"
                        error = true
                    }
                    WorkInfo.State.CANCELLED -> {
                        message = "تم إلغاء تنزيل التحديث"
                        error = true
                    }
                    else -> Unit
                }
            }
            delay(500)
        }
    }

    val activeDownload = downloadState == WorkInfo.State.ENQUEUED ||
        downloadState == WorkInfo.State.RUNNING ||
        downloadState == WorkInfo.State.BLOCKED
    val downloadPercent = if (totalBytes > 0L) {
        ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
    } else 0

    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("تحديث التطبيق", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("الإصدار الحالي: $currentVersion", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(message, style = MaterialTheme.typography.bodySmall,
                    color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Filled.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }

        if (activeDownload) {
            Text("جارٍ تنزيل التحديث...", style = MaterialTheme.typography.labelMedium)
            if (totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { downloadPercent / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "$downloadPercent%  •  ${android.text.format.Formatter.formatFileSize(ctx, downloadedBytes)} من ${android.text.format.Formatter.formatFileSize(ctx, totalBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    android.text.format.Formatter.formatFileSize(ctx, downloadedBytes) + " تم تنزيله",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (downloadState == WorkInfo.State.SUCCEEDED && !downloadedFilePath.isNullOrBlank()) {
            Text("اكتمل التنزيل", style = MaterialTheme.typography.labelMedium)
            Button(
                onClick = {
                    if (!AppUpdater.canInstallPackages(ctx)) {
                        AppUpdater.openInstallPermission(ctx)
                        toast(ctx, "اسمح لقلاب بتثبيت التطبيقات، وبعدها ارجع واضغط تثبيت التحديث")
                    } else {
                        try {
                            downloadedFilePath?.let { AppUpdater.installDownloaded(ctx, it) }
                        } catch (e: Exception) {
                            toast(ctx, "تعذر فتح ملف التحديث: ${e.message}")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.SystemUpdate, null)
                Spacer(Modifier.width(8.dp))
                Text("تثبيت التحديث")
            }
        } else if (downloadState == WorkInfo.State.FAILED || downloadState == WorkInfo.State.CANCELLED) {
            OutlinedButton(
                onClick = { restartDownload() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("حذف الملف والتنزيل من جديد") }
        } else if (update?.let { !AppUpdater.isDeferred(ctx, it.version) } == true) {
            Text("الجديد في الإصدار ${update?.version.orEmpty()}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                update?.notes.orEmpty().ifBlank { "تحسينات وإصلاحات عامة." }.take(1000),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { update?.let { beginDownload(it) } },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Download, null)
                    Spacer(Modifier.width(6.dp))
                    Text("التحديث")
                }
                OutlinedButton(
                    onClick = {
                        val version = update?.version.orEmpty()
                        AppUpdater.deferUpdate(ctx, version)
                        update = null
                        message = "تم تأجيل تحديث الإصدار $version"
                        error = false
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("تأجيل") }
            }
        } else {
            OutlinedButton(onClick = { checkUpdate() }, enabled = !checking, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Refresh, null)
                Spacer(Modifier.width(8.dp))
                Text(if (checking) "جارٍ الفحص..." else "فحص التحديثات")
            }
        }
    }
}

/** بطاقة الحساب أعلى صفحة الإعدادات: الاسم والبريد وأزرار التعديل/الخروج + الدخول بالبصمة */
@Composable
fun AccountHeader(prefs: Prefs, canBio: Boolean, onEdit: () -> Unit, onLogout: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Panel {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(cs.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Person, null, tint = cs.onPrimaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (prefs.ownerName.isBlank()) "صاحب الشاحنة" else prefs.ownerName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                TextLatin(
                    prefs.ownerEmail,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onEdit, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Edit, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("تعديل البيانات")
            }
            OutlinedButton(onClick = onLogout, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Logout, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("خروج")
            }
        }
    }
}

/** تعديل الاسم والبريد و(اختياري) رمز الدخول */
@Composable
fun EditProfileDialog(prefs: Prefs, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(prefs.ownerName) }
    var email by remember { mutableStateOf(englishDigits(prefs.ownerEmail)) }
    var changeCode by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعديل البيانات الشخصية") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("اسم صاحب الشاحنة", name, { name = it })
                Field("البريد الإلكتروني", email, { email = it }, email = true)
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                TextButton(onClick = { changeCode = !changeCode }) {
                    Text(if (changeCode) "إلغاء تغيير رمز الدخول" else "تغيير رمز الدخول")
                }
                if (changeCode) {
                    PinField("رمز الدخول الجديد (4 إلى 6 أرقام)", code) { code = it }
                    PinField("تأكيد رمز الدخول الجديد", confirm) { confirm = it }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                if (busy) return@TextButton
                when {
                    name.isBlank() -> toast(ctx, "اكتب اسم صاحب الشاحنة")
                    !validEmail(email) -> toast(ctx, "البريد الإلكتروني غير صحيح")
                    changeCode && !Regex("\\d{4,6}").matches(code) -> toast(ctx, "رمز الدخول من 4 إلى 6 أرقام")
                    changeCode && code != confirm -> toast(ctx, "الرمزين ما متطابقين")
                    else -> {
                        busy = true
                        scope.launch {
                            prefs.updateProfile(name, email)
                            if (changeCode) prefs.setCodeAsync(code)
                            busy = false
                            toast(ctx, "تم حفظ البيانات")
                            onDismiss()
                        }
                    }
                }
            }) { Text(if (busy) "جارٍ الحفظ..." else "حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

// ---------------- المصروفات ----------------
@Composable
fun ProfitCalcCard(repo: Repo) {
    val d = repo.data
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf("range") } // "range" or "month"
    var startDate by remember { mutableStateOf("") }
    var endDate by remember { mutableStateOf("") }
    var monthStr by remember { mutableStateOf(java.time.LocalDate.now().toString().take(7)) } // yyyy-MM
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    var showMonthPicker by remember { mutableStateOf(false) }

    var calcResult by remember { mutableStateOf<Triple<Double, Double, Double>?>(null) }
    var showResultDialog by remember { mutableStateOf(false) }

    Panel {
        Text("حساب الأرباح لفترة أو شهر", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { mode = "range" },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = if (mode == "range") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Text("بين تاريخين", color = if (mode == "range") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(
                onClick = { mode = "month" },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = if (mode == "month") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Text("شهر محدد", color = if (mode == "month") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (mode == "range") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = startDate,
                        placeholder = { Text("اختر التاريخ") },
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("من تاريخ") },
                        trailingIcon = { Icon(Icons.Filled.CalendarMonth, null) }
                    )
                    Box(Modifier.matchParentSize().clickable { showStartPicker = true })
                }
                Box(Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = endDate,
                        placeholder = { Text("اختر التاريخ") },
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("إلى تاريخ") },
                        trailingIcon = { Icon(Icons.Filled.CalendarMonth, null) }
                    )
                    Box(Modifier.matchParentSize().clickable { showEndPicker = true })
                }
            }
        } else {
            Box(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = formatMonthName(monthStr),
                    onValueChange = {},
                    readOnly = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("الشهر المحدد") },
                    trailingIcon = { Icon(Icons.Filled.CalendarMonth, null) }
                )
                Box(Modifier.matchParentSize().clickable { showMonthPicker = true })
            }
        }

        Button(
            onClick = {
                if (mode == "range" && (startDate.isBlank() || endDate.isBlank())) {
                    toast(ctx, "الرجاء اختيار تاريخ البداية وتاريخ النهاية أولاً")
                    return@Button
                }
                val filteredTrips = d.trips.filter { t ->
                    val datePart = t.ts.take(10)
                    if (mode == "range") {
                        datePart in startDate..endDate
                    } else {
                        datePart.startsWith(monthStr)
                    }
                }
                val filteredExpenses = d.diesel.filter { x ->
                    val datePart = x.ts.take(10)
                    if (mode == "range") {
                        datePart in startDate..endDate
                    } else {
                        datePart.startsWith(monthStr)
                    }
                }

                val sales = filteredTrips.sumOf { it.qty * it.sell }
                val cost = filteredTrips.sumOf { it.qty * it.buy }
                val expenses = filteredExpenses.sumOf { it.amount }
                calcResult = Triple(sales, cost, expenses)
                showResultDialog = true
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.Calculate, null)
            Spacer(Modifier.width(6.dp))
            Text("احسب الأرباح")
        }
    }

    val calcRes = calcResult
    if (showResultDialog && calcRes != null) {
        val (sales, cost, expenses) = calcRes
        val net = sales - cost - expenses
        AlertDialog(
            onDismissRequest = { showResultDialog = false },
            title = { Text("نتيجة حساب الأرباح") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الفترة: " + if (mode == "range") "$startDate إلى $endDate" else "الشهر: ${formatMonthName(monthStr)}")
                    HorizontalDivider()
                    KV("إجمالي المبيعات", fmtc(sales))
                    KV("تكلفة اللوادر", fmtc(cost))
                    KV("مصاريف التشغيل", fmtc(expenses))
                    HorizontalDivider()
                    KV("صافي الأرباح", fmtc(net), if (net < 0) badColor() else goodColor())
                }
            },
            confirmButton = {
                TextButton(onClick = { showResultDialog = false }) { Text("إغلاق") }
            }
        )
    }

    if (showStartPicker) {
        val st = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = st.selectedDateMillis
                    if (ms != null) {
                        startDate = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showStartPicker = false
                }) { Text("تم") }
            },
            dismissButton = { TextButton(onClick = { showStartPicker = false }) { Text("إلغاء") } }
        ) { DatePicker(state = st) }
    }

    if (showEndPicker) {
        val st = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showEndPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = st.selectedDateMillis
                    if (ms != null) {
                        endDate = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showEndPicker = false
                }) { Text("تم") }
            },
            dismissButton = { TextButton(onClick = { showEndPicker = false }) { Text("إلغاء") } }
        ) { DatePicker(state = st) }
    }

    if (showMonthPicker) {
        MonthPickerDialog(monthStr, onDismiss = { showMonthPicker = false }) { ym ->
            monthStr = ym
            showMonthPicker = false
        }
    }
}

@Composable
fun DieselScreen(repo: Repo, onSettingsClick: () -> Unit = {}) {
    val d = repo.data
    var showAddFuel by remember { mutableStateOf(false) }
    var showAddOther by remember { mutableStateOf(false) }

    val totalFuel = remember(d.diesel) { d.diesel.filter { it.isDiesel }.sumOf { it.amount } }
    val totalOther = remember(d.diesel) { d.diesel.filter { !it.isDiesel }.sumOf { it.amount } }

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(16.dp))
        AppHeader("المصروفات", onSettingsClick, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f)) {
            Page(topPadding = 0.dp) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(
                    modifier = Modifier.weight(1f).clickable { showAddFuel = true },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("إجمالي الوقود", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Icon(Icons.Filled.AddCircle, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(fmtc(totalFuel), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = badColor())
                        Text("+ إدخال وقود / جاز", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                Card(
                    modifier = Modifier.weight(1f).clickable { showAddOther = true },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("مصروفات أخرى", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Icon(Icons.Filled.AddCircle, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(fmtc(totalOther), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = badColor())
                        Text("+ إدخال مصروف آخر", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    ProfitCalcCard(repo)
                }
            }
        }
    }
    if (showAddFuel) {
        AddFuelDialog(repo) { showAddFuel = false }
    }
    if (showAddOther) {
        AddOtherExpenseDialog(repo) { showAddOther = false }
    }
}

@Composable
fun SettingsDialog(repo: Repo, prefs: Prefs, act: MainActivity, cloud: CloudActions, onDismiss: () -> Unit) {
    AppDialog(onDismiss = onDismiss, fillMax = true) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
            ) {
                Text("الإعدادات", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = onDismiss) { Text("إغلاق") }
            }
            HorizontalDivider()
            Box(Modifier.weight(1f)) {
                SettingsScreen(repo, prefs, act, cloud)
            }
        }
    }
}

@Composable
fun TrashDialog(repo: Repo, prefs: Prefs, onDismiss: () -> Unit) {
    val d = repo.data
    var seg by remember { mutableStateOf(0) } // 0 = الشحنـات , 1 = المصروفـات
    val cs = MaterialTheme.colorScheme

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AppDialogContent {
            Surface(Modifier.fillMaxSize().padding(16.dp), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("المحذوفات", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "إغلاق") }
                    }
                    Spacer(Modifier.height(8.dp))

                    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = cs.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            val titles = listOf("الشحنـات  (${d.deletedTrips.size})", "المصروفـات (${d.deletedDiesel.size})")
                            val icons = listOf(Icons.Filled.LocalShipping, Icons.Filled.Receipt)
                            titles.forEachIndexed { i, t ->
                                val on = i == seg
                                TextButton(
                                    onClick = { seg = i },
                                    colors = ButtonDefaults.textButtonColors(contentColor = if (on) cs.primary else cs.onSurfaceVariant)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(icons[i], null, modifier = Modifier.size(18.dp))
                                        Text(t, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("المعاملات المحذوفة مسجلة هنا للاطلاع و المراجعة فقط.", style = MaterialTheme.typography.bodySmall, color = badColor())
                    Spacer(Modifier.height(8.dp))

                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        if (seg == 0) {
                            if (d.deletedTrips.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("لا يوجد شحنات محذوفة", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                LazyColumn(
                                    Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(bottom = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(d.deletedTrips, key = { it.id }) { t ->
                                        val tripNum = d.tripNumber(t)
                                        Panel {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text("${d.productName(t.product)} × ${numStr(t.qty)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                                }
                                                if (tripNum > 0) {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = MaterialTheme.colorScheme.errorContainer
                                                    ) {
                                                        Text(
                                                            text = "شحنة محذوفة #$tripNum",
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onErrorContainer
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text("من: ${d.loaderName(t.loader)}  ←  إلى: ${d.customerName(t.customer)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(Modifier.height(6.dp))
                                            Column {
                                                Text("شراء ${fmtc(t.qty * t.buy)}    بيع ${fmtc(t.qty * t.sell)}", style = MaterialTheme.typography.bodySmall)
                                                Text(formatTsWithDay(t.ts, prefs.showTimeInCards), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            if (d.deletedDiesel.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("لا يوجد مصروفات محذوفة", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                LazyColumn(
                                    Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(bottom = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(d.deletedDiesel, key = { it.id }) { x ->
                                        Panel {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(fmtc(x.amount), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, color = badColor())
                                                Text(formatTsWithDay(x.ts, prefs.showTimeInCards), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            val desc = if (x.isDiesel) "وقود / جاز" + (if (x.note.isNotBlank() && x.note != "وقود / جاز") " - ${x.note}" else "") else x.note
                                            Text(desc, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Shows a deferred, dismissible update prompt after the startup release check. */
@Composable
fun UpdatePrompt() {
    val ctx = LocalContext.current
    var update by remember {
        mutableStateOf(AppUpdater.cachedUpdate(ctx)?.takeUnless { AppUpdater.isDeferred(ctx, it.version) })
    }
    var pendingUpdate by remember { mutableStateOf<AppUpdate?>(null) }
    var permissionRequestedForPath by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            val info = withContext(Dispatchers.IO) {
                WorkManager.getInstance(ctx).getWorkInfosForUniqueWork(AppUpdateWorker.WORK_NAME).get().firstOrNull()
            }
            if (info?.state == WorkInfo.State.SUCCEEDED) {
                val path = info.outputData.getString(AppUpdateWorker.KEY_FILE_PATH).orEmpty()
                val attemptedPath = ctx.getSharedPreferences("qalab_update_install", android.content.Context.MODE_PRIVATE)
                    .getString("attempted_path", null)
                if (path.isNotBlank() && path != permissionRequestedForPath && path != attemptedPath) {
                    if (AppUpdater.canInstallPackages(ctx)) {
                        permissionRequestedForPath = path
                        ctx.getSharedPreferences("qalab_update_install", android.content.Context.MODE_PRIVATE)
                            .edit().putString("attempted_path", path).apply()
                        AppUpdater.installDownloaded(ctx, path)
                    } else {
                        permissionRequestedForPath = path
                        toast(ctx, "اكتمل التنزيل. اسمح لقلاب بتثبيت التطبيقات، وبعد الرجوع حتفتح نافذة التثبيت تلقائياً.")
                        AppUpdater.openInstallPermission(ctx)
                    }
                }
            }
            delay(700)
        }
    }

    LaunchedEffect(Unit) {
        try {
            val latest = AppUpdater.check(ctx)
            AppUpdater.cacheUpdate(ctx, latest)
            update = latest?.takeUnless { AppUpdater.isDeferred(ctx, it.version) }
        } catch (_: Exception) {
            // Keep the last cached update available when the startup check fails.
            update = AppUpdater.cachedUpdate(ctx)?.takeUnless { AppUpdater.isDeferred(ctx, it.version) }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val selected = pendingUpdate
        pendingUpdate = null
        if (granted && selected != null) {
            AppUpdater.download(ctx, selected)
            update = null
            toast(ctx, "بدأ تنزيل التحديث في الخلفية")
        } else if (!granted) {
            toast(ctx, "اسمح بإشعارات قلاب عشان تتابع تنزيل التحديث")
        }
    }

    fun startDownload(selected: AppUpdate) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            pendingUpdate = selected
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            AppUpdater.download(ctx, selected)
            update = null
            toast(ctx, "بدأ تنزيل التحديث في الخلفية")
        }
    }

    val cachePrefs = remember {
        ctx.applicationContext.getSharedPreferences("qalab_update_cache", android.content.Context.MODE_PRIVATE)
    }
    DisposableEffect(cachePrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "latest_update" || key == AppUpdater.CACHE_CHECKED_AT) {
                update = AppUpdater.cachedUpdate(ctx)?.takeUnless { AppUpdater.isDeferred(ctx, it.version) }
            }
        }
        cachePrefs.registerOnSharedPreferenceChangeListener(listener)
        update = AppUpdater.cachedUpdate(ctx)?.takeUnless { AppUpdater.isDeferred(ctx, it.version) }
        onDispose { cachePrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val selected = update ?: return
    AlertDialog(
        onDismissRequest = {
            AppUpdater.deferUpdate(ctx, selected.version)
            update = null
        },
        icon = {
            Icon(Icons.Filled.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        title = {
            Text("تحديث جديد متاح")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الإصدار ${selected.version}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("الجديد في التحديث", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(
                    selected.notes.ifBlank { "تحسينات وإصلاحات عامة." }.take(1200),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = { startDownload(selected) }) {
                Icon(Icons.Filled.Download, null)
                Spacer(Modifier.width(6.dp))
                Text("التحديث")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    AppUpdater.deferUpdate(ctx, selected.version)
                    update = null
                }
            ) { Text("تأجيل") }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    )
}
