package io.github.kannoncoding.wealthward.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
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
import androidx.compose.ui.graphics.toArgb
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
    val theme = LocalPalette.current.colorTheme
    return rememberCalculatorImageDownload {
        if (selected.isEmpty()) null else CalculatorImage(
            title = localized("Cálculo de otros gastos"),
            currency = calculatorImageCurrencyLabel(currency),
            entries = selected.map { (name, value) -> CalculatorImageEntry(name, imageAmount(value, currency)) },
            totalLabel = localized("Total seleccionado"),
            totals = listOf(imageAmount(selected.fold(BigInteger.ZERO) { sum, (_, value) -> sum + value }, currency)),
            dark = dark,
            theme = theme,
        )
    }
}

@Composable
internal fun rememberCalculatorImageDownload(
    mode: CalculatorMode,
    selected: List<CalculatorItem>,
    alternatives: Set<String>,
    totals: Map<Currency, BigInteger>,
    dark: Boolean,
    fullRows: Set<String> = emptySet(),
): () -> Unit {
    val theme = LocalPalette.current.colorTheme
    return rememberCalculatorImageDownload {
        if (selected.isEmpty()) null else calculatorSelectionImage(mode, selected, alternatives, totals, dark, theme, fullRows)
    }
}

internal fun calculatorSelectionImage(
    mode: CalculatorMode,
    selected: List<CalculatorItem>,
    alternatives: Set<String>,
    totals: Map<Currency, BigInteger>,
    dark: Boolean,
    theme: ColorTheme = ColorTheme.WEALTHWARD,
    fullRows: Set<String> = emptySet(),
): CalculatorImage {
    val currencies = listOf(Currency.CRC, Currency.USD).filter { it in totals }
    return CalculatorImage(
        title = localized(mode.label),
        currency = when (currencies.size) {
            1 -> calculatorImageCurrencyLabel(currencies.single())
            else -> localized("CRC · Colones   /   USD · Dólares")
        },
        entries = selected.map { item ->
            val useFull = item.id in fullRows
            val amount = item.amount(item.id in alternatives, useFull)
            CalculatorImageEntry(
                name = item.name,
                amount = imageAmount(amount.minor, item.currency),
                variant = listOfNotNull(
                    amount.label.takeIf { item.alternative != null }?.let { localized(it) },
                    if (item.shared) localized(if (useFull) "Importe total" else "Mi aporte") else null,
                ).joinToString(" · "),
            )
        },
        totalLabel = localized("Total seleccionado"),
        totals = currencies.map { imageAmount(totals.getValue(it), it) },
        dark = dark,
        theme = theme,
    )
}

private fun calculatorImageCurrencyLabel(currency: Currency) =
    localized(if (currency == Currency.CRC) "CRC · Colones costarricenses" else "USD · Dólares estadounidenses")

private fun imageAmount(minor: BigInteger, currency: Currency) =
    ledgerAmount(BigDecimal(minor, 2), currency, accountBalance = true)

@Composable
private fun rememberCalculatorImageDownload(
    createImage: () -> CalculatorImage?,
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
    return download@{
        if (!exporting && pending == null) {
            val image = createImage() ?: return@download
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
        if (image == null) emptyList() else listOf(
            image.title, image.currency, image.totalLabel, image.dark.toString(), image.totals.size.toString(),
        ) + image.totals + image.entries.flatMap { (name, amount, variant) -> listOf(name, amount, variant) } + listOf(image.theme.name)
    },
    restore = { values ->
        if (values.isEmpty()) null else {
            val totalCount = values[4].toIntOrNull()
            val entriesStart = 5 + (totalCount ?: 0)
            val previousFormat = totalCount == null
            val entryValues = values.drop(entriesStart)
            val hasTheme = !previousFormat && entryValues.size % 3 == 1
            val theme = if (hasTheme) ColorTheme.entries.find { it.name == entryValues.last() } else null
            CalculatorImage(
                title = values[0],
                currency = values[1],
                entries = entryValues.dropLast(if (hasTheme) 1 else 0).chunked(if (previousFormat) 2 else 3).map { entry ->
                    CalculatorImageEntry(entry[0], entry[1], entry.getOrElse(2) { "" })
                },
                totalLabel = values[2],
                totals = if (previousFormat) listOf(values[3]) else values.subList(5, entriesStart),
                dark = values[if (previousFormat) 4 else 3].toBoolean(),
                theme = theme ?: ColorTheme.WEALTHWARD,
            )
        }
    },
)

internal data class CalculatorImageEntry(val name: String, val amount: String, val variant: String = "")

private data class CalculatorImageRowLayout(
    val name: StaticLayout,
    val amount: StaticLayout,
    val variant: StaticLayout?,
) {
    val nameHeight = name.height + (variant?.let { it.height + 3 } ?: 0)
    val height = maxOf(38, nameHeight + 8, amount.height + 8)
}

internal data class CalculatorImage(
    val title: String,
    val currency: String,
    val entries: List<CalculatorImageEntry>,
    val totalLabel: String,
    val totals: List<String>,
    val dark: Boolean,
    val theme: ColorTheme = ColorTheme.WEALTHWARD,
) {
    fun save(context: Context, destination: Uri?) {
        val image = render(context)
        try {
            if (destination != null) {
                write(context, destination, image)
                return
            }
            if (Build.VERSION.SDK_INT < 29) throw IOException("Downloads destination unavailable")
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
        val palette = wealthPalette(dark, theme).takeUnless { it.isClassic }
        val ink = palette?.ink?.toArgb() ?: if (dark) 0xFFEEE3CC.toInt() else 0xFF151515.toInt()
        val muted = palette?.muted?.toArgb() ?: if (dark) 0xFFC8BDA7.toInt() else 0xFF5F574B.toInt()
        val titleLayout = text(title, heading, 24f, ink, 302, Layout.Alignment.ALIGN_CENTER)
        val currencyLayout = text(currency, inter, 12f, muted, 302, Layout.Alignment.ALIGN_CENTER)
        val rows = entries.map { (name, amount, variant) ->
            val amountPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = semiBold; textSize = 16f }
            val amountWidth = (amountPaint.measureText(amount).toInt() + 2).coerceIn(70, 170)
            val nameWidth = 302 - amountWidth - 12
            val nameLayout = text(name, semiBold, 16f, ink, nameWidth)
            val amountLayout = text(amount, semiBold, 16f, ink, amountWidth, Layout.Alignment.ALIGN_OPPOSITE)
            val variantLayout = variant.takeIf { it.isNotEmpty() }?.let { text(it, inter, 12f, muted, nameWidth) }
            CalculatorImageRowLayout(nameLayout, amountLayout, variantLayout)
        }
        val totalLayouts = totals.map {
            text(it, heading, 32f, palette?.onAccent?.toArgb() ?: if (dark) 0xFF006A68.toInt() else 0xFF00C2B5.toInt(), 268)
        }
        val label = text(totalLabel, semiBold, 13f, palette?.onAccent?.toArgb() ?: if (dark) 0xFF423B31.toInt() else 0xFFEEE3CC.toInt(), 268)
        val totalGap = 4
        val totalHeight = 30 + label.height + totalLayouts.sumOf { it.height } + (totalLayouts.size - 1) * totalGap
        val rowsHeight = rows.sumOf { it.height.toLong() } + (entries.size - 1L) * 20
        val height = 150 + titleLayout.height + currencyLayout.height + rowsHeight + totalHeight
        // Huge user lists remain usable in the calculator. Reduce only PNG resolution to bound allocation.
        val pixelBudget = minOf(24_000_000L, Runtime.getRuntime().maxMemory() / 12)
        require(height <= pixelBudget / 358)
        val scale = minOf(3, kotlin.math.sqrt(pixelBudget.toDouble() / (358 * height)).toInt())
        val bitmap = Bitmap.createBitmap(358 * scale, height.toInt() * scale, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap).apply { scale(scale.toFloat(), scale.toFloat()) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = palette?.panel?.toArgb() ?: if (dark) 0xFF202020.toInt() else 0xFFFFF5DF.toInt()
            if (palette != null && theme.style == ThemeStyle.GRADIENT) {
                paint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    palette.backgroundStops.map { it.toArgb() }.toIntArray(), null, Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRoundRect(0f, 0f, 358f, height.toFloat(), 16f, 16f, paint)
            paint.shader = null
            paint.color = palette?.actionOutline?.toArgb() ?: if (dark) 0xFF494540.toInt() else 0xFFC6BAA6.toInt()
            paint.style = Paint.Style.STROKE
            canvas.drawRoundRect(.5f, .5f, 357.5f, height.toFloat() - .5f, 16f, 16f, paint)
            paint.style = Paint.Style.FILL
            drawBrand(context, canvas, ink, palette?.accent?.toArgb() ?: 0xFF00C2B5.toInt())
            var y = 87f
            canvas.drawTextLayout(titleLayout, 28f, y)
            y += titleLayout.height + 5f
            canvas.drawTextLayout(currencyLayout, 28f, y)
            y += currencyLayout.height + 15f
            rows.forEachIndexed { index, row ->
                if (index > 0) {
                    paint.color = palette?.ornament?.toArgb() ?: if (dark) 0xFF755E38.toInt() else 0xFFBEA372.toInt()
                    paint.strokeWidth = 1f
                    canvas.drawLine(28f, y + 10, 167f, y + 10, paint)
                    canvas.drawLine(191f, y + 10, 330f, y + 10, paint)
                    context.getDrawable(R.drawable.ic_calculator_gold)?.apply {
                        palette?.ornament?.toArgb()?.let { setTint(it) }
                        setBounds(175, (y + 6).toInt(), 182, (y + 13).toInt())
                        draw(canvas)
                    }
                    y += 20
                }
                val nameTop = y + (row.height - row.nameHeight) / 2f
                canvas.drawTextLayout(row.name, 28f, nameTop)
                row.variant?.let { canvas.drawTextLayout(it, 28f, nameTop + row.name.height + 3) }
                canvas.drawTextLayout(row.amount, 330f - row.amount.width, y + (row.height - row.amount.height) / 2f)
                y += row.height
            }
            y += 15
            paint.color = palette?.accent?.toArgb() ?: if (dark) 0xFFEEE3CC.toInt() else 0xFF151515.toInt()
            canvas.drawRoundRect(28f, y, 330f, y + totalHeight, 12f, 12f, paint)
            canvas.drawTextLayout(label, 45f, y + 13)
            var totalTop = y + 17 + label.height
            totalLayouts.forEach { layout ->
                canvas.drawTextLayout(layout, 45f, totalTop)
                totalTop += layout.height + totalGap
            }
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

    private fun drawBrand(context: Context, canvas: Canvas, ink: Int, accent: Int) {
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
            part(emblem, 75.5f, 45f, accent, gold = true)
            part(wordmark, 132.5f, 150f, ink)
        } finally {
            source.recycle()
        }
    }
}
