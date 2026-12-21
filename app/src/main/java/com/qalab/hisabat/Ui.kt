package com.qalab.hisabat

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit

/** يحوّل الأرقام لأرقام عربية مشرقية (٠١٢٣٤٥٦٧٨٩) مع الفاصلة العشرية والآلاف */
fun ar(s: String): String {
    val t = s.replace(Regex("(?<=\\d)\\.(?=\\d)"), "٫").replace(Regex("(?<=\\d),(?=\\d)"), "٬")
    val sb = StringBuilder(t.length)
    for (c in t) sb.append(if (c in '0'..'9') '٠' + (c - '0') else c)
    return sb.toString()
}

/** عكس ar(): أي أرقام عربية/فارسية تتحول لأرقام لاتينية عشان القراءة والحساب */
fun lat(s: String): String {
    val sb = StringBuilder(s.length)
    for (c in s) {
        sb.append(
            when (c) {
                in '٠'..'٩' -> '0' + (c - '٠')
                in '۰'..'۹' -> '0' + (c - '۰')
                '٫' -> '.'
                '٬' -> ','
                else -> c
            }
        )
    }
    return sb.toString()
}

fun String.num(): Double? = lat(this).replace(",", "").toDoubleOrNull()

/** يعرض الأرقام المكتوبة في الحقول بالأرقام العربية */
object ArDigits : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(AnnotatedString(ar(text.text)), OffsetMapping.Identity)
}

/** يعرض أرقام الحقول المالية بفواصل الآلاف (١٬٢٣٤٬٥٦٧) لتسهيل قراءة المبلغ */
object ArNumberDigits : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val dotIdx = raw.indexOfFirst { it == '.' || it == '٫' }
        val intPart = if (dotIdx >= 0) raw.substring(0, dotIdx) else raw
        val rest = if (dotIdx >= 0) raw.substring(dotIdx) else ""
        // في حال وجود رموز غير رقمية (مثل الإشارة السالبة) نعرض النص كما هو
        if (intPart.isEmpty() || intPart.any { !it.isDigit() }) {
            return TransformedText(AnnotatedString(ar(raw)), OffsetMapping.Identity)
        }
        val n = intPart.length
        fun commasBefore(o: Int): Int {
            var c = 0
            for (i in 1 until o) if ((n - i) % 3 == 0) c++
            return c
        }
        val total = commasBefore(n)
        val grouped = StringBuilder()
        for ((i, c) in intPart.withIndex()) {
            if (i > 0 && (n - i) % 3 == 0) grouped.append(',')
            grouped.append(c)
        }
        val out = grouped.toString() + rest
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val o = offset.coerceIn(0, raw.length)
                return if (o <= n) o + commasBefore(o) else o + total
            }

            override fun transformedToOriginal(offset: Int): Int {
                val t = offset.coerceIn(0, out.length)
                var best = 0
                for (o in 0..raw.length) if (originalToTransformed(o) <= t) best = o
                return best
            }
        }
        return TransformedText(AnnotatedString(ar(out)), mapping)
    }
}

/** نص بنفس شكل Text لكن بيحوّل كل الأرقام لعربية مشرقية (بيغطي على Text الأصلي في هذه الحزمة) */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    style: TextStyle = LocalTextStyle.current
) {
    androidx.compose.material3.Text(
        text = ar(text), modifier = modifier, color = color, fontSize = fontSize,
        fontWeight = fontWeight, textAlign = textAlign, maxLines = maxLines, style = style
    )
}


/** Renders text without converting Western digits, for email addresses and identifiers. */
@Composable
fun TextLatin(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE
) {
    androidx.compose.material3.Text(
        text = lat(text), modifier = modifier, color = color, style = style, maxLines = maxLines
    )
}
