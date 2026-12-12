package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun DetailPreference(simplified: Boolean, cancel: () -> Unit, save: (Boolean) -> Unit) {
    var choice by rememberSaveable(simplified) { mutableStateOf(simplified) }
    Text(localized("Cómo querés organizarte"), style = MaterialTheme.typography.titleLarge)
    Text(localized("Podés cambiar de modo en cualquier momento."))
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(true, false).forEach { simple ->
            val selected = simple == choice
            val palette = LocalPalette.current
            Panel(Modifier.selectable(selected, role = Role.RadioButton) { choice = simple },
                color = if (selected) palette.green.background else palette.panel) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(if (simple) localized("Simplificado") else localized("Detallado"), fontWeight = FontWeight.Bold)
                        Text(if (simple) localized("Saldos, pagos, ahorros y sobrante. No hace falta anotar cada compra.")
                            else localized("Movimientos, retenciones, ajustes y auditoría de cada cuenta."))
                    }
                }
            }
        }
    }
    Text(localized("Tus saldos, historial y obligaciones se conservan."))
    Action(localized("Guardar preferencia"), accent = true) { save(choice) }
    Action(localized("Cancelar"), onClick = cancel)
}

internal val AccountDetail.canVerifyBalance: Boolean
    get() = kind == "CASH" && !archived && !deleted

private fun AccountDetail.available() = BigDecimal.valueOf(balanceMinor, 2) - BigDecimal.valueOf(heldMinor, 2)

internal fun availableLabel(account: AccountDetail) =
    localized("Disponible: {0}", ledgerAmount(account.available(), account.currency, accountBalance = true))

internal fun verificationLabel(millis: Long?, day: LocalDate = LocalDate.now(BusinessTime.zone)): String {
    if (millis == null) return localized("Sin verificar")
    val date = Instant.ofEpochMilli(millis).atZone(BusinessTime.zone)
    val time = date.format(DateTimeFormatter.ofPattern("H:mm", AppLanguage.current.locale))
    return if (date.toLocalDate() == day) localized("Verificada hoy, {0}", time)
        else localized("Verificada el {0}, {1}", ledgerDate(date.toLocalDate()), time)
}

@Composable
internal fun VerificationInfo(
    account: AccountDetail,
    ledger: F05Snapshot,
    compact: Boolean = false,
    update: (() -> Unit)? = null,
) {
    val last = remember(ledger.operations, account.id) {
        ledger.operations.asSequence().filter { !it.voided && (it.accountId == account.id || it.destinationId == account.id) }
            .maxOfOrNull { it.bookedDate ?: it.date }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(verificationLabel(account.lastVerifiedAtMillis), style = MaterialTheme.typography.bodySmall,
                color = if (account.lastVerifiedAtMillis == null) LocalPalette.current.muted else LocalPalette.current.accent)
            if (!compact) Text(localized("Último movimiento: {0}",
                last?.let { ledgerDate(LocalDate.parse(it)) } ?: localized("Sin movimientos")),
                style = MaterialTheme.typography.bodySmall)
        }
        if (update != null) TextButton(onClick = update) {
            Text(localized("Actualizar"), color = LocalPalette.current.accent)
        }
    }
}

internal fun balanceCheck(account: AccountDetail, raw: String): BalanceCheck? {
    val input = raw.trim().replace('−', '-').replace(',', '.')
    if (input.isEmpty()) return null
    require(Regex("[+-]?(?:[0-9]+(?:[.][0-9]{0,2})?|[.][0-9]{1,2})").matches(input))
    val observed = BigDecimal(input).movePointRight(2).longValueExact()
    val recorded = Math.subtractExact(account.balanceMinor, account.heldMinor)
    require(observed != Long.MIN_VALUE && Math.subtractExact(observed, recorded) != Long.MIN_VALUE)
    Math.addExact(observed, account.heldMinor)
    return BalanceCheck(account.id, account.currency, recorded, observed)
}

@Composable
internal fun VerifyBalances(
    snapshot: F05Snapshot,
    firstId: String,
    busy: Boolean,
    cancel: () -> Unit,
    submit: (F05Command) -> Unit,
    onStepChange: () -> Unit = {},
    reconcile: ((String) -> Unit)? = null,
) {
    val accounts = snapshot.accounts.filter { it.canVerifyBalance }.sortedByDescending { it.id == firstId }
    val cut = today()
    val future = remember(snapshot.operations, snapshot.holds, cut) {
        buildSet<String> {
            snapshot.operations.filter { !it.voided && !it.previouslyDeducted && (it.bookedDate ?: it.date) > cut }.forEach {
                add(it.accountId)
                it.destinationId?.let { destination -> add(destination) }
            }
            snapshot.holds.filter { it.isOutstanding && it.date > cut }.forEach { add(it.accountId) }
        }
    }
    var values by rememberSaveable { mutableStateOf(hashMapOf<String, String>()) }
    var pending by remember { mutableStateOf<F05Command.VerifyBalances?>(null) }
    val rows = accounts.map { account -> runCatching { balanceCheck(account, values[account.id].orEmpty()) } }
    val checks = rows.mapNotNull { it.getOrNull() }
    val review = pending
    if (review == null) {
        Text(localized("Saldo disponible"), style = MaterialTheme.typography.titleLarge)
        Text(localized("Dejá en blanco las cuentas que querés omitir."))
        Text(localized("El disponible ya incluye las retenciones. Si no coinciden con las del banco, usá la conciliación individual."))
        accounts.forEachIndexed { index, account ->
            key(account.id) {
                Panel {
                    Text(account.name, fontWeight = FontWeight.Bold)
                    Text(availableLabel(account))
                    if (account.id in future) FutureBalanceNotice(account.id, busy, reconcile)
                    val invalid = rows[index].isFailure
                    OutlinedTextField(
                        value = values[account.id].orEmpty(),
                        onValueChange = { values = HashMap(values).apply { put(account.id, it) } },
                        label = { Text(localized("Nuevo saldo ({0})", account.currency.name)) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = invalid,
                    )
                    if (invalid) Text(localized("Revisá el saldo. Usá hasta dos decimales."), color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Action(localized("Revisar diferencias"), enabled = !busy && checks.isNotEmpty() && rows.none { it.isFailure }, accent = true) {
            pending = F05Command.VerifyBalances(newId(), checks)
            onStepChange()
        }
    } else {
        Text(localized("Revisar diferencias"), style = MaterialTheme.typography.titleLarge)
        Text(localized("Solo se guardarán los ajustes que confirmés."))
        review.rows.forEach { check ->
            fun amount(minor: Long) = ledgerAmount(BigDecimal.valueOf(minor, 2), check.currency, accountBalance = true)
            Panel {
                Text(accounts.find { it.id == check.accountId }?.name ?: localized("Cuenta no disponible"), fontWeight = FontWeight.Bold)
                Text(localized("Disponible: {0}", amount(check.recordedMinor)))
                if (check.accountId in future) FutureBalanceNotice(check.accountId, busy, reconcile)
                Text(localized("Nuevo saldo: {0}", amount(check.observedMinor)))
                val diff = check.observedMinor - check.recordedMinor
                Text(if (diff == 0L) localized("Sin diferencia · Solo verificar")
                    else localized("Ajuste sin categoría: {0}", amount(diff)), fontWeight = FontWeight.SemiBold)
            }
        }
        val unchanged = review.rows == checks
        if (!unchanged) Text(localized("Los saldos cambiaron. Volvé a revisar las diferencias."), color = MaterialTheme.colorScheme.error)
        Action(localized("Confirmar cambios"), enabled = unchanged && !busy, accent = true) { submit(review) }
        Action(localized("Editar"), enabled = !busy) {
            pending = null
            onStepChange()
        }
    }
    Action(localized("Cancelar"), enabled = !busy, onClick = cancel)
}

@Composable
private fun FutureBalanceNotice(id: String, busy: Boolean, reconcile: ((String) -> Unit)?) {
    Text(localized("Hay movimientos futuros. Si el saldo al corte no coincide, usá la conciliación individual."))
    if (reconcile != null) Action(localized("Conciliar"), enabled = !busy) { reconcile(id) }
}
