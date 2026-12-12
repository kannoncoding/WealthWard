package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kannoncoding.wealthward.data.F05Repository
import io.github.kannoncoding.wealthward.data.WealthDatabase
import io.github.kannoncoding.wealthward.domain.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Production forms with the real transactional Room boundary and fictitious accounts. */
class F05UiTest {
 @get:Rule val ui = createComposeRule()
 private lateinit var db: WealthDatabase
 private lateinit var repo: F05Repository
 private val action = mutableStateOf("expense")
 private val subject = mutableStateOf("")
 private val status = mutableStateOf("")
 private val state = mutableStateOf(F05Snapshot())
 @Before fun setup() {
  db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, WealthDatabase::class.java).build()
  repo = F05Repository(db)
  runBlocking {
   repo.execute(F05Command.CreateAccount("setup-a", "a", "deposit-a", "Cuenta de prueba", Currency.CRC, "CASH", 50000000, "2026-01-01"))
   repo.execute(F05Command.CreateAccount("setup-b", "b", "deposit-b", "Cuenta destino", Currency.CRC, "CASH", 0, "2026-01-01"))
   repo.execute(F05Command.CreateAccount("setup-c", "c", "cash-test", "Efectivo de prueba", Currency.CRC, "CASH", 0, "2026-01-01"))
   state.value = repo.snapshot()
  }
  ui.setContent {
   MaterialTheme {
    val scope = rememberCoroutineScope()
    val values = remember { mutableStateMapOf<String, String>() }
    val draft = remember { Drafts(values) }
    draft.scope = "${action.value}:${subject.value}"
    Column(Modifier.verticalScroll(rememberScrollState())) {
     Text(status.value)
     val submit: (F05Command) -> Unit = { command ->
      scope.launch { try { repo.execute(command); state.value = repo.snapshot(); draft.clear(); status.value = "Guardado" } catch (e: Exception) { status.value = userError(e) } }
     }
     if (action.value == "fx") CurrencyConversionContent(state.value, draft, false, { _, _ -> }, submit)
     else if (action.value.isNotEmpty()) F05Form(action.value, subject.value, state.value, draft, false, { status.value = it }, submit,
      { action.value = "" }, { repo.previewImport(it) }, reconciliationPreview = repo::previewReconciliation)
    }
   }
  }
 }
 @After fun teardown() { db.close() }
 private fun text(label: String, value: String) { ui.onNodeWithContentDescription(label).performScrollTo().performTextReplacement(value) }
 private fun click(label: String) { ui.onNodeWithText(label, substring = false).performScrollTo().performClick() }
 private fun open(next: String, id: String = "") { ui.runOnIdle { action.value = next; subject.value = id; status.value = "" }; ui.waitForIdle() }
 private fun saved() { ui.waitUntil(10000) { status.value == "Guardado" }; ui.waitForIdle() }
 private fun snapshot() = runBlocking { repo.snapshot() }
 private fun expense() { text("Monto/Importe", "15000"); text("Comercio", "Comercio genérico"); text("Categoría", "Alimentos") }

 @Test fun currencyConversionRequiresAccountSelectionAndKeepsEachDirectionInNativeUnits() {
  runBlocking {
   repo.execute(F05Command.CreateAccount("setup-usd", "usd", "deposit-usd", "Cuenta USD", Currency.USD, "CASH", 10000L, "2026-01-01"))
  }
  val withUsd = snapshot()
  ui.runOnIdle { state.value = withUsd }
  open("fx")
  ui.onNodeWithText("Confirmar conversión").assertDoesNotExist()
  click("Seleccionar cuenta")
  click("Cuenta de prueba")
  click("Seleccionar cuenta")
  click("Cuenta USD")
  ui.onNodeWithText("Confirmar conversión").assertIsNotEnabled()
  text("Tipo de cambio manual", "500")
  text("Importe que sale", "10000")
  ui.onNodeWithContentDescription("Importe que entra").assertTextContains("20.00")

  click("Cuenta de prueba · CRC")
  click("Cuenta USD")
  click("Seleccionar cuenta")
  click("Cuenta de prueba")
  ui.onNodeWithText("Confirmar conversión").assertIsNotEnabled()
  text("Importe que entra", "12500")
  ui.onNodeWithContentDescription("Importe que sale").assertTextContains("25.00")
  click("Confirmar conversión")
  saved()
  val transfer = snapshot().operations.single()
  assertEquals("usd", transfer.accountId)
  assertEquals("a", transfer.destinationId)
  assertEquals(2500L, transfer.amountMinor)
  assertEquals(1250000L, transfer.destinationMinor)
 }

 @Test fun crossCurrencyTransferCalculatesEitherSideAndPostsBothNativeAmounts() {
  runBlocking {
   repo.execute(F05Command.CreateAccount("setup-usd", "usd", "deposit-usd", "Cuenta USD", Currency.USD, "CASH", 0, "2026-01-01"))
  }
  val withUsd = snapshot()
  ui.runOnIdle { state.value = withUsd }
  open("transfer", "a")
  ui.onNodeWithContentDescription("Cuenta de destino").performScrollTo().performClick()
  ui.onNodeWithText("Cuenta USD · USD").performClick()
  ui.onNodeWithText("\$1 USD = ₡").assertExists()
  ui.onNodeWithContentDescription("Comisión en moneda de origen").assertDoesNotExist()
  ui.onNodeWithContentDescription("Fuente de tasa (obligatoria)").assertDoesNotExist()
  ui.onNodeWithContentDescription("Fecha de tasa (si difiere)").assertDoesNotExist()
  text("Tipo de cambio manual", "512,5")
  text("Monto de salida (CRC)", "5.125,00")
  ui.onNodeWithContentDescription("Monto recibido (USD)").assertTextContains("10.00")
  text("Monto recibido (USD)", "")
  ui.onNodeWithText("5.125,00", substring = false).assertDoesNotExist()
  text("Monto recibido (USD)", "20")
  ui.onNodeWithContentDescription("Monto de salida (CRC)").assertTextContains("10250.00")
  click("Revisar operación")
  ui.onNodeWithText("Sale de Cuenta de prueba · CRC 10250.00").assertExists()
  ui.onNodeWithText("Llega a Cuenta USD · USD 20.00").assertExists()
  assertTrue(snapshot().operations.isEmpty())
  ui.onNodeWithText("Confirmar operación").performClick()
  saved()
  val result = snapshot()
  val transfer = result.operations.single()
  assertEquals("FX_TRANSFER", transfer.type)
  assertEquals(1025000L, transfer.amountMinor)
  assertEquals(2000L, transfer.destinationMinor)
  assertEquals(48975000L, result.accounts.single { it.id == "a" }.balanceMinor)
  assertEquals(2000L, result.accounts.single { it.id == "usd" }.balanceMinor)
 }

 @Test fun postingDateIsHiddenAndCorrectionPreservesExistingAccountingDate() {
  runBlocking {
   repo.execute(F05Command.Record("existing", "a", "EXPENSE", 1000, "2026-02-09", "Comercio", "Alimentos", bookedDate = "2026-02-10"))
   state.value = repo.snapshot()
  }
  val label = localized("Fecha contabilizada (si difiere)")
  ui.onNodeWithContentDescription(label).assertDoesNotExist()
  open("correct", "existing")
  ui.onNodeWithContentDescription(label).assertDoesNotExist()
  text("Monto/Importe", "20")
  text("Motivo de la corrección", "Corrección de prueba")
  click("Guardar"); saved()
  val operations = snapshot().operations
  assertEquals("2026-02-10", operations.single { it.id == "existing" }.bookedDate)
  assertEquals("2026-02-10", operations.single { it.id.endsWith(":replacement") }.bookedDate)
 }
 @Test fun bankProductCombinesOnlyMatchingAccountKindsInDifferentCurrencies() {
  runBlocking {
   repo.execute(F05Command.CreateAccount("setup-usd", "usd", "deposit-usd", "Cuenta USD", Currency.USD, "CASH", 12500, "2026-01-01"))
   repo.execute(F05Command.CreateAccount("setup-credit", "credit", "credit-usd", "Tarjeta USD", Currency.USD, "LIABILITY", 0, "2026-01-01"))
   state.value = repo.snapshot()
  }
  open("account")
  text("Nombre de la cuenta", "Cuenta CRC vinculada")
  ui.onNodeWithContentDescription("Agrupar en producto").performScrollTo().performClick()
  ui.onNodeWithText("Cuenta de prueba · CRC").assertDoesNotExist()
  ui.onNodeWithText("Tarjeta USD · USD").assertDoesNotExist()
  ui.onNodeWithText("Cuenta USD · USD").performClick()
  click("Guardar"); saved()
  val accounts = snapshot().accounts
  assertEquals("deposit-usd", accounts.single { it.name == "Cuenta CRC vinculada" }.productId)
  assertEquals(12500L, accounts.single { it.id == "usd" }.balanceMinor)
 }
 @Test fun validationAndCancelRetainDraftWithoutPosting() {
  text("Monto/Importe", "15000")
  text("Comercio", "Comercio genérico")
  ui.onNodeWithText("Añadir desglose").assertDoesNotExist()
  click("Guardar")
  ui.onNodeWithText("Seleccioná una categoría para guardar.").assertExists()
  assertTrue(snapshot().operations.isEmpty())
  text("Categoría", "Alimentos")
  click("Más opciones")
  click("Añadir desglose")
  text("Categoría del desglose 1", "Alimentos")
  text("Monto/Importe del desglose 1", "14999")
  click("Guardar")
  ui.onNodeWithText("La suma del desglose", substring = true).assertExists()
  assertTrue(snapshot().operations.isEmpty())
  click("Cancelar")
  open("expense")
  ui.onNodeWithContentDescription("Monto/Importe").assertTextContains("15000")
  ui.onNodeWithContentDescription("Monto/Importe del desglose 1").assertTextContains("14999")
  text("Monto/Importe del desglose 1", "15000")
  click("Guardar"); saved()
  assertEquals(1, snapshot().operations.size)
 }

 @Test fun incomeCategoryPickerSelectsAndSavesAnExistingCategory() {
  val category = "Ingreso mensual"
  runBlocking {
   repo.execute(F05Command.Record("seed-income", "a", "INCOME", 10000, "2026-01-02", "Ingreso inicial", category))
  }
  ui.runOnIdle { state.value = snapshot() }
  open("income")
  text("Monto/Importe", "125")
  text("Origen del ingreso", "Ingreso nuevo")

  val picker = ui.onNodeWithContentDescription("Elegir categoría para Categoría")
  val option = ui.onNode(hasText(category) and hasAnyAncestor(isPopup()))
  picker.performScrollTo().performClick()
  option.performClick()
  ui.onNodeWithContentDescription("Categoría").assertTextContains(category)

  picker.performClick()
  option.assertIsSelected().performClick()
  click("Guardar"); saved()
  assertEquals(category, snapshot().operations.single { it.merchant == "Ingreso nuevo" }.category)
 }

 @Test fun t01T02T04AndT17ThroughProductionForms() {
  open("reserve")
  text("Nombre del propósito", "Reserva general")
  text("Monto/Importe a reservar", "460000")
  click("Guardar"); saved()
  var a = snapshot().accounts.first { it.id == "a" }
  assertEquals(50000000L, a.balanceMinor); assertEquals(46000000L, a.reservedMinor); assertEquals(4000000L, a.unassignedMinor)
  open("expense"); expense(); click("Guardar"); saved()
  a = snapshot().accounts.first { it.id == "a" }
  assertEquals(48500000L, a.balanceMinor); assertEquals(2500000L, a.unassignedMinor)
  val operation = snapshot().operations.last { it.type == "EXPENSE" }
  open("redistribute")
  text("Nombre del propósito", "Reserva nueva")
  text("Monto/Importe a reservar", "20000")
  click("Guardar"); saved()
  assertEquals(48500000L, snapshot().accounts.first { it.id == "a" }.balanceMinor)
  open("refund", operation.id)
  text("Monto/Importe del reembolso parcial", "5000")
  text("Motivo obligatorio", "Devolución parcial verificada")
  click("Confirmo el reembolso y su restitución de reserva")
  click("Guardar"); saved()
  assertEquals(1000000L, snapshot().operations.sumOf { it.expenseMinor })
  assertEquals(49000000L, snapshot().accounts.first { it.id == "a" }.balanceMinor)
 }

 @Test fun unifiedExpenseKeepsDraftWhenChangingPaymentMethodAndPostsOnlyCardDebt() {
  runBlocking {
   repo.execute(F05Command.CreateAccount("setup-card", "card", "credit-test", "Visa", Currency.CRC,
    "LIABILITY", 0, "2026-01-01", creditLimitMinor = 5000000))
  }
  val accounts = snapshot()
  ui.runOnIdle { state.value = accounts }
  open("expense", "a")
  expense()
  ui.onNodeWithContentDescription("¿Cómo pagaste?").performScrollTo().performClick()
  ui.onNodeWithText("Efectivo").performClick()
  ui.onNodeWithText("Efectivo de prueba · CRC").assertExists()
  ui.onNodeWithContentDescription("¿Cómo pagaste?").performScrollTo().performClick()
  ui.onNodeWithText("Tarjeta de crédito").performClick()
  ui.onNodeWithContentDescription("Monto/Importe").assertTextContains("15000")
  click("Confirmar compra"); saved()
  val result = snapshot()
  val purchase = result.operations.single()
  assertEquals("CREDIT_PURCHASE", purchase.type)
  assertEquals("Alimentos", purchase.category)
  assertEquals(today(), purchase.date)
  assertEquals(50000000L, result.accounts.single { it.id == "a" }.balanceMinor)
  assertEquals(-1500000L, result.accounts.single { it.id == "card" }.balanceMinor)
 }

 @Test fun pendingChargeUsesSelectedAccountAndCanBeConfirmedOrReleasedOnce() {
  for (confirm in listOf(false, true)) {
   open("hold", "b")
   ui.onNodeWithText("Cuenta destino · CRC").assertExists()
   text("Comercio", "Hotel")
   text("Monto/Importe retenido", "25")
   click("Guardar"); saved()
   val pending = snapshot().holds.single { it.status == "PENDING" }
   assertEquals("b", pending.accountId)
   if (confirm) {
    open("confirmHold", pending.id)
    text("Categoría del cargo", "Hospedaje")
    click("Verifiqué que el cargo está contabilizado; sustituye la retención")
   } else {
    open("releaseHold", pending.id)
    click("Verifiqué que la autorización fue liberada sin cargo")
   }
   click("Guardar"); saved()
   assertEquals(0L, snapshot().accounts.single { it.id == "b" }.heldMinor)
  }
  assertEquals(2500L, snapshot().operations.single().expenseMinor)
 }

 @Test fun t03AtomicTransferAndWithdrawalAndT10NoImplicitAdjustment() {
  open("transfer")
  text("Monto/Importe real de salida", "50000")
  click("Revisar operación")
  ui.onNodeWithText("Confirmar operación").performClick()
  saved()
  assertEquals(50000000L, snapshot().accounts.sumOf { it.balanceMinor })
  open("withdraw")
  text("Monto/Importe real de salida", "10000")
  click("Guardar"); saved()
  assertEquals(50000000L, snapshot().accounts.sumOf { it.balanceMinor })
  assertEquals(0L, snapshot().operations.sumOf { it.expenseMinor })
  // An independent untouched destination represents the T10 opening fixture.
  runBlocking { repo.execute(F05Command.CreateAccount("t10-account", "t10", "t10", "Cuenta de corte", Currency.CRC, "CASH", 50000000, "2026-01-01")) }
  ui.runOnIdle { state.value = snapshot() }
  open("reconcile", "t10")
  text("Saldo en el banco", "497500")
  ui.waitUntil(5_000) { ui.onAllNodesWithText("Diferencia").fetchSemanticsNodes().isNotEmpty() }
  click("Comparar sin modificar saldo"); saved()
  val result = snapshot()
  assertEquals(-250000L, result.reconciliations.last().differenceMinor)
  assertEquals(50000000L, result.accounts.first { it.id == "t10" }.balanceMinor)
  assertFalse(result.operations.any { it.type == "ADJUSTMENT" })
 }

 @Test fun reconciliationEditPrefillsAndDeletionRequiresConfirmation() {
  runBlocking {
   repo.execute(F05Command.Reconcile("review", "a", "2026-11-01", "BOOKED", 49999000L, emptyList()))
   state.value = repo.snapshot()
  }
  open("editReconciliation", "review")
  ui.onNodeWithContentDescription("Saldo en el banco").assertTextContains("499990.00")
  text("Saldo en el banco", "499980")
  ui.waitUntil(5_000) { ui.onAllNodesWithText("Diferencia").fetchSemanticsNodes().isNotEmpty() }
  click("Comparar sin modificar saldo")
  saved()
  assertEquals(-2000L, snapshot().reconciliations.single().differenceMinor)
  open("deleteReconciliation", "review")
  ui.onNodeWithText("Cancelar").performClick()
  assertEquals(1, snapshot().reconciliations.size)
  open("deleteReconciliation", "review")
  ui.onNodeWithText("Eliminar conciliación").performClick()
  saved()
  assertTrue(snapshot().reconciliations.isEmpty())
  assertTrue(snapshot().operations.isEmpty())
  assertEquals(50000000L, snapshot().accounts.first { it.id == "a" }.balanceMinor)
 }

 @Test fun reconciliationHidesMovementsAndAppliesAdjustmentFromTheComparison() {
  runBlocking {
   repo.execute(F05Command.Record("cut-expense","a","EXPENSE",1_000L,"2026-11-01","Internet al corte","Servicios"))
   state.value = repo.snapshot()
  }
  open("reconcile","a")
  text("Saldo en el banco","499970")
  ui.waitUntil(5_000) { ui.onAllNodesWithText("Diferencia").fetchSemanticsNodes().isNotEmpty() }
  ui.onNodeWithText("Internet al corte").assertDoesNotExist()
  click("Ver movimientos al corte")
  ui.onNodeWithText("Internet al corte").assertExists()
  click("Comparar y ajustar saldo")
  ui.onNodeWithText("Confirmar conciliación").assertExists()
  assertTrue(snapshot().reconciliations.isEmpty())
  ui.onNodeWithText("Aplicar ajuste").performClick()
  saved()
  val result = snapshot()
  assertTrue(result.reconciliations.single().applied)
  assertEquals(49_997_000L,result.accounts.first { it.id=="a" }.balanceMinor)
  assertEquals(-2_000L,result.operations.single { it.type=="ADJUSTMENT" }.amountMinor)
 }

 @Test fun independentT04FundsEmergencyWithoutChangingBank() {
  open("reserve"); text("Nombre del propósito", "Reserva original"); text("Monto/Importe a reservar", "460000"); click("Guardar"); saved()
  open("reserve"); text("Nombre del propósito", "Emergencia"); text("Monto/Importe a reservar", "20000"); click("Guardar"); saved()
  val account = snapshot().accounts.first { it.id == "a" }
  assertEquals(50000000L, account.balanceMinor)
  assertEquals(48000000L, account.reservedMinor)
  assertEquals(2000000L, account.unassignedMinor)
  assertEquals(2000000L, account.reserves.first { it.name == "Emergencia" }.minor)
 }

 @Test fun increasingReservedSplitOnCorrectionRequiresConfirmingTheAdditionalUse() {
  runBlocking {
   repo.execute(F05Command.FundReserve("food-fund", "a", "food", "Fondo de alimentos", 500))
   repo.execute(F05Command.Record("food-expense", "a", "EXPENSE", 1000, "2026-02-09", "Comercio", "Alimentos",
    splits = listOf(ExpenseSplit("Alimentos", 1000, "food"))))
   repo.execute(F05Command.FundReserve("food-top-up", "a", "food", "Fondo de alimentos", 5000))
   state.value = repo.snapshot()
  }
  open("correct", "food-expense")
  text("Monto/Importe", "20")
  text("Monto/Importe del desglose 1", "20")
  text("Motivo de la corrección", "Importe correcto")
  val before = snapshot()
  click("Guardar")
  ui.onNodeWithText(localized("Confirmar uso de fondos")).assertIsDisplayed()
  ui.onNodeWithText(localized("Saldo reservado {0}\nMonto a liberar {1}\nReserva restante {2}",
   money(5000, Currency.CRC), money(1500, Currency.CRC), money(3500, Currency.CRC))).assertIsDisplayed()
  assertEquals(before, snapshot())
  ui.onNode(hasText(localized("Confirmar")) and hasAnyAncestor(isDialog())).performClick()
  saved()
  val account = snapshot().accounts.first { it.id == "a" }
  assertEquals(3500L, account.reservedMinor)
  assertEquals(49998000L, account.balanceMinor)
 }

 @Test fun t17PartialRefundRestoresOnlyTheConsumedPurpose() {
  open("reserve"); text("Nombre del propósito", "Reserva de alimentos"); text("Monto/Importe a reservar", "460000"); click("Guardar"); saved()
  open("expense"); expense(); click("Más opciones"); click("Añadir desglose")
  text("Categoría del desglose 1", "Alimentos"); text("Monto/Importe del desglose 1", "15000")
  ui.onNodeWithContentDescription("Propósito del desglose 1").performScrollTo().performClick()
  click("Reserva de alimentos")
  val before = snapshot()
  val dialogTitle = localized("Confirmar uso de fondos")
  click("Guardar")
  ui.onNodeWithText(dialogTitle).assertIsDisplayed()
  ui.onNode(hasText(localized("Cancelar")) and hasAnyAncestor(isDialog())).performClick()
  ui.onNodeWithText(dialogTitle).assertDoesNotExist()
  assertEquals(before, snapshot())
  click("Guardar")
  ui.onNodeWithText(dialogTitle).assertIsDisplayed()
  ui.onNode(hasText(localized("Confirmar")) and hasAnyAncestor(isDialog())).performClick()
  saved()
  val purchase = snapshot().operations.first { it.type == "EXPENSE" }
  assertEquals(48500000L, snapshot().accounts.first { it.id == "a" }.balanceMinor)
  assertEquals(44500000L, snapshot().accounts.first { it.id == "a" }.reservedMinor)
  open("refund", purchase.id); text("Monto/Importe del reembolso parcial", "5000"); text("Motivo obligatorio", "Devolución verificada")
  click("Confirmo el reembolso y su restitución de reserva"); click("Guardar"); saved()
  val result = snapshot()
  assertEquals(45000000L, result.accounts.first { it.id == "a" }.reservedMinor)
  assertEquals(1000000L, result.operations.sumOf { it.expenseMinor })
 }
}

class FullCardPaymentUiTest {
 @get:Rule val ui = createComposeRule()

 @Test fun fullPaymentShowsActualAmountAndOffersReviewForEarlierUnresolvedComparison() {
  val debt = 42_500L
  val card = AccountDetail("card", "card", "Tarjeta personal", Currency.USD, "LIABILITY",
   "2026-01-01", false, -debt, 0L, 0L, 0L, emptyList(), null)
  val source = card.copy(id = "cash", name = "Cuenta USD", kind = "CASH", balanceMinor = 90_000L)
  val comparison = ReconciliationDetail("bank", card.id, "2026-11-01", "BOOKED", -44_000L,
   -debt, -1_500L, emptyList(), "DIFFERENCE", "")
  val ledger = mutableStateOf(F05Snapshot(accounts = listOf(card, source)))
  var opened = ""
  ui.setContent {
   WealthTheme(true) {
    FullCardPaymentScreen(CARD_PAYMENT_PREVIEW, card.id, ledger.value, emptyList(), source.id, debt,
     false, "", back = {}, open = { route, _ -> opened = route }, returnToCard = {}, chooseSource = { _, _ -> }, confirm = {})
   }
  }
  ui.onNodeWithText("USD 425.00").assertIsDisplayed()
  ui.onNodeWithText("USD 0.00").assertIsDisplayed()
  ui.onNode(hasText("Confirmar pago") and hasClickAction()).assertIsEnabled()
  ui.runOnIdle { ledger.value = ledger.value.copy(reconciliations = listOf(comparison)) }
  ui.onNodeWithText("USD 440.00").assertIsDisplayed()
  ui.onNodeWithText("Confirmar pago").assertDoesNotExist()
  ui.onNodeWithText("Abrir conciliación").performScrollTo().performClick()
  ui.runOnIdle { assertEquals(CARD_PAYMENT_REVIEW, opened) }
 }
}
