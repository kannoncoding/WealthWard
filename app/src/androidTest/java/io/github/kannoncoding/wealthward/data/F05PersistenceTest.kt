package io.github.kannoncoding.wealthward.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kannoncoding.wealthward.domain.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class F05PersistenceTest {
 private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
 private val day="2026-11-01"
 private fun database() = Room.inMemoryDatabaseBuilder(context,WealthDatabase::class.java).build()
 private suspend fun F05Repository.cash(id:String="a",amount:Long=50000000,currency:Currency=Currency.CRC,kind:String="CASH",product:String=id) = execute(F05Command.CreateAccount("create:$id",id,product,"Account $id",currency,kind,amount,"2026-01-01"))
 private suspend fun fails(block:suspend ()->Unit) { try { block(); fail("Invalid command must fail") } catch (_:DomainFailure) {} }
 @Test fun balanceBatchIsAtomicAuditedAndRestorable(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val r = repo.workspace
   r.cash("a", 10000)
   r.cash("b", 5000)
   r.cash("card", -3000, Currency.USD, "LIABILITY")
   r.cash("untouched", 7000)
   r.execute(F05Command.FundReserve("fund", "b", "travel", "Viajes", 4000))
   val initial = r.snapshot()
   val a = BalanceUpdate("a", Currency.CRC, "CASH", 10000, 8500)
   val b = BalanceUpdate("b", Currency.CRC, "CASH", 5000, 4000)
   val card = BalanceUpdate("card", Currency.USD, "LIABILITY", -3000, -2700)
   fun batch(vararg rows: BalanceUpdate) = F05Command.UpdateBalances("batch", rows.toList())
   fails { r.execute(batch(a, b.copy(targetMinor = 3999))) }
   fails { r.execute(batch(a, a)) }
   fails { r.execute(batch(a, b.copy(expectedMinor = 5001))) }
   assertEquals(initial, r.snapshot())
   r.execute(batch(a,b,card))
   r.execute(batch(a,b,card))
   val result = r.snapshot()
   assertEquals(mapOf("a" to 8500L, "b" to 4000L, "card" to -2700L, "untouched" to 7000L),
    result.accounts.associate { it.id to it.balanceMinor })
   assertEquals(4000L, result.accounts.single { it.id == "b" }.reservedMinor)
   assertEquals(3, result.operations.count { it.type == "ADJUSTMENT" && it.expenseMinor == 0L })
   assertEquals(3, result.reconciliations.count { it.status == "ADJUSTED" })
   repo.restoreFixture(repo.exportFixture())
   assertEquals(result, r.snapshot())
  } finally { db.close() }
 }
 @Test fun editingPurposeRechecksCurrentBillsAndChangesOnlyTheSelectedReserve(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   ledger.cash("a", 10_000)
   ledger.cash("b", 100_000)
   ledger.execute(F05Command.FundReserve("travel-a", "a", "travel", "Travel", 4_000))
   ledger.execute(F05Command.FundReserve("travel-b", "b", "travel", "Travel", 500))
   ledger.execute(F05Command.FundReserve("food-a", "a", "food", "Food", 1_000))
   fun edit(key: String, expected: Long, target: Long) = F05Command.EditFund(
    key, "travel", ReserveFundDetails("Trip", "b"), ReserveBalanceEdit("a", expected, target))

   // The draft fit before the subscription was added. Account b cannot cover its shortfall.
   val draft = edit("increase", 4_000, 7_001)
   val month = java.time.YearMonth.now(BusinessTime.zone).toString()
   repo.planning.execute(F06Command.SaveTemplate("new-bill", RecurringTemplate(
    "app", 1, "App", "Services", PlanNature.SUBSCRIPTION, 2_000, Currency.CRC, month,
    day = 31, suggestedAccountId = "a")))
   repo.planning.execute(F06Command.OpenPeriod("open", month))
   val before = ledger.snapshot()
   val failure = runCatching { ledger.execute(draft) }.exceptionOrNull()
   assertEquals("Insufficient unassigned money in this account: CRC 0.01", failure?.message)
   fails { ledger.execute(edit("negative", 4_000, -1)) }
   assertEquals(before, ledger.snapshot())

   val exact = edit("increase", 4_000, 7_000)
   ledger.execute(exact)
   ledger.execute(exact)
   val increased = ledger.snapshot()
   val account = increased.accounts.single { it.id == "a" }
   assertEquals(7_000L, account.reserves.single { it.purposeId == "travel" }.minor)
   assertEquals(1_000L, account.reserves.single { it.purposeId == "food" }.minor)
   assertEquals(0, availableToReserve(account, repo.planning.snapshot(month), month).signum())
   assertEquals(1, increased.audit.count { it.requestId == "increase" })
   fails { ledger.execute(edit("stale", 4_000, 2_000)) }
   assertEquals(increased, ledger.snapshot())

   ledger.execute(edit("reduce", 7_000, 2_000))
   val reduced = ledger.snapshot()
   val after = reduced.accounts.single { it.id == "a" }
   assertEquals(10_000L, after.balanceMinor)
   assertEquals(5_000L, after.unassignedMinor - account.unassignedMinor)
   assertEquals(2_000L, after.reserves.single { it.purposeId == "travel" }.minor)
   assertEquals(500L, reduced.accounts.single { it.id == "b" }.reservedMinor)
   assertEquals(before.operations, reduced.operations)
   ledger.execute(edit("release", 2_000, 0))
   assertEquals(1_000L, ledger.snapshot().accounts.single { it.id == "a" }.reservedMinor)
  } finally { db.close() }
 }

 @Test fun accountOrderSurvivesRestoreAndLeavesLedgerDataIntact(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   ledger.cash("a", 100_000)
   ledger.cash("b", 200_000, Currency.USD)
   ledger.cash("c", 300_000)
   ledger.execute(F05Command.Record("expense", "c", "EXPENSE", 5_000, day, "Store", "Food"))
   ledger.execute(F05Command.ArchiveAccount("archive", "b"))
   val before = ledger.snapshot()
   fails { ledger.execute(F05Command.ReorderAccounts("duplicates", listOf("a", "a"))) }
   fails { ledger.execute(F05Command.ReorderAccounts("archived", listOf("c", "b", "a"))) }
   val reorder = F05Command.ReorderAccounts("reorder", listOf("c", "a"))
   ledger.execute(reorder)
   ledger.execute(reorder)
   val after = ledger.snapshot()
   assertEquals(listOf("c", "a"), after.accounts.filterNot { it.archived }.map { it.id })
   assertEquals(before.accounts.associateBy { it.id }, after.accounts.associateBy { it.id })
   assertEquals(before.operations, after.operations)
   assertEquals(1, after.audit.count { it.requestId == "reorder" })
   val restoredDb = database()
   try {
    val restored = FinanceRepository(restoredDb)
    restored.restoreFixture(repo.exportFixture())
    assertEquals(after, restored.workspace.snapshot())
    restored.workspace.cash("aa", 400_000)
    assertEquals(listOf("c", "a", "aa"), restored.workspace.snapshot().accounts.filterNot { it.archived }.map { it.id })
   } finally { restoredDb.close() }
  } finally { db.close() }
 }
 @Test fun fullCardPaymentPaysBookedChargesWithoutInventingPurchasesAndRoundTrips(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   ledger.cash("usd", 60_000, Currency.USD)
   ledger.cash("card", -20_000, Currency.USD, "LIABILITY")
   ledger.execute(F05Command.Record("purchase", "card", "CREDIT_PURCHASE", 10_000, day, "Store", "Food"))
   ledger.execute(F05Command.Reconcile("cut", "card", day, "BOOKED", -42_500, listOf("purchase")))
   val payment = F05Command.PayFullCard("full", "usd", "card", 42_500, day)
   fails { ledger.execute(payment.copy(expectedDebtMinor = 30_000)) }
   ledger.execute(F05Command.ResolveDifference("resolve", "cut", "Bank fee and interest"))
   fails { ledger.execute(payment.copy(expectedDebtMinor = 30_000)) }
   ledger.execute(payment)
   ledger.execute(payment)
   var snapshot = ledger.snapshot()
   val operation = snapshot.operations.single { it.fullCardPayment }
   assertEquals(0L, snapshot.accounts.single { it.id == "card" }.balanceMinor)
   assertEquals(17_500L, snapshot.accounts.single { it.id == "usd" }.balanceMinor)
   assertEquals(0L, operation.expenseMinor)
   assertEquals(12_500L, operation.unallocatedCardPrincipalMinor)
   assertEquals(mapOf("opening:card" to 20_000L, "purchase" to 10_000L),
    operation.creditAllocations.associate { it.purchaseId to it.minor })
   assertEquals(1, snapshot.operations.count { it.type == "CREDIT_PURCHASE" })
   repo.restoreFixture(repo.exportFixture())
   assertEquals(snapshot, ledger.snapshot())
   ledger.execute(F05Command.Void("reverse", "full", "Bank payment canceled"))
   snapshot = ledger.snapshot()
   assertEquals(-42_500L, snapshot.accounts.single { it.id == "card" }.balanceMinor)
   assertEquals(60_000L, snapshot.accounts.single { it.id == "usd" }.balanceMinor)
   assertEquals(0L, snapshot.operations.single { it.id == "purchase" }.settledMinor)
   repo.restoreFixture(repo.exportFixture())
   assertEquals(snapshot, ledger.snapshot())
  } finally { db.close() }
 }

 @Test fun fullCardPaymentRequiresReviewWhenStatementExceedsBookedDebt(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   ledger.cash("usd", 60_000, Currency.USD)
   ledger.cash("card", -40_000, Currency.USD, "LIABILITY")
   repo.commitments.execute(F07Command.SaveStatement("save-statement",
    CreditStatement("statement", "card", day, "2026-11-20", 42_500)))
   val payment = F05Command.PayFullCard("full", "usd", "card", 40_000, day)
   fails { ledger.execute(payment) }
   assertTrue(ledger.snapshot().operations.isEmpty())
   ledger.execute(F05Command.Reconcile("compare", "card", day, "BOOKED", -40_000, emptyList()))
   ledger.execute(payment)
   assertEquals(0L, ledger.snapshot().accounts.single { it.id == "card" }.balanceMinor)
   assertEquals(0L, repo.commitments.snapshot("2026-11").statements.single().pendingMinor)
  } finally { db.close() }
 }

 @Test fun subsequentCardChargesRemainInProjectionAfterAFullPayment(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   val today = java.time.LocalDate.now(BusinessTime.zone)
   val paymentDate = today.toString()
   ledger.cash("usd", 60_000, Currency.USD)
   ledger.cash("card", -20_000, Currency.USD, "LIABILITY")
   ledger.execute(F05Command.PayFullCard("full", "usd", "card", 20_000, paymentDate))
   ledger.execute(F05Command.Reconcile("new-fee", "card", paymentDate, "BOOKED", -2_000, emptyList()))
   ledger.execute(F05Command.ResolveDifference("fee", "new-fee", "Bank fee"))
   val month = paymentDate.take(7)
   val pending = F08Repository(db).snapshot(month, today, Currency.USD).lines
    .single { it.id == "credit:unallocated:card" }
   assertEquals(2_000L, pending.amount?.minor)
   ledger.execute(F05Command.PayFullCard("full-again", "usd", "card", 2_000, paymentDate))
   assertFalse(F08Repository(db).snapshot(month, today, Currency.USD).lines.any { it.id == pending.id })
   repo.restoreFixture(repo.exportFixture())
   assertEquals(0L, ledger.snapshot().accounts.single { it.id == "card" }.balanceMinor)
  } finally { db.close() }
 }

 @Test fun hiddenAccountKeepsItsBalanceAndExcludesItFromCashProjection(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   val today = java.time.LocalDate.now(BusinessTime.zone)
   ledger.cash("visible", 1_000L)
   ledger.execute(F05Command.CreateAccount("hidden", "hidden", "restricted", "Restricted",
    Currency.CRC, "CASH", 5_000L, "2026-01-01", hiddenFromSummary = true))
   val hidden = ledger.snapshot().accounts.single { it.id == "hidden" }
   assertTrue(hidden.hiddenFromSummary)
   assertEquals(5_000L, hidden.balanceMinor)
   val projection = F08Repository(db).snapshot(today.toString().take(7), today, Currency.CRC)
   assertEquals(listOf("visible"), projection.accounts.map { it.id })
   fails { ledger.execute(F05Command.FundReserve("first-fund", "hidden", "purpose", "Fund", 100L)) }
   val goal = SavingGoal("goal", "Pension", "Savings", Currency.CRC, 400L, today.plusMonths(1).toString(), 1, 200L)
   repo.commitments.execute(F07Command.SaveGoal("goal-create", goal))
   ledger.execute(F05Command.EditFund("goal-link", "saving-goal:goal",
    ReserveFundDetails(goal.name, hidden.id, goal.group, goal.targetMinor, goal.targetDate, goal.priority, goal.monthlyMinor)))
   repo.commitments.execute(F07Command.MoveSaving("goal-fund",
    SavingEvent("goal-fund", SavingAction.CONTRIBUTE, goal.id, hidden.id, today.toString(), 200L)))
   val linked = ledger.snapshot().accounts.single { it.id == hidden.id }
   assertEquals(5_000L, linked.balanceMinor)
   assertEquals(200L, linked.reservedMinor)
   repo.restoreFixture(repo.exportFixture())
   assertTrue(ledger.snapshot().accounts.single { it.id == "hidden" }.hiddenFromSummary)
  } finally { db.close() }
 }

 @Test fun bankProductRejectsDuplicateCurrencyAndMixedAccountKinds(): Unit = runBlocking {
  val db = database()
  try {
   val repo = F05Repository(db)
   repo.cash(product = "bank")
   fails { repo.cash(id = "duplicate", product = "bank") }
   fails { repo.cash(id = "credit", currency = Currency.USD, kind = "LIABILITY", product = "bank") }
   repo.cash(id = "usd", currency = Currency.USD, product = "bank")
   assertEquals(setOf("a", "usd"), repo.snapshot().accounts.map { it.id }.toSet())
  } finally { db.close() }
 }
 @Test fun cashSubtypeEditsAndRestoreKeepProductAndHistory(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val workspace = repo.workspace
   workspace.cash(product = "bank")
   assertNull(workspace.snapshot().accounts.single().cashSubtype)
   val savings = F05Command.CreateAccount("savings", "savings", "bank", "Savings USD", Currency.USD, "CASH",
    1_000L, "2026-01-01", cashSubtype = CashAccountSubtype.SAVINGS)
   workspace.execute(savings)
   workspace.execute(F05Command.Record("expense", "a", "EXPENSE", 500L, day, "Merchant", "Food"))
   val before = workspace.snapshot()
   val beforePostings = db.ledger().postings()
   val edit = F05Command.EditAccount("edit-subtype", "a", "Account a", Currency.CRC, "CASH", "2026-01-01", 0L,
    expectedCurrency = Currency.CRC, expectedBalanceMinor = before.accounts.single { it.id == "a" }.balanceMinor,
    cashSubtype = CashAccountSubtype.OTHER, customTypeName = "  Fondo familiar  ")
   fails { workspace.execute(edit.copy(customTypeName = " ")) }
   workspace.execute(edit)
   val edited = workspace.snapshot()
   val account = edited.accounts.single { it.id == "a" }
   assertEquals(CashAccountSubtype.OTHER, account.cashSubtype)
   assertEquals("Fondo familiar", account.customTypeName)
   assertEquals(before.accounts.single { it.id == "a" }.copy(
    cashSubtype = CashAccountSubtype.OTHER, customTypeName = "Fondo familiar"), account)
   assertEquals(CashAccountSubtype.SAVINGS, edited.accounts.single { it.id == "savings" }.cashSubtype)
   assertEquals(before.operations, edited.operations)
   assertEquals(beforePostings, db.ledger().postings())
   repo.restoreFixture(repo.exportFixture())
   assertEquals(edited, workspace.snapshot())

   workspace.execute(edit.copy(requestId = "edit-to-pension", cashSubtype = CashAccountSubtype.PENSION, customTypeName = null))
   val pension = workspace.snapshot().accounts.single { it.id == "a" }
   assertEquals(CashAccountSubtype.PENSION, pension.cashSubtype)
   assertNull(pension.customTypeName)
   assertEquals("bank", pension.productId)
  } finally { db.close() }
 }

 @Test fun accountEditConvertsAnUntouchedOpeningAndPreservesLaterHistory(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val workspace = repo.workspace
   workspace.cash(kind = "LIABILITY", amount = -10_001)
   val change = F05Command.EditAccount("edit", "a", "Tarjeta USD", Currency.USD, "LIABILITY",
    "2026-02-01", 50_000, "0.0025", Currency.CRC, -10_001)
   fails { workspace.execute(change.copy(expectedBalanceMinor = -10_000)) }
   fails { workspace.execute(change.copy(conversionRate = "0")) }
   workspace.execute(change)
   workspace.execute(change)
   val converted = workspace.snapshot().accounts.single()
   assertEquals("Tarjeta USD", converted.name)
   assertEquals(Currency.USD, converted.currency)
   assertEquals(-25L, converted.balanceMinor)
   assertEquals(50_000L, converted.creditLimitMinor)
   assertTrue(db.ledger().transactions().isEmpty())
   val audit = workspace.snapshot().audit.single { it.requestId == "edit" }
   assertEquals("a", audit.subjectId)
   assertEquals("0.0025", JSONObject(audit.reason).getString("manualRate"))

   workspace.execute(F05Command.Record("purchase", "a", "CREDIT_PURCHASE", 500, day, "Merchant", "Other"))
   val metadataEdit = change.copy(requestId = "metadata", name = "Tarjeta", openingDate = day,
    creditLimitMinor = 55_000, conversionRate = null, expectedCurrency = Currency.USD, expectedBalanceMinor = -525)
   val postings = db.ledger().postings()
   val operations = workspace.snapshot().operations
   fails { workspace.execute(metadataEdit.copy(currency = Currency.CRC, conversionRate = "400")) }
   fails { workspace.execute(metadataEdit.copy(kind = "CASH", creditLimitMinor = 0)) }
   fails { workspace.execute(metadataEdit.copy(openingDate = "2026-11-02")) }
   workspace.execute(metadataEdit)
   val edited = workspace.snapshot().accounts.single()
   assertEquals("Tarjeta", edited.name)
   assertEquals(day, edited.openingDate)
   assertEquals(-525L, edited.balanceMinor)
   assertEquals(55_000L, edited.creditLimitMinor)
   assertEquals(postings, db.ledger().postings())
   assertEquals(operations, workspace.snapshot().operations)
   repo.restoreFixture(repo.exportFixture())
   assertEquals(edited, workspace.snapshot().accounts.single())

   workspace.cash(id = "unused", amount = 500)
   val physical = F05Command.EditAccount("to-physical", "unused", "Efectivo", Currency.CRC, "PHYSICAL_CASH",
    "2026-01-01", 0, expectedCurrency = Currency.CRC, expectedBalanceMinor = 500)
   workspace.execute(physical)
   assertTrue(workspace.snapshot().accounts.single { it.id == "unused" }.productId.startsWith("cash-"))
   workspace.execute(physical.copy(requestId = "to-deposit", kind = "CASH", name = "Depósito"))
   val deposit = workspace.snapshot().accounts.single { it.id == "unused" }
   assertFalse(deposit.productId.startsWith("cash-"))
   assertEquals(500L, deposit.balanceMinor)
  } finally { db.close() }
 }

 @Test fun alreadyDeductedExpenseKeepsBalanceAndRestoresWithoutPostings(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   repo.workspace.cash(amount = 100_000L)
   val expense = F05Command.Record("food", "a", "EXPENSE", 12_500L, day, "Supermercado", "Comida", previouslyDeducted = true)
   repo.workspace.execute(expense)
   repo.workspace.execute(expense)
   fails { repo.workspace.execute(expense.copy(requestId = "invalid-zero", amountMinor = 0, previouslyDeducted = false)) }
   repo.workspace.execute(expense.copy(requestId = "zero", amountMinor = 0))
   assertEquals(100_000L, repo.workspace.snapshot().accounts.single().balanceMinor)
   assertTrue(repo.workspace.snapshot().operations.all { it.previouslyDeducted })
   assertTrue(db.ledger().postings().isEmpty())
   repo.restoreFixture(repo.exportFixture())
   repo.workspace.execute(F05Command.Void("void-food", expense.requestId, "Duplicado"))
   assertEquals(100_000L, repo.workspace.snapshot().accounts.single().balanceMinor)
   repo.restoreFixture(repo.exportFixture())
  } finally { db.close() }
 }
 @Test fun signedEntriesAndTransferCorrectionsRestoreWithoutChangingTheirDirection() = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   ledger.cash(amount = 1_000)
   ledger.cash(id = "b", amount = 0)
   ledger.cash(id = "dollars", amount = 1_000, currency = Currency.USD)

   val expense = F05Command.Record("signed-expense", "a", "EXPENSE", -200, day, "Food", "Groceries",
    splits = listOf(ExpenseSplit("Groceries", -200)))
   ledger.execute(expense)
   ledger.execute(F05Command.Record("reduced-income", "dollars", "INCOME", -100, day, "Payroll", "Income"))
   ledger.execute(F05Command.Transfer("signed-transfer", "a", "b", -150, 150, day))
   ledger.execute(F05Command.CorrectTransfer("transfer-edit", "signed-transfer", -120, 120, "Correct amount"))
   ledger.execute(F05Command.Correct("expense-edit", expense.requestId,
    expense.copy(requestId = "expense-edit:replacement", amountMinor = -300, splits = listOf(ExpenseSplit("Groceries", -300))), "Correct amount"))
   ledger.execute(F05Command.Refund("expense-refund", "expense-edit:replacement", 50, day, "Partial refund"))

   val fixture = repo.exportFixture()
   repo.restoreFixture(fixture)
   assertEquals(fixture, repo.exportFixture())
   val snapshot = ledger.snapshot()
   assertEquals(mapOf("a" to 630L, "b" to 120L, "dollars" to 900L), snapshot.accounts.associate { it.id to it.balanceMinor })
   val operations = snapshot.operations.associateBy { it.id }
   assertEquals(-300L, operations.getValue("expense-edit:replacement").amountMinor)
   assertEquals(-300L, operations.getValue("expense-edit:replacement").splits.single().minor)
   assertEquals(-100L, operations.getValue("reduced-income").amountMinor)
   assertEquals(-120L, operations.getValue("transfer-edit:replacement").amountMinor)
   assertEquals(250L, db.ledger().transactions().sumOf { it.expenseMinor })
  } finally { db.close() }
 }
 @Test fun signedPaymentCorrectionsReplaceAllocationsAndKeepTheirAuditHistory() = runBlocking {
  for (currency in listOf(Currency.CRC, Currency.USD)) {
   val db = database()
   try {
    val repo = FinanceRepository(db)
    val ledger = repo.workspace
    val fx = currency == Currency.USD
    val sourceMultiplier = if (fx) 2L else 1L
    ledger.cash(amount = 10_000)
    ledger.cash(id = "card", amount = 0, currency = currency, kind = "LIABILITY")
    ledger.execute(F05Command.FundReserve("fund", "a", "food", "Food", 5_000))
    ledger.execute(F05Command.Record("one", "card", "CREDIT_PURCHASE", 1_000, day, "Market", "Food"))
    ledger.execute(F05Command.Record("two", "card", "CREDIT_PURCHASE", 1_000, day, "Market", "Food"))
    ledger.execute(F05Command.Transfer("payment", "a", "card", -500 * sourceMultiplier, 500, day,
     rate = if (fx) "0.5" else null, rateSource = if (fx) "Bank" else null,
     creditAllocations = listOf(
      CreditPaymentAllocation("one", 300, "food", 300 * sourceMultiplier),
      CreditPaymentAllocation("two", 200, sourceMinor = 200 * sourceMultiplier)
     )))
    val original = repo.exportFixture()
    val replacement = CreditPaymentAllocation("one", 700, "food", 700 * sourceMultiplier)
    val correction = F05Command.CorrectTransfer("edit", "payment", -700 * sourceMultiplier, 700, "Correct amount",
     listOf(replacement))

    fails { ledger.execute(correction.copy(creditAllocations = listOf(replacement.copy(minor = 699)))) }
    fails { ledger.execute(correction.copy(creditAllocations = listOf(replacement.copy(sourceMinor = 1)))) }
    fails { ledger.execute(correction.copy(amountMinor = -1_001 * sourceMultiplier, destinationMinor = 1_001,
     creditAllocations = listOf(replacement.copy(minor = 1_001, sourceMinor = 1_001 * sourceMultiplier)))) }
    assertEquals(original, repo.exportFixture())
    ledger.execute(correction)
    ledger.execute(correction)

    val fixture = repo.exportFixture()
    repo.restoreFixture(fixture)
    assertEquals(fixture, repo.exportFixture())
    val snapshot = ledger.snapshot()
    val operations = snapshot.operations.associateBy { it.id }
    assertTrue(operations.getValue("payment").voided)
    assertEquals(listOf(300L, 200L), operations.getValue("payment").creditAllocations.map { it.minor })
    assertEquals("payment", operations.getValue("edit:reversal").originalId)
    assertEquals("payment", operations.getValue("edit:replacement").originalId)
    assertEquals(-700 * sourceMultiplier, operations.getValue("edit:replacement").amountMinor)
    assertEquals(listOf(replacement), operations.getValue("edit:replacement").creditAllocations)
    assertEquals(700L, operations.getValue("one").settledMinor)
    assertEquals(0L, operations.getValue("two").settledMinor)
    assertEquals(10_000 - 700 * sourceMultiplier, snapshot.accounts.first { it.id == "a" }.balanceMinor)
    assertEquals(5_000 - 700 * sourceMultiplier, snapshot.accounts.first { it.id == "a" }.reservedMinor)
    assertEquals(-1_300L, snapshot.accounts.first { it.id == "card" }.balanceMinor)
   } finally { db.close() }
  }
 }
 @Test fun oracleT01T02T04T17ReserveExpenseRedistributionAndPartialRefund() = runBlocking {
  val db=database(); val r=FinanceRepository(db).workspace
  r.cash(); r.execute(F05Command.FundReserve("fund","a","essentials","Essentials",46000000))
  var a=r.snapshot().accounts.single(); assertEquals(50000000,a.balanceMinor); assertEquals(46000000,a.reservedMinor); assertEquals(4000000,a.unassignedMinor)
  r.execute(F05Command.Record("expense","a","EXPENSE",1500000,day,"Generic merchant","Food"))
  a=r.snapshot().accounts.single(); assertEquals(48500000,a.balanceMinor); assertEquals(2500000,a.unassignedMinor)
  r.execute(F05Command.Redistribute("move","a","essentials","transport","Transport",2000000))
  a=r.snapshot().accounts.single(); assertEquals(48500000,a.balanceMinor); assertEquals(46000000,a.reservedMinor)
  r.execute(F05Command.Refund("refund","expense",500000,day,"Partial returned item"))
  assertEquals(1000000,db.ledger().transactions().sumOf { it.expenseMinor })
  assertEquals(49000000,r.snapshot().accounts.single().balanceMinor)
  db.close()
 }
 @Test fun staleReserveConfirmationLeavesBalancesAndLedgerUntouched() = runBlocking {
  val db = database()
  try {
   val ledger = F05Repository(db)
   ledger.cash(amount = 1_000)
   ledger.execute(F05Command.FundReserve("fund", "a", "food", "Food", 400))
   val expense = F05Command.Record("expense", "a", "EXPENSE", 100, day, "Grocer", "Food",
    splits = listOf(ExpenseSplit("Food", 100, "food")),
    confirmedReserveUses = listOf(ConfirmedReserveUse("food", 400)))
   ledger.execute(F05Command.FundReserve("fund-more", "a", "food", "Food", 50))
   val before = ledger.snapshot()
   val postings = db.ledger().postings()
   fails { ledger.execute(expense) }
   assertEquals(before, ledger.snapshot())
   assertEquals(postings, db.ledger().postings())

   val confirmed = expense.copy(confirmedReserveUses = listOf(ConfirmedReserveUse("food", 450)))
   ledger.execute(confirmed)
   ledger.execute(confirmed)
   val account = ledger.snapshot().accounts.single()
   assertEquals(900L, account.balanceMinor)
   assertEquals(350L, account.reservedMinor)
   assertEquals(550L, account.unassignedMinor)
   assertEquals(100L, db.ledger().transactions().sumOf { it.expenseMinor })
  } finally { db.close() }
 }
 @Test fun oracleT03OwnTransferWithdrawalConservesEachCurrencyAndCountsNoPurchase() = runBlocking {
  val db=database(); val r=FinanceRepository(db).workspace
  r.cash();r.cash("b",0);r.cash("cash",0)
  r.execute(F05Command.Transfer("transfer","a","b",5000000,5000000,day,cashWithdrawal=false))
  r.execute(F05Command.Transfer("withdraw","a","cash",1000000,1000000,day,cashWithdrawal=true))
  assertEquals(true,r.snapshot().operations.single { it.id=="withdraw" }.cashWithdrawal)
  assertEquals(false,r.snapshot().operations.single { it.id=="transfer" }.cashWithdrawal)
  assertEquals(50000000,r.snapshot().accounts.sumOf { it.balanceMinor })
  assertEquals(0,db.ledger().transactions().sumOf { it.expenseMinor })
  assertEquals(1000000,r.snapshot().accounts.first { it.id=="cash" }.balanceMinor)
  db.close()
 }
 @Test fun oracleT10ComparisonDoesNotWriteLedgerUntilReasonedAdjustment() = runBlocking {
  val db=database(); val r=FinanceRepository(db).workspace; r.cash()
  r.execute(F05Command.Reconcile("compare","a",day,"BOOKED",49750000,emptyList()))
  assertEquals(-250000,r.snapshot().reconciliations.single().differenceMinor)
  assertEquals(50000000,r.snapshot().accounts.single().balanceMinor)
  assertTrue(db.ledger().postings().isEmpty())
  fails { r.execute(F05Command.ResolveDifference("bad","compare","")) }
  r.execute(F05Command.ResolveDifference("resolve","compare","Verified omitted bank charge"))
  assertEquals(49750000,r.snapshot().accounts.single().balanceMinor)
  assertEquals(0,db.ledger().transactions().sumOf { it.expenseMinor })
  assertEquals("ADJUSTED",r.snapshot().reconciliations.single().status)
  db.close()
 }
 @Test fun pendingReconciliationCanChangeUntilAdjustment() = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val r = repo.workspace
   r.cash()
   val first = F05Command.Reconcile("cut", "a", day, "BOOKED", 49900000, emptyList())
   r.execute(first)
   val edit = F05Command.EditReconciliation("editCut", "cut", first.copy(observedMinor = 49800000))
   r.execute(edit)
   r.execute(edit)
   assertEquals(-200000, r.snapshot().reconciliations.single().differenceMinor)
   assertTrue(db.ledger().postings().isEmpty())
   r.execute(F05Command.DeleteReconciliation("removeCut", "cut"))
   assertTrue(r.snapshot().reconciliations.isEmpty())
   r.execute(first.copy(requestId = "finalCut"))
   r.execute(F05Command.ResolveDifference("apply", "finalCut", "Confirmed"))
   fails { r.execute(edit.copy(requestId = "lateEdit", reconciliationId = "finalCut")) }
   fails { r.execute(F05Command.DeleteReconciliation("lateDelete", "finalCut")) }
   val snapshot = r.snapshot()
   assertTrue(snapshot.reconciliations.single().applied)
   repo.restoreFixture(repo.exportFixture())
   assertEquals(snapshot, r.snapshot())
  } finally { db.close() }
 }
 @Test fun reconciliationUsesHistoricalHoldsAndAppliesOneAdjustmentAtomically(): Unit = runBlocking {
  val db = database()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   ledger.cash(amount = 100_000L)
   ledger.execute(F05Command.CreateHold("hold","a",2_000L,"Merchant",day))
   ledger.execute(F05Command.ReleaseHold("release","hold"))
   val values = F05Command.Reconcile("compare","a","2026-11-02","AVAILABLE",97_500L,emptyList(),holdsKnown = true)
   val preview = ledger.previewReconciliation(values)
   assertEquals(98_000L,preview.recordedMinor)
   assertEquals(-500L,preview.differenceMinor)
   assertEquals(100_000L,ledger.previewReconciliation(values.copy(balanceType = "BOOKED")).recordedMinor)
   fails { ledger.execute(values.copy(adjustFromRecordedMinor = 100_000L)) }
   assertTrue(ledger.snapshot().reconciliations.isEmpty())
   val confirmed = values.copy(adjustFromRecordedMinor = preview.recordedMinor)
   ledger.execute(confirmed)
   ledger.execute(confirmed)
   assertEquals(99_500L,ledger.snapshot().accounts.single().balanceMinor)
   assertEquals(-500L,ledger.snapshot().operations.single().amountMinor)
   assertTrue(ledger.snapshot().reconciliations.single().applied)
   val zero = ledger.previewReconciliation(values)
   assertEquals(0L,zero.differenceMinor)
   ledger.execute(values.copy(requestId = "matched",adjustFromRecordedMinor = zero.recordedMinor))
   assertEquals(1,ledger.snapshot().operations.size)
   assertEquals("MATCHED",ledger.snapshot().reconciliations.first { it.id=="matched" }.status)
   val snapshot = ledger.snapshot()
   repo.restoreFixture(repo.exportFixture())
   assertEquals(snapshot,ledger.snapshot())
  } finally { db.close() }
 }
 @Test fun durableIdempotencyDistinguishesRetriesFromLegitimateIdenticalPurchases() = runBlocking {
  val name="f05-idempotency.db";context.deleteDatabase(name)
  fun open()=Room.databaseBuilder(context,WealthDatabase::class.java,name).build()
  var db=open();var r=FinanceRepository(db).workspace;r.cash()
  val purchase=F05Command.Record("request","a","EXPENSE",100,day,"Merchant","Food")
  r.execute(purchase);r.execute(purchase);db.close();db=open();r=FinanceRepository(db).workspace
  r.execute(purchase);assertEquals(1,r.snapshot().operations.size)
  fails { r.execute(purchase.copy(amountMinor=101)) }
  r.execute(purchase.copy(requestId="legitimate"));assertEquals(2,r.snapshot().operations.size)
  assertEquals(49999800,r.snapshot().accounts.single().balanceMinor)
  db.close();context.deleteDatabase(name);Unit
 }
 @Test fun invalidSplitsAndSecondLegFailureAreAtomicAndDoNotConsumeRequestKey() = runBlocking {
  val db=database(); val r=FinanceRepository(db).workspace;r.cash();r.cash("limit",Long.MAX_VALUE)
  val before=FinanceRepository(db).exportFixture()
  fails { r.execute(F05Command.Record("split","a","EXPENSE",100,day,"Merchant","Food",splits=listOf(ExpenseSplit("Food",99)))) }
  fails { r.execute(F05Command.Transfer("overflow","a","limit",100,100,day)) }
  assertEquals(before,FinanceRepository(db).exportFixture())
  r.execute(F05Command.Record("split","a","EXPENSE",100,day,"Merchant","Food",splits=listOf(ExpenseSplit("Food",100))))
  db.close()
 }
 @Test fun correctionVoidRefundRetainEvidenceAndInvalidateReconciledCut() = runBlocking {
  val db=database();val r=FinanceRepository(db).workspace;r.cash()
  r.execute(F05Command.Record("purchase","a","EXPENSE",1000,day,"Merchant","Food"))
  r.execute(F05Command.Reconcile("rec","a",day,"BOOKED",49999000,listOf("purchase")))
  r.execute(F05Command.Correct("edit","purchase",F05Command.Record("edit:replacement","a","EXPENSE",900,day,"Correct merchant","Food"),"Receipt correction"))
  assertTrue(r.snapshot().operations.first { it.id=="purchase" }.voided)
  assertEquals("INVALIDATED",r.snapshot().reconciliations.single().status)
  r.execute(F05Command.Void("void","edit:replacement","Duplicate receipt"))
  assertEquals(50000000,r.snapshot().accounts.single().balanceMinor)
  fails { r.execute(F05Command.Refund("bad","purchase",1,day,"Voided")) }
  assertEquals(3,r.snapshot().audit.count { it.action in setOf("Correct","Void","Record") })
  assertEquals(4,db.ledger().transactions().size)
  db.close()
 }
 @Test fun insufficientReserveAllowsRealExpenseButRejectsNewFundingAndRefundRestoresOnlyConsumedMoney() = runBlocking {
  val db=database();val r=FinanceRepository(db).workspace;r.cash(amount=1000)
  r.execute(F05Command.FundReserve("fund","a","food","Food",500))
  r.execute(F05Command.Record("buy","a","EXPENSE",1500,day,"Merchant","Food",splits=listOf(ExpenseSplit("Food",1500,"food"))))
  assertEquals(-500,r.snapshot().accounts.single().unassignedMinor)
  fails { r.execute(F05Command.FundReserve("extra","a","food","Food",1)) }
  r.execute(F05Command.Refund("refund","buy",1500,day,"Returned"))
  val a=r.snapshot().accounts.single();assertEquals(1000,a.balanceMinor);assertEquals(500,a.reservedMinor)
  fails { r.execute(F05Command.Refund("excess","buy",1,day,"Excess")) }
  r.execute(F05Command.FundReserve("release","a","food","Food",-500));assertEquals(0,r.snapshot().accounts.single().reservedMinor)
  db.close()
 }
 @Test fun purposeTransferMovesActualCashAndFundingTogetherAndFxUsesActualNativeAmountsSeparateFee() = runBlocking {
  val db=database();val r=FinanceRepository(db).workspace;r.cash();r.cash("b",0);r.cash("usd",0,Currency.USD)
  r.execute(F05Command.FundReserve("fund","a","travel","Travel",100000))
  r.execute(F05Command.Transfer("move","a","b",50000,50000,day,purposeId="travel"))
  assertEquals(50000,r.snapshot().accounts.first { it.id=="b" }.reservedMinor)
  r.execute(F05Command.Transfer("fx","a","usd",50000,100,day,feeMinor=500,rate="0.002",rateSource="Explicit generic quote"))
  assertEquals(100,r.snapshot().accounts.first { it.id=="usd" }.balanceMinor)
  assertEquals(49899500,r.snapshot().accounts.first { it.id=="a" }.balanceMinor)
  assertEquals(500,db.ledger().transactions().sumOf { it.expenseMinor })
  val restored=FinanceRepository(db).exportFixture();FinanceRepository(db).restoreFixture(restored);assertEquals(restored,FinanceRepository(db).exportFixture())
  db.close()
 }
 @Test fun pendingConfirmationReplacesAvailableImpactWithoutDoubleChargeAndCreditSettlementAddsNoExpense() = runBlocking {
  val db=database();val r=FinanceRepository(db).workspace;r.cash();r.cash("card",0,Currency.CRC,"LIABILITY","card")
  r.execute(F05Command.CreateHold("hold","card",1000,"Merchant",day))
  assertEquals(0,r.snapshot().accounts.first { it.id=="card" }.balanceMinor)
  assertEquals(1000,r.snapshot().accounts.first { it.id=="card" }.heldMinor)
  r.execute(F05Command.ConfirmHold("confirm","hold","Food",day));r.execute(F05Command.ConfirmHold("confirm","hold","Food",day))
  assertEquals(-1000,r.snapshot().accounts.first { it.id=="card" }.balanceMinor);assertEquals(0,r.snapshot().accounts.first { it.id=="card" }.heldMinor)
  fails { r.execute(F05Command.ConfirmHold("again","hold","Food",day)) }
  r.execute(F05Command.Transfer("pay","a","card",1000,1000,day,creditAllocations=listOf(CreditPaymentAllocation("confirm",1000))))
  assertEquals(0,r.snapshot().accounts.first { it.id=="card" }.balanceMinor)
  assertEquals(1000,db.ledger().transactions().sumOf { it.expenseMinor })
  db.close()
 }
 @Test fun assistedImportRejectsAmbiguityDuplicatesAndBatchFailureThenPreservesRawNotesAndRetry() = runBlocking {
  val db=database();val r=FinanceRepository(db).workspace;r.cash(amount=0);r.cash("b",0)
  val unknown=ImportRow("unknown","Alias","checkbox","Amount in notes 999999",null,null,null)
  assertTrue(r.previewImport(listOf(unknown)).size>=3)
  fails { r.execute(F05Command.ImportBatch("ambiguous",listOf(unknown))) }
  val row=ImportRow("row-a","Alias A","Original content","Notes are preserved", "a",1000,day,500,"food","Food",true)
  assertTrue(r.previewImport(listOf(row,row.copy(rowId="alias",confirmedOpeningMinor=2000))).isNotEmpty())
  fails { r.execute(F05Command.ImportBatch("atomic",listOf(row,row.copy(rowId="row-b",accountId="b",confirmedReserveMinor=2000)))) }
  assertEquals(0,r.snapshot().accounts.first { it.id=="a" }.balanceMinor)
  val batch=F05Command.ImportBatch("batch",listOf(row));r.execute(batch);r.execute(batch)
  assertEquals(1000,r.snapshot().accounts.first { it.id=="a" }.balanceMinor)
  assertTrue(FinanceRepository(db).exportFixture().contains("Notes are preserved"))
  fails { r.execute(batch.copy(requestId="other-batch")) }
  db.close()
 }
 @Test fun genericProductsAreEightWithTwoNativeLedgersPerCreditCardAndAccountCurrencyRemainsLocked() = runBlocking {
  val db=database();val repo=FinanceRepository(db);repo.seedWorkspace();repo.seedWorkspace()
  val r=repo.workspace;val all=r.snapshot().accounts
  assertEquals(10,all.size);assertEquals(8,all.map { it.productId }.distinct().size)
  assertEquals(4,all.count { it.kind=="LIABILITY" })
  r.execute(F05Command.RenameAccount("rename","deposit-1","Renamed deposit"))
  r.execute(F05Command.ArchiveAccount("archive","deposit-1"))
  fails { r.execute(F05Command.Record("archived","deposit-1","INCOME",1,day,"Origin","Income")) }
  assertEquals(Currency.CRC,r.snapshot().accounts.first { it.id=="deposit-1" }.currency)
  db.close()
 }
 @Test fun fullWorkspaceRestoreAndLegacyVersionTwoCompatibilityAreAtomic() = runBlocking {
  val db=database();val repo=FinanceRepository(db);val r=repo.workspace;r.cash()
  r.execute(F05Command.FundReserve("fund","a","food","Food",1000))
  r.execute(F05Command.Record("buy","a","EXPENSE",200,day,"Merchant","Food",splits=listOf(ExpenseSplit("Food",200,"food"))))
  r.execute(F05Command.Reconcile("rec","a",day,"BOOKED",49999800,listOf("buy")))
  val exported=repo.exportFixture();repo.restoreFixture(exported);assertEquals(exported,repo.exportFixture())
  val corrupt=JSONObject(exported).apply { getJSONObject("workspace").getJSONArray("reserves").getJSONObject(0).put("minor",-1) }.toString()
  fails { repo.restoreFixture(corrupt) };assertEquals(exported,repo.exportFixture())
  val legacy=JSONObject(exported).put("version",2).apply { remove("workspace");remove("requests") }.toString()
  repo.restoreFixture(legacy);assertEquals(49999800,repo.balances().single().balance.minor);assertTrue(r.snapshot().accounts.single().reserves.isEmpty())
  db.close()
 }
 @Test fun exactIndependentT04RedistributionPreservesBankAndT17RestoresFundedPurpose() = runBlocking {
  val db=database();val r=FinanceRepository(db).workspace;r.cash()
  r.execute(F05Command.FundReserve("food","a","food","Food",12000000))
  r.execute(F05Command.FundReserve("transport","a","transport","Transport",2000000))
  r.execute(F05Command.Redistribute("redistribute","a","food","transport","Transport",2000000))
  var a=r.snapshot().accounts.single();assertEquals(50000000,a.balanceMinor);assertEquals(14000000,a.reservedMinor)
  assertEquals(10000000,a.reserves.first { it.purposeId=="food" }.minor);assertEquals(4000000,a.reserves.first { it.purposeId=="transport" }.minor)
  r.execute(F05Command.Record("buy","a","EXPENSE",1500000,day,"Merchant","Food",splits=listOf(ExpenseSplit("Food",1500000,"food"))))
  val reserveAfterPurchase=r.snapshot().accounts.single().reservedMinor
  r.execute(F05Command.Refund("refund","buy",500000,day,"Partial refund"))
  a=r.snapshot().accounts.single();assertEquals(reserveAfterPurchase+500000,a.reservedMinor)
  assertEquals(1000000,db.ledger().transactions().sumOf { it.expenseMinor });db.close()
 }
 @Test fun creditFundingIsConsumedOnlyByLinkedPartialPaymentFromSelectedNativeSourceAndRefundStaysOnCard() = runBlocking {
  val db=database();val repo=FinanceRepository(db);val r=repo.workspace
  r.cash("a",10000);r.cash("b",10000);r.cash("card-crc",0,Currency.CRC,"LIABILITY","card");r.cash("card-usd",0,Currency.USD,"LIABILITY","card")
  r.execute(F05Command.FundReserve("fund","a","food","Food",5000))
  r.execute(F05Command.Record("buy1","card-crc","CREDIT_PURCHASE",3000,day,"Merchant One","Food",fundingAccountId="a",fundingPurposeId="food"))
  r.execute(F05Command.Record("buy2","card-crc","CREDIT_PURCHASE",2000,day,"Merchant Two","Food"))
  assertEquals(5000,r.snapshot().accounts.first { it.id=="a" }.reservedMinor)
  val partial=F05Command.Transfer("partial","a","card-crc",1500,1500,day,creditAllocations=listOf(CreditPaymentAllocation("buy1",1500,"food")))
  r.execute(partial);r.execute(partial)
  assertEquals(3500,r.snapshot().accounts.first { it.id=="a" }.reservedMinor)
  assertEquals(1500,r.snapshot().operations.first { it.id=="buy1" }.settledMinor)
  fails { r.execute(F05Command.Transfer("bad","a","card-usd",100,100,day,rate="1",rateSource="Actual",creditAllocations=listOf(CreditPaymentAllocation("buy1",100,sourceMinor=100)))) }
  r.execute(F05Command.Transfer("rest","b","card-crc",3500,3500,day,creditAllocations=listOf(CreditPaymentAllocation("buy1",1500),CreditPaymentAllocation("buy2",2000))))
  assertEquals(6500,r.snapshot().accounts.first { it.id=="b" }.balanceMinor)
  r.execute(F05Command.Refund("refund","buy1",500,day,"Issuer returned item"))
  assertEquals(500,r.snapshot().accounts.first { it.id=="card-crc" }.balanceMinor)
  assertEquals(8500,r.snapshot().accounts.first { it.id=="a" }.balanceMinor)
  assertEquals(3500,r.snapshot().accounts.first { it.id=="a" }.reservedMinor)
  r.execute(F05Command.Void("reverse-payment","partial","Erroneous partial settlement"))
  assertEquals(10000,r.snapshot().accounts.first { it.id=="a" }.balanceMinor)
  assertEquals(5000,r.snapshot().accounts.first { it.id=="a" }.reservedMinor)
  assertEquals(1500,r.snapshot().operations.first { it.id=="buy1" }.settledMinor)
  val fixture=repo.exportFixture();repo.restoreFixture(fixture);assertEquals(fixture,repo.exportFixture())
  assertEquals(4500,db.ledger().transactions().sumOf { it.expenseMinor });db.close()
 }
 @Test fun bookedDatesHistoricalHoldsAndNegativeAdjustmentsRoundTripWithoutMixingCutoffs() = runBlocking {
  val db=database();val repo=FinanceRepository(db);val r=repo.workspace;r.cash(amount=10000)
  r.execute(F05Command.CreateHold("hold","a",1000,"Merchant","2026-10-01"))
  r.execute(F05Command.ConfirmHold("confirm","hold","Food","2026-10-03",bookedDate="2026-10-04"))
  r.execute(F05Command.Reconcile("historical","a","2026-10-02","AVAILABLE",9000,emptyList(),true))
  assertEquals(9000,r.snapshot().reconciliations.single().recordedMinor)
  r.execute(F05Command.Reconcile("booked","a","2026-10-03","BOOKED",10000,emptyList(),true))
  assertEquals("MATCHED",r.snapshot().reconciliations.last().status)
  r.execute(F05Command.Reconcile("booking-gap","a","2026-10-03","AVAILABLE",9000,emptyList(),true))
  assertEquals(9000,r.snapshot().reconciliations.last().recordedMinor)
  r.execute(F05Command.Reconcile("difference","a","2026-10-04","BOOKED",8500,listOf("confirm")))
  r.execute(F05Command.ResolveDifference("adjust","difference","Verified fee"))
  r.execute(F05Command.Record("backdated","a","INCOME",100,"2026-10-02","Origin","Income",bookedDate="2026-10-03"))
  assertEquals("INVALIDATED",r.snapshot().reconciliations.first { it.id=="booked" }.status)
  val fixture=repo.exportFixture();repo.restoreFixture(fixture);assertEquals(fixture,repo.exportFixture())
  db.close()
 }
 @Test fun transferFeeChildCannotBeReversedOrRefundedIndependentlyAndParentReversalCountsFeeOnce() = runBlocking {
  val db=database();val repo=FinanceRepository(db);val r=repo.workspace;r.cash();r.cash("b",0)
  r.execute(F05Command.Transfer("transfer","a","b",1000,1000,day,feeMinor=100))
  fails { r.execute(F05Command.Void("bad","transfer:fee","Separate fee")) }
  fails { r.execute(F05Command.Refund("bad2","transfer:fee",100,day,"Separate fee")) }
  r.execute(F05Command.Void("reverse","transfer","Wrong destination"))
  assertEquals(50000000,r.snapshot().accounts.first { it.id=="a" }.balanceMinor)
  assertEquals(0,db.ledger().transactions().sumOf { it.expenseMinor })
  assertEquals("b",r.snapshot().operations.first { it.id=="reverse" }.destinationId)
  val fixture=repo.exportFixture();repo.restoreFixture(fixture);assertEquals(fixture,repo.exportFixture());db.close()
 }
 @Test fun exactT04UnassignedFundingPreservesBankAndOpeningDebtPaymentHasNoFictitiousExpense() = runBlocking {
  val db=database();val repo=FinanceRepository(db);val r=repo.workspace;r.cash()
  r.execute(F05Command.FundReserve("fund","a","existing","Existing purposes",46000000))
  r.execute(F05Command.FundReserve("emergency","a","emergency","Emergency",2000000))
  val a=r.snapshot().accounts.single();assertEquals(50000000,a.balanceMinor);assertEquals(48000000,a.reservedMinor);assertEquals(2000000,a.unassignedMinor)
  r.cash("card",-500000,Currency.CRC,"LIABILITY","card")
  val payment=F05Command.Transfer("opening-pay","a","card",100000,100000,day,creditAllocations=listOf(CreditPaymentAllocation("opening:card",100000)))
  r.execute(payment);r.execute(payment)
  assertEquals(-400000,r.snapshot().accounts.first { it.id=="card" }.balanceMinor)
  assertEquals(0,db.ledger().transactions().sumOf { it.expenseMinor })
  fails { r.execute(payment.copy(requestId="too-much",amountMinor=400001,destinationMinor=400001,creditAllocations=listOf(CreditPaymentAllocation("opening:card",400001)))) }
  val fixture=repo.exportFixture();repo.restoreFixture(fixture);assertEquals(fixture,repo.exportFixture());db.close()
 }
}


