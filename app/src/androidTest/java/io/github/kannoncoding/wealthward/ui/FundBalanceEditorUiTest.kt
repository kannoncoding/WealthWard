package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.kannoncoding.wealthward.domain.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.math.BigDecimal

class FundBalanceEditorUiTest {
    @get:Rule val ui = createComposeRule()
    private var submitted: F05Command.EditFund? = null
    private var cancelled = false

    @Test fun selectValidateDeselectAndConfirmOnlyEditedBalances() {
        val account = AccountDetail("a", "bank", "Familia", Currency.CRC, "CASH", null,
            false, 9500000, 5000000, 4500000, 0, listOf(ReserveBalance("a","e","Emergencias",5000000)), null)
        val other = account.copy(id = "b", name = "Viajes", reservedMinor = 0, reserves = emptyList())
        val date = java.time.LocalDate.parse("2026-12-13")
        val bill = PlannedOccurrence("bill", "template", 1, "2026-12", 1, "Alquiler", "Casa", PlanNature.FIXED,
            Currency.CRC, "2026-12-25", 1500000, null, 0L, 1500000, account.id, null, false, emptyList())
        var command: F05Command.UpdateBalances? = null
        ui.setContent {
            WealthTheme(true, colorTheme = ColorTheme.AURORA_NIGHT) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BalanceEditor(F05Snapshot(accounts = listOf(account, other)), F06Snapshot(occurrences = listOf(bill)),
                        date, false) { command = it }
                }
            }
        }
        val fields = ui.onAllNodesWithText("Nuevo saldo")
        val labels = ui.onAllNodesWithText("Editar esta cuenta")
        val review = ui.onNodeWithText("Revisar cambios")
        fields[0].assertIsNotEnabled()
        labels[0].performClick()
        fields[1].assertIsNotEnabled()
        fields[0].performTextReplacement("40000")
        ui.onNodeWithText("Emergencias", substring = true).assertExists()
        review.assertIsNotEnabled()
        labels[0].performClick()
        fields[0].assertIsNotEnabled()
        labels[0].performClick()
        fields[0].assertTextContains("95000.00")
        fields[0].performTextReplacement("55000,50")
        ui.onNodeWithText("Alquiler", substring = true).assertExists()
        review.performScrollTo().performClick()
        ui.onNodeWithText("Cancelar").performClick()
        assertNull(command)
        review.performScrollTo().performClick()
        ui.onNodeWithText("Confirmar cambios").performClick()
        ui.runOnIdle { assertEquals(BalanceUpdate("a", Currency.CRC, "CASH", 9500000, 5500050), command?.rows?.single()) }
    }

    @Test fun importIsAvailableInConfig() {
        var route = ""
        ui.setContent { WealthTheme(false) { ConfigurationMenu { id, _ -> route = id } } }
        ui.onNodeWithText("Importar cuentas").performClick()
        ui.runOnIdle { assertEquals("import", route) }
    }

    @Test fun auroraHasVioletButtonsAndLavenderAccentsInBothModes() {
        val theme = ColorTheme.AURORA_NIGHT
        for (dark in listOf(true, false)) {
            val palette = wealthPalette(dark, theme)
            assertEquals(theme.swatches[1], palette.selection.background)
            if (dark) assertEquals(theme.swatches[4], palette.actionOutline)
            else assertEquals(theme.swatches[1], palette.accent)
            assertTrue(palette.accent.blue > palette.accent.green)
            assertEquals(3, palette.backgroundStops.distinct().size)
        }
    }

    private fun open(billMinor: Long = 4000L, hidden: Boolean = false) {
        val balance = ReserveBalance("actual", "purpose", "Vacaciones", 10000L)
        val actual = AccountDetail("actual", "bank", "Cuenta real", Currency.CRC, "CASH", null,
            false, 18000L, 10000L, 8000L, 0L, listOf(balance), null, hiddenFromSummary = hidden)
        val preferred = actual.copy(id = "other", name = "Otra cuenta", balanceMinor = 90000L,
            unassignedMinor = 90000L, reservedMinor = 0L, reserves = emptyList())
        val fund = ReserveFund("fund", "purpose", "Vacaciones", ReserveFundKind.PURPOSE,
            listOf(balance), preferredAccountId = preferred.id, currency = Currency.CRC)
        val snapshot = F05Snapshot(accounts = listOf(preferred, actual), funds = listOf(fund))
        val month = today().take(7)
        val bill = PlannedOccurrence("bill", "template", 1, month, 1, "Luz", "Casa", PlanNature.FIXED,
            Currency.CRC, "$month-01", billMinor, null, 0L, billMinor, actual.id, null, false, emptyList())
        val draft = Drafts(mutableStateMapOf())
        ui.setContent {
            WealthTheme(false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    F05Form("editFund", fund.id, snapshot, draft, false, onError = { fail(it) },
                        onSubmit = { submitted = it as F05Command.EditFund },
                        onCancel = { cancelled = true }, preview = { emptyList() },
                        plan = F06Snapshot(occurrences = listOf(bill)))
                }
            }
        }
    }

    private fun total() = ui.onNodeWithContentDescription(localized("Nuevo total")).performScrollTo()
    private fun save() = ui.onNodeWithText(localized("Guardar")).performScrollTo()

    @Test fun onlyIncrementUsesActualAccountAfterBillsAndExactLimitCanBeSaved() {
        open()
        total().assertTextContains("100.00").performTextReplacement("150")
        ui.onNodeWithText(localized("Faltan")).assertExists()
        ui.onNodeWithText("₡\u00a010").assertExists()
        save().assertIsNotEnabled()
        total().performTextReplacement("140")
        save().assertIsEnabled().performClick()
        ui.runOnIdle { assertEquals(ReserveBalanceEdit("actual", 10000L, 14000L), submitted?.balanceEdit) }
    }

    @Test fun invalidAmountsAreBlockedAndReleaseCanBeCancelled() {
        open()
        for (invalid in listOf("-1", "2.345", "")) {
            total().performTextReplacement(invalid)
            save().assertIsNotEnabled()
        }
        total().performTextReplacement("70,50")
        ui.onNodeWithText(localized("Se liberan")).assertExists()
        ui.onNodeWithText("₡\u00a029,50").assertExists()
        save().assertIsEnabled()
        ui.onNodeWithText(localized("Cancelar")).performScrollTo().performClick()
        ui.runOnIdle { assertTrue(cancelled); assertNull(submitted) }
    }

    @Test fun negativeUnassignedIsIncludedInShortfallButDoesNotBlockReleases() {
        open(billMinor = 9000L)
        total().performTextReplacement("120")
        ui.onNodeWithText("₡\u00a030").assertExists()
        save().assertIsNotEnabled()
        total().performTextReplacement("95")
        save().assertIsEnabled().performClick()
        ui.runOnIdle { assertEquals(ReserveBalanceEdit("actual", 10000L, 9500L), submitted?.balanceEdit) }
    }

    @Test fun hiddenAccountRequiresLinkOnlyForIncreases() {
        open(hidden = true)
        total().performTextReplacement("110")
        save().assertIsNotEnabled()
        total().performTextReplacement("90")
        save().assertIsEnabled()
    }

    @Test fun zeroReleasesEntireReserve() {
        open()
        total().performTextReplacement("0")
        save().performClick()
        ui.runOnIdle { assertEquals(ReserveBalanceEdit("actual", 10000L, 0L), submitted?.balanceEdit) }
    }

    @Test fun unchangedAmountSubmitsMetadataOnly() {
        open()
        save().performClick()
        ui.runOnIdle { assertNotNull(submitted); assertNull(submitted?.balanceEdit) }
    }

    @Test fun revalidationErrorsPreserveShortfallInBothLanguages() {
        val message = "Insufficient unassigned money in this account: CRC 15000.00"
        assertEquals("Faltan CRC 15000.00 en esta cuenta. El monto original se conserva.",
            AppLanguage.SPANISH.backendMessage(message))
        assertEquals("This account is short by CRC 15000.00. The original amount stays unchanged.",
            AppLanguage.ENGLISH.backendMessage(message))
        assertEquals("El monto apartado cambió. Vuelve a abrir el fondo.",
            AppLanguage.SPANISH.backendMessage("Reserve balance changed. Reopen the fund."))
    }
}
