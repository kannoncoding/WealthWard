package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.domain.*

internal fun fxDirectionSource(subject: String) = Currency.entries.firstOrNull { it.name == subject }

internal data class MissingMovementProduct(
 val title: String,
 val button: String,
 val kind: String,
 val currency: Currency,
 val draftField: String,
 val origin: AccountDetail?,
) {
 val route: String get() = "movement-origin:$kind:${currency.name}:$draftField"
}

internal fun missingMovementProduct(
 action: String,
 subject: String,
 snapshot: F05Snapshot,
 draft: Drafts,
): MissingMovementProduct? {
 if (action !in setOf("transfer", "fx", "payment", CARD_PAYMENT_OPTIONS, CARD_PAYMENT_SOURCE)) return null
 val accounts = snapshot.accounts.filterNot { it.archived }
 val cash = accounts.filter { it.kind == "CASH" }
 val cards = accounts.filter { it.kind == "LIABILITY" }
 val selectedCard = cards.find { it.id == subject }
 val fxFrom = fxDirectionSource(subject).takeIf { action == "fx" }
 val sources = cash.filter { fxFrom == null || it.currency == fxFrom }
 val origin = sources.firstOrNull { it.id == draft.get("source") }
  ?: sources.firstOrNull { it.id == subject } ?: sources.firstOrNull()
 val currency = fxFrom ?: origin?.currency ?: selectedCard?.currency ?: Currency.CRC
 fun createAccount(native: Currency, key: String) = MissingMovementProduct(
  localized("Falta una cuenta en {0}", native.name), localized("Crear cuenta en {0}", native.name), "cash", native, key, origin,
 )
 return when (action) {
  "transfer" -> when {
   origin == null -> createAccount(currency, "source")
   cash.none { it.id != origin.id } -> MissingMovementProduct(
    localized("Cuenta de destino"), localized("Crear cuenta de destino"), "cash", origin.currency, "destination", origin,
   )
   else -> null
  }
  "fx" -> when {
   origin == null -> createAccount(currency, "source")
   cash.none { it.currency != origin.currency } -> createAccount(Currency.entries.first { it != origin.currency }, "destination")
   else -> null
  }
  else -> when {
   cards.isEmpty() -> MissingMovementProduct(localized("Falta una tarjeta"), localized("Agregar tarjeta"), "card", currency, "destination", origin)
   selectedCard != null && (action == CARD_PAYMENT_SOURCE || action == "payment") && cash.none { it.currency == selectedCard.currency } ->
    createAccount(selectedCard.currency, "source")
   action == "payment" && cash.none { candidate -> cards.any { it.currency == candidate.currency } } -> createAccount(cards.first().currency, "source")
   else -> null
  }
 }
}

@Composable
internal fun MissingMovementProductContent(
 product: MissingMovementProduct,
 draft: Drafts,
 busy: Boolean,
 create: () -> Unit,
 back: () -> Unit,
) {
 product.origin?.let { PlanFlowRow(localized("Desde"), "${it.name} · ${it.currency}") }
 val amount = draft.get("amount").ifBlank { draft.get("sent") }
 if (amount.isNotBlank()) PlanFlowRow(localized("Monto"), amount)
 Panel {
  Text(product.title, style = MaterialTheme.typography.titleMedium)
  Text(localized(if (product.kind == "card") "Agregá una tarjeta para retomar el pago." else "Creá una cuenta compatible para continuar."))
 }
 Action(product.button, enabled = !busy, accent = true, onClick = create)
 Action(localized("Volver"), enabled = !busy, onClick = back)
}

@Composable
internal fun PurchasePaymentReview(
 purchase: OperationDetail?,
 ledger: F05Snapshot,
 draft: Drafts,
 busy: Boolean,
 onError: (String) -> Unit,
 pay: (F05Command.Transfer) -> Unit,
 createSource: (Currency) -> Unit,
 leavePending: () -> Unit,
) {
 val card = ledger.accounts.find { it.id == purchase?.accountId && !it.archived && it.kind == "LIABILITY" }
 val due = if (purchase == null || card == null || purchase.voided) 0L else purchaseRemainder(purchase)
  .min(java.math.BigDecimal.valueOf(card.balanceMinor, 2).negate()).movePointRight(2).toLong()
 if (purchase == null || card == null || due <= 0L) {
  Text(localized("Esta compra ya no tiene saldo pendiente."))
  return
 }
 val accounts = ledger.accounts.filter { !it.archived && it.kind == "CASH" && it.currency == card.currency }
 GoldClasp()
 PlanFlowRow(purchase.merchant, "${card.name} · ${card.currency}", plannedMoney(due, card.currency))
 if (accounts.isEmpty()) {
  Action(localized("Crear cuenta en {0}", card.currency.name), accent = true, enabled = !busy) { createSource(card.currency) }
  Action(localized("Salir y dejar pendiente"), enabled = !busy, onClick = leavePending)
  return
 }
 val f = Fields(draft, busy)
 val source = f.account("source", localized("Cuenta de origen"), accounts, required = true)
 val account = accounts.first { it.id == source }
 f.calendar("date", localized("Fecha del pago"), today())
 var confirm by rememberSaveable(draft.scope) { mutableStateOf(false) }
 Action(localized("Confirmar pago"), enabled = !busy, accent = true) {
  try {
   f.date()
   confirm = true
  } catch (error: Exception) {
   onError(userError(error))
  }
 }
 Action(localized("Salir y dejar pendiente"), enabled = !busy, onClick = leavePending)
 if (confirm) AlertDialog(
  onDismissRequest = { confirm = false },
  title = { Text(localized("Confirmar pago")) },
  text = {
   Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(localized("Cuenta de pago: {0}", account.name))
    Text(localized("Monto pagado: {0}", plannedMoney(due, card.currency)))
    Text(localized("Fecha del pago: {0}", ledgerDate(f.date())))
   }
  },
  confirmButton = {
   TextButton(enabled = !busy, onClick = {
    confirm = false
    pay(F05Command.Transfer(draft.request(), source, card.id, due, due, f.date(),
     creditAllocations = listOf(CreditPaymentAllocation(purchase.id, due))))
   }) { Text(localized("Confirmar pago")) }
  },
  dismissButton = { TextButton(onClick = { confirm = false }) { Text(localized("Volver")) } },
 )
}
