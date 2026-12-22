package com.qalab.hisabat

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.material3.Typography
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/**
 * الخط المخصص (مثلا Mcs Taybah Mohammed Head Art 1) للتطبيق والـ PDF.
 * الأولوية: ملف مستورد من الإعدادات، ثم الملف المضمّن assets/fonts/taybah.ttf، ثم خط النظام.
 */
object AppFont {
    var rev by mutableIntStateOf(0)
    var typeface: Typeface? = null
    var family: FontFamily? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "custom_font.ttf")

    fun hasImported(ctx: Context) = file(ctx).exists()

    fun load(ctx: Context, enabled: Boolean) {
        typeface = null
        family = null
        if (enabled) {
            try {
                val f = file(ctx)
                if (f.exists()) {
                    typeface = Typeface.Builder(f).build()
                    family = FontFamily(Font(f))
                } else if (ctx.assets.list("fonts")?.contains("taybah.ttf") == true) {
                    typeface = Typeface.createFromAsset(ctx.assets, "fonts/taybah.ttf")
                    family = FontFamily(Font("fonts/taybah.ttf", ctx.assets))
                }
            } catch (e: Exception) {
                typeface = null
                family = null
            }
        }
        rev++
    }

    fun importFont(ctx: Context, uri: Uri): Boolean {
        return try {
            val tmp = File(ctx.filesDir, "font.tmp")
            (ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("تعذّر فتح الملف")).use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (Typeface.Builder(tmp).build() == null) {
                tmp.delete()
                false
            } else {
                tmp.renameTo(file(ctx))
                true
            }
        } catch (e: Exception) { false }
    }

    fun clearImported(ctx: Context) { file(ctx).delete() }
}

fun Typography.withFont(f: FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = f),
    displayMedium = displayMedium.copy(fontFamily = f),
    displaySmall = displaySmall.copy(fontFamily = f),
    headlineLarge = headlineLarge.copy(fontFamily = f),
    headlineMedium = headlineMedium.copy(fontFamily = f),
    headlineSmall = headlineSmall.copy(fontFamily = f),
    titleLarge = titleLarge.copy(fontFamily = f),
    titleMedium = titleMedium.copy(fontFamily = f),
    titleSmall = titleSmall.copy(fontFamily = f),
    bodyLarge = bodyLarge.copy(fontFamily = f),
    bodyMedium = bodyMedium.copy(fontFamily = f),
    bodySmall = bodySmall.copy(fontFamily = f),
    labelLarge = labelLarge.copy(fontFamily = f),
    labelMedium = labelMedium.copy(fontFamily = f),
    labelSmall = labelSmall.copy(fontFamily = f)
)
