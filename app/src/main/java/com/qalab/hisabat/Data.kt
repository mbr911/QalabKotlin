package com.qalab.hisabat

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class Loader(val id: String, val name: String, val phone: String = "")
data class Customer(val id: String, val name: String, val phone: String)
data class Product(val id: String, val name: String, val buy: Double, val sell: Double)
data class Trip(
    val id: String, val ts: String, val loader: String, val customer: String,
    val product: String, val qty: Double, val buy: Double, val sell: Double,
    val restored: Boolean = false
)
data class Order(
    val id: String, val ts: String, val loader: String, val customer: String,
    val product: String, val qty: Double, val buy: Double, val sell: Double,
    val note: String = ""
)
data class Pay(
    val id: String, val ts: String, val type: String, val who: String,
    val amount: Double, val img: String?, val note: String = ""
)
data class Diesel(
    val id: String,
    val ts: String,
    val amount: Double,
    val liters: Double = 0.0,
    val note: String = "",
    val isDiesel: Boolean = true
)

data class Adjustment(
    val id: String,
    val ts: String,
    val type: String,
    val who: String,
    val amount: Double,
    val isDebit: Boolean,
    val note: String = "",
    val img: String? = null
)

data class Ledger(
    val loaders: List<Loader> = emptyList(),
    val customers: List<Customer> = emptyList(),
    val products: List<Product> = emptyList(),
    val trips: List<Trip> = emptyList(),
    val orders: List<Order> = emptyList(),
    val pays: List<Pay> = emptyList(),
    val diesel: List<Diesel> = emptyList(),
    val adjustments: List<Adjustment> = emptyList(),
    val deletedTrips: List<Trip> = emptyList(),
    val deletedDiesel: List<Diesel> = emptyList(),
    val deletedOrders: List<Order> = emptyList()
) {
    @Volatile
    @Transient
    private var tripNoCache: Map<String, Int>? = null

    /** خريطة رقم الشحنة محسوبة مرة واحدة بدل فرز كل الشحنات لكل بطاقة */
    fun tripNumbers(): Map<String, Int> {
        tripNoCache?.let { return it }
        val sorted = (trips + deletedTrips).distinctBy { it.id }.sortedBy { it.ts }
        val m = HashMap<String, Int>(sorted.size * 2)
        sorted.forEachIndexed { i, tr -> m[tr.id] = i + 1 }
        tripNoCache = m
        return m
    }
}

data class Line(
    val ts: String, val text: String, val debit: Double, val credit: Double,
    val balance: Double, val payId: String?, val img: String?, val tripId: String? = null, val adjId: String? = null
)

class Pending(val ledger: Ledger, val images: Map<String, ByteArray>)

object AppState {
    var loggedIn by mutableStateOf(false)
}

fun toast(ctx: Context, s: String) = Toast.makeText(ctx, ar(s), Toast.LENGTH_SHORT).show()
fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(10)
fun nowStr(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).format(Date())
fun fmtFull(n: Double): String = String.format(Locale.US, "%,.0f", n)

fun fmt(n: Double): String {
    val absVal = Math.abs(n)
    val sign = if (n < 0) "-" else ""
    return when {
        absVal >= 1_000_000_000 -> {
            val v = absVal / 1_000_000_000.0
            val s = if (v % 1.0 == 0.0 || (v * 10) % 1.0 == 0.0) String.format(Locale.US, "%.1f", v).removeSuffix(".0") else String.format(Locale.US, "%.2f", v)
            sign + s + " مليار"
        }
        absVal >= 1_000_000 -> {
            val v = absVal / 1_000_000.0
            val s = if (v % 1.0 == 0.0 || (v * 10) % 1.0 == 0.0) String.format(Locale.US, "%.1f", v).removeSuffix(".0") else String.format(Locale.US, "%.2f", v)
            sign + s + " مليون"
        }
        absVal >= 1_000 -> {
            val v = absVal / 1_000.0
            val s = if (v % 1.0 == 0.0 || (v * 10) % 1.0 == 0.0) String.format(Locale.US, "%.1f", v).removeSuffix(".0") else String.format(Locale.US, "%.2f", v)
            sign + s + " ألف"
        }
        else -> {
            val r = Math.round(n * 100) / 100.0
            if (r % 1.0 == 0.0) String.format(Locale.US, "%,.0f", r)
            else String.format(Locale.US, "%,.2f", r).trimEnd('0')
        }
    }
}

/** العملة المختارة في الإعدادات (تُحدَّث من الإعدادات وتُستخدم في كل الشاشات) */
var moneyCurrency: String = ""
fun updateMoneyCurrency(c: String) { moneyCurrency = c.trim() }
/** مبلغ + مسافة + اسم العملة إن وُجد */
fun fmtc(n: Double): String = fmt(n) + (if (moneyCurrency.isEmpty()) "" else " " + moneyCurrency)
/** مبلغ كامل بدون اختصار (للكشوف والنصوص) */
fun fmtFullc(n: Double): String = fmtFull(n) + (if (moneyCurrency.isEmpty()) "" else " " + moneyCurrency)
fun numStr(n: Double): String = if (n % 1.0 == 0.0) n.toLong().toString() else n.toString()
fun normTs(s: String): String {
    val t = s.trim().replace(' ', 'T')
    return if (t.length >= 10) t else nowStr()
}

// ---------- حسابات ----------
fun Ledger.loaderName(id: String) = loaders.firstOrNull { it.id == id }?.name ?: "-"
fun Ledger.customerName(id: String) = customers.firstOrNull { it.id == id }?.name ?: "-"
fun Ledger.productName(id: String) = products.firstOrNull { it.id == id }?.name ?: "-"

fun Ledger.tripNumber(t: Trip): Int = tripNumbers()[t.id] ?: 0

fun Ledger.due(kind: String, who: String): Double =
    trips.filter { (if (kind == "loader") it.loader else it.customer) == who }
        .sumOf { it.qty * (if (kind == "loader") it.buy else it.sell) } +
    adjustments.filter { it.type == kind && it.who == who && it.isDebit }.sumOf { it.amount }

fun Ledger.paid(kind: String, who: String): Double =
    pays.filter { it.type == kind && it.who == who }.sumOf { it.amount } +
    adjustments.filter { it.type == kind && it.who == who && !it.isDebit }.sumOf { it.amount }

fun Ledger.currentShipmentDue(kind: String, who: String): Double {
    val myTrips = trips.filter { (if (kind == "loader") it.loader else it.customer) == who }.sortedBy { it.ts }
    if (myTrips.isEmpty()) return 0.0
    val last = myTrips.last()
    val lastVal = last.qty * (if (kind == "loader") last.buy else last.sell)
    val prevDue = myTrips.dropLast(1).sumOf { it.qty * (if (kind == "loader") it.buy else it.sell) }
    val paidAll = paid(kind, who)
    val currentPaid = (paidAll - prevDue).coerceAtLeast(0.0)
    return (lastVal - currentPaid).coerceAtLeast(0.0)
}

fun Ledger.statement(
    kind: String,
    who: String,
    showOther: Boolean = true,
    fromDate: String = "",
    toDate: String = ""
): List<Line> {
    val raw = ArrayList<Line>()
    trips.filter { (if (kind == "loader") it.loader else it.customer) == who }.forEach { t ->
        val date = t.ts.take(10)
        if ((fromDate.isBlank() || date >= fromDate) && (toDate.isBlank() || date <= toDate)) {
            val p = if (kind == "loader") t.buy else t.sell
            val otherName = if (kind == "loader") customerName(t.customer) else loaderName(t.loader)
            val text = "${productName(t.product)} × ${numStr(t.qty)} @ ${fmt(p)}" +
                (if (showOther && otherName.isNotBlank() && otherName != "-") " - $otherName" else "") +
                (if (t.restored) " (مستعادة)" else "")
            raw.add(Line(t.ts, text, t.qty * p, 0.0, 0.0, null, null, t.id))
        }
    }
    pays.filter { it.type == kind && it.who == who }.forEach { p ->
        val date = p.ts.take(10)
        if ((fromDate.isBlank() || date >= fromDate) && (toDate.isBlank() || date <= toDate)) {
            raw.add(Line(p.ts, (if (kind == "loader") "دفعة مدفوعة" else "مبلغ مستلم") + (if (p.note.isNotBlank()) " - " + p.note else ""), 0.0, p.amount, 0.0, p.id, p.img, null, null))
        }
    }
    adjustments.filter { it.type == kind && it.who == who }.forEach { adj ->
        val date = adj.ts.take(10)
        if ((fromDate.isBlank() || date >= fromDate) && (toDate.isBlank() || date <= toDate)) {
            val d = if (adj.isDebit) adj.amount else 0.0
            val c = if (!adj.isDebit) adj.amount else 0.0
            val label = if (adj.isDebit) "إضافة مستحقات" else "خصم / تسوية"
            val text = "$label" + (if (adj.note.isNotBlank()) " - " + adj.note else "")
            raw.add(Line(adj.ts, text, d, c, 0.0, null, adj.img, null, adj.id))
        }
    }
    raw.sortBy { it.ts }
    var b = 0.0
    val asc = raw.map { b += it.debit - it.credit; it.copy(balance = b) }
    return asc
}

fun Ledger.statementText(kind: String, who: String): String {
    val name = if (kind == "loader") loaderName(who) else customerName(who)
    val sb = StringBuilder("كشف حساب: $name\nبتاريخ: ${nowStr().replace('T', ' ')}\n")
    statement(kind, who).forEach {
        val amt = if (it.debit > 0) "+" + fmtFullc(it.debit) else "-" + fmtFullc(it.credit)
        sb.append("\n${it.ts.replace('T', ' ')} | ${it.text} | $amt | الرصيد ${fmtFullc(it.balance)}")
    }
    sb.append("\n\nالباقي: ${fmtFullc(due(kind, who) - paid(kind, who))}")
    return sb.toString()
}

fun Ledger.summaryText(kind: String, who: String): String {
    val loader = kind == "loader"
    val name = if (loader) loaderName(who) else customerName(who)
    val due = due(kind, who); val paid = paid(kind, who)
    return "كشف حساب - $name\n" + (if (loader) "المستحقات: " else "المطلوب: ") + fmtc(due) +
        "\n" + (if (loader) "المدفوع: " else "المستلم: ") + fmtc(paid) + "\nالباقي: " + fmtc(due - paid)
}

// ---------- JSON (نفس صيغة نسخة الويب، فتقدر تنقل بياناتك القديمة) ----------
private fun JSONArray?.objs(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

private fun tsOf(o: JSONObject): String {
    val t = o.optString("ts")
    return if (t.isNotEmpty()) t else o.optString("date") + "T00:00"
}

fun parseLedger(o: JSONObject): Ledger = Ledger(
    loaders = o.optJSONArray("loaders").objs().map { Loader(it.optString("id"), it.optString("name"), it.optString("phone")) },
    customers = o.optJSONArray("customers").objs().map { Customer(it.optString("id"), it.optString("name"), it.optString("phone")) },
    products = o.optJSONArray("materials").objs().map { Product(it.optString("id"), it.optString("name"), it.optDouble("buy", 0.0), it.optDouble("sell", 0.0)) },
    trips = o.optJSONArray("trips").objs().map {
        Trip(it.optString("id"), tsOf(it), it.optString("loader"), it.optString("customer"), it.optString("material"),
            it.optDouble("qty", 0.0), it.optDouble("buy", 0.0), it.optDouble("sell", 0.0), it.optBoolean("restored", false))
    },
    orders = o.optJSONArray("orders").objs().map {
        Order(it.optString("id"), tsOf(it), it.optString("loader"), it.optString("customer"), it.optString("material"),
            it.optDouble("qty", 0.0), it.optDouble("buy", 0.0), it.optDouble("sell", 0.0), it.optString("note"))
    },
    pays = o.optJSONArray("pays").objs().map {
        Pay(it.optString("id"), tsOf(it), it.optString("type"), it.optString("who"), it.optDouble("amount", 0.0),
            it.optString("img").ifEmpty { null }, it.optString("note"))
    },
    diesel = o.optJSONArray("diesel").objs().map {
        Diesel(it.optString("id"), tsOf(it), it.optDouble("amount", 0.0), it.optDouble("liters", 0.0), it.optString("note"), it.optBoolean("isDiesel", true))
    },
    adjustments = o.optJSONArray("adjustments")?.objs()?.map {
        Adjustment(it.optString("id"), tsOf(it), it.optString("type"), it.optString("who"),
            it.optDouble("amount", 0.0), it.optBoolean("isDebit", true), it.optString("note"),
            it.optString("img").ifEmpty { null })
    } ?: emptyList(),
    deletedTrips = o.optJSONArray("deletedTrips")?.objs()?.map {
        Trip(it.optString("id"), tsOf(it), it.optString("loader"), it.optString("customer"), it.optString("material"),
            it.optDouble("qty", 0.0), it.optDouble("buy", 0.0), it.optDouble("sell", 0.0), it.optBoolean("restored", false))
    } ?: emptyList(),
    deletedDiesel = o.optJSONArray("deletedDiesel")?.objs()?.map {
        Diesel(it.optString("id"), tsOf(it), it.optDouble("amount", 0.0), it.optDouble("liters", 0.0), it.optString("note"), it.optBoolean("isDiesel", true))
    } ?: emptyList(),
    deletedOrders = o.optJSONArray("deletedOrders")?.objs()?.map {
        Order(it.optString("id"), tsOf(it), it.optString("loader"), it.optString("customer"), it.optString("material"),
            it.optDouble("qty", 0.0), it.optDouble("buy", 0.0), it.optDouble("sell", 0.0), it.optString("note"))
    } ?: emptyList()
)

fun Ledger.toJson(): JSONObject {
    val o = JSONObject()
    val l = JSONArray(); loaders.forEach { l.put(JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone)) }
    val c = JSONArray(); customers.forEach { c.put(JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone)) }
    val m = JSONArray(); products.forEach { m.put(JSONObject().put("id", it.id).put("name", it.name).put("buy", it.buy).put("sell", it.sell)) }
    val t = JSONArray()
    trips.forEach {
        t.put(JSONObject().put("id", it.id).put("date", it.ts.take(10)).put("ts", it.ts).put("loader", it.loader)
            .put("customer", it.customer).put("material", it.product).put("qty", it.qty).put("buy", it.buy).put("sell", it.sell).put("restored", it.restored))
    }
    val or = JSONArray()
    orders.forEach {
        or.put(JSONObject().put("id", it.id).put("date", it.ts.take(10)).put("ts", it.ts).put("loader", it.loader)
            .put("customer", it.customer).put("material", it.product).put("qty", it.qty).put("buy", it.buy).put("sell", it.sell).put("note", it.note))
    }
    val p = JSONArray()
    pays.forEach {
        val j = JSONObject().put("id", it.id).put("date", it.ts.take(10)).put("ts", it.ts).put("type", it.type)
            .put("who", it.who).put("amount", it.amount).put("note", it.note)
        if (it.img != null) j.put("img", it.img)
        p.put(j)
    }
    val d = JSONArray()
    diesel.forEach { d.put(JSONObject().put("id", it.id).put("ts", it.ts).put("amount", it.amount).put("liters", it.liters).put("note", it.note).put("isDiesel", it.isDiesel)) }
    val dt = JSONArray()
    deletedTrips.forEach {
        dt.put(JSONObject().put("id", it.id).put("date", it.ts.take(10)).put("ts", it.ts).put("loader", it.loader)
            .put("customer", it.customer).put("material", it.product).put("qty", it.qty).put("buy", it.buy).put("sell", it.sell).put("restored", it.restored))
    }
    val dd = JSONArray()
    deletedDiesel.forEach { dd.put(JSONObject().put("id", it.id).put("ts", it.ts).put("amount", it.amount).put("liters", it.liters).put("note", it.note).put("isDiesel", it.isDiesel)) }
    val dor = JSONArray()
    deletedOrders.forEach {
        dor.put(JSONObject().put("id", it.id).put("date", it.ts.take(10)).put("ts", it.ts).put("loader", it.loader)
            .put("customer", it.customer).put("material", it.product).put("qty", it.qty).put("buy", it.buy).put("sell", it.sell).put("note", it.note))
    }
    val adj = JSONArray()
    adjustments.forEach {
        val j = JSONObject().put("id", it.id).put("date", it.ts.take(10)).put("ts", it.ts).put("type", it.type)
            .put("who", it.who).put("amount", it.amount).put("isDebit", it.isDebit).put("note", it.note)
        if (it.img != null) j.put("img", it.img)
        adj.put(j)
    }
    o.put("loaders", l).put("customers", c).put("materials", m).put("trips", t).put("orders", or).put("pays", p).put("diesel", d).put("adjustments", adj).put("deletedTrips", dt).put("deletedDiesel", dd).put("deletedOrders", dor)
    return o
}

// ---------- المخزن ----------
class Repo(private val ctx: Context) {
    var data by mutableStateOf(Ledger())

    private val file get() = File(ctx.filesDir, "ledger.json")
    private val imgDir get() = File(ctx.filesDir, "img").apply { mkdirs() }

    /** كاتب خلفي أحادي الخيط: يحفظ الملفات خارج خيط الواجهة مع الحفاظ على الترتيب */
    private val saver = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "ledger-save").apply { isDaemon = true }
    }

    init {
        data = try {
            if (file.exists()) parseLedger(JSONObject(file.readText())) else Ledger()
        } catch (e: Exception) {
            file.renameTo(File(ctx.filesDir, "ledger.bad"))
            Ledger()
        }
        saver.execute { pruneCache() }
        saver.execute { pruneOrphanImages(data) }
    }

    /** رسالة التراجع بعد أي حذف، ومعرّف يتغيّر مع كل حذف ليُعاد عرض الرسالة */
    var undoMessage by mutableStateOf<String?>(null)
        private set
    var undoSeq by mutableStateOf(0)
        private set
    private var undoSnapshot: Ledger? = null

    fun edit(f: (Ledger) -> Ledger) {
        val prev = data
        val next = f(prev)
        if (prev.lostItemsIn(next)) {
            undoSnapshot = prev
            undoMessage = "تم الحذف"
            undoSeq++
        }
        data = next
        saver.execute { writeLedger(next) }
    }

    fun undoLast() {
        val s = undoSnapshot ?: return
        undoSnapshot = null
        undoMessage = null
        data = s
        saver.execute { writeLedger(s) }
    }

    fun clearUndo() {
        undoSnapshot = null
        undoMessage = null
    }

    private fun Ledger.lostItemsIn(next: Ledger): Boolean =
        loaders.size > next.loaders.size || customers.size > next.customers.size ||
        products.size > next.products.size || trips.size > next.trips.size ||
        orders.size > next.orders.size || pays.size > next.pays.size ||
        diesel.size > next.diesel.size || adjustments.size > next.adjustments.size

    /** حفظ عاجل ومتزامن (عند خروج التطبيق) لضمان عدم فقدان آخر تعديل */
    fun flush() {
        val snapshot = data
        try {
            saver.submit { writeLedger(snapshot) }.get(2, java.util.concurrent.TimeUnit.SECONDS)
        } catch (_: Exception) { }
    }

    private fun writeLedger(snapshot: Ledger) {
        try {
            val tmp = File(ctx.filesDir, "ledger.tmp")
            tmp.writeText(snapshot.toJson().toString())
            if (!tmp.renameTo(file)) {
                // fallback for cases where rename across filesystems fails
                file.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (e: Exception) {
            Handler(Looper.getMainLooper()).post {
                toast(ctx, "تعذّر حفظ البيانات: ${e.message ?: "خطأ غير معروف"}")
            }
        }
    }

    fun imgFile(id: String) = File(imgDir, "$id.jpg")
    fun loadBitmap(id: String): Bitmap? = BitmapFactory.decodeFile(imgFile(id).path)

    /** يصغّر الصورة ويحفظها ويرجّع المعرّف */
    fun saveImage(uri: Uri): String? {
        return try {
            val bytes = (ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("تعذّر فتح الملف")).use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val ori = try {
                android.media.ExifInterface(ByteArrayInputStream(bytes))
                    .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
            } catch (e: Exception) { 1 }
            val deg = when (ori) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
            if (deg != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
            val k = minOf(1f, 1200f / maxOf(bmp.width, bmp.height))
            if (k < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
            val id = newId()
            imgFile(id).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 70, it) }
            id
        } catch (e: Exception) { null }
    }

    fun attachImage(payId: String, uri: Uri): Boolean {
        val id = saveImage(uri) ?: return false
        edit { l -> l.copy(pays = l.pays.map { if (it.id == payId) it.copy(img = id) else it }) }
        return true
    }

    // ---------- النسخ الاحتياطي ----------
    fun backupName() = "qalab-backup-" + nowStr().replace('T', '-').replace(":", "") + ".json"

    fun exportJson(): String {
        val im = JSONObject()
        // صور الدفعات + صور التسويات (كانت صور التسويات تُفقد عند النسخ)
        (data.pays.mapNotNull { it.img } + data.adjustments.mapNotNull { it.img })
            .distinct().forEach { id ->
                val f = imgFile(id)
                if (f.exists()) im.put(id, "data:image/jpeg;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
            }
        return data.toJson().put("images", im).toString()
    }

    fun saveToDownloads(name: String, content: String): Boolean = try {
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw java.io.IOException("تعذّر إنشاء الملف")
            (ctx.contentResolver.openOutputStream(u) ?: throw java.io.IOException("تعذّر الكتابة")).use { it.write(bytes) }
        } else {
            val d = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            d.mkdirs()
            File(d, name).writeBytes(bytes)
        }
        true
    } catch (e: Exception) { false }

    fun parseBackup(text: String): Pending? = try {
        val o = JSONObject(text)
        if (listOf("loaders", "customers", "materials", "trips", "pays").any { o.optJSONArray(it) == null }) null
        else {
            val im = HashMap<String, ByteArray>()
            val j = o.optJSONObject("images")
            if (j != null) {
                j.keys().forEach { k -> im[k] = Base64.decode(j.getString(k).substringAfter(','), Base64.DEFAULT) }
            }
            Pending(parseLedger(o), im)
        }
    } catch (e: Exception) { null }

    fun restore(p: Pending) {
        p.images.forEach { (id, b) -> try { imgFile(id).writeBytes(b) } catch (e: Exception) { } }
        edit { p.ledger }
        saver.execute { pruneOrphanImages(p.ledger) }
    }

    /** يحذف صور المعاملات غير المرتبطة بأي دفعة/تسوية (مع مهلة يوم لتجنّب حذف صورة قيد الإدخال) */
    private fun pruneOrphanImages(ledger: Ledger) {
        try {
            val used = (ledger.pays.mapNotNull { it.img } + ledger.adjustments.mapNotNull { it.img }).toHashSet()
            val cutoff = System.currentTimeMillis() - 86_400_000L
            imgDir.listFiles()?.forEach { f ->
                val id = f.nameWithoutExtension
                if (id !in used && f.lastModified() < cutoff) f.delete()
            }
        } catch (_: Exception) { }
    }

    /** تنظيف ملفات الكاش المؤقتة (PDF/إكسل/صور المعاينة) الأقدم من يوم */
    private fun pruneCache() {
        try {
            listOf("pdf", "excel", "images").forEach { name ->
                val dir = File(ctx.cacheDir, name)
                val cutoff = System.currentTimeMillis() - 86_400_000L
                dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
            }
        } catch (_: Exception) { }
    }
}
