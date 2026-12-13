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
