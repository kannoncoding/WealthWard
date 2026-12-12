package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.kannoncoding.wealthward.domain.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BalanceVerificationUiTest {
    @get:Rule val ui = createComposeRule()

    private fun click(label: String) = ui.onNodeWithText(localized(label)).performScrollTo().performClick()

    @Test fun onlyUnresolvedOlderHoldsRemainVisible() {
        val hold = HoldDetail("h", "a", 100L, "Compra", "2026-09-30", "PENDING")
        assertTrue(hold.visibleInMonth("2026-12"))
        assertFalse(hold.visibleInMonth("2026-08"))
        assertFalse(hold.copy(status = "CONFIRMED").visibleInMonth("2026-12"))
        assertTrue(hold.copy(status = "RELEASED").visibleInMonth("2026-09"))
    }

    @Test fun preferenceChangesOnlyOnSave() {
        var saved: Boolean? = null
        ui.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DetailPreference(false, {}) { saved = it }
                }
            }
        }
        click("Simplificado")
        ui.runOnIdle { assertNull(saved) }
        click("Guardar preferencia")
        ui.runOnIdle { assertEquals(true, saved) }
    }

    @Test fun batchReviewsAvailableOnceAndSkipsBlankAccounts() {
        val cash = AccountDetail("a", "p", "Personal", Currency.CRC, "CASH", null, false,
            10000L, 0L, 10000L, 1500L, emptyList(), null)
        val ledger = F05Snapshot(accounts = listOf(cash, cash.copy(id = "b", name = "Viajes", currency = Currency.USD),
            cash.copy(id = "c", name = "Familia"), cash.copy(id = "d", archived = true)))
        var submitted: F05Command? = null
        ui.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VerifyBalances(ledger, "", false, {}, submit = { submitted = it })
                }
            }
        }
        val fields = ui.onAllNodes(hasSetTextAction())
        fields.assertCountEquals(3)
        fields[0].performScrollTo().performTextInput("85")
        fields[1].performScrollTo().performTextInput("80,50")
        click("Revisar diferencias")
        ui.onNodeWithText(localized("Sin diferencia · Solo verificar")).assertExists()
        ui.runOnIdle { assertNull(submitted) }
        click("Confirmar cambios")
        ui.runOnIdle {
            assertEquals(listOf(BalanceCheck("a", Currency.CRC, 8500, 8500),
                BalanceCheck("b", Currency.USD, 8500, 8050)), (submitted as F05Command.VerifyBalances).rows)
        }
    }
}
