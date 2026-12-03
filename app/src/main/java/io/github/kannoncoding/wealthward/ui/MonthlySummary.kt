package io.github.kannoncoding.wealthward.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import java.time.temporal.ChronoUnit
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth


private data class Due(
    val id: String,
    val name: String,
    val date: LocalDate?,
    val amount: Money,
    val account: String?,
    val occurrence: PlannedOccurrence? = null,
)

private fun Due.paymentRoute(): Pair<String, String>? =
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
    open: (String, String) -> Unit,
) {
    val palette = LocalPalette.current
    val accounts = ledger.accounts.filter { !it.archived && !it.hiddenFromSummary }.associateBy { it.id }
    val cash = accounts.values.filter { it.kind == "CASH" }
    val end = YearMonth.parse(month).atEndOfMonth()
    val occurrences = plan.occurrences.filter { it.nature != PlanNature.INCOME && it.paymentPendingMinor > 0 }
    val pending = occurrences.map {
        Due(it.id, it.name, LocalDate.parse(it.dueDate), Money(it.paymentPendingMinor, it.currency), it.suggestedAccountId, it)
    }
    val ids = plan.occurrences.map { it.id }.toSet()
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

    val remainingToPay = currencies.associateWith { thisMonth.amount(it) }
    val accountBalances = currencies.associateWith { currency ->
        cash.filter { it.currency == currency }.sumOf { BigDecimal.valueOf(it.balanceMinor, 2) }
    }
    val currentRemaining = currencies.associateWith { currency ->
        accountBalances.getValue(currency) -
            (if (projection != null) lineSum(ProjectionComponent.PROTECTED, currency)
             else cash.filter { it.currency == currency }.sumOf { BigDecimal.valueOf(it.reservedMinor, 2) }) -
            remainingToPay.getValue(currency) - lineSum(ProjectionComponent.SAVING, currency) -
            lineSum(ProjectionComponent.VARIABLE, currency)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BrandLockup()
        Text(localized("Resumen"), style = MaterialTheme.typography.headlineLarge, fontSize = 25.sp, lineHeight = 31.sp)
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
        BalanceCard(localized("Saldo total"), currentRemaining, available = true, ready = projection != null)
        Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(localized("Saldo en cuentas"), style = MaterialTheme.typography.titleLarge, fontSize = 18.sp)
            accountBalances.forEach { (currency, amount) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(localized("Total {0}", currency), style = MaterialTheme.typography.bodyMedium)
                    Text(ledgerAmount(amount, currency, accountBalance = true), style = MaterialTheme.typography.titleSmall,
                        color = palette.balanceColor(amount.signum()))
                }
            }
            if (accounts.isNotEmpty()) GoldClasp()
            accounts.values.forEachIndexed { index, account ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(account.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(ledgerAmount(BigDecimal.valueOf(account.balanceMinor, 2), account.currency, accountBalance = true),
                        color = palette.balanceColor(account.balanceMinor.compareTo(0L)),
                        style = MaterialTheme.typography.titleSmall)
                }
                if (index < accounts.size - 1) HorizontalDivider(color = palette.divider)
            }
        }
    }
    if (!firstAccount || thisMonth.isNotEmpty()) {
        GoldClasp()
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button) { open("upcoming", "") }.padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(localized("Próximamente"), style = MaterialTheme.typography.titleLarge, fontSize = 27.sp, lineHeight = 33.sp,
                modifier = Modifier.weight(1f))
            Text(localized("Ver todos"), color = palette.accent, style = MaterialTheme.typography.labelMedium)
        }
        if (preview.isEmpty() && thisMonth.isEmpty()) Text(localized("Sin pagos pendientes"))
        preview.forEachIndexed { index, due ->
            if (index > 0) GoldClasp()
            UpcomingPaymentRow(due, month, today, onClick = due.paymentRoute()?.let { (route, argument) -> { open(route, argument) } })
        }
        GoldClasp()
    }
    if (!firstAccount) {
        BalanceCard(localized("Restante por pagar"), remainingToPay, ready = projection != null) {
            if (thisMonth.isNotEmpty()) {
                HorizontalDivider(color = palette.cardInk.copy(alpha = .28f))
                thisMonth.groupBy { it.account?.takeIf(accounts::containsKey) }.forEach { (id, payments) ->
                    val label = accounts[id]?.name ?: localized("Sin cuenta asignada")
                    for (currency in payments.map { it.amount.currency }.distinct().sortedBy { it.name }) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(label, modifier = Modifier.weight(1f), color = palette.cardInk,
                                style = MaterialTheme.typography.bodySmall)
                            Text(ledgerAmount(payments.amount(currency), currency), color = palette.cardInk,
                                style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        }
    }
    val target = plan.plans.filter { it.month == month }.maxByOrNull { it.version }
        ?.takeIf { it.targetMinor > 0 }
    val overdueCount = thisMonth.count { it.date?.isBefore(today) == true }
    val dueTodayCount = thisMonth.count { it.date == today }
    val hasOverdue = overdueCount > 0
    val hasPaidThisMonth = plan.occurrences.any {
        it.nature != PlanNature.INCOME && it.suggestedAccountId !in hiddenCardIds &&
            it.nominalMonth == month && it.paidMinor > 0L
    }
    val hasObligations = thisMonth.isNotEmpty() || hasPaidThisMonth
    val savingsMet = projection?.input?.comparison?.plannedSaving
        ?.takeIf { goals -> goals.any { it.minor > 0L } }
        ?.let { lines.none { it.component == ProjectionComponent.SAVING && (it.amount?.minor ?: 0L) > 0L } }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp * LocalUiSize.current.spacingScale),
        horizontalArrangement = Arrangement.SpaceEvenly) {
        FinancialIndicator(localized("Pagos al Día"), if (!hasObligations) null else !hasOverdue, Modifier.weight(1f),
            dueToday = !hasOverdue && dueTodayCount > 0,
            statusOverride = when (overdueCount) {
                0 -> when (dueTodayCount) { 0 -> null; 1 -> localized("1 pago vence hoy"); else -> localized("{0} pagos vencen hoy", dueTodayCount) }
                1 -> localized("1 pago vencido")
                else -> localized("{0} pagos vencidos", overdueCount)
            })
        FinancialIndicator(localized("Meta Sobrante"),
            if (projection == null || target == null) null else
                currentRemaining[target.targetCurrency]?.let { it >= BigDecimal.valueOf(target.targetMinor, 2) },
            Modifier.weight(1f))
        FinancialIndicator(localized("Ahorros"), savingsMet, Modifier.weight(1f))
    }
}

@Composable
private fun FinancialIndicator(label: String, state: Boolean?, modifier: Modifier = Modifier, statusOverride: String? = null, dueToday: Boolean = false) {
    val palette = LocalPalette.current
    val color = if (dueToday) palette.orange.text else when (state) {
        true -> if (palette.ink.luminance() > .5f) Color(0xFF8BE0A5) else Color(0xFF246940)
        false -> palette.balanceColor(-1)
        null -> palette.ink
    }
    val status = statusOverride ?: localized(when (state) {
        true -> "Objetivo cumplido"
        false -> "Objetivo pendiente"
        null -> "Sin datos suficientes"
    })
    Column(modifier.padding(horizontal = 3.dp).clearAndSetSemantics { contentDescription = "$label · $status" },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(36.dp).border(1.dp, color, CircleShape), contentAlignment = Alignment.Center) {
            Text(if (dueToday) "!" else when (state) { true -> "✓"; false -> "×"; null -> "–" }, color = color, fontSize = 22.sp)
        }
        Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
        if (statusOverride != null) Text(statusOverride, color = color, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun GoldClasp(double: Boolean = false) {
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(16.dp)) {
        val gold = Color(0xFFAF8A49)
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
private fun BalanceCard(title: String, amounts: Map<Currency, BigDecimal>, available: Boolean = false, ready: Boolean, detail: @Composable ColumnScope.() -> Unit = {}) {
    val p = LocalPalette.current
    Panel(color = p.card) {
        Text(title, color = p.cardInk, style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (available) FontWeight.Bold else FontWeight.Normal,
            fontSize = if (available) 32.sp else MaterialTheme.typography.bodyMedium.fontSize,
            lineHeight = if (available) 38.sp else MaterialTheme.typography.bodyMedium.lineHeight)
        if (available) Text(localized("* sobrante después de pagos"), color = p.cardInk,
            fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodySmall)
        if (!ready) Text("—", color = p.cardInk, style = MaterialTheme.typography.headlineSmall)
        else amounts.entries.sortedBy { it.key.name }.forEachIndexed { index, (currency, amount) ->
            val color = when {
                !available || amount.signum() == 0 -> p.cardInk
                amount.signum() < 0 -> p.cardNegative
                else -> p.cardPositive
            }
            val size = if (available && index == 0) 30 else 24
            Text(ledgerAmount(amount, currency), color = color, style = MaterialTheme.typography.headlineSmall,
                fontSize = size.sp, lineHeight = (size + 3).sp)
        }
        detail()
    }
}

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
private fun UpcomingPaymentRow(due: Due, month: String, today: LocalDate, onClick: (() -> Unit)? = null) {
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
        Text(ledgerAmount(BigDecimal.valueOf(due.amount.minor, 2), due.amount.currency), fontWeight = FontWeight.SemiBold)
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
