package io.github.kannoncoding.wealthward.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.kannoncoding.wealthward.R
import io.github.kannoncoding.wealthward.domain.Currency
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberCalculatorImageDownload(
    currency: Currency,
    selected: List<Pair<String, BigInteger>>,
    dark: Boolean,
): () -> Unit {
    val context = LocalContext.current.applicationContext
    val saved = localized(if (Build.VERSION.SDK_INT >= 29) "Imagen guardada en Descargas" else "Imagen guardada")
    val failed = localized("No se pudo guardar la imagen")
    var exporting by remember { mutableStateOf(false) }
    var pending by rememberSaveable(stateSaver = calculatorImageSaver) { mutableStateOf<CalculatorImage?>(null) }

    fun save(image: CalculatorImage, destination: Uri? = null) {
        exporting = true
        // A download that has started can finish while the user edits the calculation.
        CoroutineScope(Dispatchers.Main).launch {
            try {
                withContext(Dispatchers.IO) { image.save(context, destination) }
                Toast.makeText(context, saved, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
            } finally {
                exporting = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val image = pending
        pending = null
        if (uri != null && image != null) save(image, uri)
    }
    return {
        if (!exporting && pending == null && selected.isNotEmpty()) {
            val title = localized("Cálculo de otros gastos")
            val unit = localized(if (currency == Currency.CRC) "CRC · Colones costarricenses" else "USD · Dólares estadounidenses")
            val entries = selected.map { (name, value) ->
                name to ledgerAmount(BigDecimal(value, 2), currency, accountBalance = true)
            }
            val totalMinor = selected.fold(BigInteger.ZERO) { sum, (_, value) -> sum + value }
            val total = ledgerAmount(BigDecimal(totalMinor, 2), currency, accountBalance = true)
            val image = CalculatorImage(title, unit, entries, localized("Total seleccionado"), total, dark)
            if (Build.VERSION.SDK_INT >= 29) save(image) else {
                pending = image
                try {
                    picker.launch(calculatorImageFilename())
                } catch (_: Exception) {
                    pending = null
                    Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

private fun calculatorImageFilename() =
    "WealthWard-calculo-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))}.png"

private val calculatorImageSaver = listSaver<CalculatorImage?, String>(
    save = { image ->
        if (image == null) emptyList() else listOf(image.title, image.currency, image.totalLabel, image.total, image.dark.toString()) +
            image.entries.flatMap { (name, amount) -> listOf(name, amount) }
    },
    restore = { values ->
        if (values.isEmpty()) null else CalculatorImage(values[0], values[1], values.drop(5).chunked(2).map { it[0] to it[1] },
            values[2], values[3], values[4].toBoolean())
    },
)

private data class CalculatorImage(
    val title: String,
    val currency: String,
    val entries: List<Pair<String, String>>,
    val totalLabel: String,
    val total: String,
    val dark: Boolean,
) {
    fun save(context: Context, destination: Uri?) {
        val image = render(context)
        try {
            if (destination != null) {
                write(context, destination, image)
                return
            }
            check(Build.VERSION.SDK_INT >= 29)
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, calculatorImageFilename())
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Downloads destination unavailable")
            try {
                write(context, uri, image)
                val published = resolver.update(uri, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null)
                if (published != 1) throw IOException("Downloads destination unavailable")
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } finally {
            image.recycle()
        }
    }

    private fun write(context: Context, uri: Uri, bitmap: Bitmap) {
        val written = context.contentResolver.openOutputStream(uri)?.use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        if (written != true) throw IOException("PNG could not be written")
    }

    private fun render(context: Context): Bitmap {
        val inter = context.resources.getFont(R.font.inter_variable)
        val heading = Typeface.create(context.resources.getFont(R.font.playfair_display_variable), Typeface.BOLD)
        val semiBold = if (Build.VERSION.SDK_INT >= 28) Typeface.create(inter, 600, false) else Typeface.create(inter, Typeface.BOLD)
        val ink = if (dark) 0xFFEEE3CC.toInt() else 0xFF151515.toInt()
        val muted = if (dark) 0xFFC8BDA7.toInt() else 0xFF5F574B.toInt()
        val titleLayout = text(title, heading, 24f, ink, 302, Layout.Alignment.ALIGN_CENTER)
        val currencyLayout = text(currency, inter, 12f, muted, 302, Layout.Alignment.ALIGN_CENTER)
        val namesAndAmounts = entries.map { (name, amount) ->
            val amountPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = semiBold; textSize = 16f }
            val amountWidth = (amountPaint.measureText(amount).toInt() + 2).coerceIn(70, 170)
            val nameLayout = text(name, semiBold, 16f, ink, 302 - amountWidth - 12)
            val amountLayout = text(amount, semiBold, 16f, ink, amountWidth, Layout.Alignment.ALIGN_OPPOSITE)
            Triple(nameLayout, amountLayout, maxOf(38, nameLayout.height + 8, amountLayout.height + 8))
        }
        val totalLayout = text(total, heading, 32f, if (dark) 0xFF006A68.toInt() else 0xFF00C2B5.toInt(), 268)
        val label = text(totalLabel, semiBold, 13f, if (dark) 0xFF423B31.toInt() else 0xFFEEE3CC.toInt(), 268)
        val totalHeight = 30 + label.height + totalLayout.height
        val rowsHeight = namesAndAmounts.sumOf { it.third.toLong() } + (entries.size - 1L) * 20
        val height = 150 + titleLayout.height + currencyLayout.height + rowsHeight + totalHeight
        // Huge user lists remain usable in the calculator. Reduce only PNG resolution to bound allocation.
        val pixelBudget = minOf(24_000_000L, Runtime.getRuntime().maxMemory() / 12)
        require(height <= pixelBudget / 358)
        val scale = minOf(3, kotlin.math.sqrt(pixelBudget.toDouble() / (358 * height)).toInt())
        val bitmap = Bitmap.createBitmap(358 * scale, height.toInt() * scale, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap).apply { scale(scale.toFloat(), scale.toFloat()) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = if (dark) 0xFF202020.toInt() else 0xFFFFF5DF.toInt()
            canvas.drawRoundRect(0f, 0f, 358f, height.toFloat(), 16f, 16f, paint)
            paint.color = if (dark) 0xFF494540.toInt() else 0xFFC6BAA6.toInt()
            paint.style = Paint.Style.STROKE
            canvas.drawRoundRect(.5f, .5f, 357.5f, height.toFloat() - .5f, 16f, 16f, paint)
            paint.style = Paint.Style.FILL
            drawBrand(context, canvas, ink)
            var y = 87f
            canvas.drawTextLayout(titleLayout, 28f, y)
            y += titleLayout.height + 5f
            canvas.drawTextLayout(currencyLayout, 28f, y)
            y += currencyLayout.height + 15f
            namesAndAmounts.forEachIndexed { index, (name, amount, rowHeight) ->
                if (index > 0) {
                    paint.color = if (dark) 0xFF755E38.toInt() else 0xFFBEA372.toInt()
                    paint.strokeWidth = 1f
                    canvas.drawLine(28f, y + 10, 167f, y + 10, paint)
                    canvas.drawLine(191f, y + 10, 330f, y + 10, paint)
                    context.getDrawable(R.drawable.ic_calculator_gold)?.apply {
                        setBounds(175, (y + 6).toInt(), 182, (y + 13).toInt())
                        draw(canvas)
                    }
                    y += 20
                }
                canvas.drawTextLayout(name, 28f, y + (rowHeight - name.height) / 2f)
                canvas.drawTextLayout(amount, 330f - amount.width, y + (rowHeight - amount.height) / 2f)
                y += rowHeight
            }
            y += 15
            paint.color = if (dark) 0xFFEEE3CC.toInt() else 0xFF151515.toInt()
            canvas.drawRoundRect(28f, y, 330f, y + totalHeight, 12f, 12f, paint)
            canvas.drawTextLayout(label, 45f, y + 13)
            canvas.drawTextLayout(totalLayout, 45f, y + 17 + label.height)
            return bitmap
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
    }

    private fun text(
        value: String, font: Typeface, size: Float, color: Int, width: Int,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
    ): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font; textSize = size; this.color = color }
        return StaticLayout.Builder.obtain(value, 0, value.length, paint, width)
            .setAlignment(alignment).setIncludePad(false).build()
    }

    private fun Canvas.drawTextLayout(layout: StaticLayout, x: Float, y: Float) {
        save()
        translate(x, y)
        layout.draw(this)
        restore()
    }

    private fun drawBrand(context: Context, canvas: Canvas, ink: Int) {
        val source = BitmapFactory.decodeResource(context.resources, R.drawable.wealthward_logo)
        try {
            // The same lettering and emblem crops used by the app's BrandLockup.
            val emblem = Rect(301, 305, 942, 758)
            val wordmark = Rect(152, 777, 1099, 926)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            fun part(rect: Rect, x: Float, width: Float, color: Int, gold: Boolean = false) {
                val h = width * rect.height() / rect.width()
                val y = 51f - h / 2
                paint.colorFilter = ColorMatrixColorFilter(floatArrayOf(
                    0f, 0f, 0f, 0f, (color shr 16 and 255).toFloat(),
                    0f, 0f, 0f, 0f, (color shr 8 and 255).toFloat(),
                    0f, 0f, 0f, 0f, (color and 255).toFloat(),
                    if (gold) 5f else -1f, 0f, if (gold) -5f else 2.4f, 0f, if (gold) -65f else -50f,
                ))
                canvas.drawBitmap(source, rect, RectF(x, y, x + width, y + h), paint)
            }
            part(emblem, 75.5f, 45f, ink)
            part(emblem, 75.5f, 45f, 0xFF00C2B5.toInt(), gold = true)
            part(wordmark, 132.5f, 150f, ink)
        } finally {
            source.recycle()
        }
    }
}
