package io.github.kannoncoding.wealthward.ui

import io.github.kannoncoding.wealthward.data.debtAccount
import io.github.kannoncoding.wealthward.domain.Currency
import io.github.kannoncoding.wealthward.domain.F05Snapshot
import io.github.kannoncoding.wealthward.domain.F06Snapshot
import io.github.kannoncoding.wealthward.domain.F07Snapshot
import io.github.kannoncoding.wealthward.domain.PlanNature
import io.github.kannoncoding.wealthward.domain.Recurrence
import io.github.kannoncoding.wealthward.domain.ReserveFundKind
import java.math.BigInteger
import java.math.RoundingMode

internal enum class CalculatorGroup(val label: String) {
    EXPENSES("Gastos y Suscripciones"),
    DEBTS("Deudas y Préstamos"),
    SAVINGS("Ahorros"),
}

internal data class CalculatorAmount(val label: String, val minor: BigInteger) {
    constructor(label: String, minor: Long) : this(label, BigInteger.valueOf(minor))
}

internal data class CalculatorItem(
    val id: String,
    val group: CalculatorGroup,
    val name: String,
    val detail: String,
    val currency: Currency,
    val primary: CalculatorAmount,
    val alternative: CalculatorAmount? = null,
    val fullPrimary: CalculatorAmount? = null,
    val fullAlternative: CalculatorAmount? = null,
) {
    val shared: Boolean get() = fullPrimary != null

    fun amount(useAlternative: Boolean, useFull: Boolean = false): CalculatorAmount {
        if (useAlternative && alternative != null) {
            return if (useFull) fullAlternative ?: alternative else alternative
        }
        return if (useFull) fullPrimary ?: primary else primary
    }
}

internal fun calculatorItems(
    month: String, ledger: F05Snapshot, plan: F06Snapshot, commitments: F07Snapshot,
): List<CalculatorItem> = buildList {
    val expenseTypes = setOf(PlanNature.FIXED, PlanNature.SUBSCRIPTION)
    val templates = plan.templates.associateBy { it.id to it.version }
    plan.occurrences.filter { it.nominalMonth == month && it.nature in expenseTypes }
        .sortedByDescending { it.templateVersion }
        .distinctBy { Triple(it.templateId, it.nominalMonth, it.slot) }
        .sortedWith(compareBy({ it.nature }, { it.dueDate }, { it.id }))
        .forEach {
            val monthly = templates[it.templateId to it.templateVersion]?.frequency == Recurrence.MONTHLY
            val detail = when {
                it.nature == PlanNature.SUBSCRIPTION -> if (monthly) "Suscripción mensual" else "Suscripción"
                monthly -> "Gasto mensual"
                else -> "Gasto programado"
            }
            val minor = if (it.linkedCreditPaidMinor > 0) it.pendingMinor else it.confirmedMinor ?: it.expectedMinor
            val full = if (it.linkedCreditPaidMinor > 0) it.paymentPendingMinor else it.paymentTotalMinor
            add(CalculatorItem("expense:${it.templateId}:${it.nominalMonth}:${it.slot}", CalculatorGroup.EXPENSES, it.name, detail,
                it.currency, CalculatorAmount("", minor), fullPrimary = CalculatorAmount("", full).takeIf { _ -> it.shared }))
        }
    val installments = commitments.installments.filter { it.nominalMonth == month }.associateBy { it.templateId }
    commitments.debts.forEach { status ->
        val debt = status.debt
        val row = installments[debtAccount(debt.id)]
        val installment = row?.paymentTotalMinor ?: 0L
        val installmentAmount = CalculatorAmount("Cuota del mes", installment)
        val balanceAmount = CalculatorAmount("Saldo pendiente", status.principalMinor)
        if (row?.grossInstallmentMinor != null) {
            add(CalculatorItem("debt:${debt.id}", CalculatorGroup.DEBTS, debt.name, "Deuda", debt.currency,
                installmentAmount, balanceAmount.ownShare(debt.contributionBps),
                CalculatorAmount("Cuota del mes", row.grossInstallmentMinor), balanceAmount))
            return@forEach
        }
        val share = status.calculatorShareBasisPoints
        add(CalculatorItem("debt:${debt.id}", CalculatorGroup.DEBTS, debt.name, "Deuda", debt.currency,
            installmentAmount.ownShare(share), balanceAmount.ownShare(share),
            installmentAmount.takeIf { share != null }, balanceAmount.takeIf { share != null }))
    }
    ledger.accounts.filter {
        it.kind == "LIABILITY" && !it.archived && !it.hiddenFromSummary && it.balanceMinor < 0
    }.forEach { account ->
        add(CalculatorItem("card:${account.id}", CalculatorGroup.DEBTS, account.name, "Saldo total",
            account.currency, CalculatorAmount("", BigInteger.valueOf(account.balanceMinor).negate())))
    }
    val accounts = ledger.accounts.associateBy { it.id }
    ledger.funds.filter { !it.archived && it.kind != ReserveFundKind.PROJECT }.forEach { fund ->
        val reserves = fund.balances.groupBy { accounts[it.accountId]?.currency }
        val currencies = listOfNotNull(fund.currency).ifEmpty { reserves.keys.filterNotNull() }
        currencies.forEach { currency ->
            val reserved = reserves[currency].orEmpty().fold(BigInteger.ZERO) { sum, balance ->
                sum + BigInteger.valueOf(balance.minor)
            }
            add(CalculatorItem("fund:${fund.id}:${currency.name}", CalculatorGroup.SAVINGS, fund.name,
                "Ahorro", currency, CalculatorAmount("Reserva actual", reserved),
                fund.targetMinor?.let { CalculatorAmount("Meta deseada", it) }))
        }
    }
}.distinctBy { it.id }

internal fun calculatorTotal(
    items: List<CalculatorItem>, selected: Set<String>, alternatives: Set<String>,
    fullRows: Set<String> = emptySet(),
): Map<Currency, BigInteger> = items.distinctBy { it.id }.filter { it.id in selected }.groupingBy { it.currency }
    .fold(BigInteger.ZERO) { sum, item -> sum + item.amount(item.id in alternatives, item.id in fullRows).minor }

private fun CalculatorAmount.ownShare(basisPoints: Int?): CalculatorAmount = if (basisPoints == null) this else
    copy(minor = (minor.toBigDecimal() * basisPoints.toBigDecimal().movePointLeft(4))
        .setScale(0, RoundingMode.HALF_UP).toBigIntegerExact())
