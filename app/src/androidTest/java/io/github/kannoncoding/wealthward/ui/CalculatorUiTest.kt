package io.github.kannoncoding.wealthward.ui

import android.content.ContentUris
import android.net.Uri
import android.provider.BaseColumns
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kannoncoding.wealthward.domain.Currency
import java.io.DataInputStream
import io.github.kannoncoding.wealthward.domain.AccountDetail
import io.github.kannoncoding.wealthward.domain.OperationDetail
import io.github.kannoncoding.wealthward.domain.F05Snapshot
import org.junit.Assert.assertArrayEquals
import org.junit.Rule
import org.junit.Test

class CalculatorUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun movementSelectionUpdatesTotals() {
        val account = AccountDetail("a","bank","Cuenta",Currency.CRC,"CASH",null,false,0,0,0,0,emptyList(),null)
        val op = OperationDetail("1", today(), "INCOME", "a", null, 5200, null,
            "Dayana", "Extra", "", emptyList(), null, false, 0, 0)
        val ledger = F05Snapshot(listOf(account), listOf(op, op.copy(id = "2", merchant = "Cena", type = "EXPENSE", amountMinor = 200)))
        ui.setContent {
            WealthTheme(true) {
                CalculatorScreen(today().take(7), CalculatorMode.MOVEMENTS, emptyList(), true, true, {}, {}, {}, ledger)
            }
        }
        ui.onNodeWithText("Dayana").performClick().assertIsOn()
        ui.onNodeWithText("Seleccionar todo").performClick()
        ui.onNodeWithText("₡\u00a050").assertIsDisplayed()
        ui.onNodeWithText("Limpiar selección").performClick()
        ui.onNodeWithText("Dayana").assertIsOff()
    }

    @Test fun otherListCanBeSavedEditedReopenedAndDeleted() {
        show(CalculatorMode.OTHER, dark = false)
        val name = "Lista temporal ${System.nanoTime()}"
        ui.onNodeWithText("Nueva lista").performClick()
        ui.onNodeWithContentDescription("Lista · Nombre de la lista").performTextReplacement(name)
        ui.onNodeWithContentDescription("Gasto 1 · Nombre").performTextReplacement("Renta")
        ui.onNodeWithContentDescription("Gasto 1 · Monto (₡)").performTextReplacement("100")
        ui.onNode(hasScrollAction()).performScrollToNode(hasText("Guardar lista"))
        ui.onNodeWithText("Guardar lista").performClick()
        ui.onAllNodesWithText("₡\u00a0100")[0].assertIsDisplayed()
        ui.onNodeWithText("Editar gastos").performClick()
        ui.onNodeWithContentDescription("Gasto 1 · Monto (₡)").performTextReplacement("150")
        ui.onNode(hasScrollAction()).performScrollToNode(hasText("Guardar cambios"))
        ui.onNodeWithText("Guardar cambios").performClick()
        ui.onAllNodesWithText("₡\u00a0150")[0].assertIsDisplayed()
        ui.onNodeWithContentDescription("Volver").performClick()
        ui.onNodeWithText(name).performScrollTo().performClick()
        ui.onAllNodesWithText("₡\u00a0150")[0].assertIsDisplayed()
        ui.onNodeWithContentDescription("Volver").performClick()
        ui.onNodeWithText("Eliminar").performClick()
        ui.onNodeWithText("¿Eliminar la lista «$name»?").assertIsDisplayed()
        ui.onNode(hasText("Eliminar") and hasAnyAncestor(isDialog())).performClick()
        ui.onNodeWithText(name).assertDoesNotExist()
    }

    @Test fun debtsSelectCardsIndividuallyOrTogetherAndKeepLoanAlternatives() {
        show(CalculatorMode.DEBTS, dark = false)
        val visa = ui.onNodeWithText("Visa CRC")

        visa.assertIsOff().performClick().assertIsOn()
        ui.onNodeWithText("150,00").assertIsDisplayed()
        ui.onNodeWithContentDescription("Seleccionar todo · Deudas y Préstamos").performClick()
        ui.onNodeWithText("185,00").assertIsDisplayed()
        ui.onNodeWithText("75,00").assertIsDisplayed()

        ui.onNode(hasScrollAction()).performScrollToNode(hasText("Saldo pendiente"))
        ui.onNodeWithText("Saldo pendiente").performClick().assertIsSelected()
        ui.onNodeWithText("430,00").assertIsDisplayed()

        ui.onNodeWithText("Limpiar selección").performClick()
        ui.onNode(hasScrollAction()).performScrollToNode(hasText("Visa CRC"))
        visa.assertIsOff()
    }

    @Test fun calculateAllSelectsBothCurrenciesAndAllowsDeselectingOnlyDebts() {
        show(CalculatorMode.ALL, dark = true)

        ui.onNodeWithContentDescription("Seleccionar todo · Todas las categorías").performClick()
        ui.onNodeWithText("195,00").assertIsDisplayed()
        ui.onNodeWithText("75,00").assertIsDisplayed()
        ui.onNodeWithContentDescription("Deseleccionar todo · Deudas y Préstamos").performClick()
        ui.onNodeWithText("10,00").assertIsDisplayed()
        ui.onNodeWithText("0,00").assertIsDisplayed()
        ui.onNodeWithText("Visa CRC").assertIsOff()
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun calculateAllDownloadsSelectedCurrenciesAsPng() {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        val downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        fun exportedImages(): Set<Uri> =
            resolver.query(
                downloads,
                arrayOf(BaseColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0",
                arrayOf("WealthWard-calculo-%.png"),
                null,
            )?.use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) add(ContentUris.withAppendedId(downloads, cursor.getLong(0)))
                }
            }.orEmpty()

        val before = exportedImages()
        show(CalculatorMode.ALL, dark = true)
        val download = ui.onNodeWithText("Descargar imagen del cálculo")
        download.assertIsNotEnabled().assertIsDisplayed()
        ui.onNodeWithContentDescription("Seleccionar todo · Todas las categorías").performClick()
        ui.onNode(hasScrollAction()).performScrollToNode(hasText("Saldo pendiente"))
        ui.onNodeWithText("Saldo pendiente").performClick().assertIsSelected()
        download.assertIsDisplayed().performClick()

        try {
            ui.waitUntil(timeoutMillis = 10_000) { (exportedImages() - before).isNotEmpty() }
            val uri = (exportedImages() - before).single()
            val signature = ByteArray(8)
            DataInputStream(requireNotNull(resolver.openInputStream(uri))).use {
                it.readFully(signature)
            }
            assertArrayEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A), signature)
        } finally {
            (exportedImages() - before).forEach { resolver.delete(it, null, null) }
        }
    }

    @Test fun otherExpensesSelectAllOnFinishAndKeepDraftWhenEditing() {
        show(CalculatorMode.OTHER, dark = true)
        ui.onNodeWithText("Nueva lista").performClick()
        ui.onNodeWithText("Finalizar lista").assertIsNotEnabled()
        ui.onNodeWithText("USD").performClick().assertIsSelected()
        ui.onNodeWithContentDescription("Gasto 1 · Nombre").performTextReplacement("Transporte")
        ui.onNodeWithContentDescription("Gasto 1 · Monto (US$)").performTextReplacement("12,50")
        ui.onNode(hasScrollAction()).performScrollToNode(hasText("Agregar otro gasto"))
        ui.onNodeWithText("Agregar otro gasto").performClick()
        ui.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Gasto 2 · Nombre"))
        ui.onNodeWithContentDescription("Gasto 2 · Nombre").performTextReplacement("Comida")
        ui.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Gasto 2 · Monto (US$)"))
        ui.onNodeWithContentDescription("Gasto 2 · Monto (US$)").performTextReplacement("7.25")
        ui.onNode(hasScrollAction()).performScrollToNode(hasText("Finalizar lista"))
        ui.onNodeWithText("Finalizar lista").performClick()

        ui.onNodeWithText("US$\u00a019,75").assertIsDisplayed()
        ui.onNodeWithText("2 de 2 incluidos").assertIsDisplayed()
        ui.onNodeWithText("Transporte").assertIsOn()
        ui.onNodeWithText("Comida").assertIsOn().performClick().assertIsOff()
        ui.onNodeWithText("1 de 2 incluidos").assertIsDisplayed()
        ui.onNodeWithText("Editar gastos").performClick()

        ui.onNodeWithText("USD").assertIsSelected()
        ui.onNodeWithText("Transporte").assertIsDisplayed()
        ui.onNodeWithText("12,50").assertIsDisplayed()
    }

    private fun show(mode: CalculatorMode, dark: Boolean) {
        val items = listOf(
            CalculatorItem("card:visa", CalculatorGroup.DEBTS, "Visa CRC", "Saldo total",
                Currency.CRC, CalculatorAmount("", 15000)),
            CalculatorItem("card:mc", CalculatorGroup.DEBTS, "Mastercard USD", "Saldo total",
                Currency.USD, CalculatorAmount("", 7500)),
            CalculatorItem("debt:loan", CalculatorGroup.DEBTS, "Préstamo personal", "Deuda",
                Currency.CRC, CalculatorAmount("Cuota del mes", 3500), CalculatorAmount("Saldo pendiente", 28000)),
            CalculatorItem("expense:service", CalculatorGroup.EXPENSES, "Servicio", "Gasto mensual",
                Currency.CRC, CalculatorAmount("", 1000)),
        )
        ui.setContent {
            WealthTheme(dark) {
                CalculatorScreen("2026-11", mode, items, ready = true, isDark = dark,
                    onBack = {}, onMode = {}, onToggleAppearance = {})
            }
        }
    }
}
