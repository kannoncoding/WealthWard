package io.github.kannoncoding.wealthward.ui

import io.github.kannoncoding.wealthward.domain.Currency
import io.github.kannoncoding.wealthward.domain.F05Snapshot
import io.github.kannoncoding.wealthward.domain.F06Snapshot
import io.github.kannoncoding.wealthward.domain.F07Snapshot
import io.github.kannoncoding.wealthward.domain.PlanNature
import io.github.kannoncoding.wealthward.domain.PlannedOccurrence
import java.math.BigInteger
import org.junit.Assert.assertEquals
import org.junit.Test

class CalculatorTest {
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

    private fun expense(id: String, slot: Int) = PlannedOccurrence(
        id = id, templateId = "shared-expense", templateVersion = 1, nominalMonth = "2026-11", slot = slot,
        name = "Account bill", group = "Expenses", nature = PlanNature.FIXED, currency = Currency.CRC,
        dueDate = "2026-11-01", expectedMinor = 50, confirmedMinor = null, paidMinor = 0, pendingMinor = 50,
        suggestedAccountId = null, purposeId = null, overdue = false, paymentIds = emptyList(),
    )
}
