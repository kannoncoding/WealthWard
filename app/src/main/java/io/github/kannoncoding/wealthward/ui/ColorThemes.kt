package io.github.kannoncoding.wealthward.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal enum class ThemeStyle { ORIGINAL, SOLID, GRADIENT }

internal enum class ColorTheme(
    val title: String,
    val swatches: List<Color>,
    val style: ThemeStyle = ThemeStyle.ORIGINAL,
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
    ), ThemeStyle.SOLID),
    VENETIAN_CLAY("Venetian Clay", listOf(
        Color(0xFFF8ECE4), Color(0xFFDFB39E), Color(0xFFA85848), Color(0xFF3B1E1B),
    ), ThemeStyle.SOLID),
    NORDIC_FJORD("Nordic Fjord", listOf(
        Color(0xFFEDF3F7), Color(0xFFA3BED0), Color(0xFF3A617E), Color(0xFF0F1F2E),
    ), ThemeStyle.SOLID),
    OBSIDIAN_PINE("Obsidian Pine", listOf(
        Color(0xFFE8EFEA), Color(0xFF8FA89B), Color(0xFF1E4D45), Color(0xFF0B1F1C),
    ), ThemeStyle.SOLID),
    MANGO_TANGO("Mango Tango", listOf(
        Color(0xFFFFF1B8), Color(0xFFFFC24B), Color(0xFFFF8A3D), Color(0xFFF25458), Color(0xFF8E1F4A),
    ), ThemeStyle.GRADIENT),
    MIDNIGHT_BLOOM("Midnight Bloom", listOf(
        Color(0xFF0A0A1F), Color(0xFF2A1650), Color(0xFF7B2CBF), Color(0xFFDE5297), Color(0xFFFFC2E0),
    ), ThemeStyle.GRADIENT),
    GHOST("Ghost", listOf(
        Color(0xFF031522), Color(0xFF005677), Color(0xFF00B8D2), Color(0xFF65E2FA), Color(0xFFB9EAF5),
    ), ThemeStyle.GRADIENT),
    WATERMELON("Watermelon", listOf(
        Color(0xFFFFE3E3), Color(0xFFFF8FA3), Color(0xFFFF4D6D), Color(0xFF6FD08C), Color(0xFF1F7A4C),
    ), ThemeStyle.GRADIENT),
    SEA_GLASS("Sea Glass", listOf(
        Color(0xFFF2FFF9), Color(0xFFC7F2E3), Color(0xFF8FD9C4), Color(0xFF5DA7A0), Color(0xFF2F5D62),
    ), ThemeStyle.GRADIENT),
}

internal val positiveLight = Color(0xFF186431)
internal val positiveDark = Color(0xFF8EE7A7)
internal val negativeLight = Color(0xFFA82835)
internal val negativeDark = Color(0xFFFF9C9C)

private val lightSurfaces = mapOf(
    ColorTheme.AURORA_NIGHT to (Color(0xFFF1F0F6) to Color(0xFFE6FAF6)),
    ColorTheme.NORTHERN_STAR to (Color(0xFFEFF1F4) to Color(0xFFE5ECF4)),
    ColorTheme.MIDNIGHT_GOLD to (Color(0xFFEFF0F5) to Color(0xFFF1EDE5)),
    ColorTheme.MISTLETOE_MOON to (Color(0xFFEFF1F0) to Color(0xFFE6EFEB)),
    ColorTheme.SUGARPLUM_FAIRY to (Color(0xFFF3EFF6) to Color(0xFFF6EAFF)),
)

internal fun themedPalette(theme: ColorTheme, isDark: Boolean): WealthPalette {
    if (theme.style != ThemeStyle.ORIGINAL) return swatchPalette(theme, isDark)
    val (darkBase, darkPanel, color, highlight, darkInk) = theme.swatches
    val (base, panel) = if (isDark) darkBase to darkPanel else lightSurfaces.getValue(theme)
    val ink = if (isDark) darkInk else darkBase
    val accent = when {
        !isDark -> darkPanel
        theme == ColorTheme.SUGARPLUM_FAIRY -> darkInk
        else -> highlight
    }
    val selection = if (isDark) StatusColors(highlight, darkBase) else StatusColors(accent, Color.White)
    val positive = if (isDark) positiveDark else positiveLight
    val negative = if (isDark) negativeDark else negativeLight
    val warning = if (isDark) Color(0xFFFFDB91) else Color(0xFF754500)
    fun status(text: Color) = StatusColors(lerp(panel, text, .08f), text)
    return WealthPalette(
        base = base,
        gradientEnd = if (isDark) lerp(base, panel, .28f) else lerp(base, color, .11f),
        ink = ink,
        panel = panel,
        divider = lerp(panel, color, .35f),
        accent = accent,
        card = if (isDark) lightSurfaces.getValue(theme).second else darkBase,
        cardInk = if (isDark) darkBase else darkInk,
        cardPositive = if (isDark) positiveLight else positiveDark,
        cardNegative = if (isDark) negativeLight else negativeDark,
        selection = selection,
        green = status(positive),
        orange = status(warning),
        red = status(negative),
        isDark = isDark,
        colorTheme = theme,
    )
}

private fun swatchPalette(theme: ColorTheme, isDark: Boolean): WealthPalette {
    val colors = theme.swatches
    val darkest = colors.minBy { it.luminance() }
    val lightest = colors.maxBy { it.luminance() }
    val darkInk = Color.Black.copy(alpha = .38f).compositeOver(darkest)
    val ink = if (isDark) lightest else darkInk
    val panel = if (isDark) Color(0xFF17202A) else Color.White
    val accent = if (isDark) lerp(colors.sortedByDescending { it.luminance() }[1], lightest, .15f) else ink
    // Preserve the stop order, even for themes that begin at the dark end.
    // Text outside cards needs a consistent surface across the entire gradient.
    val stops = if (theme.style == ThemeStyle.GRADIENT) {
        val veil = if (isDark) Color.Black.copy(alpha = .83f) else Color.White.copy(alpha = .86f)
        colors.map { veil.compositeOver(it) }
    } else {
        val solid = if (isDark) darkest else lightest
        listOf(solid, solid)
    }
    fun status(text: Color) = StatusColors(lerp(panel, text, .08f), text)
    return WealthPalette(
        base = stops.first(), gradientEnd = stops.last(), backgroundStops = stops,
        ink = ink, panel = panel, divider = lerp(panel, accent, .32f), accent = accent,
        card = if (isDark) lightest else ink,
        cardInk = if (isDark) darkInk else lightest,
        cardPositive = if (isDark) positiveLight else positiveDark,
        cardNegative = if (isDark) negativeLight else negativeDark,
        selection = StatusColors(accent, if (isDark) stops.first() else Color.White),
        green = status(if (isDark) positiveDark else positiveLight),
        orange = status(if (isDark) Color(0xFFFFDB91) else Color(0xFF754500)),
        red = status(if (isDark) negativeDark else negativeLight),
        isDark = isDark, colorTheme = theme,
    )
}
