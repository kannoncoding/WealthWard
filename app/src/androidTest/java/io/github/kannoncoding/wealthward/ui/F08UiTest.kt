package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import io.github.kannoncoding.wealthward.data.ProjectionLimits
import io.github.kannoncoding.wealthward.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class F08UiTest {
 @get:Rule val ui = createComposeRule()

 private val cutoff = LocalDate.parse("2026-10-02")
 private val due = cutoff.plusDays(2)
 private val crc = Currency.CRC
 private val occurrence = PlannedOccurrence("due", "template", 1, "2026-10", 0, "Factura de prueba", "Hogar",
  PlanNature.FIXED, crc, due.toString(), 20_000, 20_000, 0, 20_000, "bills", null, false, emptyList())
 private val link = ProjectionLink(ProjectionSource.OCCURRENCE, occurrence.id)
 private val input = ProjectionInput(
  month = YearMonth.parse("2026-10"), cutoff = cutoff, base = crc,
  accounts = listOf(ProjectionAccount("bills", "Facturas", Money(10_000, crc)),
   ProjectionAccount("other", "Cuenta de apoyo", Money(70_000, crc))),
  lines = listOf(
   ProjectionLine("bills", "Facturas", ProjectionComponent.LIQUID, Money(10_000, crc)),
   ProjectionLine("other", "Cuenta de apoyo", ProjectionComponent.LIQUID, Money(70_000, crc)),
   ProjectionLine("due", "Factura de prueba", ProjectionComponent.OBLIGATION, Money(20_000, crc), "bills", due, listOf(link)),
   ProjectionLine("payday", "Cobro de prueba", ProjectionComponent.INCOME, Money(50_000, crc), "bills", due.plusDays(1)),
  ),
  cashEvents = listOf(
   ProjectionCashEvent("due", "Factura de prueba", "bills", due, Money(-20_000, crc), links = listOf(link)),
   ProjectionCashEvent("payday", "Cobro de prueba", "bills", due.plusDays(1), Money(50_000, crc), receipt = true),
  ),
  greenMargin = Money(30_000, crc), target = Money(100_000, crc), planVersion = 1,
 )

 @Test fun salaryDismissalIsLimitedToOnePayday() {
  val salary = occurrence.copy(templateId = "salary", salaryRevisionId = "revision-1", nature = PlanNature.INCOME)
  val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
  val preferences = context.getSharedPreferences("test-salary-notices", 0)
  try {
   preferences.edit().putBoolean(salary.salaryNoticeKey(), true).commit()
   val saved = context.getSharedPreferences("test-salary-notices", 0)
   assertTrue(saved.getBoolean(salary.copy().salaryNoticeKey(), false))
   assertTrue(!saved.getBoolean(salary.copy(dueDate = "2026-11-15").salaryNoticeKey(), false))
   assertTrue(!saved.getBoolean(salary.copy(id = "other").salaryNoticeKey(), false))
  } finally {
   preferences.edit().remove(salary.salaryNoticeKey()).commit()
  }
 }

 @Test fun purchaseReceiptAndUsAmounts() {
  var finished = false
  assertEquals("1325800.50", "1,325,800.50".amountInput())
  assertEquals("₡\u00a01,325,800.50", ledgerAmount(java.math.BigDecimal("1325800.50"), crc))
  assertEquals(java.math.BigInteger("132580050"), otherCalculatorMinor("1,325,800.50"))
  assertEquals(null, otherCalculatorMinor("1,32,580.50"))
  ui.setContent {
   MaterialTheme {
    Column(Modifier.verticalScroll(rememberScrollState())) {
     CreditPurchaseReceiptContent(CreditPurchaseReceipt("Visa", crc, 132580050, null, null, null, null),
      onNewPurchase = {}, onFinish = { finished = true }, onCard = {}, onAccounts = {}, onPayPurchase = {})
    }
   }
  }
  ui.onNodeWithText("Finalizar").performScrollTo().performClick()
  ui.runOnIdle { assertTrue(finished) }
 }

 @Test fun positiveForecastShowsEarlierAccountDeficitAndSource() {
  show()
  ui.onNodeWithText("Avance hacia la meta 110.00 %", substring = true).performScrollTo().assertIsDisplayed()
  click("Calendario de caja")
  ui.onNodeWithText("Primer déficit detectado 2026-10-04 · CRC -100.00", substring = true).performScrollTo().assertIsDisplayed()
  click("Ver fechas · Facturas")
  ui.onNodeWithText("2026-10-04 · Factura de prueba").performScrollTo().assertIsDisplayed()
  click("Ver origen · Obligación o cobro")
  ui.onNodeWithText("Pendiente actual CRC 200.00", substring = true).performScrollTo().assertIsDisplayed()
 }

 @Test fun simulatorAppliesBothChangesAndRestoresBaseline() {
  show()
  click("Simulador")
  ui.onNodeWithText("Gasto adicional · CRC").performScrollTo().performTextInput("100")
  ui.onNodeWithText("Aumento de ahorro · CRC").performScrollTo().performTextInput("50")
  click("Calcular escenario")
  ui.waitUntil(timeoutMillis = 5_000) {
   ui.onAllNodesWithText("Remanente simulado con signo CRC 950.00").fetchSemanticsNodes().isNotEmpty()
  }
  ui.onNodeWithText("Remanente original con signo CRC 1,100.00").performScrollTo().assertIsDisplayed()
  click("Restablecer escenario")
  ui.onNodeWithText("Resultado simulado").assertDoesNotExist()
 }

 @Test fun forecastSettingsValidateLimitsForTheSelectedCurrency() {
  var applied: Map<Currency, ProjectionLimits>? = null
  show { applied = it.limits }
  click("Ajustar pronóstico")
  val cushion = ui.onNodeWithText("Colchón adicional (C) · CRC")
  val margin = ui.onNodeWithText("Margen para verde (G) · CRC")
  cushion.performScrollTo().performTextClearance()
  cushion.performTextInput("70")
  margin.performScrollTo().performTextInput("0")
  click("Aplicar al pronóstico")
  ui.onNodeWithText("Indica un margen mayor que cero.").performScrollTo().assertIsDisplayed()
  margin.performScrollTo().performTextClearance()
  margin.performTextInput("450")
  click("Aplicar al pronóstico")
  ui.runOnIdle {
   assertEquals(mapOf(Currency.CRC to ProjectionLimits(7_000, 45_000)), applied)
  }
 }

 @Test fun debtScheduleFeedsBothSummaryTotalsOnce() {
  val ledger = F05Snapshot(accounts = listOf(
   AccountDetail("bills","bills","Facturas",crc,"CASH",null,false,80000,0,80000,0,emptyList(),null)))
  val row = occurrence.copy(id = "term-debt:loan:2026-10:0", templateId = "term-debt:loan",
   nature = PlanNature.DEBT, name = "Cuota pendiente", pendingMinor = 10000, paymentPendingMinor = 10000)
  ui.setContent {
   MaterialTheme {
    Column(Modifier.verticalScroll(rememberScrollState())) {
     MonthlySummary("2026-10", due, ledger, F06Snapshot(occurrences = listOf(occurrence)),
      F07Snapshot(installments = listOf(row)), project(input)) { _, _ -> }
    }
   }
  }
  ui.onAllNodesWithText("₡\u00a0500")[0].assertIsDisplayed()
  ui.onNodeWithText("Restante por pagar").performScrollTo().performClick()
  ui.onAllNodesWithText("₡\u00a0300")[0].assertExists()
  ui.onAllNodesWithText("Cuota pendiente")[0].assertExists()
 }

 @Test fun summaryShowsCurrentMoneyWithoutIncludingFutureIncome() {
  val destinations = mutableListOf<Pair<String, String>>()
  val ledger = F05Snapshot(accounts = listOf(
   AccountDetail("bills","bills","Facturas",crc,"CASH",null,false,10000,0,10000,0,emptyList(),null),
   AccountDetail("other","other","Cuenta de apoyo",crc,"CASH",null,false,70000,0,70000,0,emptyList(),null)))
  ui.setContent {
   MaterialTheme {
    Column(Modifier.verticalScroll(rememberScrollState())) {
     MonthlySummary("2026-10",due,ledger,F06Snapshot(occurrences=listOf(occurrence)),F07Snapshot(),project(input)) { route, id -> destinations += route to id }
    }
   }
  }
  ui.onNodeWithText("Saldo Libre").assertIsDisplayed()
  ui.onNodeWithText("saldo libre después de gastos recurrentes, ahorros y deudas  ›").assertIsDisplayed().performClick()
  ui.onAllNodesWithText("₡\u00a0600")[0].assertIsDisplayed()
  ui.onNodeWithText("Saldo en cuentas").assertIsDisplayed()
  ui.onNodeWithText("₡\u00a0800").assertIsDisplayed()
  ui.onNodeWithText("Cuenta de apoyo").assertDoesNotExist()
  ui.onNodeWithText("Ver desglose").performScrollTo().performClick()
  ui.onNodeWithText("Cuenta de apoyo").performScrollTo().performClick()
  ui.onNodeWithText("Ocultar desglose").performScrollTo().performClick()
  ui.onNodeWithText("Cuenta de apoyo").assertDoesNotExist()
  ui.onNodeWithText("Facturas").performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Restante por pagar").performScrollTo().performClick()
  ui.onAllNodesWithText("Facturas").assertCountEquals(2)
  ui.onAllNodesWithText("Factura de prueba").assertCountEquals(2)
  ui.onNodeWithText("Cerrar").performClick()
  val upcoming = ui.onNodeWithText("Próximamente")
  upcoming.performScrollTo().performClick()
  ui.onNodeWithText("Factura de prueba").performScrollTo().performClick()
  ui.runOnIdle {
   assertEquals(listOf("summaryBreakdown" to "", "canonicalAccountDetail" to "other", "upcoming" to "", "f06pay" to occurrence.id), destinations)
  }
  val orderedRows = listOf("Próximamente", "Pagos al Día", "Ahorros", "Meta Sobrante")
  val rowTops = orderedRows.map { ui.onNodeWithText(it).getUnclippedBoundsInRoot().top }
  assertTrue(rowTops.zipWithNext().all { (above, below) -> above < below })
  ui.onNode(hasText("Ahorros") and hasText("Sin definir")).performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Ahorros").performScrollTo().performClick()
  ui.runOnIdle { assertEquals("summarySavings" to "", destinations.last()) }
  ui.onNodeWithText("Pronóstico de cierre").assertDoesNotExist()
 }

 @Test fun savingsIndicatorShowsOnlyMonthlyStatusAndOpensDetail() {
  val planned = input.copy(comparison = ProjectionComparison(plannedSaving = listOf(Money(5_000, crc))))
  val saving = ProjectionLine("saving", "Viaje", ProjectionComponent.SAVING, Money(5_000, crc))
  val projection = mutableStateOf(project(planned.copy(lines = planned.lines + saving)))
  val ledger = F05Snapshot(accounts = listOf(
   AccountDetail("bills", "bills", "Facturas", crc, "CASH", null, false, 10000, 0, 10000, 0, emptyList(), null),
  ))
  var destination = ""
  ui.setContent {
   WealthTheme(false) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
     MonthlySummary("2026-10", due, ledger, F06Snapshot(), F07Snapshot(), projection.value) { route, _ -> destination = route }
    }
   }
  }
  ui.onNodeWithContentDescription("WealthWard").assertIsDisplayed()
  ui.onNode(hasText("Ahorros") and hasContentDescription("Objetivo pendiente")).performScrollTo().assertIsDisplayed()
  ui.onNodeWithText("Sin ahorros").assertDoesNotExist()
  ui.runOnIdle { projection.value = project(planned) }
  ui.onNode(hasText("Ahorros") and hasContentDescription("Objetivo cumplido")).performScrollTo().performClick()
  ui.runOnIdle { assertEquals("summarySavings", destination) }
 }

 @Test fun movementTransferUsesFullLabelAndExistingRoute() {
  var destination = ""
  ui.setContent { WealthTheme(false) { MovementActions { route, _ -> destination = route } } }
  ui.onNodeWithContentDescription("Transferir entre cuentas").performClick()
  ui.runOnIdle { assertEquals("transfer", destination) }
 }

 @Test fun paymentIndicatorDistinguishesNoRecordsFromPaidOnly() {
  val plan = mutableStateOf(F06Snapshot())
  val ledger = F05Snapshot(accounts = listOf(
   AccountDetail("bills", "bills", "Facturas", crc, "CASH", null, false, 10000, 0, 10000, 0, emptyList(), null),
  ))
  ui.setContent {
   WealthTheme(false) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
     MonthlySummary("2026-10", due, ledger, plan.value, F07Snapshot(), null) { _, _ -> }
    }
   }
  }
  ui.onNodeWithText("No hay pagos registrados").performScrollTo().assertIsDisplayed()
  ui.onNodeWithContentDescription("Objetivo cumplido", useUnmergedTree = true).assertDoesNotExist()
  ui.runOnIdle {
   plan.value = F06Snapshot(occurrences = listOf(
    occurrence.copy(paidMinor = 20_000, pendingMinor = 0, paymentPendingMinor = 0),
   ))
  }
  ui.onNodeWithText("Al día").performScrollTo().assertIsDisplayed()
  ui.onNodeWithContentDescription("Objetivo cumplido", useUnmergedTree = true).assertIsDisplayed()
 }

 @Test fun summaryBreakdownShowsTheItemsUsedByEachCurrencySubtotal() {
  val reserve = ReserveBalance("other", "emergency", "Fondo de emergencia", 7_000)
  val ledger = F05Snapshot(accounts = listOf(
   AccountDetail("other", "other", "Cuenta de apoyo", crc, "CASH", null, false,
    70_000, reserve.minor, 63_000, 0, listOf(reserve), null),
   AccountDetail("dollars", "dollars", "Cuenta en dólares", Currency.USD, "CASH", null, false,
    10_000, 0, 10_000, 0, emptyList(), null),
  ))
  val partialBill = occurrence.copy(paymentPendingMinor = 12_000)
  val usdBill = occurrence.copy(id = "usd", name = "Factura en dólares", currency = Currency.USD,
   paymentPendingMinor = 2_500)
  val projection = mutableStateOf<ProjectionResult?>(project(input.copy(lines = input.lines + listOf(
   ProjectionLine("reserve:other:emergency", "Nombre anterior", ProjectionComponent.PROTECTED, Money(3_000, crc), "other"),
   ProjectionLine("reserve:other:tax", "Fondo de impuestos", ProjectionComponent.PROTECTED, Money(2_000, crc), "other"),
   ProjectionLine("saving:trip", "Viaje", ProjectionComponent.SAVING, Money(1_500, crc)),
   ProjectionLine("saving:done", "Aporte completo", ProjectionComponent.SAVING, Money(0, crc)),
  ))))
  ui.setContent {
   WealthTheme(false) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
     MonthlySummary("2026-10", due, ledger, F06Snapshot(occurrences = listOf(partialBill, usdBill)),
      F07Snapshot(), projection.value, detail = "summaryBreakdown") { _, _ -> }
    }
   }
  }
  val reservesLabel = ui.onAllNodesWithText("Ahorros apartados")[0]
  val reserveName = ui.onNodeWithText(reserve.name)
  val bills = ui.onAllNodesWithText("Obligaciones pendientes")
  val contributions = ui.onNodeWithText("Aportes previstos")
  ui.onAllNodesWithText("Ahorros apartados")[1].assertHasNoClickAction()
  listOf(reserve.name, "Fondo de impuestos", "Viaje", "Factura de prueba", "Factura en dólares")
   .forEach { ui.onNodeWithText(it).assertDoesNotExist() }
  ui.onAllNodesWithText("−₡\u00a0120").assertCountEquals(1)
  ui.onAllNodesWithText("−₡\u00a015").assertCountEquals(1)
  reservesLabel.performScrollTo().performClick()
  reserveName.performScrollTo().assertIsDisplayed()
  assertTrue(reserveName.getUnclippedBoundsInRoot().left > reservesLabel.getUnclippedBoundsInRoot().left)
  assertTrue(reserveName.getUnclippedBoundsInRoot().top > reservesLabel.getUnclippedBoundsInRoot().top)
  bills[0].performScrollTo().performClick()
  ui.onNodeWithText("Factura de prueba").assertExists()
  ui.onNodeWithText("Factura en dólares").assertDoesNotExist()
  bills[1].performScrollTo().performClick()
  contributions.performScrollTo().performClick()
  listOf("−₡\u00a050", "−₡\u00a030", "−₡\u00a020", "Viaje", "Factura de prueba", "Factura en dólares")
   .forEach { ui.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
  ui.onAllNodesWithText("−₡\u00a0120").assertCountEquals(2)
  ui.onAllNodesWithText("−₡\u00a015").assertCountEquals(2)
  ui.onAllNodesWithText("−\$\u00a025.00").assertCountEquals(2)
  ui.onNodeWithText("Nombre anterior").assertDoesNotExist()
  ui.onNodeWithText("Aporte completo").assertDoesNotExist()
  bills[0].performScrollTo().performClick()
  ui.onNodeWithText("Factura de prueba").assertDoesNotExist()
  ui.onNodeWithText("Factura en dólares").assertExists()
  contributions.performScrollTo().performClick()
  ui.onNodeWithText("Viaje").assertDoesNotExist()
  ui.runOnIdle { projection.value = null }
  reserveName.performScrollTo().assertIsDisplayed()
  ui.onAllNodesWithText("−₡\u00a070").assertCountEquals(2)
  ui.onNodeWithText("Fondo de impuestos").assertDoesNotExist()
 }

 private fun show(updateSettings: (ProjectionSettings) -> Unit = {}) {
  ui.setContent {
   MaterialTheme {
    Column(Modifier.verticalScroll(rememberScrollState())) {
     ProjectionScreen("2026-10", ProjectionLoading(project(input)), ProjectionSettings(cutoff), updateSettings,
      F06Snapshot(occurrences = listOf(occurrence)), F07Snapshot(), F05Snapshot(), { _, _ -> })
    }
   }
  }
 }

 private fun click(label: String) {
  ui.onNodeWithText(label).performScrollTo().performClick()
 }
}
