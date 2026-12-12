package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.data.savingPurpose
import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal
import java.time.LocalDate

internal val summaryDetailScreens = setOf(
    "summaryBreakdown", "summaryPayments", "summarySavings", "summaryTarget", "summaryTargetEdit", "summaryGoals",
)

internal fun summaryDetailTitle(route: String): String = when (route) {
    "summaryBreakdown" -> localized("Desglose del sobrante")
    "summaryPayments" -> localized("Pagos al Día")
    "summarySavings" -> localized("Ahorros")
    "summaryTarget" -> localized("Meta Sobrante")
    "summaryTargetEdit" -> localized("Configurar meta sobrante")
    "summaryGoals" -> localized("Ahorros y Metas")
    else -> localized("Resumen")
}

internal data class SummaryBalance(
    val accounts: BigDecimal, val protected: BigDecimal, val obligations: BigDecimal,
    val savings: BigDecimal, val variable: BigDecimal, val remaining: BigDecimal?,
    val protectedItems: List<SummaryBreakdownItem>, val obligationItems: List<SummaryBreakdownItem>,
    val savingsItems: List<SummaryBreakdownItem>,
)

internal data class SummaryBreakdownItem(val name: String, val amount: Money)

@Composable
internal fun SummaryDetails(
    route: String, month: String, today: LocalDate, ledger: F05Snapshot,
    payments: List<Due>, overdue: List<Due>, dueToday: List<Due>, savings: List<SavingStatus>,
    balances: Map<Currency, SummaryBalance>, period: PeriodPlan?, target: PeriodPlan?,
    drafts: Drafts?, busy: Boolean, submitPlan: (F06Command) -> Unit, onError: (String) -> Unit,
    back: () -> Unit, open: (String, String) -> Unit,
) {
    val palette = LocalPalette.current
    val returnLabel = localized("Volver a Resumen")
    val goalsLabel = localized("Abrir Ahorros y Metas")
    when (route) {
        "summaryBreakdown" -> {
            Text(localized("Saldo en cuentas menos ahorros apartados y obligaciones pendientes."),
                style = MaterialTheme.typography.bodyMedium)
            balances.entries.forEachIndexed { index, (currency, balance) ->
                if (index > 0) HorizontalDivider(color = palette.divider)
                Text(summaryCurrencyLabel(currency), style = MaterialTheme.typography.titleLarge)
                SummaryAmountRow(localized("Saldo en cuentas"), balance.accounts, currency)
                BreakdownSubtotal(month, localized("Ahorros apartados"), -balance.protected, currency, balance.protectedItems)
                BreakdownSubtotal(month, localized("Obligaciones pendientes"), -balance.obligations, currency, balance.obligationItems)
                if (balance.savings.signum() != 0) {
                    BreakdownSubtotal(month, localized("Aportes previstos"), -balance.savings, currency, balance.savingsItems)
                }
                if (balance.variable.signum() != 0) SummaryAmountRow(localized("Gastos variables previstos"), -balance.variable, currency)
                HorizontalDivider(color = palette.divider)
                SummaryAmountRow(localized("Sobrante"), balance.remaining, currency)
            }
            SummaryDetailAction(returnLabel, onClick = back)
        }
        "summaryPayments" -> {
            SummaryDetailCard {
                Text(when {
                    overdue.size == 1 -> localized("Un pago vencido")
                    overdue.isNotEmpty() -> localized("{0} pagos vencidos", overdue.size)
                    dueToday.size == 1 -> localized("Un pago vence hoy")
                    dueToday.isNotEmpty() -> localized("{0} pagos vencen hoy", dueToday.size)
                    payments.isNotEmpty() -> localized("Pagos pendientes")
                    else -> localized("Sin pagos pendientes")
                }, style = MaterialTheme.typography.titleLarge)
                if (payments.isEmpty()) Text(localized(
                    "Pagos al Día muestra si tenés obligaciones pendientes, que vencen hoy o que ya vencieron."),
                    style = MaterialTheme.typography.bodyMedium)
                payments.sortedBy { it.date }.forEach { due ->
                    val paymentRoute = due.paymentRoute()
                    UpcomingPaymentRow(due, month, today, onClick = paymentRoute?.let { (screen, arg) -> { open(screen, arg) } })
                }
            }
            SummaryDetailAction(localized("Volver"), onClick = back)
        }
        "summarySavings" -> {
            savings.forEach { status ->
                SummaryAmountRow(localized("Ahorrado para {0}", status.goal.name),
                    BigDecimal.valueOf(status.fundedMinor, 2), status.goal.currency)
            }
            if (savings.isNotEmpty()) HorizontalDivider(color = palette.divider)
            val monthly = Currency.entries.mapNotNull { currency ->
                val defined = savings.filter { it.goal.currency == currency }.mapNotNull { it.goal.monthlyMinor }
                defined.takeIf { it.isNotEmpty() }?.sumOf { BigDecimal.valueOf(it, 2) }?.let { ledgerAmount(it, currency) }
            }
            SummaryRow(localized("Meta de ahorro del mes"), monthly.joinToString(" · ").ifEmpty { localized("Sin definir") })
            if (monthly.isEmpty()) Text(localized("El total ahorrado sigue visible aunque no hayas definido un aporte mensual."),
                style = MaterialTheme.typography.bodyMedium)
            SummaryDetailAction(localized("Definir ahorro mensual"), filled = true) {
                when (savings.size) {
                    0 -> open("f07goal", "")
                    1 -> open("f07editGoal", savings.single().goal.id)
                    else -> open("summaryGoals", "")
                }
            }
            SummaryDetailAction(goalsLabel) { open("summaryGoals", "") }
        }
        "summaryTarget" -> {
            if (target == null) {
                Text(localized("Elegí cuánto querés que te quede disponible después de pagos y ahorros."),
                    style = MaterialTheme.typography.bodyMedium)
                SummaryDetailAction(localized("Definir Meta Sobrante"), filled = true) { open("summaryTargetEdit", "") }
            } else {
                val goal = BigDecimal.valueOf(target.targetMinor, 2)
                val currency = target.targetCurrency
                val margin = balances.getValue(currency).remaining
                SummaryAmountRow(localized("Margen actual · {0}", currency), margin, currency)
                SummaryRow(localized("Meta · {0}", currency), ledgerAmount(goal, currency))
                HorizontalDivider(color = palette.divider)
                margin?.subtract(goal)?.let { difference ->
                    SummaryAmountRow(localized(if (difference.signum() >= 0) "Por encima de la meta" else "Por debajo de la meta"),
                        difference, currency)
                }
                balances.filterKeys { it != currency }.forEach { (other, balance) ->
                    SummaryAmountRow(localized("Margen actual · {0}", other), balance.remaining, other)
                }
                Text(localized("La meta configurada está en {0}.", currency), style = MaterialTheme.typography.bodyMedium)
                SummaryDetailAction(localized("Editar Meta Sobrante")) { open("summaryTargetEdit", "") }
                SummaryDetailAction(returnLabel, filled = true, onClick = back)
            }
            SummaryDetailAction(goalsLabel) { open("summaryGoals", "") }
        }
        "summaryTargetEdit" -> if (drafts != null) {
            val fields = Fields(drafts, busy)
            val currency = GoalCurrencyField(fields, target?.targetCurrency ?: Currency.CRC)
            val targetDefault = target?.targetMinor?.let(::decimal).orEmpty()
            GoalInput(fields, "target", localized("Meta de sobrante"), targetDefault, currency)
            Text(localized("Esta meta sirve para comparar tu margen. Guardarla no aparta dinero ni registra un gasto."),
                style = MaterialTheme.typography.bodyMedium)
            SummaryDetailAction(localized("Guardar meta"), filled = true, enabled = !busy) {
                runCatching {
                    F06Command.SavePlan(drafts.request(), PeriodPlan(month, (period?.version ?: 0) + 1, period?.rows.orEmpty(),
                        fields.amount("target", localized("meta de sobrante"), targetDefault, allowZero = true),
                        currency, localized("Actualización de Meta Sobrante"), today.toString()))
                }.onSuccess(submitPlan).onFailure { onError(it.message ?: localized("Revisa los datos.")) }
            }
            SummaryDetailAction(localized("Cancelar"), enabled = !busy, onClick = back)
        }
        "summaryGoals" -> {
            savings.forEach { status ->
                val goal = status.goal
                SummaryDetailCard {
                    Text(goal.name, style = MaterialTheme.typography.titleLarge)
                    Text(localized("{0} de {1}", ledgerAmount(BigDecimal.valueOf(status.fundedMinor, 2), goal.currency),
                        ledgerAmount(BigDecimal.valueOf(goal.targetMinor, 2), goal.currency)), style = MaterialTheme.typography.bodyMedium)
                    Text(listOf(goal.targetDate?.let(::ledgerDate) ?: localized("Sin fecha"),
                        goal.monthlyMinor?.let { localized("{0} al mes", ledgerAmount(BigDecimal.valueOf(it, 2), goal.currency)) }
                            ?: localized("Aporte mensual sin definir")).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                }
                SummaryDetailAction(localized("Editar {0}", goal.name)) { open("f07editGoal", goal.id) }
                ledger.funds.find { it.id == savingPurpose(goal.id) }?.let { fund ->
                    if (fund.preferredAccountId == null || ledger.accounts.none { !it.archived && it.id == fund.preferredAccountId }) {
                        if (ledger.accounts.any { it.id == fund.preferredAccountId && it.deleted })
                            Text(localized("Esta cuenta fue eliminada."))
                        SummaryDetailAction(localized("Vincular cuenta")) { open("editFund", fund.id) }
                    }
                }
            }
            if (savings.isNotEmpty()) HorizontalDivider(color = palette.divider)
            SummaryRow(localized("Meta Sobrante"), target?.let { ledgerAmount(BigDecimal.valueOf(it.targetMinor, 2), it.targetCurrency) }
                ?: localized("Sin definir"), onClick = { open("summaryTarget", "") })
            SummaryDetailAction(localized("Nueva meta"), filled = true) { open("f07goal", "") }
        }
    }
}

@Composable
private fun BreakdownSubtotal(
    month: String, label: String, amount: BigDecimal, currency: Currency, items: List<SummaryBreakdownItem>,
) {
    if (items.isEmpty()) {
        SummaryAmountRow(label, amount, currency)
        return
    }
    val expanded = remember(month, currency) { mutableStateOf(false) }
    val action = localized(if (expanded.value) "Ocultar detalles" else "Ver detalles")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = action) { expanded.value = !expanded.value },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (expanded.value) "▾" else "▸", Modifier.width(16.dp).clearAndSetSemantics {},
            color = LocalPalette.current.insetAccent)
        SummaryAmountRow(label, amount, currency)
    }
    if (expanded.value) SummaryBreakdownItems(items)
}

@Composable
private fun SummaryBreakdownItems(items: List<SummaryBreakdownItem>) {
    val color = LocalPalette.current.muted
    val style = MaterialTheme.typography.bodyMedium
    items.forEach { (name, money) ->
        Row(
            Modifier.fillMaxWidth().padding(start = 32.dp, top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(name, Modifier.weight(1f), color = color, style = style, fontStyle = FontStyle.Italic)
            Text(
                ledgerAmount(-BigDecimal.valueOf(money.minor, 2), money.currency, accountBalance = true),
                Modifier.weight(1f), color = color, style = style, fontStyle = FontStyle.Italic,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
internal fun SummaryAmountRow(label: String, amount: BigDecimal?, currency: Currency, onClick: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    val color = palette.balanceColor(amount?.signum() ?: 0)
    SummaryRow(label, amount?.let { ledgerAmount(it, currency, accountBalance = true) } ?: "—", color, onClick)
}

@Composable
internal fun SummaryRow(
    label: String, value: String, color: Color = LocalPalette.current.insetAccent, onClick: (() -> Unit)? = null,
) {
    val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(Modifier.fillMaxWidth().heightIn(min = if (onClick == null) 32.dp else 48.dp).then(click)
        .padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(value, Modifier.weight(1f), textAlign = TextAlign.End, color = color, style = MaterialTheme.typography.labelLarge)
        if (onClick != null) Text("›", color = color)
    }
}
