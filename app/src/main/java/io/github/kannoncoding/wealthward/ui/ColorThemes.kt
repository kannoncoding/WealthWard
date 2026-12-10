package io.github.kannoncoding.wealthward.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

internal enum class ColorTheme(val title: String, val swatches: List<Color>) {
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
