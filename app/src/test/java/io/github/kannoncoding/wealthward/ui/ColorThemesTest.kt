package io.github.kannoncoding.wealthward.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.kannoncoding.wealthward.domain.Currency
import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorThemesTest {
    private val themes = ColorTheme.entries.filter { it.style != ThemeStyle.ORIGINAL }

    @Test fun themeNamesAndStopsSurviveSelectionAndExport() {
        assertEquals(4, themes.count { it.style == ThemeStyle.SOLID })
        assertEquals(5, themes.count { it.style == ThemeStyle.GRADIENT })
        for (theme in themes) for (dark in listOf(false, true)) {
            val palette = wealthPalette(dark, ColorTheme.valueOf(theme.name))
            assertEquals(theme, palette.colorTheme)
            val gradient = theme.style == ThemeStyle.GRADIENT
            assertEquals(if (gradient) 5 else 4, theme.swatches.size)
            assertEquals(if (gradient) 5 else 1, palette.backgroundStops.distinct().size)
            assertEquals(palette.base, palette.backgroundStops.first())
            assertEquals(palette.gradientEnd, palette.backgroundStops.last())
            val export = calculatorSelectionImage(
                CalculatorMode.ALL, emptyList(), emptySet(), mapOf(Currency.CRC to BigInteger.ONE), dark, theme,
            )
            assertEquals(theme, export.theme)
            assertEquals(dark, export.dark)
        }
    }

    @Test fun textAndBalancesKeepContrastAcrossBothModes() {
        for (theme in themes) for (dark in listOf(false, true)) {
            val p = wealthPalette(dark, theme)
            fun checkContrast(fg: Color, bg: Color) {
                val a = fg.luminance()
                val b = bg.luminance()
                val ratio = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
                assertTrue("$theme dark=$dark $fg on $bg ratio=$ratio", ratio >= 4.5f)
            }
            assertEquals(if (dark) positiveDark else positiveLight, p.balanceColor(1))
            assertEquals(if (dark) negativeDark else negativeLight, p.balanceColor(-1))
            for (bg in p.backgroundStops + p.panel) {
                for (fg in listOf(p.ink, p.muted, p.accent, p.balanceColor(1), p.balanceColor(-1))) {
                    checkContrast(fg, bg)
                }
            }
            for (fg in listOf(p.cardInk, p.cardPositive, p.cardNegative)) checkContrast(fg, p.card)
            checkContrast(p.selection.text, p.selection.background)
            checkContrast(p.onAccent, p.accent)
        }
    }
}
