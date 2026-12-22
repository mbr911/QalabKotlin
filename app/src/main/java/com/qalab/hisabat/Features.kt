package com.qalab.hisabat

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

var moneyHidden = false
var digitsArabic = false
var dateYmdOrder = false

const val DEFAULT_REMINDER_TEMPLATE = "السلام عليكم {name}، المبلغ المستحق عليكم {amount}. شكراً لتعاونكم."

fun localDigits(s: String): String {
    if (!digitsArabic) return s
    val sb = StringBuilder(s.length)
    s.forEach { c -> sb.append(if (c in '0'..'9') ('\u0660' + (c - '0')) else c) }
    return sb.toString()
}

fun renderReminder(prefs: Prefs, d: Ledger, kind: String, who: String): String {
    val name = if (kind == "loader") d.loaderName(who) else d.customerName(who)
    val rem = d.due(kind, who) - d.paid(kind, who)
    return prefs.reminderTemplate.replace("{name}", name).replace("{amount}", fmtFullc(rem))
}

private fun csvCell(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

fun fullCsv(d: Ledger): String {
    val sb = StringBuilder("\uFEFF")
    sb.append("النوع,التاريخ,اللودر,الزبون,الصنف,الكمية,سعر اللودر,سعر الزبون,المبلغ,ملاحظة\n")
    d.trips.sortedBy { it.ts }.forEach { t ->
        sb.append("شحنة,").append(csvCell(t.ts.replace('T', ' '))).append(',')
            .append(csvCell(d.loaderName(t.loader))).append(',').append(csvCell(d.customerName(t.customer))).append(',')
            .append(csvCell(d.productName(t.product))).append(',').append(t.qty).append(',')
            .append(t.buy).append(',').append(t.sell).append(',').append(t.qty * t.sell).append(',').append(csvCell("")).append('\n')
    }
    d.pays.sortedBy { it.ts }.forEach { p ->
        val party = if (p.type == "loader") d.loaderName(p.who) else d.customerName(p.who)
        sb.append("دفعة,").append(csvCell(p.ts.replace('T', ' '))).append(',')
            .append(if (p.type == "loader") csvCell(party) else "").append(',')
            .append(if (p.type == "loader") "" else csvCell(party)).append(",,,,,")
            .append(p.amount).append(',').append(csvCell(p.note)).append('\n')
    }
    return sb.toString()
}

fun exportFullCsv(repo: Repo): Boolean =
    repo.saveToDownloads("qalab-ledger-" + java.time.LocalDate.now() + ".csv", fullCsv(repo.data))

fun requestNotifyPermission(act: Activity) {
    if (Build.VERSION.SDK_INT >= 33 &&
        act.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        act.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
    }
}

class ReminderWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val prefs = Prefs(ctx)
        if (prefs.overdueDays == 0 && !prefs.backupReminder && !prefs.unfinishedReminder) return Result.success()
        val file = File(ctx.filesDir, "ledger.json")
        val d = try {
            if (file.exists()) parseLedger(JSONObject(file.readText())) else Ledger()
        } catch (_: Exception) { return Result.success() }
        val today = LocalDate.now()
        val messages = mutableListOf<String>()

        if (prefs.overdueDays > 0) {
            val late = mutableListOf<String>()
            d.loaders.forEach { l -> if (isLate(d, "loader", l.id, prefs.overdueDays, today)) late.add(l.name) }
            d.customers.forEach { c -> if (isLate(d, "customer", c.id, prefs.overdueDays, today)) late.add(c.name) }
            if (late.isNotEmpty()) {
                val more = if (late.size > 5) " و${late.size - 5} أخرى" else ""
                messages.add("مستحقات متأخرة: " + late.take(5).joinToString("، ") + more)
            }
        }
        if (prefs.unfinishedReminder && d.orders.isNotEmpty()) {
            messages.add("عندك ${d.orders.size} طلب غير مكتمل")
        }
        if (prefs.backupReminder) {
            val last = prefs.lastBackup
            val stale = last.isBlank() || try {
                ChronoUnit.DAYS.between(LocalDate.parse(last.take(10)), today) >= 7
            } catch (_: Exception) { true }
            if (stale) messages.add("لا توجد نسخة احتياطية حديثة، انسخ الآن")
        }
        if (messages.isNotEmpty()) notifyUser(messages.joinToString("\n"))
        return Result.success()
    }

    private fun isLate(d: Ledger, kind: String, id: String, days: Int, today: LocalDate): Boolean {
        if (d.due(kind, id) - d.paid(kind, id) <= 0.5) return false
        val last = d.trips.filter { (if (kind == "loader") it.loader else it.customer) == id }
            .maxOfOrNull { it.ts.take(10) } ?: return false
        return try { ChronoUnit.DAYS.between(LocalDate.parse(last), today) >= days } catch (_: Exception) { false }
    }

    private fun notifyUser(text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "تذكيرات قِلاب", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("قِلاب: تذكير")
            .setContentText(text.lineSequence().first())
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        manager.notify(1001, n)
    }

    companion object { const val CHANNEL = "qalab_reminders" }
}

object ReminderScheduler {
    private const val WORK = "qalab_reminders"

    fun refresh(ctx: Context, prefs: Prefs) {
        val wm = WorkManager.getInstance(ctx)
        val any = prefs.overdueDays > 0 || prefs.backupReminder || prefs.unfinishedReminder
        if (!any) { wm.cancelUniqueWork(WORK); return }
        val req = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS).build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}

fun shownMoney(s: String): String = if (moneyHidden) "••••" else s
