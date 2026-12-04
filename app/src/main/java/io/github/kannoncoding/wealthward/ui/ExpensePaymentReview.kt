package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.domain.*
import java.text.Normalizer
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

private fun String.paymentName(): String = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD)
 .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

private fun dateDistance(first: String, second: String): Long =
 abs(ChronoUnit.DAYS.between(LocalDate.parse(first),LocalDate.parse(second)))

internal fun OperationDetail.paymentMinor(): Long =
 exchange?.remainingOriginalMinor(expenseMinor,refundedMinor)
  ?: Math.subtractExact(if (type=="INCOME") amountMinor else expenseMinor,refundedMinor)

internal fun paymentOption(operation:OperationDetail,ledger:F05Snapshot,currency:Currency):String {
 val account = ledger.accounts.firstOrNull { it.id==operation.accountId }
 return "${operation.merchant} · ${account?.name.orEmpty()} · ${operation.date} · ${money(operation.paymentMinor(),currency)}"
}

internal fun matchingPayments(
 ledger: F05Snapshot,
 plan: F06Snapshot,
 occurrence: PlannedOccurrence,
 accountId: String = occurrence.suggestedAccountId.orEmpty(),
 amount: Long = occurrence.paymentPendingMinor,
 date: String = occurrence.dueDate,
): List<OperationDetail> {
 val allocated = plan.occurrences.flatMap { it.paymentIds }.toMutableSet().apply { addAll(plan.allocatedOperationIds) }
 var added: Boolean
 do {
  added = false
  ledger.operations.filter { it.originalId in allocated }.forEach { if (allocated.add(it.id)) added = true }
 } while (added)
 val types = if (occurrence.nature==PlanNature.INCOME) setOf("INCOME") else setOf("EXPENSE","CREDIT_PURCHASE")
 val currencies = ledger.accounts.associate { it.id to it.currency }
 val name = occurrence.name.paymentName()
 return ledger.operations.filter {
  !it.voided && it.id !in allocated && it.type in types &&
   (it.exchange?.currency ?: currencies[it.accountId])==occurrence.currency &&
   it.paymentMinor() in 1..occurrence.paymentPendingMinor
 }.sortedWith(compareByDescending<OperationDetail> {
  (if (it.merchant.paymentName()==name) 8 else 0) +
   (if (it.paymentMinor()==amount) 4 else 0) + (if (it.accountId==accountId) 2 else 0)
 }.thenBy { minOf(dateDistance(it.date,date),dateDistance(it.date,occurrence.dueDate)) }.thenByDescending { it.date })
}

internal fun likelyPayment(movement: OperationDetail, occurrence: PlannedOccurrence, paymentDate: String, paymentMinor: Long): Boolean {
 val age = minOf(dateDistance(movement.date,paymentDate),dateDistance(movement.date,occurrence.dueDate))
 return age <= 14 && (movement.merchant.paymentName()==occurrence.name.paymentName() ||
  (age<=3 && movement.paymentMinor()==paymentMinor))
}

internal data class ExpenseMatches(val movement: OperationDetail?, val occurrences: List<PlannedOccurrence>)

internal fun expenseMatches(command: F05Command.Record, ledger: F05Snapshot, plan: F06Snapshot): ExpenseMatches {
 val account = ledger.accounts.firstOrNull { it.id==command.accountId } ?: return ExpenseMatches(null,emptyList())
 val minor = command.exchange?.originalMinor ?: abs(command.amountMinor)
 val currency = command.exchange?.currency ?: account.currency
 val name = command.merchant.paymentName()
 val movement = ledger.operations.asSequence().filter {
  !it.voided && it.type=="EXPENSE" && it.accountId==account.id &&
   (it.exchange?.currency ?: account.currency)==currency && it.paymentMinor()==minor &&
   it.merchant.paymentName()==name && dateDistance(it.date,command.date)<=3
 }.minByOrNull { dateDistance(it.date,command.date) }
 val occurrences = plan.occurrences.filter {
  it.nature in setOf(PlanNature.FIXED,PlanNature.SUBSCRIPTION) && it.currency==currency &&
   minor in 1..it.paymentPendingMinor && dateDistance(it.dueDate,command.date)<=21 &&
   (it.name.paymentName()==name || (it.paymentPendingMinor==minor && dateDistance(it.dueDate,command.date)<=3))
 }.sortedWith(compareByDescending<PlannedOccurrence> {
  (if (it.name.paymentName()==name) 8 else 0) +
   (if (it.paymentPendingMinor==minor) 4 else 0) + (if (it.suggestedAccountId==account.id) 2 else 0)
 }.thenBy { dateDistance(it.dueDate,command.date) })
 return ExpenseMatches(movement,occurrences)
}

@Composable
internal fun PaymentChoiceDialog(
 title: String,
 suggested: Pair<String,String>,
 alternatives: List<Pair<String,String>>,
 confirmLabel: String,
 differentLabel: String,
 dismiss: () -> Unit,
 onSelect: (String) -> Unit,
 onDifferent: () -> Unit,
) {
 var showAlternatives by remember(suggested.first) { mutableStateOf(false) }
 var selected by remember(suggested.first) { mutableStateOf(suggested.first) }
 AlertDialog(
  onDismissRequest = dismiss,
  title = { Text(title) },
  text = {
   Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Panel { Text((listOf(suggested)+alternatives).first { it.first==selected }.second) }
    if (alternatives.isNotEmpty()) {
     TextButton(onClick = { showAlternatives = !showAlternatives }) { Text(localized("Elegir otra coincidencia")) }
     if (showAlternatives) (listOf(suggested)+alternatives).forEach { option ->
      Action(option.second, onClick = { selected = option.first; showAlternatives = false })
     }
    }
    Action(differentLabel, onClick = onDifferent)
   }
  },
  dismissButton = { TextButton(onClick = dismiss) { Text(localized("Volver")) } },
  confirmButton = { TextButton(onClick = { onSelect(selected) }) { Text(confirmLabel) } },
 )
}

@Composable
internal fun ExpenseRateFields(fields: Fields, currency: Currency, account: Currency, minor: Long?, rateDefault: String = "") {
 fields.text("expenseRate",localized("Tipo de cambio manual · US$ 1 = ₡"),rateDefault,numeric = true)
 if (minor!=null && minor>0) {
  val exchange = ExpenseExchange(currency,minor,fields.value("expenseRate",rateDefault))
  val debit = runCatching { exchange.debitMinor() }.getOrNull()
  Panel {
   Text(localized("Importe original: {0}",money(minor,currency)))
   Text(if (debit!=null) localized("Sale de la cuenta: {0}",money(debit,account)) else localized("Ingresá un tipo de cambio positivo."))
  }
 }
}

internal fun ExpenseExchange.validDebit(): Long = runCatching { debitMinor() }.getOrElse {
 throw IllegalArgumentException(localized("Ingresá un tipo de cambio positivo que produzca un débito válido."))
}
