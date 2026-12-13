package io.github.kannoncoding.wealthward.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal enum class ColorTheme(
    val title: String,
    val swatches: List<Color>,
    val orderedGradient: Boolean = false,
) {
    WEALTHWARD("WealthWard Clásico", listOf(
        Color(0xFF151515), Color(0xFFEEE3CC), Color(0xFF00C2B5), Color(0xFFF1E4D1), Color(0xFFF4EAD8),
    )),
    WEALTHWARD_GOLD("WealthWard Gold", listOf(
        Color(0xFF151515), Color(0xFFEEE3CC), Color(0xFF745619), Color(0xFFD4B577), Color(0xFFF4EAD8),
    )),
    AURORA_NIGHT("Aurora Night", listOf(
        Color(0xFF0A0E2E), Color(0xFF3A2380), Color(0xFF2FD3B5), Color(0xFF7CF0C8), Color(0xFFB49CFF),
    )),
    NORTHERN_STAR("Northern Star", listOf(
        Color(0xFF04091A), Color(0xFF14325C), Color(0xFF2A5FA0), Color(0xFF5AAED3), Color(0xFFE8F8FF),
    )),
    MIDNIGHT_GOLD("Midnight Gold", listOf(
        Color(0xFF060918), Color(0xFF1A2A6C), Color(0xFF8C6A2A), Color(0xFFD4A84A), Color(0xFFF7E3A8),
    )),
    MISTLETOE_MOON("Mistletoe Moon", listOf(
        Color(0xFF0B1813), Color(0xFF173D2C), Color(0xFF2E7A57), Color(0xFFCFE8B8), Color(0xFFF1E4B5),
    )),
    SUGARPLUM_FAIRY("Sugarplum Fairy", listOf(
        Color(0xFF1A0624), Color(0xFF5A1A7A), Color(0xFFB84DFF), Color(0xFFFF5FB2), Color(0xFFFFB3E1),
    )),
    VELVET_BORDEAUX("Velvet Bordeaux", listOf(
        Color(0xFFF6ECEE), Color(0xFFD5A7B1), Color(0xFF7E3546), Color(0xFF2A0E16),
    )),
    VENETIAN_CLAY("Venetian Clay", listOf(
        Color(0xFFF8ECE4), Color(0xFFDFB39E), Color(0xFFA85848), Color(0xFF3B1E1B),
    )),
    NORDIC_FJORD("Nordic Fjord", listOf(
        Color(0xFFEDF3F7), Color(0xFFA3BED0), Color(0xFF3A617E), Color(0xFF0F1F2E),
    )),
    OBSIDIAN_PINE("Obsidian Pine", listOf(
        Color(0xFFE8EFEA), Color(0xFF8FA89B), Color(0xFF1E4D45), Color(0xFF0B1F1C),
    )),
    MANGO_TANGO("Mango Tango", listOf(
        Color(0xFFFFF1B8), Color(0xFFFFC24B), Color(0xFFFF8A3D), Color(0xFFF25458), Color(0xFF8E1F4A),
    ), orderedGradient = true),
    MIDNIGHT_BLOOM("Midnight Bloom", listOf(
        Color(0xFF0A0A1F), Color(0xFF2A1650), Color(0xFF7B2CBF), Color(0xFFDE5297), Color(0xFFFFC2E0),
    ), orderedGradient = true),
    GHOST("Ghost", listOf(
        Color(0xFF031522), Color(0xFF005677), Color(0xFF00B8D2), Color(0xFF65E2FA), Color(0xFFB9EAF5),
    ), orderedGradient = true),
    WATERMELON("Watermelon", listOf(
        Color(0xFFFFE3E3), Color(0xFFFF8FA3), Color(0xFFFF4D6D), Color(0xFF6FD08C), Color(0xFF1F7A4C),
    ), orderedGradient = true),
    SEA_GLASS("Sea Glass", listOf(
        Color(0xFFF2FFF9), Color(0xFFC7F2E3), Color(0xFF8FD9C4), Color(0xFF5DA7A0), Color(0xFF2F5D62),
    ), orderedGradient = true),
}

internal val positiveLight = Color(0xFF186431)
internal val positiveDark = Color(0xFF8EE7A7)
internal val negativeLight = Color(0xFFA82835)
internal val negativeDark = Color(0xFFFF9C9C)

// Composite in sRGB to match the design swatches and the original five gradients.
private fun Color.tint(overlay: Color, alpha: Float) =
    overlay.copy(alpha = alpha).compositeOver(this)

private fun ColorTheme.stops(dark: Boolean, darkest: Color, lightest: Color, tone: Color): List<Color> {
    if (orderedGradient) {
        return swatches.map { if (dark) it.tint(Color.Black, .83f) else it.tint(Color.White, .86f) }
    }
    return if (dark) listOf(
        darkest.tint(Color.Black, .35f),
        darkest.tint(tone, .28f),
        tone.tint(Color.Black, .64f),
    ) else listOf(
        lightest.tint(Color.White, .65f),
        tone.tint(Color.White, .82f),
        swatches[if (this == ColorTheme.WEALTHWARD_GOLD) 3 else 1].tint(Color.White, .77f),
    )
}

// Move the swatch toward the foreground until it remains readable at every stop.
private fun Color.readableOn(surfaces: List<Color>, dark: Boolean): Color {
    val target = if (dark) Color.White else Color.Black
    val limit = if (dark) surfaces.maxOf { it.luminance() } else surfaces.minOf { it.luminance() }
    for (step in 0..20) {
        val candidate = tint(target, step / 20f)
        val value = candidate.luminance()
        val ratio = if (dark) (value + .05f) / (limit + .05f) else (limit + .05f) / (value + .05f)
        if (ratio >= 4.65f) return candidate
    }
    return target
}

internal fun themedPalette(theme: ColorTheme, isDark: Boolean): WealthPalette {
    val darkest = theme.swatches.minBy { it.luminance() }
    val lightest = theme.swatches.maxBy { it.luminance() }
    val tone = theme.swatches[if (theme == ColorTheme.WEALTHWARD_GOLD) 3 else 2]
    val stops = theme.stops(isDark, darkest, lightest, tone)
    val aurora = theme == ColorTheme.AURORA_NIGHT
    val violet = theme.swatches[1]
    val panel = if (aurora) {
        if (isDark) violet.tint(darkest, .65f) else violet.tint(Color.White, .92f)
    } else if (isDark) tone.tint(Color.Black, .68f) else tone.tint(Color.White, .91f)
    val surfaces = stops + panel
    val darkInk = darkest.tint(Color.Black, .55f)
    val lightInk = lightest.tint(Color.White, .55f)
    val ink = (if (isDark) lightInk else darkInk).readableOn(surfaces, isDark)
    val accent = if (aurora) theme.swatches[if (isDark) 4 else 1].readableOn(surfaces, isDark)
        else tone.readableOn(surfaces, isDark)
    val card = if (isDark) tone.tint(Color.White, .70f) else tone.tint(Color.Black, .67f)
    val cardInk = if (isDark) darkest.tint(Color.Black, .50f) else lightest.tint(Color.White, .60f)
    fun status(color: Color): StatusColors {
        val fill = panel.tint(color, .08f)
        return StatusColors(fill, color.readableOn(surfaces + fill, isDark))
    }
    return WealthPalette(
        base = stops.first(), gradientEnd = stops.last(), backgroundStops = stops,
        ink = ink, panel = panel, divider = lerp(panel, accent, .32f), accent = accent,
        card = card, cardInk = cardInk.readableOn(listOf(card), !isDark),
        cardPositive = (if (isDark) positiveLight else positiveDark).readableOn(listOf(card), !isDark),
        cardNegative = (if (isDark) negativeLight else negativeDark).readableOn(listOf(card), !isDark),
        selection = if (aurora) StatusColors(violet, Color.White) else StatusColors(accent, if (isDark) Color.Black else Color.White),
        green = status(if (isDark) positiveDark else positiveLight),
        orange = status(if (isDark) Color(0xFFFFDB91) else Color(0xFF754500)),
        red = status(if (isDark) negativeDark else negativeLight),
        isDark = isDark, colorTheme = theme,
    )
}
