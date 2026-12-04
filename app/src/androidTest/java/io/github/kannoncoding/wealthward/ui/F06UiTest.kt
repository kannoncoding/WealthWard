package io.github.kannoncoding.wealthward.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kannoncoding.wealthward.data.*
import io.github.kannoncoding.wealthward.domain.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.time.LocalDate
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle

internal fun ComposeTestRule.selectCalendarDate(label: String, isoDate: String) {
 val locale = AppLanguage.current.locale
 val context = InstrumentationRegistry.getInstrumentation().targetContext
 val localizedContext = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(locale) })
 val switchToText = localizedContext.getString(androidx.compose.material3.R.string.m3c_date_picker_switch_to_input_mode)
 val shortPattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale)
 val digitsPattern = Regex("d+|M+|y+").findAll(shortPattern).joinToString("") { field ->
  when (field.value.first()) {
   'd' -> "dd"
   'M' -> "MM"
   else -> "yyyy"
  }
 }
 onNodeWithContentDescription(label).performScrollTo().performClick()
 onNodeWithContentDescription(switchToText).performClick()
 onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(
  LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern(digitsPattern, locale)),
 )
 onNodeWithText(localized("Aplicar fecha")).performClick()
}

/** Actual production forms and real Room transactions; no mock planning or payment layer. */
class F06UiTest {
 @get:Rule val ui=createComposeRule()
 private lateinit var db:WealthDatabase
 private lateinit var repo:F06Repository
 private lateinit var ledger:F05Repository
 private val action=mutableStateOf("f06salary")
 private val subject=mutableStateOf("")
 private val month=mutableStateOf("2027-02")
 private val status=mutableStateOf("")
 private val state=mutableStateOf(F06Snapshot())
 private val cash=mutableStateOf(F05Snapshot())
 @Before fun setup() {
  db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,WealthDatabase::class.java).build()
  repo=F06Repository(db); ledger=F05Repository(db)
  runBlocking {
   ledger.execute(F05Command.CreateAccount("setup","a","demo","Cuenta de prueba",Currency.CRC,"CASH",50000000,"2026-01-01"))
   cash.value=ledger.snapshot(); state.value=repo.snapshot(month.value)
  }
  ui.setContent { MaterialTheme {
   val scope=rememberCoroutineScope()
   val values=remember { mutableStateMapOf<String,String>() }
   val drafts=remember { Drafts(values) }; drafts.scope="${action.value}:${subject.value}"
   Column(Modifier.verticalScroll(rememberScrollState())) {
    Text(status.value)
    if(!action.value.startsWith("f06")) F05Form(action.value,subject.value,cash.value,drafts,false,{ status.value=it },{ command -> scope.launch {
     try { ledger.execute(command); state.value=repo.snapshot(month.value); cash.value=ledger.snapshot(); drafts.clear(); action.value=""; status.value="Guardado" }
     catch(e:Exception) { status.value=userError(e) }
    } },{ action.value="" },{ ledger.previewImport(it) })
    else F06Form(action.value,subject.value,month.value,state.value,cash.value,drafts,false,{ status.value=it },{ command -> scope.launch {
     try { repo.execute(command); state.value=repo.snapshot(month.value); cash.value=ledger.snapshot(); drafts.clear(); action.value=""; status.value="Guardado" }
     catch(e:Exception) { status.value=userError(e) }
    } },{ action.value="" })
   }
  } }
 }
 @After fun cleanup() { db.close() }
 private fun text(label:String,value:String) { ui.onNodeWithContentDescription(label).performScrollTo().performTextReplacement(value) }
 private fun click(label:String) { ui.onNodeWithText(label).performScrollTo().performClick() }
 private fun reviewPay() {
  click(localized("Revisar pago"))
  ui.onNode(hasText(localized("Confirmar pago")) and hasClickAction()).performClick()
 }
 private fun open(next:String,id:String="") { ui.runOnIdle { action.value=next; subject.value=id; status.value="" }; ui.waitForIdle() }
 private fun saved() {
  try { ui.waitUntil(10000) { status.value=="Guardado" } }
  catch(e:Throwable) { throw AssertionError("No se guardó. Estado visible: ${status.value}",e) }
  ui.waitForIdle()
 }
 private fun snapshot()=runBlocking { repo.snapshot(month.value) }
 private fun refresh() { val next=snapshot(); ui.runOnIdle { state.value=next } }
 private fun seedTemplate(day:Int=28,purpose:String?=null) = runBlocking {
  repo.execute(F06Command.SaveTemplate("template",RecurringTemplate("bill",1,"Servicio de prueba","Hogar",PlanNature.FIXED,100000,Currency.CRC,"2027-02",day=day,suggestedAccountId="a",purposeId=purpose,reason="Alta")))
  repo.execute(F06Command.OpenPeriod("open","2027-02"))
 }
 @Test fun existingBillMovementRanksAboveUnrelatedIdenticalDebit() {
  seedTemplate()
  val occurrence = snapshot().occurrences.single()
  val date = LocalDate.now(BusinessTime.zone).toString()
  val funds = runBlocking {
   ledger.execute(F05Command.Record("coffee","a","EXPENSE",100_000L,date,"Café","Comida"))
   ledger.execute(F05Command.Record("bill-movement","a","EXPENSE",100_000L,date,occurrence.name,"Hogar"))
   ledger.snapshot()
  }
  ui.runOnIdle { cash.value = funds }
  refresh()
  open("f06pay",occurrence.id)
  click(localized("Revisar pago"))
  ui.onNodeWithText(localized("¿Ya registraste este pago en WealthWard?")).assertExists()
  ui.onNode(hasText(occurrence.name,substring = true) and hasAnyAncestor(isDialog())).assertExists()
  assertEquals(100_000L,snapshot().occurrences.single().paymentPendingMinor)
  ui.onNodeWithText(localized("Vincular movimiento")).performClick()
  saved()
  assertEquals(listOf("bill-movement"),snapshot().occurrences.single().paymentIds)
  assertEquals(funds.operations,runBlocking { ledger.snapshot() }.operations)
 }
 @Test fun adjustmentReasonDefaultsAndCustomDraftArePreserved() {
  val label = "Motivo de este ajuste"
  click("Más opciones")
  val initial = ui.onNodeWithContentDescription(label)
  initial.performScrollTo().assertTextContains("configuración inicial")
  text("Monto previsto", "2000")
  click("Guardar programación"); saved()
  assertEquals("configuración inicial", snapshot().salaries.single().reason)

  open("f06salary")
  click("Más opciones")
  val date = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/uuuu", java.util.Locale.ROOT))
  ui.onNodeWithContentDescription(label).performScrollTo().assertTextContains("ajuste $date")
  text(label, "Ajuste personalizado")
  click("Cancelar")
  open("f06salary")
  click("Más opciones")
  ui.onNodeWithContentDescription(label).performScrollTo().assertTextContains("Ajuste personalizado")
  click("Guardar programación"); saved()
  assertTrue(snapshot().salaries.any { it.reason == "Ajuste personalizado" })
 }

 @Test fun weeklySalarySavesTheSelectedWeekday() {
  click("Más opciones")
  ui.onNodeWithContentDescription("Frecuencia").performScrollTo().performClick()
  ui.onNodeWithText("Semanal").performClick()
  ui.selectCalendarDate("Fecha de referencia", "2027-02-01")
  ui.onNodeWithContentDescription("Día de pago").performScrollTo().performClick()
  ui.onNode(hasText("Viernes") and hasAnyAncestor(isPopup())).performClick()
  text("Monto previsto","2000")
  text("Motivo de este ajuste","Alta de prueba")
  click("Guardar programación"); saved()
  runBlocking { repo.execute(F06Command.OpenPeriod("open-weekly","2027-02")) }
  assertEquals("2027-02-05", snapshot().salaries.single().anchorDate)
  assertEquals(listOf("2027-02-05","2027-02-12","2027-02-19","2027-02-26"), snapshot().occurrences.map { it.dueDate }.sorted())
  assertTrue(runBlocking { ledger.snapshot() }.operations.isEmpty())
 }
 @Test fun t05SalaryExpectationRequiresRealReceiptAndClosesAtActualAmount() {
  text("Monto previsto","2000"); click("Más opciones"); text("Motivo de este ajuste","Alta de prueba"); click("Guardar programación"); saved()
  assertTrue(runBlocking { ledger.snapshot() }.operations.isEmpty())
  runBlocking { repo.execute(F06Command.OpenPeriod("open","2027-02")) }; refresh()
  val occurrence=snapshot().occurrences.single()
  assertEquals("2027-02-26",occurrence.dueDate)
  open("f06pay",occurrence.id)
  text("Monto recibido","1500"); ui.selectCalendarDate("Fecha de recepción","2027-02-26"); click("Revisar recepción"); ui.onNode(hasText("Confirmar recepción") and hasClickAction()).performClick(); saved()
  assertEquals(150000L,snapshot().occurrences.single().paidMinor)
  assertEquals(0L,snapshot().occurrences.single().pendingMinor)
  assertEquals(200000L,snapshot().occurrences.single().expectedMinor)
  assertEquals(listOf(150000L),snapshot().occurrences.single().confirmedAmounts)
  assertEquals(1,runBlocking { ledger.snapshot() }.operations.size)
 }
 @Test fun t06ConfirmActualThenPayPartAndRestWithoutDuplicateExpense() {
  seedTemplate(); refresh(); val id=snapshot().occurrences.single().id
  open("f06confirm",id); text("Monto/Importe real total","1200"); click("Guardar"); saved()
  open("f06pay",id); click("Registrar abono parcial"); text("Monto pagado","400"); ui.selectCalendarDate("Fecha del pago","2027-02-28"); reviewPay(); saved()
  assertEquals(80000L,snapshot().occurrences.single().pendingMinor)
  open("f06pay",id); ui.selectCalendarDate("Fecha del pago","2027-02-28"); reviewPay(); saved()
  assertEquals(0L,snapshot().occurrences.single().pendingMinor)
  assertEquals(2,runBlocking { ledger.snapshot() }.operations.size)
 }
 @Test fun englishBillPaymentUsesActualAndPreservesTheNextEstimate() {
  seedTemplate(); refresh()
  val first = snapshot().occurrences.single()
  val context = InstrumentationRegistry.getInstrumentation().targetContext
  val previousLanguage = AppLanguage.current
  try {
   ui.runOnIdle { AppLanguage.select(context, AppLanguage.ENGLISH) }
   open("f06pay", first.id)
   ui.onNodeWithContentDescription("Amount paid").assertExists()
   text(localized("Monto pagado"), "800")
   ui.selectCalendarDate(localized("Fecha del pago"), "2027-02-28")
   reviewPay(); saved()
   val settled = snapshot().occurrences.single()
   assertEquals(100000L, settled.expectedMinor)
   assertEquals(listOf(80000L), settled.confirmedAmounts)
   assertEquals(0L, settled.paymentPendingMinor)
   assertEquals(80000L, runBlocking { ledger.snapshot() }.operations.single().expenseMinor)
   runBlocking { repo.execute(F06Command.OpenPeriod("open-next", "2027-03")) }
   val next = snapshot().occurrences.single { it.nominalMonth == "2027-03" }
   assertEquals(100000L, next.paymentPendingMinor)
  } finally {
   ui.runOnIdle { AppLanguage.select(context, previousLanguage) }
  }
 }
 @Test fun alreadyDeductedClosesBillWithoutPostingAnotherDebit() {
  seedTemplate(); refresh()
  val item = snapshot().occurrences.single()
  open("f06pay",item.id)
  text("Monto pagado","0")
  click("Revisar pago")
  assertEquals(item.pendingMinor,snapshot().occurrences.single().pendingMinor)
  click("El banco ya lo descontó")
  ui.onNodeWithText("Se marcará como pagado sin cambiar el saldo.").assertExists()
  reviewPay(); saved()
  val paid = snapshot().occurrences.single()
  assertEquals(0L,paid.pendingMinor)
  assertTrue(paid.previouslyDeducted)
  assertEquals(0L,paid.cashPaidMinor)
  assertTrue(runBlocking { ledger.snapshot() }.operations.isEmpty())
  assertEquals(50000000L,runBlocking { ledger.snapshot() }.accounts.single().balanceMinor)
 }
 @Test fun t16FebruaryClampsAndRepeatedOpenRetainsHistoryAfterRevision() {
  open("f06template","FIXED")
  ui.onNodeWithContentDescription("Vigente desde · AAAA-MM").assertDoesNotExist()
  text("Nombre *","Cuota de prueba"); text("Monto *","1000"); ui.onNodeWithContentDescription("Día de cobro").performScrollTo().performClick(); ui.onNodeWithText("31").performScrollTo().performClick(); click("Guardar"); saved()
  runBlocking { repeat(3) { repo.execute(F06Command.OpenPeriod("open-$it","2027-02")) } }; refresh()
  val item=snapshot().occurrences.single(); assertEquals("2027-02-28",item.dueDate)
  open("f06pay",item.id); click("Registrar abono parcial"); text("Monto pagado","100"); ui.selectCalendarDate("Fecha del pago","2027-02-28"); reviewPay(); saved()
  open("f06template",item.templateId); click("Más opciones"); click("Vigente desde"); ui.onNodeWithText("mar", ignoreCase = true).performClick(); text("Monto *","2000"); text("Motivo de este ajuste","Revisión futura")
  click("Ocultar opciones"); click("Guardar cambios"); saved()
  runBlocking { repo.execute(F06Command.OpenPeriod("march","2027-03")) }
  val rows=snapshot().occurrences
  assertEquals(2,rows.size); assertEquals(100000L,rows.first { it.nominalMonth=="2027-02" }.expectedMinor)
  assertEquals("2027-03-31",rows.first { it.nominalMonth=="2027-03" }.dueDate)
  assertEquals(200000L,rows.first { it.nominalMonth=="2027-03" }.expectedMinor)
 }
 @Test fun t07ProtectedAnnualReserveReleaseThenPaymentConsumesExpenseOnce() {
  runBlocking {
   ledger.execute(F05Command.FundReserve("reserve","a","annual","Reserva anual",100000))
   repo.execute(F06Command.SaveTemplate("annual",RecurringTemplate("annual",1,"Anual de prueba","Anuales",PlanNature.FIXED,100000,Currency.CRC,"2027-02",Recurrence.ANNUAL,28,suggestedAccountId="a",purposeId="annual",reason="Alta")))
   repo.execute(F06Command.OpenPeriod("open","2027-02"))
  }
  refresh(); ui.runOnIdle { cash.value=runBlocking { ledger.snapshot() } }
  val id=snapshot().occurrences.single().id
  open("release"); text("Monto/Importe a liberar","1000"); click("Guardar"); saved()
  assertEquals(100000L,snapshot().occurrences.single().pendingMinor)
  assertEquals(0L,runBlocking { ledger.snapshot() }.accounts.single().reservedMinor)
  open("f06pay",id); ui.selectCalendarDate("Fecha del pago","2027-02-28"); reviewPay(); saved()
  assertEquals(0L,snapshot().occurrences.single().pendingMinor)
  assertEquals(1,runBlocking { ledger.snapshot() }.operations.size)
  assertEquals(49900000L,runBlocking { ledger.snapshot() }.accounts.single().balanceMinor)
 }
 @Test fun householdOnlyOwnShareIsSavedAndFuturePauseRetainsOriginal() {
  open("f06template","FIXED"); text("Nombre *","Hogar compartido"); text("Monto *","1"); click("Más opciones"); click("Es un gasto compartido del hogar")
  text("Total del hogar","3000"); text("Mi Monto/Importe fijo","1200"); text("Motivo de este ajuste","Mi parte acordada")
  click("Ocultar opciones"); click("Guardar"); saved()
  val template=snapshot().templates.single(); assertEquals(120000L,template.minor); assertEquals(300000L,template.householdTotalMinor)
  open("f06template",template.id); click("Pausar desde la vigencia elegida"); click("Más opciones"); click("Vigente desde"); ui.onNodeWithText("mar", ignoreCase = true).performClick()
  text("Motivo de este ajuste","Pausa futura"); click("Guardar cambios"); saved()
  runBlocking { repo.execute(F06Command.OpenPeriod("feb","2027-02")); repo.execute(F06Command.OpenPeriod("march","2027-03")) }
  assertEquals(listOf("2027-02"),snapshot().occurrences.map { it.nominalMonth })
 }
 @Test fun budgetRevisionAndCopyKeepInitialPlanAndNeverCopyMoney() {
  open("f06budget")
  text("Motivo de este ajuste","Presupuesto inicial")
  text("Categoría 1","Alimentos"); text("Presupuesto 1","1000")
  click("Guardar presupuesto"); saved()
  open("f06budget"); text("Presupuesto 1","1200"); text("Motivo de este ajuste","Revisión explícita"); click("Guardar presupuesto"); saved()
  assertEquals(2,snapshot().plans.size)
  assertEquals(100000L,snapshot().plans.first { it.version==1 }.rows.single().minor)
  assertEquals(120000L,snapshot().plans.first { it.version==2 }.rows.single().minor)
  open("f06target"); text("Monto de la meta","250"); click("Guardar"); saved()
  assertEquals(120000L,snapshot().plans.maxBy { it.version }.rows.single().minor)
  open("f06copy"); text("Periodo a preparar","2027-03"); click("Guardar"); saved()
  val copied=snapshot().plans.single { it.month=="2027-03" }
  assertEquals(25000L,copied.targetMinor)
  assertEquals(120000L,copied.rows.single().minor)
  assertEquals("a",copied.rows.single().suggestedAccountId)
  assertTrue(runBlocking { ledger.snapshot() }.operations.isEmpty())
  assertEquals(50000000L,runBlocking { ledger.snapshot() }.accounts.single().balanceMinor)
 }
}

