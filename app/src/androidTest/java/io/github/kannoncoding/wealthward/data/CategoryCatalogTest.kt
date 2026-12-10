package io.github.kannoncoding.wealthward.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kannoncoding.wealthward.domain.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class CategoryCatalogTest {
 @Test fun customOrderSurvivesRenameAndRestoreAndCanBeReset(): Unit = runBlocking {
  val context = ApplicationProvider.getApplicationContext<Context>()
  val db = Room.inMemoryDatabaseBuilder(context, WealthDatabase::class.java).build()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   ledger.execute(F05Command.CreateAccount("open", "cash", "cash", "Cash", Currency.CRC, "CASH", 10_000, "2026-01-01"))
   for ((id, name) in listOf("food" to "Comida", "rent" to "Alquiler", "transport" to "Bus")) {
    ledger.execute(F05Command.Record(id, "cash", "EXPENSE", 100, "2026-01-02", name, name))
   }
   val alphabetical = ledger.snapshot()
   assertEquals(listOf("Alquiler", "Bus", "Comida"), alphabetical.categories.map { it.name })
   val custom = alphabetical.categories.reversed().map { it.id }
   ledger.execute(F05Command.ReorderCategories("order", custom))
   ledger.execute(F05Command.RenameCategory("rename", custom.first(), "Supermercado"))
   ledger.execute(F05Command.Record("other", "cash", "EXPENSE", 100, "2026-01-02", "Otro", "Agua"))
   val saved = ledger.snapshot()
   assertTrue(saved.customCategoryOrder)
   assertEquals(listOf("Supermercado", "Bus", "Alquiler", "Agua"), saved.categories.map { it.name })
   repo.restoreFixture(repo.exportFixture())
   assertEquals(saved, ledger.snapshot())
   ledger.execute(F05Command.ResetCategoryOrder("reset"))
   val reset = ledger.snapshot()
   assertEquals(false, reset.customCategoryOrder)
   assertEquals(listOf("Agua", "Alquiler", "Bus", "Supermercado"), reset.categories.map { it.name })
   assertEquals(saved.accounts, reset.accounts)
   assertEquals(saved.operations, reset.operations)
  } finally { db.close() }
 }

 @Test fun renameUpdatesHistoricalReferencesAndKeepsBalancesThroughRestore(): Unit = runBlocking {
  val context = ApplicationProvider.getApplicationContext<Context>()
  val db = Room.inMemoryDatabaseBuilder(context, WealthDatabase::class.java).build()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   val month = "2026-01"
   ledger.execute(F05Command.CreateAccount("cash", "a", "a", "Cash", Currency.CRC, "CASH", 10_000, "$month-01"))
   ledger.execute(F05Command.Record("expense", "a", "EXPENSE", 700, "$month-02", "Store", "Food",
    splits = listOf(ExpenseSplit("FOOD", 700))))
   repo.planning.execute(F06Command.SavePlan("budget", PeriodPlan(month, 1, listOf(
    PlanRow("food", "food", "Needs", PlanNature.VARIABLE_NEED, 2_000, Currency.CRC)
   ))))
   val id = ledger.snapshot().categories.single().id
   val rename = F05Command.RenameCategory("rename", id, "Groceries")
   ledger.execute(rename)
   ledger.execute(rename)
   val snapshot = ledger.snapshot()
   assertEquals(listOf("Groceries"), snapshot.categories.map { it.name })
   assertEquals("Groceries", snapshot.operations.single().splits.single().category)
   assertEquals(9_300L, snapshot.accounts.single().balanceMinor)
   assertEquals(700L, repo.planning.snapshot(month).comparisons.single().consumptionMinor)
   repo.restoreFixture(repo.exportFixture())
   assertEquals(snapshot, ledger.snapshot())
  } finally { db.close() }
 }

 @Test fun deleteHidesCategoryWithoutChangingHistoryOrBalances(): Unit = runBlocking {
  val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), WealthDatabase::class.java).build()
  try {
   val repo = FinanceRepository(db)
   val ledger = repo.workspace
   ledger.execute(F05Command.CreateAccount("open", "cash", "cash", "Cash", Currency.CRC, "CASH", 10_000, "2026-01-01"))
   ledger.execute(F05Command.Record("expense", "cash", "EXPENSE", 700, "2026-01-02", "Store", "Food"))
   val before = ledger.snapshot()
   val delete = F05Command.DeleteCategory("delete", before.categories.single().id)
   ledger.execute(delete)
   ledger.execute(delete)
   val after = ledger.snapshot()
   assertTrue(after.categories.isEmpty())
   assertEquals(before.operations, after.operations)
   assertEquals(before.accounts, after.accounts)
   repo.restoreFixture(repo.exportFixture())
   assertEquals(after, ledger.snapshot())
  } finally { db.close() }
 }

 @Test fun legacyBudgetAliasesDoNotShareSpendingBetweenGroups(): Unit = runBlocking {
  val context = ApplicationProvider.getApplicationContext<Context>()
  val db = Room.inMemoryDatabaseBuilder(context, WealthDatabase::class.java).build()
  try {
   val ledger = F05Repository(db)
   val planning = F06Repository(db)
   val month = "2026-01"
   ledger.execute(F05Command.CreateAccount("open", "cash", "cash", "Cash", Currency.CRC, "CASH", 10_000, "$month-01"))
   planning.execute(F06Command.SavePlan("budget", PeriodPlan(month, 1, listOf(
    PlanRow("need", "Food", "Needs", PlanNature.VARIABLE_NEED, 2_000, Currency.CRC),
    PlanRow("free", "Dining", "Free", PlanNature.FREE, 3_000, Currency.CRC),
   ))))
   // Older app versions allowed case variants in separate variable groups.
   val dao = db.ledger()
   val previous = dao.workspaceState()!!
   val payload = JSONObject(previous.payload)
   payload.remove("categories")
   payload.getJSONObject("f06").getJSONArray("plans").getJSONObject(0)
    .getJSONArray("rows").getJSONObject(1).put("name", "food")
   dao.saveWorkspace(previous.copy(payload = payload.toString()))
   ledger.execute(F05Command.Record("expense", "cash", "EXPENSE", 1_000, "$month-05", "Merchant", "Food"))
   val comparison = planning.snapshot(month).comparisons.associate { it.group to it.consumptionMinor }
   assertEquals(mapOf("Needs" to 1_000L, "Free" to 0L), comparison)
   val remaining = F08Repository(db).snapshot(month, LocalDate.parse("$month-10"), Currency.CRC)
    .lines.filter { it.component == ProjectionComponent.VARIABLE }.associate { it.title to it.amount?.minor }
   assertEquals(mapOf("Food" to 1_000L, "food" to 3_000L), remaining)
  } finally { db.close() }
 }

 @Test fun categoriesReuseIdentityAcrossLegacySplitsBudgetsAndSubscriptions(): Unit = runBlocking {
  val context = ApplicationProvider.getApplicationContext<Context>()
  val db = Room.inMemoryDatabaseBuilder(context, WealthDatabase::class.java).build()
  try {
   val ledger = F05Repository(db)
   val planning = F06Repository(db)
   val month = "2026-01"
   ledger.execute(F05Command.CreateAccount("open", "cash", "cash", "Cash", Currency.CRC, "CASH", 10_000, "$month-01"))
   ledger.execute(F05Command.Record("receipt", "cash", "EXPENSE", 1_000, "$month-02", "Store", "Shopping",
    splits = listOf(ExpenseSplit(" Groceries ", 700), ExpenseSplit("Household", 300))))
   val dao = db.ledger()
   val legacy = dao.workspaceState()!!
   val payload = JSONObject(legacy.payload)
   payload.remove("categories")
   dao.saveWorkspace(legacy.copy(payload = payload.toString()))
   val original = ledger.snapshot()
   assertEquals(" Groceries ", original.operations.single().splits.first().category)
   assertTrue(original.operations.single().matchesCategory("GROCER"))
   val groceries = original.categories.single { it.name == "Groceries" }

   planning.execute(F06Command.SavePlan("budget", PeriodPlan(month, 1, listOf(
    PlanRow("food", "GROCERIES", "Needs", PlanNature.VARIABLE_NEED, 2_000, Currency.CRC)
   ))))
   assertEquals(700L, planning.snapshot(month).comparisons.single().consumptionMinor)

   planning.execute(F06Command.SaveTemplate("subscription", RecurringTemplate(
    "delivery", 1, "Delivery pass", "Subscriptions", PlanNature.SUBSCRIPTION, 100, Currency.CRC, month,
    suggestedAccountId = "cash", category = "groceries",
   )))
   planning.execute(F06Command.OpenPeriod("generate", month))
   val bill = planning.snapshot(month).occurrences.single()
   planning.execute(F06Command.Pay("payment", bill.id, "cash", 100, "$month-10"))

   val reopened = F05Repository(db).snapshot()
   assertEquals(groceries, reopened.categories.single { it.name.equals("groceries", ignoreCase = true) })
   assertEquals("groceries", reopened.operations.single { it.id == "payment:ledger" }.category)
   assertEquals(original.operations.single(), reopened.operations.single { it.id == "receipt" })
   val storedCategories = JSONObject(dao.workspaceState()!!.payload).getJSONArray("categories")
   val stored = List(storedCategories.length()) { storedCategories.getJSONObject(it) }
   assertEquals(groceries.id, stored.single { it.getString("name") == "Groceries" }.getString("id"))
  } finally { db.close() }
 }
}
