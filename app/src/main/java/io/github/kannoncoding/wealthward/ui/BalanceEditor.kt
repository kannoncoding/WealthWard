package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

private fun balanceMinor(raw: String): Long? {
    val value = parseFxDecimal(raw, signed = true)?.takeIf { it.scale() <= 2 } ?: return null
    return runCatching { value.movePointRight(2).longValueExact() }.getOrNull()?.takeUnless { it == Long.MIN_VALUE }
}

private fun AccountDetail.displayBalance(value: Long) = ledgerAmount(BigDecimal.valueOf(value, 2), currency, true)

private data class BalanceReview(val change: BalanceUpdate? = null, val error: String? = null, val warning: String? = null)

private fun reviewBalance(
    account: AccountDetail, raw: String, ledger: F05Snapshot, plan: F06Snapshot, day: LocalDate,
): BalanceReview {
    val target = balanceMinor(raw) ?: return BalanceReview(error = localized("Ingresá un saldo con hasta dos decimales."))
    if (target == account.balanceMinor) return BalanceReview()
    if (runCatching { Math.subtractExact(target, account.balanceMinor) }.isFailure)
        return BalanceReview(error = localized("El ajuste supera el importe admitido."))
    account.openingDate?.takeIf { it > day.toString() }?.let {
        return BalanceReview(error = localized("La cuenta abre el {0}. Revisá la fecha de apertura.", ledgerDate(it)))
    }
    val future = ledger.operations.firstOrNull {
        !it.voided && (it.accountId == account.id || it.destinationId == account.id) && (it.bookedDate ?: it.date) > day.toString()
    }
    if (future != null) return BalanceReview(error = localized(
        "Hay un movimiento futuro del {0}. Revisá su fecha o usá Conciliar.", ledgerDate(future.bookedDate ?: future.date)))
    val gap = account.protectedShortfall(target)
    if (gap.signum() > 0) {
        val messages = mutableListOf(localized("Faltan {0}.", ledgerAmount(gap, account.currency, true)))
        if (account.reservedMinor > 0) messages += localized("Revisá en Ahorros y Metas los apartados de {0} ({1}).",
            account.displayBalance(account.reservedMinor), account.reserves.filter { it.minor > 0 }.joinToString { it.name })
        if (account.heldMinor > 0) messages += localized("Revisá las retenciones de {0} ({1}).",
            account.displayBalance(account.heldMinor), ledger.holds.filter { it.accountId == account.id && it.status == "PENDING" }
                .joinToString { it.merchant })
        return BalanceReview(error = messages.joinToString(" "))
    }
    val change = BalanceUpdate(account.id, account.currency, account.kind, account.balanceMinor, target)
    if (account.kind == "LIABILITY") {
        val debt = BigDecimal.valueOf(target, 2).negate()
        val last = ledger.operations.indexOfLast { it.destinationId == account.id && it.fullCardPayment && !it.voided }
        val purchases = ledger.operations.drop(last + 1).filter {
            it.accountId == account.id && it.type == "CREDIT_PURCHASE" && !it.voided && !it.previouslyDeducted
        }.sumOf { purchaseRemainder(it).max(BigDecimal.ZERO) }
        val warning = when {
            purchases.signum() > 0 && debt < purchases -> localized(
                "Hay compras pendientes por {0}. El ajuste no registra un pago. Revisá Pagar tarjeta.",
                ledgerAmount(purchases, account.currency, true))
            account.creditLimitMinor > 0 && debt > BigDecimal.valueOf(account.creditLimitMinor, 2) ->
                localized("La deuda supera el límite de {0}. Revisá el límite en Editar cuenta.", account.displayBalance(account.creditLimitMinor))
            else -> null
        }
        return BalanceReview(change, warning = warning)
    }
    val bills = plan.occurrences.filter {
        it.suggestedAccountId == account.id && it.currency == account.currency && it.nature != PlanNature.INCOME &&
            it.paymentPendingMinor > 0 && it.dueDate <= YearMonth.from(day).atEndOfMonth().toString()
    }.sortedBy { it.dueDate }
    val needed = pendingOutsideReserves(account, bills)
    val available = BigDecimal.valueOf(target, 2) - BigDecimal.valueOf(account.reservedMinor, 2) - BigDecimal.valueOf(account.heldMinor, 2)
    val warning = if (needed.signum() > 0 && needed > available) localized(
        "Faltarán {0} para pagos pendientes ({1}). Podés guardar y revisar los pagos en Resumen.",
        ledgerAmount(needed - available, account.currency, true), bills.joinToString { it.name }) else null
    return BalanceReview(change, warning = warning)
}

@Composable
internal fun BalanceEditor(ledger: F05Snapshot, plan: F06Snapshot, day: LocalDate, busy: Boolean,
    submit: (F05Command.UpdateBalances) -> Unit) {
    val accounts = ledger.accounts.filter { !it.deleted && !it.archived && it.kind in setOf("CASH", "LIABILITY") }
    if (accounts.isEmpty()) {
        Text(localized("No hay cuentas activas."))
        return
    }
    val palette = LocalPalette.current
    var edits by rememberSaveable { mutableStateOf<Map<String, String>>(emptyMap()) }
    var confirmation by remember { mutableStateOf<List<BalanceUpdate>?>(null) }
    fun AccountDetail.editKey() = "$id:$kind:$currency:$balanceMinor"
    val reviews = accounts.mapNotNull { account ->
        edits[account.editKey()]?.let { account.id to reviewBalance(account, it, ledger, plan, day) }
    }.toMap()
    val changes = reviews.values.mapNotNull { it.change }
    val stale = edits.keys - accounts.map { it.editKey() }.toSet()
    val valid = stale.isEmpty() && changes.isNotEmpty() && reviews.values.none { it.error != null }
    if (stale.isNotEmpty()) {
        Text(localized("La cuenta cambió. Volvé a revisar los saldos."), color = palette.red.text)
        Action(localized("Descartar ediciones desactualizadas")) { edits = edits - stale }
    }
    Text(localized("Marcá las cuentas que querés actualizar e ingresá el saldo contabilizado."))
    accounts.forEach { account ->
        val editKey = account.editKey()
        val raw = edits[editKey]
        val review = reviews[account.id]
        val active = raw != null
        Panel {
            Text(account.name + " · " + account.currency.name, Modifier.alpha(if (active) 1f else .6f),
                style = MaterialTheme.typography.titleMedium)
            Text(localized("Saldo actual: {0}", account.displayBalance(account.balanceMinor)), color = palette.muted)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(active, enabled = !busy, role = Role.Checkbox) {
                edits = if (it) edits + (editKey to decimal(account.balanceMinor)) else edits - editKey
            }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(active, onCheckedChange = null, enabled = !busy)
                Text(localized("Editar esta cuenta"), Modifier.padding(start = 10.dp))
            }
            OutlinedTextField(value = raw ?: decimal(account.balanceMinor),
                onValueChange = { edits = edits + (editKey to it) },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = active && !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = review?.error != null,
                label = { Text(localized("Nuevo saldo")) },
                prefix = { Text(if (account.currency == Currency.CRC) "₡ " else "US$ ") })
            if (active && account.kind == "LIABILITY") {
                Text(localized("Usá un monto negativo para deuda y positivo para saldo a favor."), style = MaterialTheme.typography.bodySmall)
                CompactRecordAction(localized("Cambiar signo"), enabled = !busy) {
                    val value = raw.orEmpty().trim().replace('−', '-')
                    edits = edits + (editKey to if (value.startsWith("-")) value.drop(1) else "-$value")
                }
            }
            review?.error?.let { Text(it, color = palette.red.text) }
            review?.warning?.let { Text(it, color = palette.orange.text) }
        }
    }
    Action(localized("Revisar cambios"), enabled = valid && !busy, accent = valid) { confirmation = changes }
    if (confirmation != null && confirmation == changes && valid) {
        AlertDialog(onDismissRequest = { confirmation = null },
            title = { Text(localized("Actualizar saldos")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(localized("Solo se ajustarán estas cuentas. No se registrarán ingresos ni gastos."))
                    changes.forEach { change ->
                        val account = accounts.first { it.id == change.accountId }
                        Text(account.name, style = MaterialTheme.typography.titleMedium)
                        Text(account.displayBalance(change.expectedMinor) + " → " + account.displayBalance(change.targetMinor))
                        reviews[account.id]?.warning?.let { Text(it) }
                    }
                }
            },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                confirmation = null
                submit(F05Command.UpdateBalances(newId(), changes))
            }) { Text(localized("Confirmar cambios")) } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text(localized("Cancelar")) } })
    }
}
