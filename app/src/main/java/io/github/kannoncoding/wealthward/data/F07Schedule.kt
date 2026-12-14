package io.github.kannoncoding.wealthward.data

import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import org.json.JSONObject

internal fun f07Sum(values: Iterable<Long>): Long = values.fold(0L, Math::addExact)

internal data class DebtEntry(
    val raw: JSONObject,
    val payment: DebtPayment? = null,
    val verification: CreditorBalance? = null,
) {
    val sequence get() = raw.f07Long("sequence")
    val date get() = LocalDate.parse(payment?.date ?: checkNotNull(verification).date)
    val id get() = payment?.id ?: checkNotNull(verification).id
    val resultingPrincipal get() = raw.f07Long("resultingPrincipal")
    val voided get() = raw.optBoolean("voided")
}

internal fun JSONObject.debtEntries(debtId: String): List<DebtEntry> =
    (f07Rows("payments").filter { it.getString("debtId") == debtId }.map { DebtEntry(it, payment = it.debtPayment()) } +
        f07Rows("checks").filter { it.getString("debtId") == debtId }.map { DebtEntry(it, verification = it.creditorBalance()) })
        .sortedBy { it.sequence }

private fun debtCarries(debt: Debt, entries: List<DebtEntry>): Map<YearMonth, Long> {
    val settled = entries.mapNotNull { entry ->
        val payment = entry.payment?.takeIf { it.scheduledExpectedMinor != null } ?: return@mapNotNull null
        YearMonth.parse(checkNotNull(payment.installmentMonth)) to entry.sequence
    }.toMap()
    return buildMap {
        entries.forEach { entry ->
            val payment = entry.payment?.takeIf { it.installmentShortfall == InstallmentShortfall.CARRY_FORWARD }
                ?: return@forEach
            val interval = debt.intervalMonths.toLong()
            var next = YearMonth.parse(checkNotNull(payment.installmentMonth)).plusMonths(interval)
            // A later installment settled before this decision cannot have included the carry.
            while (settled[next]?.let { it < entry.sequence } == true) next = next.plusMonths(interval)
            put(next, Math.addExact(getOrDefault(next, 0L), payment.shortfallMinor))
        }
    }
}

internal fun debtStatus(schedule: DebtSchedule, entries: List<DebtEntry>): DebtStatus {
    val debt = schedule.current.debt
    val active = entries.filterNot { it.voided }
    val principal = active.lastOrNull()?.resultingPrincipal ?: debt.openingMinor
    val latest = active.lastOrNull()
    val payment = active.mapNotNull { it.payment }.lastOrNull()
    val firstMonth = YearMonth.from(LocalDate.parse(debt.firstDueDate))
    val carries = debtCarries(debt, active)
    val pending = if (principal == 0L && carries.isEmpty()) emptyList() else {
        val initialLast = firstMonth.plusMonths((debt.remainingMonths - 1L) * debt.intervalMonths)
        val last = active.fold(maxOf(initialLast, carries.keys.maxOrNull() ?: initialLast)) { end, entry ->
            val extra = entry.payment ?: return@fold end
            if (entry.sequence <= schedule.current.afterSequence || !(extra.extra || extra.hasExcess)) return@fold end
            val newTerm = extra.actualRemainingMonths ?: if (debt.extraPaymentPolicy == ExtraPaymentPolicy.REDUCE_TERM &&
                debt.amortization == DebtAmortization.FIXED_MONTHLY) 1 else return@fold end
            val effectiveMonth = extra.installmentMonth?.let(YearMonth::parse) ?: YearMonth.from(entry.date)
            maxOf(end, effectiveMonth.plusMonths(newTerm.toLong() * debt.intervalMonths))
        }
        debtInstallments(schedule, active, last, LocalDate.now(BusinessTime.zone)).filter { it.pendingMinor > 0 }
    }
    return DebtStatus(
        debt, principal, active.lastOrNull { it.verification != null }?.verification,
        principal > 0 && (latest?.verification == null || debt.amortization == DebtAmortization.MANUAL ||
            (payment?.let { it.extra || it.hasExcess } == true && debt.extraPaymentPolicy != ExtraPaymentPolicy.MANUAL &&
                payment.actualNextInstallmentMinor == null && payment.actualRemainingMonths == null)),
        active.mapNotNull { it.payment },
        pending.firstOrNull()?.expectedMinor ?: 0L,
        pending.size,
        pending.lastOrNull()?.dueDate,
        hasHistory = entries.isNotEmpty(),
        hasScheduledPayments = entries.any { it.payment?.installmentMonth != null },
    )
}

private data class DebtTerms(val installment: Long, val remainingMonths: Int, val changed: Boolean)

private fun debtTerms(debt: Debt, entries: List<DebtEntry>, month: YearMonth): DebtTerms {
    val first = YearMonth.from(LocalDate.parse(debt.firstDueDate))
    val offset = ChronoUnit.MONTHS.between(first, month).coerceAtLeast(0) / debt.intervalMonths
    var end = debt.remainingMonths.toLong()
    var installment = debt.installmentMinor
    var changed = false
    val knownRate = debt.annualRatePercent.takeIf { debt.amortization == DebtAmortization.FIXED_MONTHLY }
    val charges = debt.installmentChargesMinor ?: 0
    entries.filter { it.payment?.let { payment -> payment.extra || payment.hasExcess } == true }.forEach { entry ->
        val payment = checkNotNull(entry.payment)
        val effectiveMonth = payment.installmentMonth?.let(YearMonth::parse) ?: YearMonth.from(entry.date)
        val elapsed = ChronoUnit.MONTHS.between(first, effectiveMonth)
        val nextOffset = if (elapsed < 0) 0L else elapsed / debt.intervalMonths + 1
        if (nextOffset > offset) return@forEach
        val remaining = (end - nextOffset).coerceAtLeast(1)
        installment = payment.actualNextInstallmentMinor ?: if (debt.extraPaymentPolicy == ExtraPaymentPolicy.REDUCE_INSTALLMENT && knownRate != null) {
            Math.addExact(estimatedInstallment(entry.resultingPrincipal, remaining, knownRate), charges)
        } else installment
        val newRemaining = payment.actualRemainingMonths?.toLong() ?: if (debt.extraPaymentPolicy == ExtraPaymentPolicy.REDUCE_TERM && knownRate != null) {
            estimatedTerm(entry.resultingPrincipal, installment - charges, remaining, knownRate)
        } else remaining
        if (payment.actualRemainingMonths != null || (debt.extraPaymentPolicy == ExtraPaymentPolicy.REDUCE_TERM && knownRate != null)) end = nextOffset + newRemaining
        changed = changed || payment.actualNextInstallmentMinor != null || payment.actualRemainingMonths != null ||
            (debt.extraPaymentPolicy != ExtraPaymentPolicy.MANUAL && knownRate != null)
    }
    return DebtTerms(installment, (end - offset).coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), changed)
}

private fun monthlyInterest(principal: Long, annualRatePercent: String): Long =
    debtMonthInterest(principal, checkNotNull(normalizedDebtRate(annualRatePercent))).longValueExact()

private fun estimatedInstallment(principal: Long, months: Long, annualRatePercent: String): Long {
    if (principal == 0L) return 0
    val rate = checkNotNull(normalizedDebtRate(annualRatePercent)).divide(BigDecimal("1200"), 20, RoundingMode.HALF_UP)
    val base = BigDecimal.valueOf(principal)
    val payment = if (rate.signum() == 0) base.divide(BigDecimal.valueOf(months), 0, RoundingMode.CEILING) else {
        val discount = BigDecimal.ONE.divide(BigDecimal.ONE.add(rate).pow(Math.toIntExact(months)), 20, RoundingMode.HALF_UP)
        base.multiply(rate).divide(BigDecimal.ONE.subtract(discount), 0, RoundingMode.CEILING)
    }
    return payment.longValueExact()
}

private fun estimatedTerm(principal: Long, installment: Long, originalRemaining: Long, rate: String): Long {
    var left = principal
    for (month in 1..originalRemaining) {
        val part = installment - monthlyInterest(left, rate)
        if (part <= 0) return originalRemaining
        if (part >= left) return month
        left -= part
    }
    return originalRemaining
}

internal data class DebtScheduleTerms(val debt: Debt, val afterSequence: Long = 0, val throughSequence: Long = Long.MAX_VALUE)

internal data class DebtSchedule(
    val current: DebtScheduleTerms,
    val booked: Map<YearMonth, DebtScheduleTerms> = emptyMap(),
)

internal fun JSONObject.debtSchedule(original: Debt, entries: List<DebtEntry>): DebtSchedule {
    val revisions = debtRevisions(original.id).associateBy { it.getString("requestId") }
    if (revisions.values.none { it.has("debt") }) {
        return DebtSchedule(DebtScheduleTerms(revisions.values.fold(original, Debt::applyRevision)))
    }
    val entriesByRequest = entries.associateBy { it.raw.getString("requestId") }
    var lastSequence = 0L
    var current = DebtScheduleTerms(original)
    val booked = buildMap {
        f07Rows("audit").forEach { audit ->
            val request = audit.getString("requestId")
            revisions[request]?.let { revision ->
                val previous = current.debt
                val updated = previous.applyRevision(revision)
                val scheduleChanged = updated != previous.copy(
                    name = updated.name, group = updated.group, suggestedAccountId = updated.suggestedAccountId,
                    contributionBps = updated.contributionBps, fixedContributionMinor = updated.fixedContributionMinor,
                    collectionDay = updated.collectionDay,
                )
                current = DebtScheduleTerms(updated, if (scheduleChanged) lastSequence else current.afterSequence)
            }
            entriesByRequest[request]?.let { entry ->
                val month = entry.payment?.installmentMonth
                if (!entry.voided && month != null) {
                    putIfAbsent(YearMonth.parse(month), current.copy(throughSequence = lastSequence))
                }
                lastSequence = entry.sequence
            }
        }
    }
    return DebtSchedule(current, booked)
}

internal fun commitmentInstallments(
    state: JSONObject, month: String, asOf: LocalDate = LocalDate.now(BusinessTime.zone),
    includeArchived: Boolean = false,
): List<PlannedOccurrence> {
    val data = state.commitments()
    val until = YearMonth.parse(month)
    val today = LocalDate.now(BusinessTime.zone)
    return data.f07Rows("debts").filter { row ->
        includeArchived || (row.optJSONObject("archive")?.let { LocalDate.parse(it.getString("date")) > asOf } ?: true)
    }.flatMap { row ->
        val original = row.debt()
        val entries = data.debtEntries(original.id)
        debtInstallments(state.debtSchedule(original, entries), entries.filterNot { it.voided }, until, today)
    }
}

private fun debtInstallments(
    schedule: DebtSchedule, entries: List<DebtEntry>, until: YearMonth, today: LocalDate,
): List<PlannedOccurrence> {
    val current = schedule.current.debt
    val firstDate = LocalDate.parse(current.firstDueDate)
    val first = YearMonth.from(firstDate)
    val paid = entries.filter { it.payment?.installmentMonth != null }.groupBy { YearMonth.parse(it.payment!!.installmentMonth!!) }
    val carries = debtCarries(current, entries)
    val last = maxOf(until, paid.keys.maxOrNull() ?: until)
    val limit = ChronoUnit.MONTHS.between(first, last).coerceAtMost(1199)
    var projectedPrincipal: Long? = null
    var projectionAnchor: Long? = null
    return (0..limit step current.intervalMonths.toLong()).mapNotNull { index ->
        val nominal = first.plusMonths(index)
        val scheduleTerms = schedule.booked[nominal] ?: schedule.current
        val debt = scheduleTerms.debt
        val due = PlanningMath.due(nominal, debt.collectionDay ?: firstDate.dayOfMonth)
            .coerceAtLeast(LocalDate.parse(debt.openingDate))
        val paymentEntries = paid[nominal].orEmpty()
        val beforeMonth = entries.filter { entry ->
            val month = entry.payment?.takeIf { it.scheduledExpectedMinor != null }
                ?.installmentMonth?.let(YearMonth::parse) ?: YearMonth.from(entry.date)
            month < nominal
        }
        val balance = beforeMonth.lastOrNull()?.resultingPrincipal ?: debt.openingMinor
        val applicableExtras = beforeMonth.filter {
            it.sequence > scheduleTerms.afterSequence && it.sequence <= scheduleTerms.throughSequence
        }
        val terms = debtTerms(debt, applicableExtras, nominal)
        val totalPaid = f07Sum(paymentEntries.map { it.payment!!.totalMinor })
        val closed = (entries.lastOrNull()?.resultingPrincipal ?: debt.openingMinor) == 0L
        val carry = carries[nominal] ?: 0L
        val resolvedPayment = paymentEntries.lastOrNull { it.payment?.scheduledExpectedMinor != null }?.payment
        val forecast = debt.amortization == DebtAmortization.FIXED_MONTHLY && applicableExtras.any {
            it.payment?.let { payment -> payment.installmentShortfall != null || payment.hasExcess } == true
        }
        val actualAnchor = beforeMonth.lastOrNull()?.sequence
        // Restart with the recorded balance whenever later evidence replaces the estimate.
        if (!forecast || projectedPrincipal == null || projectionAnchor != actualAnchor) {
            projectedPrincipal = balance
            projectionAnchor = actualAnchor
        }
        val forecastBalance = checkNotNull(projectedPrincipal)
        if (totalPaid == 0L && carry == 0L && (terms.remainingMonths == 0 || forecastBalance == 0L || closed))
            return@mapNotNull null
        val charges = debt.installmentChargesMinor ?: 0
        val base = when {
            terms.remainingMonths == 0 -> 0L
            forecast -> terms.installment
            terms.remainingMonths == 1 && !terms.changed && debt.finalInstallmentMinor != null -> debt.finalInstallmentMinor
            terms.remainingMonths == 1 && !terms.changed && debt.estimateTermFromBalance -> {
                val rate = debt.annualRatePercent?.let(::normalizedDebtRate)
                    .takeIf { debt.amortization == DebtAmortization.FIXED_MONTHLY }
                val payoff = debtPayoff(debt.openingMinor, debt.installmentMinor - charges, rate, debt.remainingMonths)
                if (payoff == null) terms.installment else Math.addExact(payoff.finalPaymentMinor, charges)
            }
            terms.remainingMonths == 1 && !terms.changed && debt.maturityDate != null -> terms.installment
            terms.remainingMonths == 1 && debt.amortization == DebtAmortization.FIXED_MONTHLY -> {
                val payoff = f07Sum(listOf(balance, monthlyInterest(balance, checkNotNull(debt.annualRatePercent)), charges))
                if (terms.changed) minOf(payoff, terms.installment) else payoff
            }
            else -> terms.installment
        }
        val planned = if (closed || forecastBalance == 0L) carry else if (forecast) {
            val interest = monthlyInterest(forecastBalance, checkNotNull(debt.annualRatePercent))
            val payoff = f07Sum(listOf(forecastBalance, interest, charges))
            val estimate = if (terms.remainingMonths <= 1) maxOf(carry, payoff)
                else maxOf(carry, minOf(payoff, Math.addExact(base, carry)))
            if (totalPaid == 0L)
                projectedPrincipal = forecastBalance - (estimate - interest - charges).coerceIn(0L, forecastBalance)
            estimate
        } else Math.addExact(base, carry)
        val expected = if (resolvedPayment != null) {
            Math.addExact(totalPaid - resolvedPayment.totalMinor, checkNotNull(resolvedPayment.scheduledExpectedMinor))
        } else maxOf(Math.addExact(debt.contribution(planned - carry), carry), totalPaid)
        val pending = if (resolvedPayment != null) 0L else expected - totalPaid
        PlannedOccurrence(
            "${debtAccount(debt.id)}:$nominal:0", debtAccount(debt.id), 1, nominal.toString(), 0,
            current.name, current.group, PlanNature.DEBT, current.currency, due.toString(), expected, null,
            totalPaid, pending, current.suggestedAccountId, null, pending > 0 && due < today,
            paymentEntries.map { it.raw.getString("operationId") }, nominal.toString(), totalPaid,
            shared = debt.sharedPayment, grossInstallmentMinor = planned.takeIf { debt.sharedPayment },
        )
    }
}

