package com.qalab.hisabat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File

private const val PW = 595
private const val PH = 842
private const val FR = 20f          // بُعد الإطار عن حافة الصفحة
private const val PM = 42           // هامش المحتوى
private const val CW = PW - 2 * PM
private const val BOTTOM = PH - 60  // آخر نقطة للمحتوى قبل التذييل

private class Col(val w: Float, val center: Boolean)

private class PdfBuilder(val ctx: Context, val prefs: Prefs, val base: Float, val acc: Int) {
    val pdf = PdfDocument()
    private var page: PdfDocument.Page? = null
    lateinit var cv: Canvas
    var y = 0f
    var no = 0
    /** عدد الصفحات الكلي (يُعرف بعد مرور أول) */
    var totalPages = 0
    private val appVersion: String by lazy {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.0" } catch (_: Exception) { "1.0" }
    }
    var tableHeader: (() -> Unit)? = null
    private val face: Typeface? = try {
        Typeface.createFromAsset(ctx.assets, "fonts/taybah.ttf")
    } catch (_: Exception) {
        AppFont.typeface ?: Typeface.DEFAULT
    }

    fun newPage() {
        finish()
        no++
        val p = pdf.startPage(PdfDocument.PageInfo.Builder(PW, PH, no).create())
        page = p
        cv = p.canvas
        // إطار رفيع بزوايا مدورة حول الصفحة
        val fp = Paint(Paint.ANTI_ALIAS_FLAG)
        fp.style = Paint.Style.STROKE
        fp.strokeWidth = 0.9f
        fp.color = (acc and 0x00FFFFFF) or (0xB0 shl 24)
        cv.drawRoundRect(RectF(FR, FR, PW - FR, PH - FR), 10f, 10f, fp)
        y = 42f
    }

    fun finish() {
        val p = page ?: return
        val lp = Paint()
        lp.color = 0xFFE3E3E3.toInt()
        lp.strokeWidth = 0.6f
        cv.drawLine(PM.toFloat(), (PH - 54).toFloat(), (PW - PM).toFloat(), (PH - 54).toFloat(), lp)
        val foot = (if (prefs.stFooter.isNotBlank()) prefs.stFooter.trim() + "   •   " else "") +
            "صفحة $no" + (if (totalPages > 0) " من $totalPages" else "") + "   •   الإصدار $appVersion"
        val lay = layout(foot, CW, 9f, false, 0xFF777777.toInt(), true)
        cv.save(); cv.translate(PM.toFloat(), (PH - 50).toFloat()); lay.draw(cv); cv.restore()
        pdf.finishPage(p)
        page = null
    }

    fun layout(s0: String, w: Int, size: Float, bold: Boolean, color: Int, center: Boolean = false): StaticLayout {
        val s = ar(s0)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        tp.textSize = size
        tp.color = color
        val f = face
        tp.typeface = if (f != null) Typeface.create(f, if (bold) Typeface.BOLD else Typeface.NORMAL)
        else if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        if (bold) tp.isFakeBoldText = true
        val al = if (center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
        return StaticLayout.Builder.obtain(s, 0, s.length, tp, w)
            .setAlignment(al).setTextDirection(TextDirectionHeuristics.RTL).setLineSpacing(0f, 1.15f).build()
    }

    /** يرسم فقرة في الموضع الحالي ويرجّع ارتفاعها (بدون تحريك y) */
    fun text(s: String, size: Float, bold: Boolean, color: Int, center: Boolean = false, x: Float = PM.toFloat(), w: Int = CW): Float {
        val lay = layout(s, w, size, bold, color, center)
        cv.save(); cv.translate(x, y); lay.draw(cv); cv.restore()
        return lay.height.toFloat()
    }

    /** لو ما في مساحة كفاية يبدأ صفحة جديدة ويرجّع true */
    fun ensure(h: Float): Boolean {
        if (y + h > BOTTOM) { newPage(); return true }
        return false
    }

    /** round = true للترويسة والإجمالي (مستطيل مدوّر) */
    fun row(cells: List<String>, cols: List<Col>, bold: Boolean, fill: Int?, color: Int, round: Boolean = false, breakable: Boolean = true) {
        val lays = cells.mapIndexed { i, s -> layout(s, (cols[i].w - 8).toInt(), base, bold, color, cols[i].center) }
        val h = (lays.maxOfOrNull { it.height } ?: 0) + (if (round) 12f else 9f)
        if (breakable && ensure(h)) tableHeader?.invoke()
        val padY = if (round) 6f else 4.5f
        if (fill != null) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = fill
            val rect = RectF(PM.toFloat(), y, (PW - PM).toFloat(), y + h)
            if (round) cv.drawRoundRect(rect, 6f, 6f, p) else cv.drawRect(rect, p)
        }
        var right = (PW - PM).toFloat()
        lays.forEachIndexed { i, lay ->
            val left = right - cols[i].w
            cv.save(); cv.translate(left + 4, y + padY); lay.draw(cv); cv.restore()
            right = left
        }
        if (!round) {
            val lp = Paint()
            lp.color = 0xFFE4E4E4.toInt()
            lp.strokeWidth = 0.6f
            cv.drawLine(PM.toFloat(), y + h, (PW - PM).toFloat(), y + h, lp)
            if (prefs.stGrid) {
                var x = (PW - PM).toFloat()
                cv.drawLine(x, y, x, y + h, lp)
                cols.forEach { c -> x -= c.w; cv.drawLine(x, y, x, y + h, lp) }
            }
        }
        y += h + (if (round) 3f else 0f)
    }
}

object StatementPdf {
    private val accents = intArrayOf(
        0xFFB45309.toInt(), 0xFF1D4ED8.toInt(), 0xFF15803D.toInt(), 0xFFB91C1C.toInt(),
        0xFF374151.toInt(), 0xFF7C3AED.toInt(), 0xFF0E7490.toInt(), 0xFF111827.toInt()
    )
    val accentCount: Int get() = accents.size
    fun accent(i: Int): Int = accents[i.coerceIn(0, accents.size - 1)]

    private fun shrink(src: Bitmap, maxDim: Int): Bitmap {
        val m = maxOf(src.width, src.height)
        if (m <= maxDim) return src
        val k = maxDim.toFloat() / m
        return Bitmap.createScaledBitmap(src, (src.width * k).toInt(), (src.height * k).toInt(), true)
    }

    private fun render(ctx: Context, repo: Repo, d: Ledger, prefs: Prefs, kind: String, who: String,
                       fromDate: String, toDate: String, totalPages: Int): PdfBuilder {
        val isLoader = kind == "loader"
        val name = if (isLoader) d.loaderName(who) else d.customerName(who)
        val phone = (if (isLoader) d.loaders.firstOrNull { it.id == who }?.phone else d.customers.firstOrNull { it.id == who }?.phone) ?: ""
        val lines = d.statement(kind, who, showOther = false, fromDate = fromDate, toDate = toDate)
        val due = lines.sumOf { it.debit }
        val paid = lines.sumOf { it.credit }
        val rem = due - paid
        val acc = 0xFF4B5563.toInt() // لون موحد لكشف الحساب (رمادي)
        val base = when (prefs.stFont) { 0 -> 10.5f; 2 -> 13.5f; else -> 11.5f }
        val cur = if (prefs.stCurrency.isBlank()) "" else prefs.stCurrency.trim() + " "
        val dark = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val red = 0xFFB91C1C.toInt()
        val green = 0xFF15803D.toInt()
        val tintLight = (acc and 0x00FFFFFF) or 0x14000000
        val tintMid = (acc and 0x00FFFFFF) or 0x30000000
        val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            isFilterBitmap = true
            isDither = true
        }

        val b = PdfBuilder(ctx, prefs, base, acc)
        b.totalPages = totalPages
        b.newPage()

        // ===== بطاقة بيانات الطرف (الشعار، العنوان، البيانات، رقم الإصدار) =====
        val logoBmp = try {
            loadTransparentLogoBitmap(ctx, 400, 400)
        } catch (_: Exception) { null }

        val cardPadX = 14f      // هامش داخلي أفقي للنص عن إطار البطاقة
        val cardPadY = 12f      // هامش داخلي علوي/سفلي متساوٍ للبطاقة
        val rightTextW = 280
        val textStartX = (PW - PM).toFloat() - rightTextW - cardPadX

        val textLines = ArrayList<StaticLayout>()
        textLines.add(b.layout((if (isLoader) "اللودر: " else "الزبون: ") + name, rightTextW, base + 2.5f, true, dark))
        if (prefs.stShowPhone && phone.isNotBlank()) textLines.add(b.layout("الهاتف: $phone", rightTextW, base, false, 0xFF222222.toInt()))
        if (prefs.stShowIssueDate) {
            val dateLabel = if (fromDate.isNotBlank() || toDate.isNotBlank()) {
                "الفترة: " + (if (fromDate.isNotBlank()) "من $fromDate " else "") + (if (toDate.isNotBlank()) "إلى $toDate" else "")
            } else {
                "تاريخ الإصدار: " + nowStr().take(10)
            }
            textLines.add(b.layout(dateLabel, rightTextW, base - 1.5f, false, 0xFF222222.toInt()))
        }


        val infoTextH = textLines.sumOf { it.height } + 3 * (textLines.size - 1)
        val logoDisplayH = 44f
        val logoX = PM.toFloat() + 16f
        val leftH = logoDisplayH
        // صف واحد: البيانات والشعار وعلى نفس السطور، والعنوان والاسم في منتصف الصفحة تماماً
        val rowTop = b.y + cardPadY
        val titleLayout = b.layout("كشف حساب", CW, base + 8f, true, acc, true)
        val ownerLayout = if (prefs.ownerName.isNotBlank())
            b.layout(prefs.ownerName.trim(), CW, base + 0.5f, true, 0xFF444444.toInt(), true) else null
        val midGap = 4f
        val midH = titleLayout.height + if (ownerLayout != null) midGap + ownerLayout.height else 0f
        val contentH = maxOf(infoTextH.toFloat(), leftH, midH.toFloat())
        val cardH = cardPadY + contentH + cardPadY

        val cardRect = RectF(PM.toFloat(), b.y, (PW - PM).toFloat(), b.y + cardH)
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG)
        cardFill.color = 0xFFFFFFFF.toInt()
        b.cv.drawRoundRect(cardRect, 10f, 10f, cardFill)
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG)
        cardStroke.style = Paint.Style.STROKE
        cardStroke.strokeWidth = 0.8f
        cardStroke.color = 0xFFCCCCCC.toInt()
        b.cv.drawRoundRect(cardRect, 10f, 10f, cardStroke)

        // الشعار على اليسار
        if (logoBmp != null) {
            val logoDest = RectF(logoX, rowTop, logoX + logoDisplayH, rowTop + logoDisplayH)
            b.cv.drawBitmap(logoBmp, null, logoDest, imgPaint)
        }

        // "كشف حساب" ثم اسم صاحب الشاحنة في منتصف الصفحة أفقياً، على نفس سطور البيانات والشعار
        b.cv.save(); b.cv.translate(PM.toFloat(), rowTop); titleLayout.draw(b.cv); b.cv.restore()
        ownerLayout?.let { ol ->
            b.cv.save(); b.cv.translate(PM.toFloat(), rowTop + titleLayout.height + midGap); ol.draw(b.cv); b.cv.restore()
        }

        // بيانات الطرف (اسم الزبون/اللودر) على اليمين بعرض كافٍ (280pt)
        var iy = rowTop
        textLines.forEach { l ->
            b.cv.save(); b.cv.translate(textStartX, iy); l.draw(b.cv); b.cv.restore()
            iy += l.height + 3f
        }

        b.y += cardH + 16f

        // ===== ملخص =====
        if (prefs.stShowSummary) {
            val gap = 8f
            val bw = (CW - 2 * gap) / 3f
            val padX = 8f
            val padY = 8f
            val boxes = listOf(
                (if (isLoader) "إجمالي المستحقات" else "إجمالي المطلوب") to (fmtFull(due) + cur),
                (if (isLoader) "المدفوع" else "المستلم") to (fmtFull(paid) + cur),
                "الباقي" to (fmtFull(rem) + cur)
            )
            val boxW = (bw - 2 * padX).toInt()
            val labelLays = boxes.map { b.layout(it.first, boxW, base - 0.5f, false, 0xFF222222.toInt(), true) }
            val valueLays = boxes.mapIndexed { i, box ->
                val vc = if (i == 2) (if (rem > 0) red else green) else dark
                b.layout(box.second, boxW, base + 3.5f, true, vc, true)
            }
            val labelH = labelLays.maxOf { it.height }
            val valueH = valueLays.maxOf { it.height }
            // ارتفاع موحّد للصناديق الثلاثة بهوامش متساوية أعلى/أسفل ومساحة كافية للقيم
            val bh = padY + labelH + 3f + valueH + padY
            val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
            fillP.color = tintLight
            val strokeP = Paint(Paint.ANTI_ALIAS_FLAG)
            strokeP.style = Paint.Style.STROKE
            strokeP.strokeWidth = 0.8f
            strokeP.color = (acc and 0x00FFFFFF) or (0x90 shl 24)
            val oy = b.y
            boxes.forEachIndexed { i, _ ->
                val x = PW - PM - (i + 1) * bw - i * gap
                val rr = RectF(x, oy, x + bw, oy + bh)
                b.cv.drawRoundRect(rr, 9f, 9f, fillP)
                b.cv.drawRoundRect(rr, 9f, 9f, strokeP)
                b.cv.save(); b.cv.translate(x + padX, oy + padY); labelLays[i].draw(b.cv); b.cv.restore()
                b.cv.save(); b.cv.translate(x + padX, oy + padY + labelH + 3f); valueLays[i].draw(b.cv); b.cv.restore()
            }
            b.y = oy + bh + 16f
        }

        // ===== الجدول =====
        val showBal = prefs.stShowBalance
        val dateW = if (prefs.showTimeInCards) 110f else 95f
        val numW = 68f
        val fixed = dateW + numW * 2 + (if (showBal) numW else 0f)
        val cols = ArrayList<Col>()
        cols.add(Col(dateW, true))
        cols.add(Col(CW - fixed, false))
        cols.add(Col(numW, true))
        cols.add(Col(numW, true))
        if (showBal) cols.add(Col(numW, true))
        val head = arrayListOf(if (prefs.showTimeInCards) "التاريخ والوقت" else "التاريخ", "البيان", if (isLoader) "مستحق" else "مطلوب", if (isLoader) "مدفوع" else "مستلم")
        if (showBal) head.add("الرصيد")
        b.tableHeader = { b.row(head, cols, true, acc, white, true, false) }
        b.ensure(70f)
        b.tableHeader?.invoke()

        if (lines.isEmpty()) {
            val cells = arrayListOf("", "ما في حركات", "", "")
            if (showBal) cells.add("")
            b.row(cells, cols, false, null, dark)
        }
        lines.forEachIndexed { i, e ->
            val tsVal = if (prefs.showTimeInCards) formatTsWithDay(e.ts, true) else formatDateWithDay(e.ts.take(10))
            val cells = arrayListOf(
                tsVal,
                e.text,
                if (e.debit > 0) fmtFull(e.debit) else "",
                if (e.credit > 0) fmtFull(e.credit) else ""
            )
            if (showBal) cells.add(if (e.balance == 0.0) "مسدّد" else if (e.balance > 0) fmtFull(e.balance) else fmtFull(-e.balance) + " (زيادة)")
            b.row(cells, cols, false, if (prefs.stStriped && i % 2 == 1) 0xFFF3F3F3.toInt() else null, dark)
        }
        b.y += 4f
        val tot = arrayListOf("", if (showBal) "الإجمالي" else "الإجمالي — الباقي " + fmtFull(rem) + cur, fmtFull(due), fmtFull(paid))
        if (showBal) tot.add(fmtFull(rem))
        b.row(tot, cols, true, tintMid, dark, true)

        // ===== صور الإشعارات في أعمدة جنب بعض =====
        if (prefs.stShowImages) {
            val withImg = lines.filter { it.img != null }
            if (withImg.isNotEmpty()) {
                b.y += 14f
                b.ensure(110f)
                val hh = b.text("صور الإشعارات", base + 3, true, acc)
                val ap = Paint(Paint.ANTI_ALIAS_FLAG)
                ap.color = acc
                ap.strokeWidth = 2f
                b.cv.drawLine((PW - PM - 36).toFloat(), b.y + hh + 3f, (PW - PM).toFloat(), b.y + hh + 3f, ap)
                b.y += hh + 12f
                // صورتان في السطر الواحد لتبقى كل صورة كبيرة وواضحة للمشاهدة
                val n = 2
                val gapI = 12f
                val cellW = (CW - gapI * (n - 1)) / n
                // إطار موحّد لكل صورة حتى تظهر الصفوف مرتبة ومتساوية
                val cellH = cellW * 1.12f
                val padI = 4f
                val frameP = Paint(Paint.ANTI_ALIAS_FLAG)
                frameP.style = Paint.Style.STROKE
                frameP.strokeWidth = 0.7f
                frameP.color = 0xFFD9D9D9.toInt()
                val tileFill = Paint(Paint.ANTI_ALIAS_FLAG)
                tileFill.color = 0xFFFAFAFA.toInt()
                withImg.chunked(n).forEach { chunk ->
                    val bmps = chunk.map { e -> repo.loadBitmap(e.img.orEmpty())?.let { shrink(it, (cellW * 3).toInt()) } }
                    val caps = chunk.map { e ->
                        val amtVal = if (e.debit > 0) e.debit else e.credit
                        b.layout(formatDateWithDay(e.ts.take(10)) + "\n" + fmtFull(amtVal) + cur, cellW.toInt(), base - 1, false, dark, true)
                    }
                    val capH = caps.maxOf { it.height }.toFloat()
                    val rowH = cellH + 6f + capH + 12f
                    b.ensure(rowH)
                    for (j in chunk.indices) {
                        val x0 = PW - PM - (j + 1) * cellW - j * gapI
                        val tile = RectF(x0, b.y, x0 + cellW, b.y + cellH)
                        b.cv.drawRoundRect(tile, 4f, 4f, tileFill)
                        b.cv.drawRoundRect(tile, 4f, 4f, frameP)
                        val bm = bmps[j]
                        if (bm != null) {
                            val k = minOf((cellW - 2 * padI) / bm.width, (cellH - 2 * padI) / bm.height)
                            val iw = bm.width * k
                            val ih = bm.height * k
                            val ix = x0 + (cellW - iw) / 2f
                            val iy = b.y + (cellH - ih) / 2f
                            b.cv.drawBitmap(bm, null, RectF(ix, iy, ix + iw, iy + ih), imgPaint)
                        }
                        b.cv.save(); b.cv.translate(x0, b.y + cellH + 6f); caps[j].draw(b.cv); b.cv.restore()
                    }
                    b.y += rowH
                }
            }
        }

        b.finish()
        return b
    }

    /** يبني كشف الحساب PDF ويرجّع الملف: مرور أول لعدّ الصفحات ثم رسم نهائي يكتب "من N" */
    fun build(ctx: Context, repo: Repo, d: Ledger, prefs: Prefs, kind: String, who: String, fromDate: String = "", toDate: String = ""): File {
        val counter = render(ctx, repo, d, prefs, kind, who, fromDate, toDate, 0)
        val pages = counter.no
        counter.pdf.close()
        val b = render(ctx, repo, d, prefs, kind, who, fromDate, toDate, pages)
        val name = if (kind == "loader") d.loaderName(who) else d.customerName(who)
        val dir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
        dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 86_400_000L) it.delete() }
        val fname = "statement_" + name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_") + "_" + nowStr().take(10) + ".pdf"
        val f = File(dir, fname)
        f.outputStream().use { b.pdf.writeTo(it) }
        b.pdf.close()
        return f
    }
}

object ExcelExport {
    fun build(ctx: Context, d: Ledger, prefs: Prefs, kind: String, who: String, fromDate: String = "", toDate: String = ""): File {
        val lines = d.statement(kind, who, showOther = false, fromDate = fromDate, toDate = toDate)
        val name = if (kind == "loader") d.loaderName(who) else d.customerName(who)
        val sb = StringBuilder()
        sb.append('\ufeff') // BOM for Excel
        sb.append("التاريخ والوقت,البيان,المطلوب,المدفوع,الرصيد\n")
        lines.forEach { e ->
            val tsVal = if (prefs.showTimeInCards) formatTsWithDay(e.ts, true) else formatDateWithDay(e.ts.take(10))
            val debit = if (e.debit > 0) e.debit.toString() else ""
            val credit = if (e.credit > 0) e.credit.toString() else ""
            sb.append("\"$tsVal\",\"${e.text.replace("\"", "\"\"")}\",$debit,$credit,${e.balance}\n")
        }
        val dir = File(ctx.cacheDir, "excel").apply { mkdirs() }
        dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 86_400_000L) it.delete() }
        val f = File(dir, "statement_" + name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_") + ".csv")
        f.writeText(sb.toString(), Charsets.UTF_8)
        return f
    }
}

object ImageExport {
    fun buildPages(ctx: Context, pdfFile: File): List<File> {
        val result = ArrayList<File>()
        try {
            val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            val count = renderer.pageCount
            val scale = 3.2f
            val dir = File(ctx.cacheDir, "images").apply { mkdirs() }
            dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 86_400_000L) it.delete() }

            for (i in 0 until count) {
                val page = renderer.openPage(i)
                val bitmap = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()

                val fileName = if (count == 1) "${pdfFile.nameWithoutExtension}.png" else "${pdfFile.nameWithoutExtension}_page_${i + 1}.png"
                val f = File(dir, fileName)
                f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle() // تحرير الذاكرة فوراً بدل انتظار GC
                result.add(f)
            }
            renderer.close()
            pfd.close()
        } catch (_: Exception) { }
        return result
    }

    fun build(ctx: Context, pdfFile: File): File? = buildPages(ctx, pdfFile).firstOrNull()
}

object PdfShare {
    fun uri(ctx: Context, f: File) = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)

    fun normalizePhone(raw: String, cc: String): String {
        var d = raw.mapNotNull { c -> Character.digit(c, 10).takeIf { it >= 0 } }.joinToString("")
        if (d.isEmpty()) return ""
        val code = cc.mapNotNull { c -> Character.digit(c, 10).takeIf { it >= 0 } }.joinToString("")
        if (d.startsWith("00")) d = d.substring(2)
        else if (d.startsWith("0")) d = code + d.substring(1)
        return d
    }

    fun shareMultiple(ctx: Context, files: List<File>, text: String) {
        if (files.isEmpty()) return
        if (files.size == 1) {
            share(ctx, files[0], text)
            return
        }
        val uris = ArrayList<Uri>()
        files.forEach { uris.add(uri(ctx, it)) }
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/png"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_TEXT, ar(text))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "مشاركة الصور").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(chooser)
    }

    fun share(ctx: Context, f: File, text: String) {
        val mime = when (f.extension.lowercase()) {
            "pdf" -> "application/pdf"
            "csv" -> "text/csv"
            "png" -> "image/png"
            else -> "*/*"
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri(ctx, f))
            putExtra(Intent.EXTRA_TEXT, ar(text))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "مشاركة الملف").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(chooser)
    }

    /** يفتح واتساب على محادثة الرقم والملف مرفق (تضغط إرسال). لو ما اشتغل بيفتح قائمة المشاركة */
    fun whatsapp(ctx: Context, f: File, phone: String, cc: String, text: String) {
        val digits = normalizePhone(phone, cc)
        if (digits.isNotEmpty()) {
            for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
                try {
                    val i = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri(ctx, f))
                        putExtra(Intent.EXTRA_TEXT, ar(text))
                        putExtra("jid", "$digits@s.whatsapp.net")
                        setPackage(pkg)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(i)
                    return
                } catch (e: Exception) { }
            }
        }
        share(ctx, f, text)
    }

    fun open(ctx: Context, f: File) {
        try {
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri(ctx, f), "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(i)
        } catch (e: Exception) {
            share(ctx, f, "")
        }
    }
}
