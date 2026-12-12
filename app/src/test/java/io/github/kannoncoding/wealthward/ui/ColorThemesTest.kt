package io.github.kannoncoding.wealthward.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorThemesTest {
    private val custom = ColorTheme.entries.filterNot { it == ColorTheme.WEALTHWARD }

    @Test fun classicKeepsExistingSurfacesAndBalances() {
        val light = wealthPalette(false, ColorTheme.WEALTHWARD)
        val dark = wealthPalette(true, ColorTheme.WEALTHWARD)
        assertEquals(listOf(Color(0xFFEEE3CC), Color(0xFFE8DBC4)), light.backgroundStops)
        assertEquals(listOf(Color(0xFF151515), Color(0xFF101010)), dark.backgroundStops)
        assertEquals(Color(0xFFF4EAD8), light.panel)
        assertEquals(Color(0xFF202020), dark.panel)
        assertEquals(Color(0xFF151515), light.card)
        assertEquals(Color(0xFFEEE3CC), dark.card)
        assertEquals(Color(0xFF00C2B5), light.cardPositive)
        assertEquals(Color(0xFF006A68), dark.cardPositive)
    }

    @Test fun originalGradientsKeepTheirOrderAndOpacity() {
        val originals = listOf(ColorTheme.MANGO_TANGO, ColorTheme.MIDNIGHT_BLOOM, ColorTheme.GHOST,
            ColorTheme.WATERMELON, ColorTheme.SEA_GLASS)
        for (dark in listOf(false, true)) {
            val veil = if (dark) Color.Black.copy(alpha = .83f) else Color.White.copy(alpha = .86f)
            originals.forEach { theme ->
                assertEquals(theme.swatches.map { veil.compositeOver(it) }, wealthPalette(dark, theme).backgroundStops)
            }
        }
    }

    @Test fun eachCustomThemeHasDistinctCardsAndAVisibleGradient() {
        for (dark in listOf(false, true)) {
            val palettes = custom.map { wealthPalette(dark, it) }
            assertEquals(custom.size, palettes.map { it.panel }.distinct().size)
            assertEquals(custom.size, palettes.map { it.card }.distinct().size)
            palettes.forEach { p ->
                assertEquals(p.base, p.backgroundStops.first())
                assertEquals(p.gradientEnd, p.backgroundStops.last())
                assertTrue(p.colorTheme.title, p.backgroundStops.distinct().size >= 3)
                assertNotEquals(p.panel, p.insetButtonFill)
                assertNotEquals(p.panel, p.card)
            }
        }
    }

    @Test fun textIsReadableOnEveryStopAndCard() {
        for (dark in listOf(false, true)) for (theme in custom) {
            val p = wealthPalette(dark, theme)
            fun checkContrast(surface: Color, colors: List<Color>) {
                val a = surface.luminance()
                colors.forEach { color ->
                    val b = color.luminance()
                    val ratio = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
                    assertTrue("$theme dark=$dark $color on $surface = $ratio", ratio >= 4.5f)
                }
            }
            (p.backgroundStops + p.panel).forEach {
                checkContrast(it, listOf(p.ink, p.accent, p.balanceColor(1), p.balanceColor(-1)))
            }
            checkContrast(p.card, listOf(p.cardInk, p.cardPositive, p.cardNegative,
                p.cardInk.copy(alpha = .82f).compositeOver(p.card)))
            checkContrast(p.accent, listOf(p.onAccent))
            listOf(p.green, p.orange, p.red, p.selection).forEach { checkContrast(it.background, listOf(it.text)) }
        }
    }
}
