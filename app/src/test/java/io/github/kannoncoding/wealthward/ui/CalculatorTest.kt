package io.github.kannoncoding.wealthward.ui

import io.github.kannoncoding.wealthward.domain.AccountDetail
import io.github.kannoncoding.wealthward.domain.Currency
import io.github.kannoncoding.wealthward.domain.F05Snapshot
import io.github.kannoncoding.wealthward.domain.F06Snapshot
import io.github.kannoncoding.wealthward.domain.F07Snapshot
import io.github.kannoncoding.wealthward.domain.PlanNature
import io.github.kannoncoding.wealthward.domain.PlannedOccurrence
import java.math.BigInteger
import java.math.BigDecimal
import io.github.kannoncoding.wealthward.domain.Money
import java.time.LocalDate
import io.github.kannoncoding.wealthward.domain.OperationDetail
import io.github.kannoncoding.wealthward.domain.LedgerCategory
import io.github.kannoncoding.wealthward.domain.categoryId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculatorTest {
    @Test fun currencySpacingAndShortDollarAreIndependentOfPrecision() {
        val amount = BigDecimal("27")
        assertEquals("₡\u00a027", ledgerAmount(amount, Currency.CRC))
        assertEquals("US$\u00a027", ledgerAmount(amount, Currency.USD))
        assertEquals("$\u00a027", compactAmount(amount, Currency.USD))
        assertEquals("−$\u00a027", compactAmount(-amount, Currency.USD))
    }

    @Test fun cardItemsIncludeOnlyUnpaidPrincipalAndReconcileToLedgerDebt() {
        val due = Due("card:c", "VISA", null, Money(2700, Currency.USD), "c")
        val purchase = OperationDetail("p", "2026-12-10", "CREDIT_PURCHASE", "c", null, 3000, null,
            "Internet", "Casa", "", emptyList(), null, false, 200, 3000, settledMinor = 500)
        val items = cardPendingItems(due, listOf(purchase.copy(id = "old", voided = true), purchase))
        assertEquals(listOf(BigDecimal("23.00"), BigDecimal("4.00")), items.map { it.amount })
        val payment = purchase.copy(id = "paid", type = "CREDIT_PAYMENT", destinationId = "c", fullCardPayment = true)
        assertEquals(BigDecimal("27.00"), cardPendingItems(due, listOf(purchase, payment)).single().amount)
    }


    @Test fun rollingWindowAndCategoryRecencyUseDifferentDates() {
        val day = LocalDate.parse("2027-01-03")
        val income = OperationDetail("income", day.toString(), "INCOME", "crc", null, 50000, null,
            "Salary", "Casa", "", emptyList(), null, false, 0, 0)
        val ledger = F05Snapshot(accounts = listOf(card("crc", Currency.CRC, 0), card("usd", Currency.USD, 0)),
            categories = listOf("Viajes", "Casa", "Auto", "Alimentos").map { LedgerCategory(categoryId(it), it) },
            operations = listOf(income, income.copy(id = "future", bookedDate = day.plusDays(1).toString()),
                income.copy(id = "old", bookedDate = day.minusDays(30).toString()), income.copy(id = "void", voided = true),
                income.copy(id = "buy", type = "CREDIT_PURCHASE", accountId = "usd", amountMinor = 1299),
                income.copy(id = "pay", type = "CREDIT_PAYMENT"), income.copy(id = "own", type = "FX_TRANSFER"),
                income.copy(id = "reverse", type = "REVERSAL"),
                income.copy(id = "rent", type = "EXPENSE", date = day.minusDays(29).toString(), amountMinor = -10000, category = "Auto")))
        val lines = recentMovements(ledger, day)
        assertEquals(listOf("buy", "income", "rent"), lines.map { it.operation.id })
        val all = lines.map { it.operation.id }.toSet()
        assertEquals(40000.toBigInteger(), movementTotals(lines, all, Currency.CRC).net)
        assertEquals((-1299).toBigInteger(), movementTotals(lines, all, Currency.USD).net)
        assertEquals(BigInteger.ZERO, movementTotals(lines, emptySet(), Currency.CRC).net)
        assertEquals(10000.toBigInteger(), movementTotals(lines, setOf("rent"), Currency.CRC).outgoing)
        assertEquals(listOf("Auto", "Casa", "Viajes", "Alimentos"), ledger.recentCategories().map { it.name })
        assertEquals(listOf("Casa", "Auto", "Viajes", "Alimentos"),
            ledger.copy(operations = ledger.operations + income.copy(id = "again")).recentCategories().map { it.name })
    }


    @Test fun customAmountsUseExactMinorUnitsAndAcceptBothDecimalSeparators() {
        assertEquals(BigInteger.valueOf(1250), otherCalculatorMinor("12,50"))
        assertEquals(BigInteger.valueOf(725), otherCalculatorMinor("7.25"))
        assertEquals(BigInteger("922337203685477580871"), otherCalculatorMinor("9223372036854775808,71"))
        assertNull(otherCalculatorMinor("0"))
        assertNull(otherCalculatorMinor("-1"))
        assertNull(otherCalculatorMinor("1.234"))
    }

    @Test fun cardDebtsUseVisiblePostedBalancesOnceInTheirOwnCurrency() {
        val crc = card("crc", Currency.CRC, -15000000)
        val usd = card("usd", Currency.USD, -7500).copy(heldMinor = 2500)
        val ledger = F05Snapshot(accounts = listOf(
            crc, usd, crc,
            crc.copy(id = "hidden", hiddenFromSummary = true),
            crc.copy(id = "archived", archived = true),
            crc.copy(id = "paid", balanceMinor = 0),
            crc.copy(id = "overpaid", balanceMinor = 1000),
            crc.copy(id = "cash", kind = "CASH"),
            crc.copy(id = "term", kind = "TERM_DEBT"),
        ))
        val items = calculatorItems("2026-11", ledger, F06Snapshot(), F07Snapshot())
        val selected = items.map { it.id }.toSet()

        assertEquals(listOf("card:crc", "card:usd"), items.map { it.id })
        items.forEach {
            assertEquals(CalculatorGroup.DEBTS, it.group)
            assertEquals("Saldo total", it.detail)
            assertNull(it.alternative)
        }
        assertEquals(mapOf(Currency.CRC to BigInteger.valueOf(15000000), Currency.USD to BigInteger.valueOf(7500)),
            calculatorTotal(items, selected, selected))
        assertEquals(mapOf(Currency.USD to BigInteger.valueOf(7500)),
            calculatorTotal(items, setOf("card:usd"), emptySet()))
    }

    @Test fun totalsKeepCurrenciesSeparateAndUseOneAmountPerSelectedItem() {
        val loan = CalculatorItem("loan", CalculatorGroup.DEBTS, "Loan", "Debt", Currency.CRC,
            CalculatorAmount("Installment", 8500), CalculatorAmount("Balance", 62000))
        val saving = CalculatorItem("fund", CalculatorGroup.SAVINGS, "Fund", "Savings", Currency.CRC,
            CalculatorAmount("Reserve", 5000), CalculatorAmount("Target", 18000))
        val app = CalculatorItem("app", CalculatorGroup.EXPENSES, "App", "Subscription", Currency.USD,
            CalculatorAmount("", 1299))
        val items = listOf(loan, saving, app, loan)
        val selected = setOf(loan.id, saving.id, app.id)

        assertEquals(mapOf(Currency.CRC to BigInteger.valueOf(13500), Currency.USD to BigInteger.valueOf(1299)),
            calculatorTotal(items, selected, emptySet()))
        assertEquals(mapOf(Currency.CRC to BigInteger.valueOf(80000), Currency.USD to BigInteger.valueOf(1299)),
            calculatorTotal(items, selected, setOf(loan.id, saving.id)))
        assertEquals(emptyMap<Currency, BigInteger>(), calculatorTotal(items, emptySet(), selected))
    }

    @Test fun expensesKeepEachScheduledSlotAndUsePersonalConfirmedAmounts() {
        val first = expense("original", slot = 0)
        val revised = first.copy(id = "revised", templateVersion = 2, confirmedMinor = 25, paymentTotalMinor = 100)
        val second = expense("second", slot = 1).copy(nature = PlanNature.SUBSCRIPTION)
        val oldMonth = first.copy(id = "old", nominalMonth = "2026-10")
        val debt = first.copy(id = "debt", templateId = "loan", nature = PlanNature.DEBT)

        val items = calculatorItems("2026-11", F05Snapshot(),
            F06Snapshot(occurrences = listOf(first, revised, second, oldMonth, debt)), F07Snapshot())

        assertEquals(2, items.size)
        assertEquals(BigInteger.valueOf(75), calculatorTotal(items, items.map { it.id }.toSet(), emptySet())[Currency.CRC])
    }

    @Test fun expensesAlreadyLinkedToCardChargesOnlyAddTheRemainingPersonalAmount() {
        val linked = expense("linked", slot = 0).copy(
            confirmedMinor = 5000, paidMinor = 3500, pendingMinor = 1500, shared = true,
            paymentTotalMinor = 10000, paymentPendingMinor = 3000, linkedCreditPaidMinor = 7000,
        )
        val items = calculatorItems("2026-11", F05Snapshot(accounts = listOf(card("crc", Currency.CRC, -7000))),
            F06Snapshot(occurrences = listOf(linked)), F07Snapshot())

        assertEquals(mapOf(Currency.CRC to BigInteger.valueOf(8500)),
            calculatorTotal(items, items.map { it.id }.toSet(), emptySet()))
        val selected = items.map { it.id }.toSet()
        val expense = items.first { it.group == CalculatorGroup.EXPENSES }
        assertEquals(mapOf(Currency.CRC to BigInteger.valueOf(10000)),
            calculatorTotal(items, selected, emptySet(), setOf(expense.id)))
    }

    @Test fun sharedDebtScopeIsIndependentOfSelectionAndAmountVariant() {
        val debt = CalculatorItem(
            "debt", CalculatorGroup.DEBTS, "Loan", "Debt", Currency.USD,
            CalculatorAmount("Cuota del mes", 2500), CalculatorAmount("Saldo pendiente", 5000),
            CalculatorAmount("Cuota del mes", 5000), CalculatorAmount("Saldo pendiente", 10000),
        )
        val ids = setOf(debt.id)
        fun total(selected: Set<String>, alternative: Set<String>, full: Set<String>) =
            calculatorTotal(listOf(debt), selected, alternative, full)[Currency.USD]

        assertNull(total(emptySet(), ids, ids))
        assertEquals(BigInteger.valueOf(2500), total(ids, emptySet(), emptySet()))
        assertEquals(BigInteger.valueOf(5000), total(ids, emptySet(), ids))
        assertEquals(BigInteger.valueOf(5000), total(ids, ids, emptySet()))
        assertEquals(BigInteger.valueOf(10000), total(ids, ids, ids))
    }

    private fun card(id: String, currency: Currency, balance: Long) = AccountDetail(
        id = id, productId = "product:$id", name = "Card $id", currency = currency,
        kind = "LIABILITY", openingDate = null, archived = false, balanceMinor = balance,
        reservedMinor = 0, unassignedMinor = 0, heldMinor = 0, reserves = emptyList(),
        lastReconciliation = null,
    )

    private fun expense(id: String, slot: Int) = PlannedOccurrence(
        id = id, templateId = "shared-expense", templateVersion = 1, nominalMonth = "2026-11", slot = slot,
        name = "Account bill", group = "Expenses", nature = PlanNature.FIXED, currency = Currency.CRC,
        dueDate = "2026-11-01", expectedMinor = 50, confirmedMinor = null, paidMinor = 0, pendingMinor = 50,
        suggestedAccountId = null, purposeId = null, overdue = false, paymentIds = emptyList(),
    )
}
