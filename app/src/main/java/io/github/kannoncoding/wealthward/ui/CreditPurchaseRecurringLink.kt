package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.domain.Currency
import io.github.kannoncoding.wealthward.domain.F06Snapshot
import io.github.kannoncoding.wealthward.domain.PlanNature
import io.github.kannoncoding.wealthward.domain.PlannedOccurrence
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal class CreditPurchaseRecurringLink(
 private val fields: Fields,
 plan: F06Snapshot,
 private val currency: Currency,
 private val month: String?,
 private val purchaseMinor: Long?,
) {
 private val enabled = fields.value("linkRecurring") == "true"
 private val occurrences = plan.occurrences.filter {
  it.nominalMonth == month && it.currency == currency &&
   (it.nature == PlanNature.FIXED || it.nature == PlanNature.SUBSCRIPTION)
 }.sortedBy { it.dueDate }
 private val selected = occurrences.firstOrNull {
  it.id == fields.value("linkedOccurrence") && it.paymentPendingMinor > 0L
 }.takeIf { enabled }
 private val maximum = minOf(purchaseMinor ?: 0L, selected?.paymentPendingMinor ?: 0L)
 private val amountKey = "linkedOccurrenceAmount"
 private val editing = fields.value("editLinkedOccurrenceAmount") == "true"
 private val needsAmount = selected != null && (purchaseMinor ?: 0L) > selected.paymentPendingMinor
 private val showAmount = editing || needsAmount
 private val amountDefault = if (needsAmount) "" else purchaseMinor?.let(::decimal).orEmpty()
 val occurrenceId: String? get() = selected?.id
 val appliedMinor: Long? = selected?.let {
  if (showAmount) runCatching { fields.amount(amountKey, localized("importe aplicado"), amountDefault) }
   .getOrNull()?.takeIf { it <= maximum }
  else purchaseMinor
 }
 val canConfirm: Boolean get() = !enabled || (selected != null && appliedMinor != null)

 @Composable
 fun Show() {
  var choosing by rememberSaveable { mutableStateOf(false) }
  Panel {
   fields.check("linkRecurring", localized("¿Esta compra corresponde a un gasto o suscripción recurrente?"))
  }
  if (enabled) {
   if (selected == null) {
    CreditLinkButton(localized("Elegir gasto del período"), !fields.busy && month != null) { choosing = true }
   } else {
    Panel {
     Text(localized("Gasto del período"), style = MaterialTheme.typography.bodySmall)
     Text(selected.displayName(), style = MaterialTheme.typography.titleMedium)
     Text(selected.periodAndDueDate(), style = MaterialTheme.typography.bodySmall)
     CreditLinkButton(localized("Cambiar gasto"), !fields.busy) { choosing = true }
    }
    if (showAmount) {
     fields.text(amountKey, localized("Importe aplicado"), amountDefault, numeric = true)
     if (maximum > 0L) {
      val invalid = fields.value(amountKey, amountDefault).isNotBlank() && appliedMinor == null
      Text(
       localized("Indica cuánto quieres vincular. Máximo: {0}.", money(maximum, currency)),
       color = if (invalid) MaterialTheme.colorScheme.error else LocalPalette.current.ink,
       style = MaterialTheme.typography.bodyMedium,
      )
     }
    }
   }
  }
  if (purchaseMinor != null && (!enabled || selected != null)) {
   Panel {
    Text(localized("Impacto antes de confirmar"), style = MaterialTheme.typography.titleMedium)
    HorizontalDivider(color = LocalPalette.current.divider)
    if (selected != null) {
     ImpactRow(localized("Pendiente del gasto"), money(selected.paymentPendingMinor, currency))
     ImpactRow(localized("Importe aplicado"), appliedMinor?.let { money(it, currency) } ?: "—")
     ImpactRow(localized("Nuevo pendiente"), appliedMinor?.let { money(selected.paymentPendingMinor - it, currency) } ?: "—")
    }
    ImpactRow(localized("Nueva deuda de tarjeta"), "+ ${money(purchaseMinor, currency)}", sign = -purchaseMinor.compareTo(0L))
    ImpactRow(localized("Salida de cuenta bancaria"), money(0, currency))
    if (selected != null && !showAmount) {
     CreditLinkButton(localized("Editar importe aplicado"), !fields.busy) {
      fields.draft.set(amountKey, appliedMinor?.let(::decimal).orEmpty())
      fields.draft.set("editLinkedOccurrenceAmount", "true")
     }
    }
   }
  }
  if (enabled && choosing && month != null) {
   AlertDialog(
    onDismissRequest = { choosing = false },
    title = { Text(localized("Gasto del período")) },
    text = {
     Column(
      Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(10.dp),
     ) {
      Text(localized("Elige el gasto exacto de {0} para aplicar la compra.", creditOccurrenceMonth(month)))
      if (occurrences.isEmpty()) Text(localized("No hay gastos recurrentes de este período en la moneda de la compra."))
      occurrences.forEach { occurrence ->
       val available = occurrence.paymentPendingMinor > 0L
       Panel(
        Modifier.clickable(enabled = available && !fields.busy, role = Role.Button) {
         if (occurrence.id != selected?.id) {
          fields.draft.set("linkedOccurrence", occurrence.id)
          fields.draft.set("editLinkedOccurrenceAmount", "false")
          fields.draft.set(amountKey, "")
         }
         choosing = false
        },
       ) {
        Text(occurrence.displayName(), style = MaterialTheme.typography.titleMedium)
        Text(occurrence.periodAndDueDate(), style = MaterialTheme.typography.bodySmall)
        val status = when {
         !available -> localized("Pagado")
         occurrence.confirmedMinor != null -> localized("Real")
         else -> localized("Estimado")
        }
        Text(
         localized("{0} · Pendiente {1}", status, money(occurrence.paymentPendingMinor, currency)),
         color = if (available) LocalPalette.current.accent else LocalPalette.current.ink,
         style = MaterialTheme.typography.labelMedium,
        )
       }
      }
     }
    },
    confirmButton = { TextButton(onClick = { choosing = false }) { Text(localized("Cerrar")) } },
   )
  }
 }
}

@Composable
private fun CreditLinkButton(label: String, enabled: Boolean, onClick: () -> Unit) {
 Button(
  onClick = onClick,
  enabled = enabled,
  colors = ButtonDefaults.buttonColors(
   containerColor = LocalPalette.current.insetButtonFill,
   contentColor = LocalPalette.current.ink,
  ),
  modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
 ) { Text(label) }
}

@Composable
private fun ImpactRow(label: String, value: String, sign: Int = 0) {
 Row(
  Modifier.fillMaxWidth().padding(vertical = 2.dp),
  verticalAlignment = Alignment.CenterVertically,
  horizontalArrangement = Arrangement.spacedBy(8.dp),
 ) {
  Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
  Text(value, color = LocalPalette.current.balanceColor(sign),
   style = MaterialTheme.typography.labelLarge)
 }
}

private fun creditOccurrenceMonth(month: String): String =
 YearMonth.parse(month).format(DateTimeFormatter.ofPattern("LLLL yyyy", AppLanguage.current.locale))

internal fun PlannedOccurrence.periodAndDueDate(): String = localized(
 if (overdue) "{0} · venció el {1}" else "{0} · vence {1}",
 creditOccurrenceMonth(nominalMonth),
 LocalDate.parse(dueDate).format(DateTimeFormatter.ofPattern("d MMM", AppLanguage.current.locale)),
)

internal data class CreditPurchaseReceipt(
 val cardName: String,
 val currency: Currency,
 val purchaseMinor: Long,
 val recurringName: String?,
 val recurringPeriod: String?,
 val appliedMinor: Long?,
 val remainingMinor: Long?,
) {
 companion object {
  val Saver = listSaver<CreditPurchaseReceipt?, Any>(
   save = { receipt ->
    if (receipt == null) emptyList() else listOf(
     receipt.cardName, receipt.currency.name, receipt.purchaseMinor,
     receipt.recurringName.orEmpty(), receipt.recurringPeriod.orEmpty(), receipt.appliedMinor ?: -1L,
     receipt.remainingMinor ?: -1L,
    )
   },
   restore = { values ->
    if (values.isEmpty()) null else CreditPurchaseReceipt(
     values[0] as String, Currency.valueOf(values[1] as String), values[2] as Long,
     (values[3] as String).ifBlank { null }, (values[4] as String).ifBlank { null },
     (values[5] as Long).takeIf { it >= 0L }, (values[6] as Long).takeIf { it >= 0L },
    )
   },
  )
 }
}

@Composable
internal fun CreditPurchaseReceiptContent(receipt: CreditPurchaseReceipt?, onNewPurchase: () -> Unit, onFinish: () -> Unit, onCard: () -> Unit, onAccounts: () -> Unit, onPayPurchase: (() -> Unit)? = null) {
 if (receipt != null) {
  receipt.appliedMinor?.let { applied ->
   Panel {
    receipt.recurringName?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
    receipt.recurringPeriod?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    HorizontalDivider(color = LocalPalette.current.divider)
    ImpactRow(localized("Importe aplicado"), money(applied, receipt.currency))
    receipt.remainingMinor?.let { remaining ->
     ImpactRow(localized("Nuevo pendiente"), money(remaining, receipt.currency))
     Text(localized(if (remaining == 0L) "Pagado" else "Pago parcial"), style = MaterialTheme.typography.labelMedium)
    }
   }
  }
  Panel {
   Text("${receipt.cardName} · ${receipt.currency}", style = MaterialTheme.typography.titleMedium)
   ImpactRow(localized("Nueva deuda de tarjeta"), "+ ${money(receipt.purchaseMinor, receipt.currency)}", sign = -receipt.purchaseMinor.compareTo(0L))
   ImpactRow(localized("Salida de cuenta bancaria"), money(0, receipt.currency))
  }
 }
 Text(localized("La cuenta bancaria se debita al pagar la tarjeta."), style = MaterialTheme.typography.bodyMedium)
 Button(
  onClick = onFinish,
  colors = ButtonDefaults.buttonColors(
   containerColor = LocalPalette.current.classicColor(Turquoise, LocalPalette.current.accent),
   contentColor = LocalPalette.current.classicColor(androidx.compose.ui.graphics.Color(0xFF161616), LocalPalette.current.onAccent),
  ),
  modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
 ) { Text(localized("Finalizar")) }
 RecordActionGrid(buildList {
  add(recordAction(localized("Registrar otra compra"), receipt?.cardName.orEmpty(), onClick = onNewPurchase))
  if (onPayPurchase != null) add(recordAction(localized("Pagar esta compra"), receipt?.cardName.orEmpty(), onClick = onPayPurchase))
  add(recordAction(localized("Volver a la tarjeta"), receipt?.cardName.orEmpty(), onClick = onCard))
  add(recordAction(localized("Volver a Cuentas"), receipt?.cardName.orEmpty(), onClick = onAccounts))
 })
}
