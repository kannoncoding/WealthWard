package io.github.kannoncoding.wealthward.data

import androidx.room.withTransaction
import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** Commitments and all their financial effects share one Room transaction. */
class F07Repository(private val db: WealthDatabase) {
    private val dao = db.ledger()
    private val ledger = F05Repository(db)
    val observe = dao.observeWorkspace().map { snapshot() }

    private suspend fun load() = JSONObject(dao.workspaceState()?.payload ?: F05Repository.EMPTY_STATE)

    internal suspend fun debts(): List<DebtStatus> = load().debtStatuses()

    internal suspend fun installment(month: String, debtId: String): PlannedOccurrence? =
        commitmentInstallments(load(), month).firstOrNull {
            it.templateId == debtAccount(debtId) && it.nominalMonth == month
        }

    suspend fun snapshot(month: String = YearMonth.now(BusinessTime.zone).toString()): F07Snapshot = db.withTransaction {
        val state = load()
        val data = state.commitments()
        val financial = ledger.snapshot()
        val schedule = commitmentInstallments(state, month)
        val goals = data.f07Rows("goals").map { state.editedGoal(it.savingGoal()) }
        val events = data.f07Rows("savingEvents").map { it.savingEvent() }
        val plan = F06Repository(db).snapshot(month)
        val hiddenIds = financial.accounts.filter { it.hiddenFromSummary }.map { it.id }.toSet()
        val hiddenCards = financial.accounts.filter { it.hiddenFromSummary && it.kind == "LIABILITY" }.map { it.id }.toSet()
        val margin = Currency.entries.associateWith { currency ->
            val accounts = financial.accounts.filter { !it.archived && !it.hiddenFromSummary && it.kind == "CASH" && it.currency == currency }
            val obligations = plan.occurrences.filter { it.currency == currency && it.financingMonth <= month && it.nature != PlanNature.INCOME && it.suggestedAccountId !in hiddenCards }
            val currentPurposes = obligations.mapNotNull { it.purposeId }.toSet()
            val liquid = f07Sum(accounts.map { account ->
                Math.subtractExact(account.balanceMinor, f07Sum(account.reserves.filter { it.purposeId !in currentPurposes }.map { it.minor }))
            })
            val expectedIncome = f07Sum(plan.occurrences.filter {
                it.currency == currency && it.financingMonth == month && it.nature == PlanNature.INCOME && it.confirmedMinor != null && it.suggestedAccountId !in hiddenIds
            }.map { it.pendingMinor })
            val variables = f07Sum(plan.comparisons.filter { it.currency == currency && it.nature == PlanNature.VARIABLE_NEED }
                .map { Math.subtractExact(it.budgetMinor, it.consumptionMinor).coerceAtLeast(0L) })
            Math.subtractExact(Math.subtractExact(Math.addExact(liquid, expectedIncome), f07Sum(obligations.map { it.pendingMinor })), variables)
        }.toMutableMap()
        val hiddenCash = financial.accounts.filter { it.kind == "CASH" && it.hiddenFromSummary && !it.archived }
            .associate { it.id to it.unassignedMinor }.toMutableMap()
        val savings = goals.sortedWith(compareBy<SavingGoal> { it.priority }.thenBy { it.targetDate }.thenBy { it.id }).map { goal ->
            val related = events.filter { it.goalId == goal.id || it.destinationGoalId == goal.id }
            val accounts = financial.accounts.flatMap { it.reserves }.filter { it.purposeId == savingPurpose(goal.id) && it.minor > 0 }
            val funded = f07Sum(accounts.map { it.minor })
            val monthly = Math.addExact(netSavingContributions(data, goal.id, month),
                scheduledSavingContributions(state, goal.id, month).coerceAtMost(funded))
            val pending = if (state.fundIsArchived(savingPurpose(goal.id))) 0 else
                minOf(CommitmentMath.pendingSaving(goal.monthlyMinor ?: 0L, monthly), (goal.targetMinor - funded).coerceAtLeast(0))
            val linked = financial.funds.find { it.id == savingPurpose(goal.id) }?.preferredAccountId
            val restricted = hiddenCash[linked]
            val available = restricted ?: margin.getValue(goal.currency)
            val attainable = CommitmentMath.attainableSaving(pending, available)
            if (linked != null && restricted != null) hiddenCash[linked] = restricted - attainable
            else margin[goal.currency] = available - attainable
            SavingStatus(goal, accounts, funded, related, monthly, attainable)
        }
        val byOperation = financial.operations.associateBy { it.id }
        val items = data.f07Rows("items").map { it.projectItem() }
        val projectPayments = data.f07Rows("projectPayments").map { it.projectPayment() }
        val projects = data.f07Rows("projects").map { row ->
            val project = state.editedProject(row.project())
            val projectItems = items.filter { it.projectId == project.id }.map { item ->
                val payments = projectPayments.filter { it.itemId == item.id }
                ProjectItemStatus(item, f07Sum(payments.map { netProjectPayment(it.operationId, byOperation) }), payments)
            }
            val fundedMinor = f07Sum(financial.accounts.flatMap { it.reserves }
                .filter { it.purposeId == project.fundPurpose() }.map { it.minor })
            ProjectStatus(project, fundedMinor, projectItems)
        }
        val statements = data.f07Rows("statements").map { row ->
            val original = row.creditStatement()
            val extraPayments = data.f07Rows("statementPayments").filter { it.getString("statementId") == original.id }
                .map { it.getString("operationId") }
            val statement = original.copy(paymentIds = original.paymentIds + extraPayments)
            val paymentCorrections = financial.operations.filter { it.type in setOf("CREDIT_PAYMENT", "FX_CREDIT_PAYMENT") }
                .associateBy { it.originalId }
            val cashPaid = f07Sum(statement.paymentIds.map { id ->
                generateSequence(byOperation.getValue(id)) { paymentCorrections[it.id] }
                    .last().let { if (it.voided) 0L else kotlin.math.abs(it.destinationMinor ?: 0L) }
            })
            val holdIds = financial.holds.filter { it.accountId == statement.accountId && it.status == "PENDING" }.map { it.id }
            val paidInFull = financial.operations.any {
                it.fullCardPayment && !it.voided && it.destinationId == statement.accountId &&
                    (it.bookedDate ?: it.date) >= statement.cutoffDate
            }
            CreditStatementStatus(statement, financial.accounts.first { it.id == statement.accountId }.openingMinor,
                if (paidInFull) 0L else (statement.statementMinor - cashPaid).coerceAtLeast(0), holdIds)
        }
        val archived = data.f07Rows("debts").filter { !it.isNull("archive") }.map { opening ->
            val archive = opening.getJSONObject("archive")
            val id = opening.getString("id")
            val entries = data.debtEntries(id)
            ArchivedDebt(debtStatus(state.debtSchedule(opening.debt(), entries), entries),
                archive.getString("date"), archive.f07Long("expectedPrincipalMinor"), archive.getString("reason"))
        }.asReversed()
        F07Snapshot(state.debtStatuses(),
            savings, projects, statements, data.f07Rows("evidence").map { it.creditEvidence() }, schedule, archived)
    }

    suspend fun execute(command: F07Command): String = db.withTransaction {
        if (command.requestId.isBlank()) f07Invalid("A stable request key is required")
        val fingerprint = canonicalPlanning(command).toString()
        dao.request(command.requestId)?.let {
            if (it.fingerprint != fingerprint) f07Invalid("Request key already used for different content")
            return@withTransaction it.result
        }
        var state = load()
        var data = state.commitments()
        fun activeDebt(id: String): JSONObject = data.f07Row("debts", id).also {
            if (!it.isNull("archive")) f07Invalid("This debt has been removed from active obligations")
        }
        val linkId = "f07-ledger:${command.requestId}"
        when (command) {
            is F07Command.CreateDebt -> {
                val debt = command.debt
                validateDebt(debt, dao.accounts())
                val accountId = debtAccount(debt.id)
                if (dao.accounts().any { it.id == accountId }) f07Invalid("A debt with this identity already exists")
                dao.insertAccount(AccountEntity(accountId, debt.name, debt.currency.name, "TERM_DEBT", -debt.openingMinor))
                data.f07Add("debts", row(debt, command.requestId))
            }
            is F07Command.ArchiveDebt -> {
                val opening = activeDebt(command.debtId)
                val debt = state.revisedDebt(opening.debt())
                val principal = data.debtEntries(debt.id).lastOrNull { !it.voided }?.resultingPrincipal ?: debt.openingMinor
                if (principal != command.expectedPrincipalMinor) f07Invalid("The debt balance changed. Review it before deleting.")
                if (principal != 0L && command.reason.isBlank()) f07Invalid("Enter a reason to delete a debt with a balance")
                val date = LocalDate.parse(command.date)
                if (date < LocalDate.parse(debt.openingDate) || date > LocalDate.now(BusinessTime.zone))
                    f07Invalid("Invalid debt removal date")
                opening.put("archive", row(command, command.requestId))
            }
            is F07Command.EditLoan -> {
                val debt = command.debt
                val previous = state.revisedDebt(activeDebt(debt.id).debt())
                validateLoanEdit(previous, debt, data.debtEntries(debt.id), dao.accounts())
                val account = dao.accounts().single { it.id == debtAccount(debt.id) }
                dao.updateAccount(account.copy(name = debt.name, openingMinor = -debt.openingMinor))
                val edits = data.optJSONArray("loanEdits") ?: JSONArray().also { data.put("loanEdits", it) }
                edits.put(row(command, command.requestId))
            }
            is F07Command.SetDebtCalculatorShare -> {
                activeDebt(command.debtId)
                validateDebtCalculatorShare(command.basisPoints)
                val edits = data.optJSONArray("debtCalculatorShares")
                    ?: JSONArray().also { data.put("debtCalculatorShares", it) }
                edits.put(row(command, command.requestId))
            }
            is F07Command.UpdateDebtMaturity -> {
                val debt = state.revisedDebt(activeDebt(command.debtId).debt()).withMaturity(command.maturityDate)
                validateDebt(debt, dao.accounts())
                val lastDueMonth = YearMonth.from(LocalDate.parse(debt.firstDueDate))
                    .plusMonths((debt.remainingMonths - 1L) * debt.intervalMonths).toString()
                if (data.debtEntries(debt.id).any { !it.voided && (it.payment?.installmentMonth ?: "") > lastDueMonth }) {
                    f07Invalid("Maturity date must include the installments already recorded.")
                }
                val edits = data.optJSONArray("debtMaturityEdits") ?: JSONArray().also { data.put("debtMaturityEdits", it) }
                edits.put(row(command, command.requestId))
            }
            is F07Command.PayDebt -> {
                val payment = command.payment
                val debt = state.revisedDebt(activeDebt(payment.debtId).debt())
                val entries = data.debtEntries(debt.id)
                val day = LocalDate.parse(payment.date)
                val principal = entries.lastOrNull { !it.voided }?.resultingPrincipal ?: debt.openingMinor
                validateDebtPayment(payment, debt, principal, dao.accounts())
                validateDebtDate(debt, entries, day)
                payment.installmentMonth?.let { month ->
                    val occurrence = commitmentInstallments(state, month).firstOrNull {
                        it.templateId == debtAccount(debt.id) && it.nominalMonth == month
                    } ?: f07Invalid("Choose a scheduled installment")
                    if (payment.scheduledExpectedMinor != null && payment.scheduledExpectedMinor != occurrence.pendingMinor)
                        f07Invalid("The scheduled installment has changed. Review the current amount and try again.")
                }
                ledger.postDebtPayment(state, debt, payment, linkId)
                data.f07Add("payments", row(payment, command.requestId)
                    .put("sequence", entries.size + 1).put("operationId", linkId)
                    .put("resultingPrincipal", principal - payment.principalMinor).put("voided", false))
            }
            is F07Command.VoidDebtPayment -> {
                val payment = data.f07Row("payments", command.paymentId)
                activeDebt(payment.getString("debtId"))
                val entries = data.debtEntries(payment.getString("debtId"))
                if (entries.lastOrNull { !it.voided }?.payment?.id != command.paymentId)
                    f07Invalid("Only the latest debt payment can be reversed")
                ledger.reverseDebtPayment(state, payment.getString("operationId"), linkId, command.reason)
                payment.put("voided", true).put("voidRequestId", command.requestId).put("voidReason", command.reason)
                    .put("voidAfterSequence", entries.size)
            }
            is F07Command.VerifyBalance -> {
                val check = command.balance
                val debt = state.revisedDebt(activeDebt(check.debtId).debt())
                val entries = data.debtEntries(debt.id)
                validateDebtDate(debt, entries, LocalDate.parse(check.date))
                if (check.principalMinor < 0 || check.reference.isBlank()) f07Invalid("Enter the creditor balance and a verification reference")
                val principal = entries.lastOrNull { !it.voided }?.resultingPrincipal ?: debt.openingMinor
                val delta = principal - check.principalMinor
                ledger.postDebtVerification(state, debt, check, delta, linkId)
                data.f07Add("checks", row(check, command.requestId).put("sequence", entries.size + 1)
                    .put("operationId", if (delta != 0L) linkId else JSONObject.NULL).put("resultingPrincipal", check.principalMinor))
            }
            is F07Command.SaveGoal -> {
                val goal = command.goal
                goal.extraIncomeId?.let { incomeId ->
                    state.validateScheduledIncomeLink(incomeId, goal.currency, savingPurpose(goal.id))
                }
                data.f07Add("goals", row(goal, command.requestId))
            }
            is F07Command.MoveSaving -> {
                val event = command.event
                val goal = data.f07Row("goals", event.goalId).savingGoal()
                if (state.fundIsArchived(savingPurpose(goal.id)) ||
                    event.destinationGoalId?.let { state.fundIsArchived(savingPurpose(it)) } == true)
                    f07Invalid("Archived funds cannot receive new allocations")
                validateSavingEvent(event, data, dao.accounts())
                val financialState = ledger.snapshot()
                val account = financialState.accounts.first { it.id == event.accountId }
                val fundAccount = financialState.funds.find { it.id == savingPurpose(goal.id) }?.preferredAccountId
                if (account.hiddenFromSummary && event.action == SavingAction.EXTERNAL && fundAccount != account.id)
                    f07Invalid("Vinculá el fondo a esta cuenta oculta antes de aportar.")
                val destination = financialState.accounts.find { it.id == event.destinationAccountId }
                if (destination?.hiddenFromSummary == true && fundAccount != destination.id)
                    f07Invalid("Vinculá el fondo a esta cuenta oculta antes de aportar.")
                if (account.openingDate?.let { LocalDate.parse(event.date) < LocalDate.parse(it) } == true) f07Invalid("Event predates account opening")
                val purpose = savingPurpose(goal.id)
                val savedEvent = row(event, command.requestId).put("ledgerRequestId", linkId)
                    .put("operationId", if (event.action in setOf(SavingAction.TRANSFER, SavingAction.EXTERNAL)) linkId else JSONObject.NULL)
                SavingLots(data).describeMove(savedEvent, account.reserves.find { it.purposeId == purpose }?.minor ?: 0)
                ledger.executeCommitment(savingLedgerCommand(event, goal, data, linkId))
                state = load()
                data = state.commitments()
                data.f07Add("savingEvents", savedEvent)
            }
            is F07Command.SaveProject -> data.f07Add("projects", row(command.project, command.requestId))
            is F07Command.SaveProjectItem -> {
                if (state.fundIsArchived(projectFundId(command.item.projectId))) f07Invalid("Unknown active fund")
                data.f07Add("items", row(command.item, command.requestId))
            }
            is F07Command.LinkProjectPayment -> {
                val item = data.f07Row("items", command.payment.itemId).projectItem()
                if (state.fundIsArchived(projectFundId(item.projectId))) f07Invalid("Unknown active fund")
                data.f07Add("projectPayments", row(command.payment, command.requestId))
            }
            is F07Command.RecordProjectPayment -> {
                val item = data.f07Row("items", command.itemId).projectItem()
                val project = data.f07Row("projects", item.projectId).project()
                if (state.fundIsArchived(projectFundId(project.id))) f07Invalid("Unknown active fund")
                val account = ledger.snapshot().accounts.firstOrNull { it.id == command.accountId }
                if (account == null || account.kind != "CASH" || account.currency != project.currency) f07Invalid("Choose a cash account in the project currency")
                val purpose = project.fundPurpose()
                val funded = account.reserves.find { it.purposeId == purpose }?.minor ?: 0L
                val reservedPart = minOf(command.reserveBalanceMinor ?: funded, command.minor)
                val splits = if (reservedPart > 0) listOf(ExpenseSplit(item.name, reservedPart, purpose)) +
                    listOfNotNull(ExpenseSplit(item.name, command.minor - reservedPart).takeIf { it.minor > 0 }) else emptyList()
                val confirmedUses = command.reserveBalanceMinor?.takeIf { it > 0L }
                    ?.let { listOf(ConfirmedReserveUse(purpose, it)) }.orEmpty()
                ledger.executeCommitment(F05Command.Record(linkId, account.id, "EXPENSE", command.minor,
                    command.date, project.name, item.name, splits = splits, confirmedReserveUses = confirmedUses))
                state = load()
                data = state.commitments()
                val payment = row(ProjectPayment(command.requestId, item.id, linkId), command.requestId)
                command.reserveBalanceMinor?.let { payment.put("reserveBalanceMinor", it) }
                data.f07Add("projectPayments", payment)
            }
            is F07Command.SaveStatement -> data.f07Add("statements", row(command.statement, command.requestId))
            is F07Command.LinkStatementPayment -> data.f07Add("statementPayments",
                JSONObject().put("id", command.requestId).put("statementId", command.statementId).put("operationId", command.operationId))
            is F07Command.LinkCreditEvidence -> data.f07Add("evidence", row(command.evidence, command.requestId))
        }
        state.put("f07", data)
        state.getJSONArray("audit").put(JSONObject().put("requestId", command.requestId)
            .put("action", command.javaClass.simpleName)
            .put("subjectId", when (command) {
                is F07Command.EditLoan -> command.debt.id
                is F07Command.SetDebtCalculatorShare -> command.debtId
                is F07Command.ArchiveDebt -> command.debtId
                else -> command.requestId
            })
            .put("reason", when (command) {
                is F07Command.VerifyBalance -> command.balance.reference
                is F07Command.ArchiveDebt -> command.reason
                is F07Command.VoidDebtPayment -> command.reason
                else -> ""
            }))

        val request = WorkspaceRequestEntity(command.requestId, fingerprint, command.requestId)
        validateCommitmentRestore(state, dao.requests() + request, dao.accounts(), dao.transactions(), dao.postings())
        dao.saveWorkspace(WorkspaceStateEntity("main", state.toString()))
        dao.insertRequest(request)
        // Materialize the read model before commit so an overflow rolls back the whole command.
        snapshot()
        command.requestId
    }

    private fun row(value: Any, request: String) = (canonicalPlanning(value) as JSONObject).put("requestId", request)
}

private fun JSONObject.debtStatuses(): List<DebtStatus> {
    val data = commitments()
    val shares = data.debtCalculatorShares().map { it.debtCalculatorShare() }.associateBy { it.debtId }
    return data.f07Rows("debts").filter { it.isNull("archive") }.map { row ->
        val original = row.debt()
        val entries = data.debtEntries(original.id)
        val status = debtStatus(debtSchedule(original, entries), entries)
        val share = shares[original.id]
        if (share == null) status else status.copy(calculatorShareBasisPoints = share.basisPoints)
    }
}

internal fun validateLoanEdit(previous: Debt, debt: Debt, entries: List<DebtEntry>, accounts: List<AccountEntity>) {
    val paymentSettingsOnly = previous.copy(
        contributionBps = debt.contributionBps, fixedContributionMinor = debt.fixedContributionMinor,
        collectionDay = debt.collectionDay, installmentMinor = debt.installmentMinor,
    ) == debt
    if ((!paymentSettingsOnly && previous.kind != DebtKind.PERSONAL_LOAN) || previous.kind != debt.kind || previous.currency != debt.currency) {
        f07Invalid("Edit an existing loan in its original currency.")
    }
    if (entries.isNotEmpty() && (debt.openingMinor != previous.openingMinor ||
            debt.openingDate != previous.openingDate || debt.estimatedOpeningPrincipal != previous.estimatedOpeningPrincipal)) {
        f07Invalid("The original principal and opening date are locked after debt activity. Use Verify creditor balance to correct the principal.")
    }
    val scheduledPayments = entries.mapNotNull { it.payment?.installmentMonth }
    if (scheduledPayments.isNotEmpty() && (debt.firstDueDate != previous.firstDueDate || debt.intervalMonths != previous.intervalMonths)) {
        f07Invalid("Keep the first installment date and frequency once installments have been recorded.")
    }
    validateDebt(debt, accounts)
    fun Debt.lastInstallmentMonth() = YearMonth.from(LocalDate.parse(firstDueDate))
        .plusMonths((remainingMonths - 1L) * intervalMonths).toString()
    val last = debt.lastInstallmentMonth()
    if (last < previous.lastInstallmentMonth() && scheduledPayments.any { it > last }) {
        f07Invalid("Maturity date must include the installments already recorded.")
    }
}

private fun netProjectPayment(id: String, operations: Map<String, OperationDetail>): Long {
    val entry = operations.getValue(id)
    if (!entry.voided) return entry.amountMinor - entry.refundedMinor
    return f07Sum(operations.values.filter { it.originalId == id && it.type in setOf("EXPENSE", "CREDIT_PURCHASE") }
        .map { netProjectPayment(it.id, operations) })
}

internal fun validateDebt(debt: Debt, accounts: List<AccountEntity>) {
    if (debt.id.isBlank() || debt.name.isBlank()) f07Invalid("Enter the name of the debt.")
    if (debt.group.isBlank()) f07Invalid("Enter the display group.")
    if (debt.openingMinor <= 0) f07Invalid("Opening principal must be positive.")
    if (debt.installmentMinor <= 0) f07Invalid("Installment amount must be positive.")
    if (debt.finalInstallmentMinor?.let { it <= 0 } == true) f07Invalid("Final installment must be positive.")
    validateDebtCalculatorShare(debt.ownShareBasisPoints)
    if (debt.collectionDay != null && debt.collectionDay !in 1..31) f07Invalid("Invalid collection day.")
    if (debt.contributionBps != null && (debt.contributionBps !in 1..10000 || debt.fixedContributionMinor != null) ||
        debt.fixedContributionMinor != null && debt.fixedContributionMinor !in 1..debt.installmentMinor ||
        debt.contribution(debt.installmentMinor) <= 0) f07Invalid("Invalid installment contribution.")
    if (debt.intervalMonths !in 1..12) f07Invalid("Choose a valid payment frequency.")
    if (debt.remainingMonths !in 1..debtInstallmentLimit(debt.intervalMonths)) f07Invalid(DEBT_TERM_LIMIT)
    val charges = debt.installmentChargesMinor ?: 0
    if (charges !in 0L until debt.installmentMinor || debt.finalInstallmentMinor?.let { charges >= it } == true) {
        f07Invalid("Recurring charges must be less than the installment and final installment.")
    }
    val payment = debt.installmentMinor - charges
    val rate = debt.annualRatePercent?.let { normalizedDebtRate(it) ?: f07Invalid(DEBT_RATE_ERROR) }
    val open = debtDate(debt.openingDate, "Choose a valid opening date.")
    val due = debtDate(debt.firstDueDate, "Choose a valid first installment date.")
    if (due < open) f07Invalid("First installment must be on or after the opening date.")
    if (debt.amortization == DebtAmortization.FIXED_MONTHLY) {
        if (debt.intervalMonths != 1) f07Invalid("Fixed-rate amortization requires monthly installments.")
        if (rate == null) f07Invalid("Enter the confirmed annual rate.")
        if ((debt.maturityDate != null || debt.estimateTermFromBalance) &&
            debtMonthInterest(debt.openingMinor, rate) >= BigDecimal.valueOf(payment)) {
            f07Invalid(DEBT_PAYMENT_INTEREST)
        }
    }
    debt.maturityDate?.let { date ->
        if (debt.estimateTermFromBalance || debt.withMaturity(date).remainingMonths != debt.remainingMonths) {
            f07Invalid("Installment count must match the maturity date and payment frequency.")
        }
    }
    if (debt.estimateTermFromBalance) {
        val appliedRate = rate.takeIf { debt.amortization == DebtAmortization.FIXED_MONTHLY }
        if (debtPayoff(debt.openingMinor, payment, appliedRate, debtInstallmentLimit(debt.intervalMonths))?.installments != debt.remainingMonths) {
            f07Invalid(DEBT_TERM_LIMIT)
        }
    }
    debt.suggestedAccountId?.let { id ->
        if (accounts.none { it.id == id && it.currency == debt.currency.name && it.kind == "CASH" }) {
            f07Invalid("Choose a payment account in the debt currency.")
        }
    }
}

internal fun validateDebtCalculatorShare(basisPoints: Int?) {
    if (basisPoints?.let { it !in 0..10000 } == true) f07Invalid("Invalid own contribution percentage.")
}

internal fun validateDebtPayment(payment: DebtPayment, debt: Debt, remaining: Long, accounts: List<AccountEntity>) {
    validateCommitmentAccount(payment.accountId, debt.currency, "CASH", accounts)
    val nominal = payment.installmentMonth?.let(YearMonth::parse)
    val first = YearMonth.from(LocalDate.parse(debt.firstDueDate))
    if (payment.principalMinor !in 0..remaining || payment.interestMinor < 0 || payment.chargesMinor < 0 ||
        payment.totalMinor <= 0 || (remaining == 0L && payment.scheduledExpectedMinor == null) ||
        (payment.extra && payment.principalMinor <= 0) ||
        payment.actualNextInstallmentMinor?.let { !(payment.extra || payment.hasExcess) || it <= 0 } == true ||
        payment.actualRemainingMonths?.let { !(payment.extra || payment.hasExcess) || it !in 1..600 } == true ||
        (nominal != null && (ChronoUnit.MONTHS.between(first, nominal) !in 0..1199 ||
            ChronoUnit.MONTHS.between(first, nominal) % debt.intervalMonths != 0L))) {
        f07Invalid("Enter valid principal, interest and charges for an open term debt")
    }
    val expected = payment.scheduledExpectedMinor
    if ((expected != null && (nominal == null || expected <= 0)) ||
        ((expected != null && payment.totalMinor < expected) != (payment.installmentShortfall != null))) {
        f07Invalid("Choose how to handle the installment shortfall")
    }
}

internal fun validateDebtDate(debt: Debt, entries: List<DebtEntry>, date: LocalDate) {
    if (date < LocalDate.parse(debt.openingDate) || entries.lastOrNull()?.date?.let { date < it } == true)
        f07Invalid("Enter debt events in date order, starting at opening")
}

internal fun validateCommitmentAccount(id: String, currency: Currency, kind: String, accounts: List<AccountEntity>) {
    if (accounts.none { it.id == id && it.currency == currency.name && it.kind == kind })
        f07Invalid("Unknown or incompatible commitment account")
}

internal fun validateSavingEvent(event: SavingEvent, data: JSONObject, accounts: List<AccountEntity>) {
    val goal = data.f07Row("goals", event.goalId).savingGoal()
    validateCommitmentAccount(event.accountId, goal.currency, "CASH", accounts)
    LocalDate.parse(event.date)
    if (event.minor <= 0) f07Invalid("Saving amount must be positive")
    fun noDestination() = event.destinationAccountId == null && event.destinationGoalId == null
    val valid = when (event.action) {
        SavingAction.CONTRIBUTE, SavingAction.WITHDRAW -> noDestination() && event.recipient == null
        SavingAction.REALLOCATE -> event.destinationAccountId == null && event.recipient == null &&
            event.destinationGoalId?.let { it != goal.id && data.f07Row("goals", it).savingGoal().currency == goal.currency } == true
        SavingAction.TRANSFER -> event.destinationGoalId == null && event.recipient == null &&
            event.destinationAccountId?.let { id ->
                validateCommitmentAccount(id, goal.currency, "CASH", accounts)
                id != event.accountId
            } == true
        SavingAction.EXTERNAL -> noDestination() && !event.recipient.isNullOrBlank()
    }
    if (!valid) f07Invalid("Invalid savings destination")
}







