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
import io.github.kannoncoding.wealthward.data.*
import io.github.kannoncoding.wealthward.domain.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*

class F07UiTest {
 @get:Rule val ui = createComposeRule()
 private lateinit var db: WealthDatabase
 private lateinit var repo: F07Repository
 private lateinit var ledger: F05Repository
 private val action = mutableStateOf("")
 private val subject = mutableStateOf("")
 private val status = mutableStateOf("")
 private val month = "2027-02"
 private val commitments = mutableStateOf(F07Snapshot())
 private val cash = mutableStateOf(F05Snapshot())

 @Before fun setup() {
  db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, WealthDatabase::class.java).build()
  repo = F07Repository(db)
  ledger = F05Repository(db)
  runBlocking {
   ledger.execute(F05Command.CreateAccount("first", "a", "a", "Cuenta de prueba", Currency.CRC, "CASH", 30000000, "2027-01-01"))
   ledger.execute(F05Command.CreateAccount("second", "b", "b", "Otra cuenta", Currency.CRC, "CASH", 7000000, "2027-01-01"))
   ledger.execute(F05Command.FundReserve("already", "a", "initial", "Fondo previo", 2000000))
   cash.value = ledger.snapshot()
  }
  ui.setContent {
   MaterialTheme {
    val scope = rememberCoroutineScope()
    val draft = remember { Drafts(mutableStateMapOf()) }
    draft.scope = "${action.value}:${subject.value}"
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
     Text(status.value)
     if (action.value.isEmpty()) SavingsWorkspace(commitments.value, cash.value, ::openOnUi)
     else F07Form(action.value, subject.value, month, commitments.value, cash.value, draft, busy,
      { status.value = it },
      { command ->
       busy = true
       scope.launch {
        try {
         repo.execute(command)
         commitments.value = repo.snapshot(month)
         cash.value = ledger.snapshot()
         draft.clear()
         status.value = "Guardado"
         action.value = ""
        } catch (e: Exception) {
         status.value = userError(e)
        } finally {
         busy = false
        }
       }
      },
      { action.value = "" })
    }
   }
  }
 }

 @After fun cleanup() { db.close() }

 @Test fun editSharedDebtAndCollectionDay() {
  val loan = Debt("shared", "Crédito familiar", "Deudas", Currency.USD, DebtKind.OTHER,
   30000, "2027-01-01", "2027-02-15", 10000, 3)
  runBlocking {
   repo.execute(F07Command.CreateDebt("create-share", loan))
   commitments.value = repo.snapshot(month)
  }
  open("f07terms", loan.id)
  text("Día de cobro (1 a 31)", "31")
  click("Deuda compartida")
  text("Mi aporte (%)", "37,5")
  save()
  val row = runBlocking { repo.snapshot(month) }.installments.single()
  assertEquals(3750L, row.paymentPendingMinor)
  assertEquals("2027-02-28", row.dueDate)
 }

 @Test fun t08PayInstallmentWithPrincipalAndInterestOnce() {
  open("f07debt")
  text("Nombre", "Crédito de prueba")
  text("Saldo pendiente", "300000")
  click("Más opciones")
  ui.selectCalendarDate("Fecha de apertura", "2027-01-01")
  ui.selectCalendarDate("Primer vencimiento", "2027-02-15")
  text("Cuota", "50000")
  text("Cantidad", "6")
  click("Ocultar opciones")
  ui.onNodeWithText(localized("{0} cuotas de {1}", 6, ledgerAmount(java.math.BigDecimal("50000"), Currency.CRC))).assertExists()
  save()
  val debt = runBlocking { repo.snapshot(month) }.debts.single().debt
  assertEquals("2027-01-01", debt.openingDate)
  open("f07installment", "$month/${debt.id}")
  ui.selectCalendarDate("Fecha real del pago", "2027-02-15")
  text("Principal pagado", "40000")
  text("Intereses pagados", "10000")
  save()

  val result = runBlocking { repo.snapshot(month) }
  assertEquals(26000000L, result.debts.single().principalMinor)
  assertEquals(5000000L, result.debts.single().payments.single().totalMinor)
  assertEquals(0L, result.installments.single { it.nominalMonth == month }.pendingMinor)
  val posted = runBlocking { ledger.snapshot() }
  assertEquals(25000000L, posted.accounts.single { it.id == "a" }.balanceMinor)
  assertEquals(1000000L, posted.operations.sumOf { it.expenseMinor })
 }

 @Test fun shortInstallmentRequiresAChoiceAndCarriesTheDifference() {
  val loan = Debt("loan", "Crédito de prueba", "Deudas", Currency.CRC, DebtKind.PERSONAL_LOAN,
   300_000, "2027-01-01", "2027-02-15", 100_000, 3, suggestedAccountId = "a")
  val initial = runBlocking {
   repo.execute(F07Command.CreateDebt("open-loan", loan))
   repo.snapshot(month)
  }
  ui.runOnIdle { commitments.value = initial }
  open("f07installment", "$month/${loan.id}")
  ui.selectCalendarDate("Fecha real del pago", "2027-02-15")
  text("Principal pagado", "850")
  click("Guardar")
  ui.onNodeWithText("Elige cómo manejar la diferencia de la cuota.").assertExists()
  click("Elige una opción")
  ui.onNodeWithText("Trasladar a próxima cuota").performClick()
  save()
  val saved = runBlocking { repo.snapshot("2027-03") }
  assertEquals(InstallmentShortfall.CARRY_FORWARD, saved.debts.single().payments.single().installmentShortfall)
  assertEquals(0L, saved.installments.single { it.nominalMonth == month }.pendingMinor)
  assertEquals(115_000L, saved.installments.single { it.nominalMonth == "2027-03" }.pendingMinor)
 }

 @Test fun mortgageMaturityReopensWithTheExactDayAndCanBeChanged() {
  open("f07debt")
  text("Nombre", "Hipoteca de prueba")
  click("Más opciones")
  click("Préstamo")
  click("Hipoteca")
  ui.selectCalendarDate("Fecha de apertura", "2027-01-01")
  ui.selectCalendarDate("Primer vencimiento", "2027-02-15")
  text("Cuota", "10000")
  ui.selectCalendarDate("Fecha de fin", "2027-05-19")
  save()
  val first = runBlocking { repo.snapshot("2027-05").debts.single().debt }
  assertEquals("2027-05-19", first.maturityDate)
  assertEquals(4, first.remainingMonths)
  assertEquals(4_000_000L, first.openingMinor)
  assertTrue(first.estimatedOpeningPrincipal)

  open("f07maturity", first.id)
  val display = java.time.LocalDate.parse(checkNotNull(first.maturityDate)).format(
   java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
    .withLocale(AppLanguage.current.locale),
  )
  ui.onNodeWithContentDescription("Fecha de fin").assert(hasText(display))
  ui.selectCalendarDate("Fecha de fin", "2027-07-23")
  save()
  assertEquals("2027-07-23", runBlocking { repo.snapshot("2027-07").debts.single().debt.maturityDate })
 }

 @Test fun quarterlyDebtUsesOnlyScheduledDatesThroughEndDate() {
  open("f07debt")
  text("Nombre", "Préstamo trimestral")
  text("Saldo pendiente", "300000")
  click("Más opciones")
  ui.selectCalendarDate("Fecha de apertura", "2027-01-01")
  ui.selectCalendarDate("Primer vencimiento", "2027-01-31")
  click("Mensual")
  click("Trimestral")
  text("Cuota", "50000")
  click("Cantidad de cuotas")
  click("Fecha de fin")
  ui.selectCalendarDate("Fecha de fin", "2027-07-30")
  save()
  val result = runBlocking { repo.snapshot("2027-08") }
  assertEquals(2, result.debts.single().debt.remainingMonths)
  assertEquals(listOf("2027-01-31", "2027-04-30"), result.installments.map { it.dueDate })
 }

 @Test fun t09FundGoalWithoutChangingOwnMoneyAndReleaseFromOneAccount() {
  click("Añadir meta o apartado")
  click("Ahorrar para una meta")
  text("Nombre", "Fondo de prueba")
  text("Monto objetivo", "90000")
  click("Aporte mensual · Opcional")
  ui.onNodeWithContentDescription("Aporte mensual").performTextReplacement("30000")
  ui.onNodeWithText("Guardar").performClick()
  save("Crear meta")
  assertEquals(0L, runBlocking { repo.snapshot(month) }.savings.single().fundedMinor)
  click("Agregar ahorro")
  text("Monto/Importe", "30000")
  ui.selectCalendarDate("Fecha del aporte o movimiento", "2027-02-10")
  save("Agregar ahorro")
  val funded = runBlocking { ledger.snapshot() }.accounts.filter { it.kind == "CASH" }
  assertEquals(37000000L, funded.sumOf { it.balanceMinor })
  assertEquals(5000000L, funded.sumOf { it.reservedMinor })
  assertEquals(3000000L, runBlocking { repo.snapshot(month) }.savings.single().fundedMinor)

  click("Agregar ahorro")
  ui.onNodeWithContentDescription("Cuenta de origen").performScrollTo().performClick()
  click("Otra cuenta · CRC")
  text("Monto/Importe", "20000")
  ui.selectCalendarDate("Fecha del aporte o movimiento", "2027-02-11")
  save("Agregar ahorro")
  ui.onNode(hasText("Ver detalles") and hasAnySibling(hasText("Fondo de prueba"))).performScrollTo().performClick()
  ui.onNodeWithContentDescription("Retirar · Fondo de prueba").performScrollTo().performClick()
  text("Monto/Importe", "10000")
  ui.selectCalendarDate("Fecha del aporte o movimiento", "2027-02-12")
  save()
  val final = runBlocking { repo.snapshot(month) }.savings.single()
  assertEquals(mapOf("a" to 2000000L, "b" to 2000000L), final.accounts.associate { it.accountId to it.minor })
  assertEquals(37000000L, runBlocking { ledger.snapshot() }.accounts.filter { it.kind == "CASH" }.sumOf { it.balanceMinor })
 }

 @Test fun projectPaymentUsesReserveOnlyAfterConfirmation() {
  val initial = runBlocking {
   repo.execute(F07Command.SaveProject("project", Project("project", "Proyecto de prueba", "Hogar", Currency.CRC, 900000)))
   repo.execute(F07Command.SaveProjectItem("item", ProjectItem("item", "project", "Materiales", 900000)))
   ledger.execute(F05Command.FundReserve("project-funds", "a", projectFundId("project"), "Proyecto de prueba", 40000))
   repo.snapshot(month) to ledger.snapshot()
  }
  ui.runOnIdle { commitments.value = initial.first; cash.value = initial.second }
  fun enterPayment() {
   open("f07projectpay", "item")
   ui.onNodeWithContentDescription("Cuenta de origen").performScrollTo().performClick()
   ui.onNode(hasText("Cuenta de prueba · CRC") and hasAnyAncestor(isPopup())).performClick()
   ui.selectCalendarDate("Fecha real del pago", "2027-02-10")
   text("Importe pagado", "500")
  }
  enterPayment()
  click("Usar la reserva del proyecto")
  click("Guardar")
  val title = localized("Confirmar uso de fondos")
  ui.onNodeWithText(title).assertIsDisplayed()
  ui.onNode(hasText(localized("Cancelar")) and hasAnyAncestor(isDialog())).performClick()
  assertEquals(initial.second, runBlocking { ledger.snapshot() })

  click("Usar la reserva del proyecto")
  save()
  assertEquals(40000L, runBlocking { ledger.snapshot() }.funds.single { it.id == projectFundId("project") }.balances.single().minor)

  enterPayment()
  click("Usar la reserva del proyecto")
  click("Guardar")
  ui.onNodeWithText(title).assertIsDisplayed()
  ui.onNodeWithText(localized("Dinero sin asignar: {0}", money(10000, Currency.CRC))).assertIsDisplayed()
  ui.onNode(hasText(localized("Confirmar")) and hasAnyAncestor(isDialog())).performClick()
  ui.waitUntil(10000) { status.value == "Guardado" }
  val after = runBlocking { ledger.snapshot() }
  assertEquals(0L, after.funds.single { it.id == projectFundId("project") }.balances.single().minor)
  assertEquals(29900000L, after.accounts.single { it.id == "a" }.balanceMinor)
 }

 private fun text(label: String, value: String) {
  ui.onNodeWithContentDescription(label).performScrollTo().performTextReplacement(value)
 }

 private fun click(label: String) {
  ui.onNodeWithText(label).performScrollTo().performClick()
 }

 private fun open(next: String, id: String = "") {
  ui.runOnIdle { openOnUi(next, id) }
 }

 private fun openOnUi(next: String, id: String) {
  action.value = next
  subject.value = id
  status.value = ""
 }

 private fun save(label: String = "Guardar") {
  click(label)
  try {
   ui.waitUntil(10000) { status.value == "Guardado" }
  } catch (e: Throwable) {
   throw AssertionError("Estado visible: ${status.value}", e)
  }
 }
}
