package io.github.kannoncoding.wealthward.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal

internal data class FundAdjustment(val valid: Boolean, val edit: ReserveBalanceEdit? = null)

private val totalPattern = Regex("""[0-9]+([.,][0-9]{0,2})?""")

@Composable
internal fun FundBalanceEditor(
    fields: Fields, fund: ReserveFund, cash: List<AccountDetail>, plan: F06Snapshot,
    preferredAccountId: String = fund.preferredAccountId.orEmpty(),
): FundAdjustment? {
    val accounts = cash.filter { account ->
        account.kind == "CASH" && !account.deleted && fund.balances.any { it.accountId == account.id }
    }
    if (accounts.isEmpty()) return null
    val id = fields.choice("balanceAccount", localized("Cuenta del apartado"),
        accounts.map { it.id to "${it.name} · ${it.currency}" }, visible = accounts.size > 1)
    val account = accounts.first { it.id == id }
    val current = fund.balances.single { it.accountId == id }.minor
    val month = today().take(7)
    val bills = remember(plan, month, id) { monthlyAccountBills(plan, month)[id].orEmpty() }
    fun amount(value: Long) = BigDecimal.valueOf(value, 2)
    val available = remember(account, plan, month) { availableToReserve(account, plan, month) }
    fun display(value: BigDecimal) = ledgerAmount(value, account.currency, accountBalance = true)
    val palette = LocalPalette.current
    Panel(color = palette.card) {
        CompositionLocalProvider(LocalContentColor provides palette.cardInk) {
            Text("${account.name} · ${account.currency}", style = MaterialTheme.typography.titleMedium)
            SummaryRow(localized("Monto actual"), display(amount(current)), palette.cardInk)
            SummaryRow(localized("Sin asignar"), display(available), when (available.signum()) {
                -1 -> palette.cardNegative
                1 -> palette.cardPositive
                else -> palette.cardInk
            })
        }
    }

    // A new account or a changed reserve must never inherit another balance's proposed total.
    var input by key(fund.id, id, current) { rememberSaveable { mutableStateOf(decimal(current)) } }
    val total = input.amountInput().takeIf(totalPattern::matches)?.replace(',', '.')?.let {
        try { BigDecimal(it).movePointRight(2).longValueExact() } catch (_: ArithmeticException) { null }
    }
    fields.input(input, localized("Nuevo total"), numeric = true,
        error = if (total == null) localized("Ingresa un monto no negativo con hasta dos decimales.") else null,
        prefix = { Text(if (account.currency == Currency.CRC) "₡ " else "US$ ") }) { input = it }
    if (total == null) return FundAdjustment(false)
    val delta = total - current
    if (delta > 0 && account.hiddenFromSummary && preferredAccountId != account.id) {
        Text(localized("Vinculá el fondo a esta cuenta oculta antes de aportar."), color = MaterialTheme.colorScheme.error)
        return FundAdjustment(false)
    }
    val insufficient = delta > 0 && amount(delta) > available
    Panel {
        SummaryRow(when {
            delta < 0 -> localized("Se liberan")
            delta > 0 -> localized("Se necesitan")
            else -> localized("Sin cambios")
        }, display(amount(delta).abs()), palette.ink)
        if (insufficient) {
            SummaryRow(localized("Faltan"), display(amount(delta) - available), MaterialTheme.colorScheme.error)
        } else {
            // Adjust coverage of bills tied to this purpose before showing the remaining amount.
            val projected = account.copy(reserves = account.reserves.map {
                if (it.purposeId == fund.purposeId) it.copy(minor = total) else it
            })
            val remaining = amount(account.unassignedMinor) - amount(delta) - pendingOutsideReserves(projected, bills)
            SummaryAmountRow(localized("Quedan sin asignar"), remaining, account.currency)
        }
    }
    Text(if (insufficient) localized("El monto original se conserva.") else localized("El saldo bancario se mantiene."),
        style = MaterialTheme.typography.bodyMedium)
    return FundAdjustment(!insufficient, if (delta == 0L || insufficient) null else ReserveBalanceEdit(id, current, total))
}
