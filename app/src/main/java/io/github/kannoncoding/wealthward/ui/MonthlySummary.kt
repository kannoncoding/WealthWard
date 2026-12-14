package io.github.kannoncoding.wealthward.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import io.github.kannoncoding.wealthward.R
import java.time.temporal.ChronoUnit
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth


internal data class Due(
    val id: String,
    val name: String,
    val date: LocalDate?,
    val amount: Money,
    val account: String?,
    val occurrence: PlannedOccurrence? = null,
)

internal data class PendingItem(val name: String, val date: LocalDate?, val amount: BigDecimal)

internal fun cardPendingItems(due: Due, operations: List<OperationDetail>): List<PendingItem> {
    val debt = BigDecimal.valueOf(due.amount.minor, 2)
    val lastPayment = operations.indexOfLast { it.destinationId == due.account && it.fullCardPayment && !it.voided }
    val items = operations.drop(lastPayment + 1).mapNotNull { op ->
        if (op.accountId != due.account || op.type != "CREDIT_PURCHASE" || op.voided || op.previouslyDeducted) return@mapNotNull null
        val pending = purchaseRemainder(op)
        if (pending.signum() <= 0) null else PendingItem(op.historyTitle(), LocalDate.parse(op.date), pending)
    }
    // Unallocated credits can make the actual balance smaller than outstanding purchases.
    val difference = debt - items.sumOf { it.amount }
    return when {
        items.isEmpty() || difference.signum() < 0 ->
            listOf(PendingItem(localized("Saldo pendiente de tarjeta"), due.date, debt))
        difference.signum() == 0 -> items
        else -> items + PendingItem(localized("Otros cargos y saldos pendientes"), null, difference)
    }
}

internal fun Due.paymentRoute(): Pair<String, String>? =
    occurrence?.let {
        if (it.templateId.startsWith("term-debt:"))
            "f07installment" to (it.nominalMonth + "/" + it.templateId.removePrefix("term-debt:"))
        else "f06pay" to it.id
    } ?: account?.takeIf { id.startsWith("card:") }?.let { CARD_PAYMENT_OPTIONS to it }

@Composable
internal fun MonthlySummary(
    month: String,
    today: LocalDate,
    ledger: F05Snapshot,
    plan: F06Snapshot,
    commitments: F07Snapshot,
    projection: ProjectionResult?,
    showAllPayments: Boolean = false,
    ready: Boolean = true,
    detail: String = "",
    drafts: Drafts? = null,
    busy: Boolean = false,
    submitPlan: (F06Command) -> Unit = {},
    onError: (String) -> Unit = {},
    back: () -> Unit = {},
    open: (String, String) -> Unit,
) {
    val palette = LocalPalette.current
    val accounts = ledger.accounts.filter { !it.archived && !it.hiddenFromSummary }.associateBy { it.id }
    val cash = accounts.values.filter { it.kind == "CASH" }
    val end = YearMonth.parse(month).atEndOfMonth()
    // Prefer the debt schedule, including paid rows, over overlapping planning/projection copies.
    val scheduled = (commitments.installments + plan.occurrences).distinctBy { it.id }
    val occurrences = scheduled.filter { it.nature != PlanNature.INCOME && it.paymentPendingMinor > 0 }
    val pending = occurrences.map {
        Due(it.id, it.name, LocalDate.parse(it.dueDate), Money(it.paymentPendingMinor, it.currency), it.suggestedAccountId, it)
    }
    val ids = scheduled.map { it.id }.toSet()
    val lines = projection?.input?.lines.orEmpty()
    val other = lines.filter {
        it.component == ProjectionComponent.OBLIGATION && it.id !in ids && it.amount != null
    }.map { line ->
        val statement = commitments.statements.find { "statement:${it.statement.id}" == line.id }
        Due(line.id, line.title, line.date, checkNotNull(line.amount), line.accountId ?: statement?.statement?.accountId)
    }
    val personalTemplates = plan.templates.filter { it.effectiveMonth <= month }.groupBy { it.id }.values
        .map { it.maxWith(compareBy<RecurringTemplate> { it.effectiveMonth }.thenBy { it.version }) }
        .filter { it.group.isPersonalGroup() }.map { it.id }.toSet()
    // Statements and purchases supply due dates, but the ledger balance is the
    // current debt, including opening balances and amounts without a statement.
    val hiddenCardIds = ledger.accounts.filter { it.hiddenFromSummary && it.kind == "LIABILITY" }.map { it.id }.toSet()
    val statementDueByAccount = commitments.statements.filter { it.pendingMinor > 0L }
        .groupBy { it.statement.accountId }
        .mapValues { (_, statements) -> statements.minOf { LocalDate.parse(it.statement.dueDate) } }
    val cardPayments = accounts.values.filter { it.kind == "LIABILITY" && it.balanceMinor < 0 }.map {
        Due("card:${it.id}", it.name, statementDueByAccount[it.id], Money(Math.negateExact(it.balanceMinor), it.currency), it.id)
    }
    val visiblePending = pending.filter { it.account !in hiddenCardIds }
    val thisMonth = visiblePending.filter { it.date!! <= end } +
        other.filter { it.account !in hiddenCardIds && !it.id.startsWith("credit:") && !it.id.startsWith("statement:") } + cardPayments
    if (showAllPayments) {
        Panel {
            Text(YearMonth.parse(month).format(DateTimeFormatter.ofPattern("MMMM uuuu", AppLanguage.current.locale))
                .replaceFirstChar { it.titlecase() }, style = MaterialTheme.typography.titleLarge)
            if (thisMonth.isEmpty()) Text(localized("No hay pagos pendientes para este mes."))
            thisMonth.sortedWith(compareBy<Due> { it.date == null }.thenBy { it.date }.thenBy { it.name })
                .forEachIndexed { index, due ->
                    if (index > 0) GoldClasp()
                    UpcomingPaymentRow(due, month, today, onClick = due.paymentRoute()?.let { (route, argument) -> { open(route, argument) } })
                }
        }
        return
    }
    val currencies = Currency.entries
    fun Money.value() = BigDecimal.valueOf(minor, 2)
    fun List<Due>.amount(currency: Currency) = filter { it.amount.currency == currency }.sumOf { it.amount.value() }
    fun lineSum(component: ProjectionComponent, currency: Currency) =
        lines.filter { it.component == component }.mapNotNull { it.amount }.filter { it.currency == currency }.sumOf { it.value() }

    val protectedItems = if (projection == null) {
        cash.flatMap { account ->
            account.reserves.filter { it.minor != 0L }.map { reserve ->
                SummaryBreakdownItem(reserve.name, Money(reserve.minor, account.currency))
            }
        }
    } else {
        lines.mapNotNull { line ->
            val amount = line.amount ?: return@mapNotNull null
            if (line.component != ProjectionComponent.PROTECTED) return@mapNotNull null
            val reserve = accounts[line.accountId]?.reserves?.find { line.id == "reserve:${it.accountId}:${it.purposeId}" }
            SummaryBreakdownItem(reserve?.name ?: line.title, amount)
        }
    }
    val obligationItems = thisMonth.map { SummaryBreakdownItem(it.name, it.amount) }
    val savingsItems = lines.mapNotNull { line ->
        if (line.component != ProjectionComponent.SAVING) return@mapNotNull null
        line.amount?.takeIf { it.minor != 0L }?.let { SummaryBreakdownItem(line.title, it) }
    }
    val protectedByCurrency = protectedItems.groupBy { it.amount.currency }
    val obligationsByCurrency = obligationItems.groupBy { it.amount.currency }
    val savingsByCurrency = savingsItems.groupBy { it.amount.currency }
    fun Map<Currency, List<SummaryBreakdownItem>>.totals() = currencies.associateWith { currency ->
        get(currency).orEmpty().sumOf { it.amount.value() }
    }

    val remainingToPay = obligationsByCurrency.totals()
    val accountBalances = currencies.associateWith { currency ->
        cash.filter { it.currency == currency }.sumOf { BigDecimal.valueOf(it.balanceMinor, 2) }
    }
    val reserved = protectedByCurrency.totals()
    val projectedSavings = savingsByCurrency.totals()
    val variable = currencies.associateWith { lineSum(ProjectionComponent.VARIABLE, it) }
    val currentRemaining = currencies.associateWith { currency ->
        accountBalances.getValue(currency) - reserved.getValue(currency) -
            remainingToPay.getValue(currency) - projectedSavings.getValue(currency) - variable.getValue(currency)
    }
    val period = plan.plans.filter { it.month == month }.maxByOrNull { it.version }
    val target = period?.takeIf { it.targetMinor > 0 }
    val activeSavings = commitments.savings.filter { status ->
        ledger.funds.none { it.id == "saving-goal:${status.goal.id}" && it.archived }
    }
    val overdue = thisMonth.filter { it.date?.isBefore(today) == true }
    val dueToday = thisMonth.filter { it.date == today }
    val hasPaidThisMonth = plan.occurrences.any {
        it.nature != PlanNature.INCOME && it.suggestedAccountId !in hiddenCardIds &&
            it.nominalMonth == month && it.paidMinor > 0L
    }
    val hasObligations = thisMonth.isNotEmpty() || hasPaidThisMonth
    if (detail in summaryDetailScreens) {
        if (!ready) return
        SummaryDetails(detail, month, today, ledger, thisMonth, overdue, dueToday, activeSavings,
            currencies.associateWith { currency ->
                SummaryBalance(
                    accountBalances.getValue(currency), reserved.getValue(currency), remainingToPay.getValue(currency),
                    projectedSavings.getValue(currency), variable.getValue(currency),
                    currentRemaining.getValue(currency).takeIf { projection != null },
                    protectedByCurrency[currency].orEmpty(), obligationsByCurrency[currency].orEmpty(),
                    savingsByCurrency[currency].orEmpty(),
                )
            },
            period, target, drafts, busy, submitPlan, onError, back, open)
        return
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(localized("Resumen"), style = MaterialTheme.typography.headlineLarge, fontSize = 25.sp, lineHeight = 31.sp)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            BrandLockup()
        }
    }
    if (!ready) return
    val firstAccount = ledger.accounts.none { !it.archived }
    if (firstAccount) {
        Panel {
            Text(localized("Empezá por tu primera cuenta"), style = MaterialTheme.typography.titleLarge)
            Text(localized("Agregá una cuenta para ver tus saldos y movimientos."), style = MaterialTheme.typography.bodyMedium)
            SummaryAction(localized("Crear primera cuenta")) { open("account", "summary-first-account") }
        }
    }
    val preview = thisMonth.filterNot {
        it.occurrence?.let { item -> item.group.isPersonalGroup() || item.templateId in personalTemplates } == true
    }.sortedWith(compareBy<Due> { it.date == null }.thenBy { it.date }.thenBy { it.name }).take(3)
    if (!firstAccount) {
        BalanceCard(localized("Saldo Libre"), currentRemaining, available = true, ready = projection != null,
            onClick = { open("summaryBreakdown", "") })
        commitments.debts.filter { it.principalMinor > 0 && it.projectedRemainingMonths == 0 }.forEach {
            Text(localized("{0} tiene saldo sin cuotas pendientes. Revisá el calendario de la deuda.", it.debt.name),
                color = MaterialTheme.colorScheme.error)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(localized("Saldo en cuentas"), style = MaterialTheme.typography.titleLarge, fontSize = 18.sp)
            accountBalances.forEach { (currency, amount) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(localized("Total {0}", currency), style = MaterialTheme.typography.bodyMedium)
                    Text(compactAmount(amount, currency, accountBalance = true), style = MaterialTheme.typography.titleSmall,
                        color = palette.balanceColor(amount.signum()))
                }
            }
            val expanded = remember(month) { mutableStateOf(false) }
            if (accounts.isNotEmpty()) {
                TextButton(onClick = { expanded.value = !expanded.value }, modifier = Modifier.fillMaxWidth()) {
                    Text(localized(if (expanded.value) "Ocultar desglose" else "Ver desglose"), color = palette.insetAccent)
                }
            }
            if (expanded.value) {
                GoldClasp()
                accounts.values.forEachIndexed { index, account ->
                    SummaryAmountRow(account.name, BigDecimal.valueOf(account.balanceMinor, 2), account.currency,
                        onClick = { open("canonicalAccountDetail", account.id) })
                    if (index < accounts.size - 1) HorizontalDivider(color = palette.divider)
                }
            }
        }
    }
    if (!firstAccount || hasObligations) {
        UpcomingClasps()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = localized("Ver todos")) { open("upcoming", "") },
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(localized("Próximamente"), style = MaterialTheme.typography.titleLarge,
                fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f, fill = false))
            Icon(painterResource(R.drawable.ic_calculator_next), contentDescription = null,
                modifier = Modifier.size(18.dp), tint = palette.insetAccent)
        }
        if (preview.isEmpty()) Text(localized("Sin pagos pendientes"), style = MaterialTheme.typography.bodyMedium)
        preview.forEachIndexed { index, due ->
            if (index > 0) HorizontalDivider(color = palette.divider)
            UpcomingPaymentRow(due, month, today, onClick = due.paymentRoute()?.let { (route, argument) -> { open(route, argument) } })
        }
        UpcomingClasps()
        val savingsMet = projection?.input?.comparison?.plannedSaving
            ?.takeIf { goals -> goals.any { it.minor > 0L } }
            ?.let { lines.none { it.component == ProjectionComponent.SAVING && (it.amount?.minor ?: 0L) > 0L } }
        val targetMet = target?.takeIf { projection != null }?.let {
            currentRemaining.getValue(it.targetCurrency) >= BigDecimal.valueOf(it.targetMinor, 2)
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            SummaryIndicatorRow(localized("Pagos al Día"), localized(when {
                overdue.isNotEmpty() -> "Vencido"
                dueToday.isNotEmpty() -> "Vence hoy"
                hasObligations -> "Al día"
                else -> "No hay pagos registrados"
            }), state = if (hasObligations) overdue.isEmpty() else null,
                dueToday = overdue.isEmpty() && dueToday.isNotEmpty()) { open("summaryPayments", "") }
            SummaryIndicatorRow(localized("Ahorros"), state = savingsMet) { open("summarySavings", "") }
            SummaryIndicatorRow(localized("Meta Sobrante"), target?.let {
                localized("Meta {0}", compactAmount(BigDecimal.valueOf(it.targetMinor, 2), it.targetCurrency))
            } ?: localized("Sin definir"), state = targetMet) { open("summaryTarget", "") }
        }
        GoldClasp()
    }
    if (!firstAccount) {
        val paymentDialog = remember(month) { mutableStateOf(false) }
        val groups = thisMonth.groupBy { it.account?.takeIf(accounts::containsKey) to it.amount.currency }
        BalanceCard(localized("Restante por pagar"), remainingToPay, ready = projection != null,
            onClick = if (projection == null) null else ({ paymentDialog.value = true })) {
            if (projection != null && groups.isNotEmpty()) {
                HorizontalDivider(color = palette.cardInk.copy(alpha = .28f))
                groups.forEach { (key, payments) ->
                    val (id, currency) = key
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(accounts[id]?.name ?: localized("Sin cuenta asignada"), Modifier.weight(1f),
                            color = palette.cardInk, style = MaterialTheme.typography.bodySmall)
                        Text(compactAmount(payments.amount(currency), currency), color = palette.cardInk,
                            style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        if (paymentDialog.value && projection != null) {
            AlertDialog(
                onDismissRequest = { paymentDialog.value = false },
                containerColor = palette.panel,
                title = { Text(localized("Restante por pagar"), color = palette.ink) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (thisMonth.isEmpty()) Text(localized("Sin pagos pendientes"), color = palette.ink)
                        groups.entries.forEachIndexed { index, (key, payments) ->
                            val (id, currency) = key
                            if (index > 0) HorizontalDivider(color = palette.divider)
                            SummaryRow(accounts[id]?.name ?: localized("Sin cuenta asignada"),
                                compactAmount(payments.amount(currency), currency), palette.ink)
                            payments.sortedBy { it.date }.forEach { due ->
                                val items = if (due.id == "card:$id") cardPendingItems(due, ledger.operations)
                                    else listOf(PendingItem(due.name, due.date, due.amount.value()))
                                items.forEach { item ->
                                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Column(Modifier.weight(1f)) {
                                            Text(item.name, color = palette.ink, style = MaterialTheme.typography.bodyMedium)
                                            item.date?.let { Text(ledgerDate(it), color = palette.muted,
                                                style = MaterialTheme.typography.bodySmall) }
                                        }
                                        Text(compactAmount(item.amount, currency), color = palette.ink,
                                            style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                        GoldClasp()
                        remainingToPay.forEach { (currency, amount) ->
                            SummaryAmountRow(localized("Total {0}", currency), amount, currency)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { paymentDialog.value = false }) {
                        Text(localized("Cerrar"), color = palette.insetAccent)
                    }
                },
            )
        }
    }
}

@Composable
private fun SummaryIndicatorRow(label: String, value: String? = null, state: Boolean?, dueToday: Boolean = false, open: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = open),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(2f), style = MaterialTheme.typography.labelLarge)
        Row(
            Modifier.weight(3f),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state != null) {
                val color = when {
                    dueToday -> palette.orange.text
                    state -> if (palette.isDark) positiveDark else positiveLight
                    else -> palette.balanceColor(-1)
                }
                val glyph = when {
                    dueToday -> "!"
                    state -> "✓"
                    else -> "×"
                }
                val status = if (dueToday && value != null) value else localized(if (state) "Objetivo cumplido" else "Objetivo pendiente")
                Box(
                    Modifier.size(36.dp).border(1.dp, color, CircleShape)
                        .clearAndSetSemantics { contentDescription = status },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(glyph, color = color, style = MaterialTheme.typography.bodyMedium, fontSize = 22.sp, lineHeight = 26.sp)
                }
            }
            if (value != null || state == null) {
                Text(value ?: localized("Sin definir"), Modifier.weight(1f, fill = false), color = palette.insetAccent,
                    textAlign = TextAlign.End, style = MaterialTheme.typography.labelLarge)
            }
            if (value != null) Text("›", color = palette.insetAccent, fontSize = 20.sp)
        }
    }
}

@Composable
private fun UpcomingClasps() {
    val ornament = LocalPalette.current.ornament
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        val gold = ornament
        val gutter = 8.dp.toPx()
        val available = size.width - gutter * 2
        val outer = available / 3.38f
        val middle = available - 2 * outer
        val y = center.y
        var start = 0f
        for ((index, width) in listOf(outer, middle, outer).withIndex()) {
            val x = start + width / 2
            val radius = (if (index == 1) 4.5.dp else 2.5.dp).toPx()
            val gap = radius + 5.dp.toPx()
            drawLine(gold, Offset(start, y), Offset(x - gap, y), strokeWidth = 1.dp.toPx())
            drawLine(gold, Offset(x + gap, y), Offset(start + width, y), strokeWidth = 1.dp.toPx())
            drawPath(Path().apply {
                moveTo(x, y - radius)
                lineTo(x + radius, y)
                lineTo(x, y + radius)
                lineTo(x - radius, y)
                close()
            }, gold, style = Stroke(width = 1.dp.toPx()))
            start += width + gutter
        }
    }
}

@Composable
internal fun GoldClasp(double: Boolean = false) {
    val ornament = LocalPalette.current.ornament
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(16.dp)) {
        val gold = ornament
        val x = center.x
        val r = 3.dp.toPx()
        val gap = 9.dp.toPx()
        val width = 1.dp.toPx()
        for (y in if (double) listOf(center.y - 4.dp.toPx(), center.y + 4.dp.toPx()) else listOf(center.y)) {
            drawLine(gold.copy(alpha = .65f), Offset(0f, y), Offset(x - gap, y), width, StrokeCap.Round)
            drawLine(gold.copy(alpha = .65f), Offset(x + gap, y), Offset(size.width, y), width, StrokeCap.Round)
            drawPath(Path().apply {
                moveTo(x, y - r)
                lineTo(x + r, y)
                lineTo(x, y + r)
                lineTo(x - r, y)
                close()
            }, gold)
        }
    }
}

@Composable
private fun BalanceCard(
    title: String, amounts: Map<Currency, BigDecimal>, available: Boolean = false, ready: Boolean,
    onClick: (() -> Unit)? = null, detail: @Composable ColumnScope.() -> Unit = {},
) {
    val p = LocalPalette.current
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.card)
        .then(click).padding(horizontal = 16.dp, vertical = if (available) 14.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (available) 5.dp else 2.dp)) {
        val uiSize = LocalUiSize.current
        val titleSize = if (!available) 16f else if (uiSize == UiSize.LARGE) 42f / uiSize.fontScale else 32f
        val titleLineHeight = if (!available) 20f else if (uiSize == UiSize.LARGE) 56f / uiSize.fontScale else 43f
        Text(title, color = p.cardInk, style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (available) FontWeight.Bold else FontWeight.Normal,
            fontFamily = if (available) summaryHeadlineFamily else MaterialTheme.typography.bodyMedium.fontFamily,
            fontSize = titleSize.sp,
            lineHeight = titleLineHeight.sp)
        if (available) Text(localized("saldo libre después de gastos recurrentes, ahorros y deudas") + "  ›", color = p.cardInk.copy(alpha = .82f),
            fontStyle = FontStyle.Italic, fontSize = 13.sp, style = MaterialTheme.typography.bodySmall)
        if (!ready) Text("—", color = p.cardInk, style = MaterialTheme.typography.headlineSmall)
        else amounts.entries.sortedBy { it.key.name }.forEachIndexed { index, (currency, amount) ->
            val color = when {
                !available || amount.signum() == 0 -> p.cardInk
                amount.signum() < 0 -> p.cardNegative
                else -> p.cardPositive
            }
            val size = if (available && index == 0) 30 else 24
            Text(compactAmount(amount, currency, accountBalance = available), color = color, style = MaterialTheme.typography.headlineSmall,
                fontSize = size.sp, lineHeight = (size + 3).sp)
        }
        detail()
    }
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val summaryHeadlineFamily = FontFamily(
    Font(R.font.playfair_display_variable, weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Bold.weight))),
)

@Composable
private fun SummaryAction(label: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(11.dp * LocalUiSize.current.spacingScale)
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
        .background(palette.insetButtonFill)
        .border(1.dp, palette.actionOutline, shape).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 13.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun UpcomingPaymentRow(due: Due, month: String, today: LocalDate, onClick: (() -> Unit)? = null) {
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(Modifier.fillMaxWidth().heightIn(min = if (onClick == null) 40.dp else 48.dp)
        .then(click).padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(due.name, style = MaterialTheme.typography.titleMedium)
                due.occurrence?.nominalMonth?.let { origin ->
                    val originMonth = YearMonth.parse(origin)
                    val currentMonth = YearMonth.parse(month)
                    val monthFormat = DateTimeFormatter.ofPattern(if (originMonth.year == currentMonth.year) "MMMM" else "MMMM uuuu", AppLanguage.current.locale)
                    if (originMonth < currentMonth) PaymentMonthTag(localized("Pendiente"), overdue = true)
                    PaymentMonthTag(originMonth.format(monthFormat).replaceFirstChar { it.titlecase() })
                }
            }
            Text(due.date?.let(::ledgerDate) ?: localized("Sin fecha de pago"), style = MaterialTheme.typography.bodySmall)
            due.date?.let { date ->
                val days = ChronoUnit.DAYS.between(date, today)
                val status = when {
                    days > 1 -> localized("Venció hace {0} días", days)
                    days == 1L -> localized("Venció ayer")
                    days == 0L -> localized("Vence hoy")
                    else -> null
                }
                if (status != null) Text(status, style = MaterialTheme.typography.labelSmall,
                    color = if (days > 0) LocalPalette.current.red.text else LocalPalette.current.orange.text)
            }
        }
        Text(compactAmount(BigDecimal.valueOf(due.amount.minor, 2), due.amount.currency), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PaymentMonthTag(label: String, overdue: Boolean = false) {
    val palette = LocalPalette.current
    Text(label, modifier = Modifier.panelShape(if (overdue) palette.red.background else palette.panel, radius = 6)
        .padding(horizontal = 6.dp, vertical = 2.dp),
        color = if (overdue) palette.red.text else palette.ink, style = MaterialTheme.typography.labelSmall)
}

private fun String.isPersonalGroup() = trim().equals("Personal", ignoreCase = true)
