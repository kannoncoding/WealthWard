package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kannoncoding.wealthward.domain.*
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

private fun accountTypeChoices(): List<Pair<String, String>> = listOf(
 "CASH" to localized("Cuenta bancaria de débito"),
 CashAccountSubtype.SAVINGS.name to localized("Ahorros"),
 CashAccountSubtype.PENSION.name to localized("Pensión"),
 CashAccountSubtype.ASSOCIATION.name to localized("Asociación"),
 "PHYSICAL_CASH" to localized("Efectivo físico"),
 "LIABILITY" to localized("Tarjeta de crédito · deuda"),
 CashAccountSubtype.OTHER.name to localized("Otro"),
)

private fun AccountDetail.accountTypeChoice(): String = when {
 cashSubtype != null -> cashSubtype.name
 expenseMethod == ExpenseMethod.CASH -> "PHYSICAL_CASH"
 else -> kind
}

internal fun AccountDetail.accountTypeLabel(): String =
 customTypeName ?: accountTypeChoices().firstOrNull { it.first == accountTypeChoice() }?.second.orEmpty()

internal class Fields(val draft: Drafts, val busy: Boolean) {
 fun value(key: String, default: String = "") = draft.get(key, default)
 fun required(key: String, label: String, default: String = ""): String = value(key, default).trim().also { require(it.isNotBlank()) { localized("Completa {0}.", label) } }
 fun amount(key: String = "amount", label: String = localized("importe"), default: String = "", allowZero: Boolean = false, signed: Boolean = false): Long {
  val raw = required(key, label, default).replace('−', '-')
  val minor = try { BigDecimal(raw).setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact() } catch (_: Exception) { throw IllegalArgumentException(localized("Revisa {0}: usa números y como máximo dos decimales, con punto decimal.", label)) }
  if (signed) {
   require(minor != Long.MIN_VALUE && (allowZero || minor != 0L)) { localized("Ingresa un monto distinto de cero dentro del rango permitido.") }
  } else {
   require(if (allowZero) minor >= 0 else minor > 0) { localized("El {0} debe ser {1}.", label, if (allowZero) localized("cero o positivo") else localized("positivo")) }
  }
  return minor
 }
 fun date(key: String = "date", default: String = today()): String = required(key, localized("fecha"), default).also { try { LocalDate.parse(it) } catch (_: Exception) { throw IllegalArgumentException(localized("Elige una fecha válida.")) } }
 fun optionalDate(key: String, default: String = ""): String? = value(key, default).trim().ifBlank { null }?.also { try { LocalDate.parse(it) } catch (_: Exception) { throw IllegalArgumentException(localized("Elige una fecha válida.")) } }
 @Composable fun calendar(key: String, label: String, default: String = "", optional: Boolean = false, required: Boolean = false, error: String? = null, emptyLabel: String = localized("Elegir fecha")) {
  val storageKey = "${draft.scope}:$key"
  LaunchedEffect(storageKey) { if (!draft.values.containsKey(storageKey)) draft.values[storageKey] = default }
  key(storageKey) { CalendarDateField(label, value(key, default), enabled = !busy, optional = optional, required = required, error = error, emptyLabel = emptyLabel) { draft.set(key, it) } }
 }
 @Composable fun text(key: String, label: String, default: String = "", numeric: Boolean = false, lines: Int = 1, signed: Boolean = false, required: Boolean = false, error: String? = null, prefix: (@Composable () -> Unit)? = null) {
  val storageKey = "${draft.scope}:$key"
  LaunchedEffect(storageKey) { if (!draft.values.containsKey(storageKey)) draft.values[storageKey] = default }
  input(value(key, default), label, numeric, lines, prefix = prefix, signed = signed, required = required, error = error) { draft.set(key, it) }
 }
 @Composable fun input(value: String, label: String, numeric: Boolean = false, lines: Int = 1, prefix: (@Composable () -> Unit)? = null, signed: Boolean = false, required: Boolean = false, error: String? = null, placeholder: String? = null, trailingIcon: (@Composable () -> Unit)? = null, onChange: (String) -> Unit) {
  val displayLabel = if (required) "$label *" else label
  val fieldLabel: (@Composable () -> Unit)? = if (prefix == null || required) ({ Text(displayLabel) }) else null
  if (prefix != null && !required) Text(displayLabel, style = MaterialTheme.typography.labelLarge)
  val supportingText: (@Composable () -> Unit)? = error?.let { { Text(it) } }
  val placeholderContent: (@Composable () -> Unit)? = placeholder?.let { { Text(it) } }
  val sign = if (signed) parseFxDecimal(value, signed = true)?.signum() else null
  val style = LocalTextStyle.current
  OutlinedTextField(value, onChange, label = fieldLabel, prefix = prefix, enabled = !busy,
   trailingIcon = trailingIcon, placeholder = placeholderContent, supportingText = supportingText, isError = error != null,
   modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { contentDescription = label },
   singleLine = lines == 1, minLines = lines, textStyle = if (sign == null) style else style.copy(color = LocalPalette.current.balanceColor(sign)), keyboardOptions = KeyboardOptions(keyboardType = if (numeric && !signed) KeyboardType.Decimal else KeyboardType.Text))
 }
 @Composable fun choice(key: String, label: String, choices: List<Pair<String, String>>, default: String = "", visible: Boolean = true, required: Boolean = false, error: String? = null): String {
  val validDefault = default.takeIf { id -> choices.any { it.first == id } } ?: choices.firstOrNull()?.first.orEmpty()
  val selected = value(key, validDefault).takeIf { id -> choices.any { it.first == id } } ?: validDefault
  if (!visible) return selected
  var expanded by remember { mutableStateOf(false) }
  Column {
   if (!required) Text(label, style = MaterialTheme.typography.labelLarge)
   Box {
    OutlinedButton(onClick = { expanded = true }, enabled = !busy && choices.isNotEmpty(), colors = outlineActionColors(), modifier = Modifier.fillMaxWidth().heightIn(min = if (required) 56.dp else 48.dp).semantics { contentDescription = label }) {
     val selectedLabel = choices.find { it.first == selected }?.second ?: localized("Sin opciones elegibles")
     if (required) {
      Column(Modifier.weight(1f)) {
       Text("$label *", style = MaterialTheme.typography.labelMedium)
       Text(selectedLabel, style = MaterialTheme.typography.bodyLarge)
      }
      Text("⌄")
     } else Text(selectedLabel)
    }
    DropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
     choices.forEach { (id, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { draft.set(key, id); expanded = false }, modifier = Modifier.heightIn(min = 48.dp)) }
    }
   }
   error?.let { InlineFieldError(it) }
  }
  return selected
 }
 @Composable fun check(key: String, label: String, default: Boolean = false, visible: Boolean = true): Boolean {
  val checked = value(key, default.toString()) == "true"
  if (visible) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled = !busy, role = Role.Checkbox, onValueChange = { draft.set(key, it.toString()) }), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Checkbox(checked, null, enabled = !busy); Text(label, modifier = Modifier.weight(1f)) }
  return checked
 }
 @Composable fun account(key: String, label: String, accounts: List<AccountDetail>, default: String = "", required: Boolean = false, error: String? = null): String = choice(key, label, accounts.map { it.id to "${it.name} · ${it.currency}${if (it.kind == "LIABILITY") localized(" · Crédito") else ""}${if (it.archived) localized(" · Archivada") else ""}" }, default, required = required, error = error)
}

private class FxTransferFields(private val fields: Fields, private val origin: Currency, private val target: Currency) {
 private val inputKey = "fxAmount-${origin.name}-${target.name}"
 private val sideKey = "$inputKey-side"
 private val inputCurrency get() = if (fields.value(sideKey) == target.name) target else origin
 private fun rate(): CrcPerUsdRate {
  val value = parseFxDecimal(fields.value("crcPerUsd"))
  require(value != null && value.signum() > 0) { localized("Ingresa un tipo de cambio manual positivo.") }
  return CrcPerUsdRate(value)
 }
 private fun amount(): Money {
  val value = parseFxDecimal(fields.value(inputKey), signed = true)
  val minor = value?.let { runCatching { it.movePointRight(2).longValueExact() }.getOrNull() }
  require(minor != null && minor != 0L && minor != Long.MIN_VALUE) { localized("Ingresa un monto distinto de cero con máximo dos decimales.") }
  return Money(minor, inputCurrency)
 }

 fun displayedAmount(currency: Currency): String = if (currency == inputCurrency) fields.value(inputKey) else runCatching {
  rate().convert(amount()).decimal().abs().toPlainString()
 }.getOrDefault("")

 fun editAmount(currency: Currency, value: String) {
  fields.draft.set(sideKey, currency.name)
  fields.draft.set(inputKey, value)
 }

 @Composable fun Show() {
  fields.input(fields.value("crcPerUsd"), localized("Tipo de cambio manual"), numeric = true, prefix = { Text("\$1 USD = ₡") }) {
   fields.draft.set("crcPerUsd", it)
  }
  val input = inputCurrency
  val converted = runCatching {
   rate().convert(amount()).decimal().abs().toPlainString()
  }.getOrDefault("")
  fields.input(if (input == origin) fields.value(inputKey) else converted, localized("Monto de salida ({0})", origin), numeric = true, signed = true) {
   fields.draft.set(sideKey, origin.name)
   fields.draft.set(inputKey, it)
  }
  fields.input(if (input == target) fields.value(inputKey) else converted, localized("Monto recibido ({0})", target), numeric = true, signed = true) {
   fields.draft.set(sideKey, target.name)
   fields.draft.set(inputKey, it)
  }
 }

 private fun convertedAmounts(): Pair<Money, Money> {
  val rate = rate()
  val entered = amount()
  val converted = rate.convert(entered.copy(minor = kotlin.math.abs(entered.minor)))
  require(converted.minor > 0L) { localized("Los dos montos deben ser distintos de cero.") }
  return (if (entered.currency == origin) entered else converted) to
   (if (entered.currency == target) entered else converted)
 }

 fun isValid() = runCatching { convertedAmounts(); fields.date() }.isSuccess

 fun command(source: String, destination: String): F05Command.Transfer {
  val (sent, received) = convertedAmounts()
  return F05Command.Transfer(fields.draft.request(), source, destination, sent.minor, received.minor, fields.date(),
   rate = rate().destinationPerOrigin(origin), rateSource = "Manual", notes = fields.value("notes"))
 }
}

@Composable
internal fun CurrencyConversionContent(
 snapshot: F05Snapshot, draft: Drafts, busy: Boolean,
 onCreate: (Currency, String) -> Unit, onSubmit: (F05Command.Transfer) -> Unit,
) {
 val accounts = snapshot.accounts.filter { !it.archived && it.kind == "CASH" }
 val origin = accounts.find { it.id == draft.get("source") }
 val destinations = if (origin == null) emptyList() else accounts.filter { it.currency != origin.currency }
 val target = destinations.find { it.id == draft.get("destination") }
 val picker = draft.get("picker")
 val f = Fields(draft, busy)
 if (picker.isNotEmpty()) {
  val choosingDestination = picker == "destination"
  if (choosingDestination && origin != null) ConversionHint(localized("Origen: {0}", "${origin.name} · ${origin.currency}"))
  val options = if (choosingDestination) destinations else accounts
  options.forEach { account ->
   val choose: () -> Unit = {
    if (!choosingDestination && account.currency == target?.currency) draft.set("destination", "")
    draft.set(picker, account.id)
    draft.set("picker", "")
   }
   ConversionRow(account.currency.name, account.name, onClick = choose.takeUnless { busy })
  }
  if (options.isEmpty()) {
   val currency = if (choosingDestination && origin != null) Currency.entries.first { it != origin.currency } else Currency.CRC
   ConversionHint(localized("Creá una cuenta compatible para continuar."))
   WorkspaceAction(localized("Crear cuenta en {0}", currency.name), primary = true, enabled = !busy) { onCreate(currency, picker) }
  }
  return
 }
 val pickOrigin: () -> Unit = { draft.set("picker", "source") }
 val pickDestination: () -> Unit = { draft.set("picker", "destination") }
 ConversionRow(localized("Cuenta de origen"), origin?.let { "${it.name} · ${it.currency}" } ?: localized("Seleccionar cuenta"),
  onClick = pickOrigin.takeUnless { busy })
 ConversionRow(localized("Cuenta de destino"), target?.let { "${it.name} · ${it.currency}" }
  ?: localized(if (origin == null) "Elegí primero la cuenta de origen" else "Seleccionar cuenta"),
  onClick = pickDestination.takeUnless { busy || origin == null })
 if (origin == null || target == null) {
  ConversionHint(localized("Seleccioná dos cuentas de monedas distintas."))
  return
 }
 val amounts = FxTransferFields(f, origin.currency, target.currency)
 Text("${origin.currency} → ${target.currency}", color = WorkspaceColors.accent,
  style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
 ConversionInput(localized("Importe que sale"), amounts.displayedAmount(origin.currency),
  if (origin.currency == Currency.CRC) "₡" else "US$", !busy) { amounts.editAmount(origin.currency, it) }
 ConversionInput(localized("Importe que entra"), amounts.displayedAmount(target.currency),
  if (target.currency == Currency.CRC) "₡" else "US$", !busy) { amounts.editAmount(target.currency, it) }
 val rateLabel = localized("Tipo de cambio manual")
 val rateStyle = MaterialTheme.typography.bodyMedium.copy(color = WorkspaceColors.muted, fontSize = 13.sp, lineHeight = 16.sp)
 Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
  Text("$rateLabel · US$ 1 = ₡", style = rateStyle)
  BasicTextField(draft.get("crcPerUsd"), { draft.set("crcPerUsd", it) },
   Modifier.weight(1f).heightIn(min = 24.dp).semantics { contentDescription = rateLabel },
   enabled = !busy, textStyle = rateStyle, cursorBrush = SolidColor(WorkspaceColors.accent),
   keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
   decorationBox = { inner ->
    Box(contentAlignment = Alignment.CenterStart) {
     if (draft.get("crcPerUsd").isBlank()) Text(localized("Ingresar"), style = rateStyle)
     inner()
    }
   })
 }
 val valid = amounts.isValid()
 WorkspaceAction("Confirmar conversión", primary = true, enabled = !busy && valid) {
  onSubmit(amounts.command(origin.id, target.id))
 }
 var more by rememberSaveable { mutableStateOf(false) }
 CompactRecordAction(localized(if (more) "Menos opciones" else "Más opciones"), enabled = !busy) { more = !more }
 if (more) {
  f.calendar("date", localized("Fecha"), today())
  f.text("notes", localized("Notas (opcional)"), lines = 2)
 }
}

@Composable
internal fun CurrencyConversionReceipt(sent: String, received: String, back: () -> Unit) {
 ConversionRow(localized("Importe que salió"), sent)
 ConversionRow(localized("Importe que entró"), received)
 WorkspaceAction("Volver a Movimientos", primary = true, action = back)
}

@Composable
private fun ConversionHint(text: String) {
 Text(text, color = WorkspaceColors.muted, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 16.sp))
}

@Composable
private fun ConversionRow(label: String, value: String, onClick: (() -> Unit)? = null) {
 ConversionCard(label, onClick) {
  Text(value, color = WorkspaceColors.ink, style = MaterialTheme.typography.titleMedium.copy(lineHeight = 18.sp))
 }
}

@Composable
private fun ConversionInput(label: String, value: String, prefix: String, enabled: Boolean, onChange: (String) -> Unit) {
 val color = WorkspaceColors.ink
 val style = MaterialTheme.typography.titleMedium.copy(color = color, lineHeight = 18.sp)
 ConversionCard(label) {
  Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
   Text(prefix, style = style)
   BasicTextField(value, onChange, Modifier.weight(1f).semantics { contentDescription = label },
    enabled = enabled, textStyle = style, cursorBrush = SolidColor(WorkspaceColors.accent),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
  }
 }
}

@Composable
private fun ConversionCard(label: String, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
 val colors = WorkspaceColors
 val click = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
 Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).panelShape(colors.fill, radius = 12)
  .border(1.dp, colors.outline, RoundedCornerShape(12.dp * LocalUiSize.current.spacingScale)).then(click)
  .padding(horizontal = 15.dp, vertical = 9.dp),
  horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
  Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
   ConversionHint(label)
   content()
  }
  if (onClick != null) Text("›", color = colors.accent, fontSize = 23.sp)
 }
}

@Composable internal fun F05Form(action: String, subject: String, snapshot: F05Snapshot, draft: Drafts, busy: Boolean, onError: (String) -> Unit, onSubmit: (F05Command) -> Unit, onCancel: () -> Unit, preview: suspend (List<ImportRow>) -> List<ImportIssue>, plan: F06Snapshot = F06Snapshot(), onCreateCard: (() -> Unit)? = null, reconciliationPreview: (suspend (F05Command.Reconcile) -> ReconciliationDetail)? = null, onLinkPayment: ((F06Command.LinkPayment) -> Unit)? = null) {
 val f = Fields(draft, busy)
 if (action == "credit" && snapshot.accounts.none { !it.archived && it.kind == "LIABILITY" } && onCreateCard != null) {
  f.text("merchant", localized("Descripción"))
  f.text("amount", localized("Monto"), numeric = true, signed = true)
  f.calendar("date", localized("Fecha"), today())
  val palette = LocalPalette.current
  Panel {
   Text(localized("Todavía no tenés tarjetas"), style = MaterialTheme.typography.titleMedium)
   Text(localized("Creá una tarjeta para registrar esta compra."))
   Button(
    onClick = onCreateCard, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    colors = ButtonDefaults.buttonColors(
     containerColor = palette.insetButtonFill,
     contentColor = palette.ink,
    ),
   ) { Text(localized("Crear tarjeta")) }
  }
  return
 }
 val operation = snapshot.operations.find { it.id == subject }
 val selectedFund = snapshot.funds.find { it.id == subject && !it.archived }
 var pendingExpense by remember(action, subject) { mutableStateOf<Pair<F05Command, List<ReserveUsePreview>>?>(null) }
 var expenseForReview by remember(action, subject) { mutableStateOf<F05Command.Record?>(null) }
 var transferForReview by remember(action, subject) { mutableStateOf<F05Command.Transfer?>(null) }
 val basicExpense = action == "expense"
 var triedBasicSave by remember(action, subject) { mutableStateOf(false) }
 val primaryAccount = action == "account" && (subject == "summary-first-account" ||
  subject.startsWith("saving-origin:") || subject.startsWith("debt-origin:"))
 val method = if (basicExpense) {
  val active = snapshot.accounts.filterNot { it.archived }
  val methods = ExpenseMethod.entries.filter { method -> active.any { it.expenseMethod == method } }
  val suggested = active.find { it.id == draft.get("account", subject) }?.expenseMethod
  val selected = f.choice("expenseMethod", localized("¿Cómo pagaste?"),
   methods.map { it.name to it.label() }, suggested?.name.orEmpty())
  if (ExpenseMethod.CARD !in methods && onCreateCard != null) {
   CompactRecordAction(localized("Crear tarjeta"), enabled = !busy, onClick = onCreateCard)
  }
  methods.find { it.name == selected }
 } else null
 val submission = when (action) {
  "account", "editAccount", "deleteCategory", "editCategory", "rename", "archive", "editFund", "deleteFund" -> AccountFormFields(action, subject, snapshot, f)
  "expense", "expenseFund", "income", "credit", "correct" -> RecordFormFields(action, subject, snapshot, f, plan, triedBasicSave, method)
  "void", "refund", "correctTransfer", "transfer", "withdraw", "fx", "payment", "moveReserve" -> TransferFormFields(action, subject, snapshot, f)
  "apartMoney", "reserve", "release", "redistribute" -> ReserveFormFields(action, subject, snapshot, f)
  "deleteReconciliation", "reconcile", "editReconciliation", "resolve", "hold", "confirmHold", "releaseHold" -> ReconciliationFormFields(action, subject, snapshot, f, onSubmit, onCancel, reconciliationPreview)
  "import" -> {
   ImportForm(snapshot, draft, busy, onError, onSubmit, preview)
   F05Submission()
  }
  else -> F05Submission()
 }
 val command = submission.command
 fun submitExpense(value: F05Command, expense: F05Command.Record?) {
  if (expense != null && expense.confirmedReserveUses.isNotEmpty()) {
   val account = snapshot.accounts.first { it.id == expense.accountId }
   val original = operation?.takeIf { value is F05Command.Correct }
   val uses = expense.confirmedReserveUses.mapNotNull { use ->
    val previous = original.reserveRestored(account.id, use.purposeId)
    val additional = expense.splits.reserveTotal(use.purposeId) - previous
    val name = selectedFund?.name ?: account.reserves.find { it.purposeId == use.purposeId }?.name.orEmpty()
    ReserveUsePreview(name, use.balanceMinor - previous, additional).takeIf { additional > 0L }
   }
   pendingExpense = value to uses
  } else onSubmit(value)
 }
 if (command != null) Button(onClick = {
  if (basicExpense) {
   triedBasicSave = true
   if (!submission.basicExpenseValid) return@Button
  }
  try {
   val value = command()
   if (action == "transfer" && value is F05Command.Transfer) {
    transferForReview = value
    return@Button
   }
   val expense = when (value) {
    is F05Command.Record -> value
    is F05Command.Correct -> value.replacement
    else -> null
   }
   val matches = (value as? F05Command.Record)?.takeIf { basicExpense && it.type == "EXPENSE" && !it.previouslyDeducted }?.let { expenseMatches(it,snapshot,plan) }
   if (matches!=null && (matches.movement!=null || matches.occurrences.isNotEmpty())) expenseForReview = value as F05Command.Record
   else submitExpense(value,expense)
  } catch (e: Exception) { onError(userError(e)) }
 }, enabled = !busy && submission.enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
  colors = if (basicExpense || action == "credit" || primaryAccount) ButtonDefaults.buttonColors(
   containerColor = LocalPalette.current.classicColor(Turquoise, LocalPalette.current.accent),
   contentColor = LocalPalette.current.classicColor(androidx.compose.ui.graphics.Color(0xFF161616), LocalPalette.current.onAccent)
  ) else ButtonDefaults.buttonColors()
 ) { Text(if (busy) localized("Guardando…") else submission.label) }
 transferForReview?.let { transfer ->
  val source = snapshot.accounts.firstOrNull { it.id == transfer.sourceId && !it.archived }
  val target = snapshot.accounts.firstOrNull { it.id == transfer.destinationId && !it.archived }
  val dismiss = { transferForReview = null }
  if (source != null && target != null) AlertDialog(
   onDismissRequest = dismiss,
   title = { Text(transferLabel(source, target)) },
   text = {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
     Text(localized("Sale de {0} · {1}", source.name, money(kotlin.math.abs(transfer.amountMinor), source.currency)))
     Text(localized("Llega a {0} · {1}", target.name, money(kotlin.math.abs(transfer.destinationMinor), target.currency)))
     if (transfer.rate != null) Text(localized("Tipo de cambio manual · US$ 1 = ₡ {0}", draft.get("crcPerUsd")))
     if (transfer.feeMinor > 0L) Text(localized("Comisión adicional · {0}", money(transfer.feeMinor, source.currency)))
     Text(ledgerDate(transfer.date))
     Text(localized("El dinero se mueve entre tus cuentas sin duplicar ingresos ni gastos."))
    }
   },
   confirmButton = { TextButton(enabled = !busy, onClick = { dismiss(); onSubmit(transfer) }) { Text(localized("Confirmar operación")) } },
   dismissButton = { TextButton(onClick = dismiss) { Text(localized("Volver")) } },
  )
 }
 pendingExpense?.let { (value, uses) ->
  val expense = if (value is F05Command.Correct) value.replacement else value as F05Command.Record
  val account = snapshot.accounts.first { it.id == expense.accountId }
  ReserveUseDialog(account, uses, dismiss = { pendingExpense = null },
   confirm = { pendingExpense = null; onSubmit(value) })
 }
 expenseForReview?.let { expense ->
  val matches = expenseMatches(expense,snapshot,plan)
  val account = snapshot.accounts.firstOrNull { it.id==expense.accountId }
  val movement = matches.movement
  val occurrences = matches.occurrences
  val different = {
   expenseForReview = null
   submitExpense(expense,expense)
  }
  val dismiss = { expenseForReview = null }
  if (movement!=null && account!=null) {
   val bill = if (onLinkPayment!=null) occurrences.firstOrNull {
    matchingPayments(snapshot,plan,it).any { candidate -> candidate.id==movement.id }
   } else null
   val currency = movement.exchange?.currency ?: account.currency
   val options = bill?.let { matchingPayments(snapshot,plan,it,account.id,movement.paymentMinor(),expense.date) }.orEmpty()
   PaymentChoiceDialog(localized("¿Ya registraste este pago en WealthWard?"),
    movement.id to paymentOption(movement,snapshot,currency),
    options.filter { it.id!=movement.id }.map { it.id to paymentOption(it,snapshot,currency) },
    localized(if (bill!=null) "Vincular movimiento a {0}" else "Usar movimiento existente",bill?.displayName().orEmpty()),
    localized("Registrar un gasto distinto"),dismiss,onSelect = { id ->
     expenseForReview = null
     if (bill!=null) onLinkPayment?.invoke(F06Command.LinkPayment(draft.request(),bill.id,id)) else onCancel()
    },onDifferent = different)
  } else if (occurrences.isNotEmpty()) {
   val options = occurrences.map { it.id to "${it.displayName()} · ${it.dueDate} · ${money(it.paymentPendingMinor,it.currency)}" }
   PaymentChoiceDialog(localized("¿Este gasto paga una factura?"),options.first(),options.drop(1),
    localized("Guardar y vincular factura"),localized("Registrar un gasto distinto"),dismiss,
    onSelect = { id ->
     expenseForReview = null
     val linked = expense.copy(linkedOccurrenceId = id, linkedOccurrenceMinor = expense.exchange?.originalMinor ?: kotlin.math.abs(expense.amountMinor))
     submitExpense(linked,linked)
    },onDifferent = different)
  }
 }
 if (submission.showCancel) Action(localized("Cancelar"), !busy, onClick = onCancel)
}

private data class F05Submission(
 val command: (() -> F05Command)? = null,
 val label: String = localized("Guardar"),
 val enabled: Boolean = true,
 val basicExpenseValid: Boolean = true,
 val showCancel: Boolean = true,
)

@Composable
private fun AccountFormFields(action: String, subject: String, snapshot: F05Snapshot, f: Fields): F05Submission {
 val draft = f.draft
 val active = snapshot.accounts.filter { !it.archived }
 val cash = active.filter { it.kind != "LIABILITY" }
 val selectedAccount = snapshot.accounts.find { it.id == subject }
 val selectedFund = snapshot.funds.find { it.id == subject && !it.archived }
 val firstSummaryAccount = action == "account" && subject == "summary-first-account"
 var command: (() -> F05Command)? = null
 var saveLabel = localized("Guardar")
 when (action) {
  "account" -> {
   val movementAccount = subject.takeIf { it.startsWith("movement-origin:") }?.split(':')
   val guidedCard = movementAccount?.getOrNull(1) == "card"
   val linkedCurrency = (movementAccount?.getOrNull(2) ?: subject.substringAfter(':', "").takeIf {
    subject.startsWith("saving-origin:") || subject.startsWith("debt-origin:")
   })?.let { name -> Currency.entries.find { it.name == name } }
   val simpleAccount = firstSummaryAccount || linkedCurrency != null
   f.text("name", localized("Nombre de la cuenta"))
   val type = when {
    subject == "credit-origin" || guidedCard -> "LIABILITY"
    linkedCurrency != null -> "CASH"
    else -> f.choice("kind", localized("Tipo"),
     accountTypeChoices().filterNot { firstSummaryAccount && it.first == "LIABILITY" })
   }
   val subtype = CashAccountSubtype.entries.find { it.name == type }
   val kind = if (subtype != null) "CASH" else type
   if (subtype == CashAccountSubtype.OTHER) f.text("customTypeName", localized("Nombre del tipo de cuenta"))
   val currency = linkedCurrency?.name?.also { Text(localized("Moneda: {0}", it)) }
    ?: f.choice("currency", localized("Moneda nativa"), Currency.entries.map { it.name to it.name })
   val product = if (kind == "PHYSICAL_CASH" || simpleAccount) "new" else {
    val compatibleProducts = snapshot.accounts.groupBy { it.productId }.filter { (id, accounts) ->
     !id.startsWith("cash") && accounts.all { it.kind == kind && it.currency.name != currency }
    }.map { (id, accounts) ->
     val account = accounts.first()
     id to "${account.name.substringBefore(" · ")} · ${account.currency}"
    }
    val choice = f.choice("product", localized("Agrupar en producto"), listOf("new" to localized("Crear producto separado")) + compatibleProducts)
    Text(localized("Agrupa las cuentas cuando son el mismo producto bancario. Puedes vincular dos cuentas de depósito o dos saldos de una tarjeta, uno en CRC y otro en USD. Para otra cuenta en la misma moneda, crea un producto separado."))
    choice
   }
   f.text("opening", when {
    kind == "LIABILITY" -> localized("Deuda inicial confirmada")
    simpleAccount -> localized("Saldo inicial")
    else -> localized("Saldo inicial confirmado")
   }, "0.00", true, signed = true)
   if (!simpleAccount) f.calendar("date", localized("Fecha de apertura"), today())
   val hidden = !simpleAccount && f.check("hiddenFromSummary", localized("Ocultar cuenta"))
   if (simpleAccount) saveLabel = localized("Crear cuenta")
   if (kind == "LIABILITY") f.text("limit", localized("Límite de crédito (no es efectivo)"), "0.00", true)
   command = {
    val id = draft.request()
    val productId = when {
     kind == "PHYSICAL_CASH" -> "cash-$id"
     product == "new" -> "product-$id"
     else -> product
    }
    val opening = f.amount("opening", localized("saldo de apertura"), "0.00", allowZero = true, signed = true)
    F05Command.CreateAccount(id, "account-$id", productId, f.required("name", localized("nombre")), Currency.valueOf(currency),
     if (kind == "PHYSICAL_CASH") "CASH" else kind, if (kind == "LIABILITY") -kotlin.math.abs(opening) else opening, f.date(),
     if (kind == "LIABILITY") f.amount("limit", localized("límite"), "0.00", true) else 0,
     subtype, if (subtype == CashAccountSubtype.OTHER) f.required("customTypeName", localized("el nombre del tipo de cuenta")) else null, hidden)
   }
  }
  "editAccount" -> {
   val current = selectedAccount
   if (current == null) {
    Text(localized("Cuenta no disponible."))
   } else {
    f.text("name", localized("Nombre de la cuenta"), current.name)
    val hidden = f.check("hiddenFromSummary", localized("Ocultar cuenta"), current.hiddenFromSummary)
    val currentType = current.accountTypeChoice()
    val currentKind = if (currentType == "PHYSICAL_CASH") currentType else current.kind
    val type = f.choice("kind", localized("Tipo"), accountTypeChoices(), currentType)
    val subtype = CashAccountSubtype.entries.find { it.name == type }
    val kind = if (subtype != null) "CASH" else type
    val customTypeDefault = current.customTypeName.orEmpty()
    if (subtype == CashAccountSubtype.OTHER) f.text("customTypeName", localized("Nombre del tipo de cuenta"), customTypeDefault)
    val currency = Currency.valueOf(f.choice("currency", localized("Moneda nativa"), Currency.entries.map { it.name to it.name }, current.currency.name))
    val currencyChanged = currency != current.currency
    f.calendar("date", localized("Fecha de apertura"), current.openingDate.orEmpty(), optional = current.openingDate == null)
    val limitDefault = if (currencyChanged) "" else decimal(current.creditLimitMinor)
    val limitKey = "limit-${currency.name}"
    if (kind == "LIABILITY") f.text(limitKey, localized("Límite de crédito · {0}", currency.name), limitDefault, true)
    val rateKey = "rate-${current.currency.name}-${currency.name}"
    if (currencyChanged) {
     Text(localized("Saldo actual: {0}", money(current.balanceMinor, current.currency)))
     f.text(rateKey, localized("Tipo de cambio manual · {0} por 1 {1}", currency.name, current.currency.name), numeric = true)
     val converted = f.value(rateKey).trim().toBigDecimalOrNull()?.takeIf { it.signum() > 0 }?.let { rate ->
      runCatching { Money(current.balanceMinor, current.currency).convert(currency, rate) }.getOrNull()
     }
     if (converted != null) Text(localized("Saldo convertido: {0}", money(converted.minor, converted.currency)))
    }
    if (currencyChanged || kind != currentKind) Text(localized("El cambio de moneda o tipo está disponible para cuentas sin movimientos ni referencias dependientes."))
    command = {
     val rate = if (currencyChanged) f.required(rateKey, localized("el tipo de cambio")).also { raw ->
      val value = raw.toBigDecimalOrNull()
      require(value != null && value.signum() > 0) { localized("Ingresa un tipo de cambio manual positivo.") }
      Money(current.balanceMinor, current.currency).convert(currency, value)
     } else null
     val openingDate = if (current.openingDate == null) f.optionalDate("date") else f.date("date", current.openingDate)
     val limit = if (kind == "LIABILITY") f.amount(limitKey, localized("límite"), limitDefault, allowZero = true) else 0L
     val customTypeName = if (subtype == CashAccountSubtype.OTHER) f.required("customTypeName", localized("el nombre del tipo de cuenta"), customTypeDefault) else null
     F05Command.EditAccount(draft.request(), subject, f.required("name", localized("nombre"), current.name), currency, kind,
      openingDate, limit, rate, current.currency, current.balanceMinor, subtype, customTypeName, hidden)
    }
   }
  }
  "deleteCategory" -> {
   val category = snapshot.categories.find { it.id == subject } ?: return F05Submission(showCancel = false)
   Text(category.name, style = MaterialTheme.typography.titleLarge)
   Text(localized("La categoría dejará de aparecer en los selectores. Se conservará en los registros existentes."))
   saveLabel = localized("Eliminar categoría")
   command = { F05Command.DeleteCategory(draft.request(), subject) }
  }
  "editCategory" -> {
   val category = snapshot.categories.find { it.id == subject } ?: return F05Submission(showCancel = false)
   f.text("name", localized("Nombre de la categoría"), category.name)
   command = { F05Command.RenameCategory(draft.request(), subject, f.required("name", localized("Nombre de la categoría"), category.name)) }
  }
  "rename" -> {
   Text(localized("{0} · {1}. La moneda y el tipo se conservan.", selectedAccount?.currency, selectedAccount?.accountTypeLabel()))
   f.text("name", localized("Nombre de la cuenta"), selectedAccount?.name.orEmpty())
   command = { F05Command.RenameAccount(draft.request(), subject, f.required("name", localized("nombre"), selectedAccount?.name.orEmpty())) }
  }
  "archive" -> {
   Text("${selectedAccount?.name}\n${if (selectedAccount?.archived == true) localized("Volverá a los selectores de nuevas operaciones.") else localized("Se conserva todo el historial. La cuenta dejará de aparecer en nuevas operaciones.")}")
   val confirmed = f.check("confirmed", localized("Confirmo este cambio"))
   command = { require(confirmed) { localized("Confirma el cambio de estado.") }; F05Command.ArchiveAccount(draft.request(), subject, selectedAccount?.archived != true) }
  }
  "editFund" -> if (selectedFund != null) {
   val fund = selectedFund
   f.text("name", localized("Nombre del fondo"), fund.name)
   val preferred = f.choice("preferredAccount", localized("Cuenta asociada"), listOf("" to localized("Sin cuenta preferida")) +
    cash.filter { fund.currency == null || it.currency == fund.currency }.map { it.id to "${it.name} · ${it.currency}" },
    fund.preferredAccountId.orEmpty())
   Text(localized("La cuenta asociada se usa como opción inicial. Para mover saldo reservado, usa Mover reserva."))
   val target = fund.targetMinor?.let(::decimal).orEmpty()
   if (fund.kind != ReserveFundKind.PURPOSE) {
    f.text("group", localized("Grupo visual"), fund.group.orEmpty())
    f.text("target", localized("Monto objetivo"), target, numeric = true)
   }
   val monthly = fund.monthlyMinor?.let(::decimal).orEmpty()
   if (fund.kind == ReserveFundKind.SAVING) {
    f.calendar("targetDate", localized("Fecha objetivo"), fund.targetDate.orEmpty(), optional = true, emptyLabel = localized("Sin fecha objetivo"))
    f.text("priority", localized("Prioridad (1 es la mayor)"), fund.priority.toString(), numeric = true)
    f.text("monthly", localized("Aporte mensual previsto"), monthly, numeric = true)
   }
   command = {
    F05Command.EditFund(draft.request(), fund.id, ReserveFundDetails(
     f.required("name", localized("nombre"), fund.name), preferred.ifBlank { null },
     group = fund.group?.let { f.required("group", localized("grupo visual"), it) },
     targetMinor = fund.targetMinor?.let { f.amount("target", localized("objetivo"), target) },
     targetDate = if (fund.kind == ReserveFundKind.SAVING) f.optionalDate("targetDate", fund.targetDate.orEmpty()) else fund.targetDate,
     priority = fund.priority?.let { f.value("priority", it.toString()).toIntOrNull() },
     monthlyMinor = if (fund.kind == ReserveFundKind.SAVING && f.value("monthly", monthly).isNotBlank())
      f.amount("monthly", localized("aporte mensual"), monthly, allowZero = true) else null,
    ))
   }
  }
  "deleteFund" -> if (selectedFund != null) {
   val funded = selectedFund.balances.any { it.minor != 0L }
   Text(selectedFund.name, style = MaterialTheme.typography.titleMedium)
   if (funded) Text(localized("Libera el saldo reservado antes de eliminar."))
   else {
    Text(localized("¿Eliminar este fondo con saldo cero? Se conservarán sus movimientos y vínculos."))
    val confirmed = f.check("confirmed", localized("Confirmar eliminación"))
    command = { require(confirmed) { localized("Confirma la eliminación.") }; F05Command.ArchiveFund(draft.request(), subject) }
    saveLabel = localized("Eliminar")
   }
  }
 }
 return F05Submission(command, label = saveLabel)
}

@Composable
private fun RecordFormFields(action: String, subject: String, snapshot: F05Snapshot, f: Fields, plan: F06Snapshot, triedBasicSave: Boolean, method: ExpenseMethod?): F05Submission {
 val draft = f.draft
 val busy = f.busy
 val active = snapshot.accounts.filter { !it.archived }
 val cash = active.filter { it.kind != "LIABILITY" }
 val credit = active.filter { it.kind == "LIABILITY" }
 val operation = snapshot.operations.find { it.id == subject }
 val selectedAccount = snapshot.accounts.find { it.id == subject }
 val selectedFund = snapshot.funds.find { it.id == subject && !it.archived }
 val basicExpense = action == "expense"
 var command: (() -> F05Command)? = null
 var saveLabel = localized("Guardar")
 var readyToSave = true
 var basicExpenseValid = true
 when (action) {
  "expense", "expenseFund", "income", "credit", "correct" -> {
   val type = when (action) {
    "income" -> "INCOME"
    "credit" -> "CREDIT_PURCHASE"
    "correct" -> operation?.type ?: "EXPENSE"
    else -> if (method == ExpenseMethod.CARD) "CREDIT_PURCHASE" else "EXPENSE"
   }
   val accounts = if (action == "expenseFund") cash.filter { account ->
    selectedFund?.balances?.any { it.accountId == account.id && it.minor > 0L } == true
   } else if (basicExpense) active.filter { it.expenseMethod == method }
   else if (type == "CREDIT_PURCHASE") credit else cash
   val accountError = if (basicExpense && accounts.isEmpty()) localized("Selecciona una cuenta elegible.") else null
   val accountLabel = when {
    type == "CREDIT_PURCHASE" -> localized("Tarjeta y moneda de la compra")
    basicExpense -> localized("Cuenta")
    else -> localized("Cuenta y moneda")
   }
   val accountKey = if (method == null || method == ExpenseMethod.ACCOUNT) "account" else "account-${method.name}"
   val account = f.account(accountKey, accountLabel, accounts,
    operation?.accountId ?: selectedAccount?.id ?: selectedFund?.preferredAccountId ?: f.value("account"),
    required = basicExpense, error = accountError.takeIf { triedBasicSave })
   val current = active.find { it.id == account }
   val advanced = !basicExpense || f.value("showExpenseOptions", "false") == "true"
   val amountDefault = operation?.let { decimal(it.exchange?.originalMinor ?: it.amountMinor) }.orEmpty()
   val dateDefault = operation?.date ?: today()
   val merchantDefault = operation?.merchant.orEmpty()
   val categoryDefault = operation?.category.orEmpty()
   val deductionKey = if (method == ExpenseMethod.CARD) "cardAlreadyDeducted" else "alreadyDeducted"
   val canDeduct = method != ExpenseMethod.CASH && type != "INCOME" && action != "expenseFund"
   val deducted = canDeduct && f.value(deductionKey, (operation?.previouslyDeducted == true).toString()) == "true"
   val originalCurrency = if (type=="EXPENSE" && !deducted && action!="expenseFund" && current!=null) {
    val choices = listOf("" to localized("Moneda de la cuenta")) + Currency.entries.map { it.name to it.name }
    val currency = f.choice("expenseCurrency",localized("Moneda del gasto"),choices,operation?.exchange?.currency?.name.orEmpty())
    Currency.entries.firstOrNull { it.name == currency } ?: current.currency
   } else current?.currency
   val crossCurrency = current!=null && originalCurrency!=null && current.currency!=originalCurrency
   val rateDefault = operation?.exchange?.rateCrcPerUsd.orEmpty()
   if (basicExpense) {
    val amountError = runCatching {
     f.amount(default = amountDefault, allowZero = deducted, signed = true)
    }.exceptionOrNull()?.message
    val merchantError = if (f.value("merchant", merchantDefault).isBlank()) localized("Completa {0}.", localized("comercio")) else null
    val categoryError = if (f.value("category", categoryDefault).isBlank()) localized("Seleccioná una categoría para guardar.") else null
    val dateError = runCatching { f.date(default = dateDefault) }.exceptionOrNull()?.message
    basicExpenseValid = listOf(accountError, amountError, merchantError, categoryError, dateError).all { it == null }
    val currencyPrefix: (@Composable () -> Unit)? = originalCurrency?.let { currency ->
     { Text(if (currency == Currency.CRC) "₡" else "US$") }
    }
    f.text("amount", localized("Monto/Importe"), amountDefault, numeric = true, signed = true,
     required = true, error = amountError.takeIf { triedBasicSave }, prefix = currencyPrefix)
    f.text("merchant", localized("Comercio"), merchantDefault, required = true, error = merchantError.takeIf { triedBasicSave })
    f.category("category", localized("Categoría"), snapshot.categories, categoryDefault, required = true, error = categoryError.takeIf { triedBasicSave })
    f.calendar("date", localized("Fecha"), dateDefault, required = true, error = dateError.takeIf { triedBasicSave })
    Action(localized("Más opciones"), !busy) { draft.set("showExpenseOptions", (!advanced).toString()) }
   }
   val alreadyDeducted = canDeduct && f.check(deductionKey, localized("El banco ya lo descontó"), operation?.previouslyDeducted == true, visible = advanced)
   if (method == ExpenseMethod.CARD && !alreadyDeducted) Text(localized("La compra aumenta la deuda de la tarjeta sin descontar efectivo. Pagar la tarjeta no registra otro gasto."))
   if (crossCurrency && current!=null && originalCurrency!=null)
    ExpenseRateFields(f,originalCurrency,current.currency,runCatching { kotlin.math.abs(f.amount(default = amountDefault,signed = true)) }.getOrNull(),rateDefault)
   if (advanced && alreadyDeducted) Text(localized("Se registrará el gasto sin volver a cambiar el saldo."))
   val funding = if (type == "CREDIT_PURCHASE" && !alreadyDeducted) f.choice("fundingAccount", localized("Origen previsto del pago (opcional)"), listOf("" to localized("Sin origen confirmado")) + cash.filter { it.currency == current?.currency }.map { it.id to "${it.name} · ${it.currency}" }, operation?.fundingAccountId.orEmpty()) else ""
   val fundingPurpose = if (type == "CREDIT_PURCHASE" && funding.isNotBlank()) f.choice("fundingPurpose", localized("Propósito previsto (no se consume al comprar)"), listOf("" to localized("Sin reserva prevista")) + cash.find { it.id == funding }?.reserves.orEmpty().map { it.purposeId to it.name }, operation?.fundingPurposeId.orEmpty()) else ""
   if (!basicExpense) {
    Text(localized("Moneda: {0}", current?.currency ?: localized("Selecciona una cuenta")) + if (type == "CREDIT_PURCHASE" && !alreadyDeducted) localized(" · La compra aumenta la deuda. El pago se registra por separado.") else "")
    f.text("amount", localized("Monto/Importe"), amountDefault, true, signed = true)
    f.calendar("date", localized("Fecha"), dateDefault)
    f.text("merchant", if (type == "INCOME") localized("Origen del ingreso") else localized("Comercio"), merchantDefault)
    f.category("category", localized("Categoría"), snapshot.categories, categoryDefault)
   }
   if (advanced) f.text("notes", localized("Notas (opcional)"), operation?.notes.orEmpty(), lines = 2)
   val editableSplits = operation?.splits.orEmpty().map { split ->
    if (operation?.scheduledSavingGoalId == null) split else split.copy(purposeId = null)
   }.let { splits -> if (operation?.scheduledSavingGoalId != null && splits.size == 1) emptyList() else splits }
   val count = f.value("splitCount", editableSplits.size.toString()).toIntOrNull() ?: 0
   val fundedBalances = current?.reserves.orEmpty().filter { it.minor > 0L }
   val wholePurpose = when {
    action == "expenseFund" -> selectedFund?.purposeId
    action == "expense" && type == "EXPENSE" && !alreadyDeducted && count == 0 -> f.choice("expensePurpose", localized("Financiación del gasto"),
     listOf("" to localized("Dinero sin asignar")) + fundedBalances.map { it.purposeId to "${it.name} · ${money(it.minor, current!!.currency)}" }, visible = advanced).ifBlank { null }
    else -> null
   }
   if (action == "expenseFund") Text(selectedFund?.name.orEmpty())
   if (advanced) Text(localized(if (crossCurrency) "Desglose por categoría · suma exacta al débito en la moneda de la cuenta" else "Desglose por categoría · suma exacta al Monto/Importe"), style = MaterialTheme.typography.titleMedium)
   val splitPurposes = mutableListOf<String?>()
   repeat(count) { index ->
    val initial = editableSplits.getOrNull(index)
    if (advanced) {
     f.category("splitCategory$index", localized("Categoría del desglose {0}", index + 1), snapshot.categories, initial?.category.orEmpty())
     f.text("splitAmount$index", localized("Monto/Importe del desglose {0}", index + 1), initial?.let { decimal(it.minor) }.orEmpty(), true, signed = true)
    }
    val purpose = if (wholePurpose != null) wholePurpose else if (!alreadyDeducted && type != "CREDIT_PURCHASE")
     f.choice("splitPurpose$index", localized("Propósito del desglose {0}", index + 1), listOf("" to localized("Sin reserva")) +
      (if (type == "EXPENSE" && action != "correct") fundedBalances else current?.reserves.orEmpty()).map { it.purposeId to it.name }, initial?.purposeId.orEmpty(), visible = advanced).ifBlank { null } else null
    splitPurposes.add(purpose)
    if (advanced) Action(localized("Quitar desglose {0}", index + 1), !busy) {
     for (j in index until count - 1) listOf("splitCategory", "splitAmount", "splitPurpose").forEach { key -> draft.set("$key$j", f.value("$key${j + 1}", editableSplits.getOrNull(j + 1)?.let { next -> when (key) { "splitCategory" -> next.category; "splitAmount" -> decimal(next.minor); else -> next.purposeId.orEmpty() } }.orEmpty())) }
     draft.set("splitCount", (count - 1).toString())
    }
   }
   if (advanced) Action(localized("Añadir desglose"), !busy) { draft.set("splitCount", (count + 1).toString()) }
   if (advanced && count > 0) {
    val total = runCatching {
     (0 until count).fold(0L) { sum, index ->
      val initial = editableSplits.getOrNull(index)?.let { decimal(it.minor) }.orEmpty()
      Math.addExact(sum, kotlin.math.abs(f.amount("splitAmount$index", localized("desglose"), initial, signed = true)))
     }
    }.getOrNull()
    Text(localized("Total del desglose: ") + total?.let { decimal(it) }.orEmpty())
   }
   if (action == "correct") { InfoCard(localized("El original se conserva"), localized("Se registra una corrección con trazabilidad. Las conciliaciones afectadas deberán revisarse otra vez."), 3); f.text("reason", localized("Motivo de la corrección"), lines = 2) }
   val recurringLink = if ((action == "credit" || method == ExpenseMethod.CARD) && !alreadyDeducted && current != null) {
    val purchaseMinor = runCatching { kotlin.math.abs(f.amount(signed = true)) }.getOrNull()
    val month = runCatching { java.time.YearMonth.from(LocalDate.parse(f.date())).toString() }.getOrNull()
    val link = CreditPurchaseRecurringLink(f, plan, current.currency, month, purchaseMinor)
    link.Show()
    saveLabel = localized("Confirmar compra")
    readyToSave = link.canConfirm
    link
   } else null
   command = {
    require(account.isNotBlank()) { localized("Selecciona una cuenta elegible.") }
    val entered = f.amount(default = amountDefault, allowZero = alreadyDeducted, signed = true)
    require(entered != Long.MIN_VALUE && (entered != 0L || alreadyDeducted)) { localized("Ingresa un importe distinto de cero.") }
    val exchange = if (crossCurrency && originalCurrency!=null) ExpenseExchange(originalCurrency,kotlin.math.abs(entered),f.value("expenseRate",rateDefault)) else null
    val amount = exchange?.validDebit() ?: entered
    val category = f.required("category", localized("categoría"), operation?.category.orEmpty())
    val splits = if (count == 0 && wholePurpose != null) listOf(ExpenseSplit(category, kotlin.math.abs(amount), wholePurpose))
     else (0 until count).map { i -> val initial = editableSplits.getOrNull(i); ExpenseSplit(f.required("splitCategory$i", localized("categoría del desglose"), initial?.category.orEmpty()), f.amount("splitAmount$i", localized("desglose"), initial?.let { decimal(it.minor) }.orEmpty(), signed = true), splitPurposes[i]) }
    if (splits.isNotEmpty()) require(splits.fold(0L) { sum, split -> Math.addExact(sum, kotlin.math.abs(split.minor)) } == kotlin.math.abs(amount)) { localized("La suma del desglose debe coincidir exactamente con el Monto/Importe.") }
    val original = operation?.takeIf { action == "correct" }
    val purposes = splits.mapNotNull { it.purposeId }.distinct()
    val needsConfirmation = type == "EXPENSE" && purposes.any { splits.reserveTotal(it) > original.reserveRestored(account, it) }
    val confirmed = if (needsConfirmation) purposes.map { purpose ->
     val liveBalance = current?.reserves?.firstOrNull { it.purposeId == purpose }?.minor ?: 0L
     // The ledger reverses the original before checking the replacement.
     val balance = Math.addExact(liveBalance, original.reserveRestored(account, purpose))
     require(splits.reserveTotal(purpose) <= balance) { localized("El importe supera el saldo reservado.") }
     ConfirmedReserveUse(purpose, balance)
    } else emptyList()
    val request = F05Command.Record(if (action == "correct") draft.request() + ":replacement" else draft.request(), account, type, amount, f.date(default = operation?.date ?: today()), f.required("merchant", localized("comercio u origen"), operation?.merchant.orEmpty()), category, f.value("notes", operation?.notes.orEmpty()), splits, operation?.bookedDate?.takeIf { it != operation.date }, funding.ifBlank { null }, fundingPurpose.ifBlank { null }, previouslyDeducted = alreadyDeducted, confirmedReserveUses = confirmed,
     linkedOccurrenceId = recurringLink?.occurrenceId, linkedOccurrenceMinor = recurringLink?.appliedMinor, exchange = exchange)
    if (action == "correct") F05Command.Correct(draft.request(), subject, request, f.required("reason", localized("motivo"))) else request
   }
  }
 }
 return F05Submission(command, label = saveLabel, enabled = readyToSave, basicExpenseValid = basicExpenseValid)
}

@Composable
private fun TransferFormFields(action: String, subject: String, snapshot: F05Snapshot, f: Fields): F05Submission {
 val draft = f.draft
 val busy = f.busy
 val active = snapshot.accounts.filter { !it.archived }
 val cash = active.filter { it.kind != "LIABILITY" }
 val credit = active.filter { it.kind == "LIABILITY" }
 val operation = snapshot.operations.find { it.id == subject }
 val selectedAccount = snapshot.accounts.find { it.id == subject }
 val selectedFund = snapshot.funds.find { it.id == subject && !it.archived }
 var command: (() -> F05Command)? = null
 when (action) {
  "void", "refund" -> {
   InfoCard(localized("Movimiento original"), localized("{0} · {1}\nMonto/Importe {2}\nReembolsado {3}\nEl original y su auditoría se conservan.", operation?.date, operation?.merchant, operation?.let { decimal(it.amountMinor) }, operation?.let { decimal(it.refundedMinor) }), 3)
   if (action == "refund") { f.text("amount", localized("Monto/Importe del reembolso parcial"), numeric = true); f.calendar("date", localized("Fecha"), today()) }
   f.text("reason", localized("Motivo obligatorio"), lines = 2)
   val confirmed = f.check("confirmed", if (action == "void") localized("Confirmo la anulación y revisión de conciliaciones afectadas") else localized("Confirmo el reembolso y su restitución de reserva"))
   command = { require(confirmed) { localized("Revisa la vista previa y confirma.") }; if (action == "void") F05Command.Void(draft.request(), subject, f.required("reason", localized("motivo"))) else F05Command.Refund(draft.request(), subject, f.amount(), f.date(), f.required("reason", localized("motivo")), null) }
  }
  "correctTransfer" -> {
   val prior = requireNotNull(operation)
   val origin = snapshot.accounts.firstOrNull { it.id == prior.accountId }
   val target = snapshot.accounts.firstOrNull { it.id == prior.destinationId }
   val originalDestination = requireNotNull(prior.destinationMinor)
   val sent = decimal(prior.amountMinor)
   val received = decimal(originalDestination)
   val sameCurrency = origin?.currency == target?.currency
   val payment = prior.type in setOf("CREDIT_PAYMENT", "FX_CREDIT_PAYMENT")
   val separateSource = !sameCurrency || prior.creditAllocations.any { it.sourceMinor != null && it.sourceMinor != it.minor }
   Text(localized("Salida {0} → Entrada {1}", origin?.name, target?.name))
   f.text("amount", localized("Monto/Importe real de salida"), sent, numeric = true, signed = true)
   if (!sameCurrency) f.text("destinationAmount", localized("Monto recibido ({0})", target?.currency), received, numeric = true, signed = true)
   if (payment) {
    Text(localized("Las aplicaciones a compras deben sumar exactamente el principal del pago."))
    Text(localized("Usa cero para quitar una aplicación de este pago."))
    prior.creditAllocations.forEachIndexed { index, allocation ->
     val purchase = snapshot.operations.firstOrNull { it.id == allocation.purchaseId }
     Text(if (purchase == null) localized("Principal inicial") else "${purchase.date} · ${purchase.merchant}")
     f.text("correctionAllocation$index", localized("Monto aplicado ({0})", target?.currency), decimal(allocation.minor), numeric = true)
     if (separateSource) f.text("correctionSource$index", localized("Monto de salida aplicado ({0})", origin?.currency),
      decimal(allocation.sourceMinor ?: allocation.minor), numeric = true)
    }
   }
   f.text("reason", localized("Motivo de la corrección"), lines = 2)
   command = {
    val amount = f.amount(default = sent, signed = true)
    val destinationAmount = if (sameCurrency) {
     if (originalDestination < 0) -kotlin.math.abs(amount) else kotlin.math.abs(amount)
    } else f.amount("destinationAmount", localized("importe"), received, signed = true)
    val correctedAllocations = if (payment) prior.creditAllocations.mapIndexedNotNull { index, allocation ->
     val applied = f.amount("correctionAllocation$index", localized("importe aplicado"), decimal(allocation.minor), allowZero = true)
     val source = if (separateSource) f.amount("correctionSource$index", localized("importe de salida aplicado"),
      decimal(allocation.sourceMinor ?: allocation.minor), allowZero = true) else applied
     require((applied == 0L) == (source == 0L)) { localized("Para quitar una aplicación, ambos importes deben ser cero.") }
     if (applied == 0L) null else allocation.copy(minor = applied, sourceMinor = source)
    } else null
    F05Command.CorrectTransfer(draft.request(), subject, amount, destinationAmount, f.required("reason", localized("motivo")), correctedAllocations)
   }
  }
  "transfer", "withdraw", "fx", "payment", "moveReserve" -> {
   val cardToPay = selectedAccount?.takeIf { action == "payment" && it.kind == "LIABILITY" && !it.archived }
   val fxOrigin = fxDirectionSource(subject).takeIf { action == "fx" }
   val sources = when {
    fxOrigin != null -> cash.filter { it.currency == fxOrigin }
    cardToPay != null -> cash.filter { it.currency == cardToPay.currency }
    action == "payment" -> cash.filter { account -> credit.any { it.currency == account.currency } }
    action == "moveReserve" && selectedFund != null -> cash.filter { account ->
     selectedFund.balances.any { it.accountId == account.id && it.minor > 0 }
    }
    else -> cash
   }
   val source = f.account("source", localized("Cuenta de origen"), sources, selectedAccount?.id ?: selectedFund?.preferredAccountId.orEmpty())
   val origin = cash.find { it.id == source }
   val destinations = (if (action == "payment") credit else cash).filter { candidate ->
    candidate.id != source && when (action) {
     "transfer" -> true
     "fx" -> candidate.currency != origin?.currency
     else -> candidate.currency == origin?.currency
    }
   }.filter { if (action == "withdraw") it.productId.startsWith("cash") || it.name.contains(localized("efectivo"), true) else true }
   val defaultDestination = when (action) {
    "payment" -> selectedAccount?.id.orEmpty()
    "transfer" -> destinations.firstOrNull { it.currency == origin?.currency }?.id.orEmpty()
    else -> ""
   }
   val destination = f.account("destination", if (action == "payment") localized("Tarjeta y moneda a pagar") else localized("Cuenta de destino"), destinations, defaultDestination)
   val target = destinations.find { it.id == destination }
   if (destinations.isEmpty()) Text(if (action == "withdraw") localized("Primero crea una cuenta de tipo Efectivo físico en Cuentas, con la moneda de origen.") else localized("No hay destino elegible. Crea o restaura una cuenta de la moneda y tipo necesarios."), color = MaterialTheme.colorScheme.error)
   if (action == "transfer" && origin != null && target != null) {
    Text(transferLabel(origin, target), style = MaterialTheme.typography.titleMedium)
   }
   if (origin != null && target != null) Text(localized("Salida {0} → Entrada {1}", origin.currency, target.currency))
   if (action == "payment") Text(localized("Confirma un pago real. Reduce dinero propio y deuda; no registra un segundo gasto."))
   val fx = if (origin != null && target != null && origin.currency != target.currency) FxTransferFields(f, origin.currency, target.currency) else null
   if (fx != null) {
    fx.Show()
   } else if (action != "fx") {
    f.text("amount", localized("Monto/Importe real de salida"), numeric = true, signed = true)
    f.text("fee", localized("Comisión en moneda de origen"), "0.00", true)
   }
   f.calendar("date", localized("Fecha"), today())
   f.text("notes", localized("Notas (opcional)"), lines = 2)
   val purpose = if (action == "moveReserve") selectedFund?.purposeId ?: f.choice("purpose", localized("Reserva que viaja con el dinero"),
    origin?.reserves.orEmpty().filter { it.minor > 0 && !it.purposeId.startsWith("saving-goal:") }.map { it.purposeId to "${it.name} · ${decimal(it.minor)}" }) else ""
   val allocations = mutableListOf<() -> CreditPaymentAllocation>()
   if (action == "payment") {
    val operations = snapshot.operations
    val lastFullPayment = operations.indexOfLast { it.destinationId == destination && it.fullCardPayment && !it.voided }
    val debt = BigDecimal.valueOf(target?.balanceMinor ?: 0, 2).negate().max(BigDecimal.ZERO)
    val purchases = operations.drop(lastFullPayment + 1).filter {
     it.accountId == destination && it.type == "CREDIT_PURCHASE" &&
      !it.previouslyDeducted && !it.voided && purchaseRemainder(it).signum() > 0
    }
    val openingId = "opening:$destination"
    val openingSettled = operations.filter { !it.voided }.flatMap { it.creditAllocations }
     .filter { it.purchaseId == openingId }.sumOf { BigDecimal.valueOf(it.minor, 2) }
    val openingDebt = if (lastFullPayment < 0)
     BigDecimal.valueOf(target?.openingMinor ?: 0, 2).negate().subtract(openingSettled).min(debt)
    else BigDecimal.ZERO
    val purchaseOptions = buildList {
     if (debt.signum() > 0) purchases.forEach {
      add(it.id to localized("{0} · {1} · Pendiente {2}", it.date, it.merchant, purchaseRemainder(it).min(debt).toPlainString()))
     }
     if (openingDebt.signum() > 0) add(openingId to localized("Principal inicial · Pendiente {0}", openingDebt.toPlainString()))
    }
    val count = f.value("allocationCount", "1").toIntOrNull() ?: 1
    Text(localized("Compras que liquida este pago"), style = MaterialTheme.typography.titleMedium)
    if (purchaseOptions.isEmpty()) Text(localized("Esta moneda de tarjeta no tiene compras ni principal inicial pendientes para enlazar."), color = MaterialTheme.colorScheme.error)
    repeat(count) { index ->
     val purchaseId = f.choice("allocationPurchase$index", localized("Compra a liquidar {0}", index + 1), purchaseOptions)
     val total = if (count == 1) f.check("allocationUseTotal$index", localized("Aplicar todo el Monto/Importe principal a esta compra"), true) else false
     if (!total) f.text("allocationAmount$index", localized("Monto/Importe aplicado a compra {0}", index + 1), numeric = true)
     val paymentPurpose = f.choice("allocationPurpose$index", localized("Financiación real de compra {0}", index + 1), listOf("" to localized("Dinero sin asignar")) + origin?.reserves.orEmpty().map { it.purposeId to "${it.name} · ${decimal(it.minor)}" })
     allocations.add { require(purchaseId.isNotBlank()) { localized("Selecciona una compra pendiente para este pago.") }; CreditPaymentAllocation(purchaseId, if (total) kotlin.math.abs(f.amount(signed = true)) else f.amount("allocationAmount$index", localized("aplicación a compra {0}", index + 1)), paymentPurpose.ifBlank { null }) }
    }
    Action(localized("Añadir otra compra al pago"), !busy) { draft.set("allocationCount", (count + 1).toString()) }
    if (count > 1) Action(localized("Quitar última compra del pago"), !busy) { draft.set("allocationCount", (count - 1).toString()) }
    Text(localized("La suma de las aplicaciones debe coincidir con el principal. Las reservas elegidas se consumen al confirmar el pago, una sola vez."))
   }
   if (action == "moveReserve") Text(localized("La reserva y el dinero se transfieren juntos; el destino conserva el mismo propósito. La comisión consume dinero sin asignar."))
   command = {
    require(source.isNotBlank() && destination.isNotBlank()) { localized("Selecciona origen y destino elegibles de la moneda correcta.") }
    require(source != destination) { localized("Elegí una cuenta de destino diferente.") }
    if (fx != null) {
     fx.command(source, destination)
    } else {
     if (action == "moveReserve") require(purpose.isNotBlank()) { localized("Selecciona una reserva financiada.") }
     val amount = f.amount(signed = true)
     val paymentAllocations = allocations.map { it() }
     if (action == "payment") require(paymentAllocations.fold(0L) { total, entry -> Math.addExact(total, entry.minor) } == kotlin.math.abs(amount)) { localized("Las aplicaciones a compras deben sumar exactamente el principal del pago.") }
     F05Command.Transfer(draft.request(), source, destination, amount, kotlin.math.abs(amount), f.date(),
      f.amount("fee", localized("comisión"), "0.00", true), purpose.ifBlank { null },
      notes = f.value("notes"), creditAllocations = paymentAllocations)
    }
   }
  }
 }
 return if (action == "transfer") F05Submission(command, label = localized("Revisar operación")) else F05Submission(command)
}

@Composable
private fun ReserveFormFields(action: String, subject: String, snapshot: F05Snapshot, f: Fields): F05Submission {
 val draft = f.draft
 val active = snapshot.accounts.filter { !it.archived }
 val cash = active.filter { it.kind != "LIABILITY" }
 val selectedAccount = snapshot.accounts.find { it.id == subject }
 val selectedFund = snapshot.funds.find { it.id == subject && !it.archived }
 var command: (() -> F05Command)? = null
 var saveLabel = localized("Guardar")
 var readyToSave = true
 when (action) {
  "apartMoney", "reserve", "release", "redistribute" -> {
   val newApart = action == "apartMoney"
   val eligible = cash.filter { (!newApart || it.kind == "CASH" && !it.hiddenFromSummary && it.unassignedMinor > 0) &&
    (selectedFund?.currency == null || it.currency == selectedFund.currency) &&
    (selectedFund == null || action == "reserve" || selectedFund.balances.any { balance -> balance.accountId == it.id && balance.minor > 0 }) }
   if (newApart) f.text("name", localized("Nombre del apartado"))
   val account = f.account("account", localized(if (newApart) "Cuenta de origen" else "Cuenta con dinero existente"), eligible, selectedAccount?.id ?: selectedFund?.preferredAccountId.orEmpty())
   val current = cash.find { it.id == account }
   Text(localized("Sin asignar {0}", current?.let { money(it.unassignedMinor, it.currency) }.orEmpty()))
   val existing = current?.reserves.orEmpty().filter { it.minor > 0 && !it.purposeId.startsWith("saving-goal:") }
   val from = if (action == "release" || action == "redistribute") selectedFund?.purposeId ?: f.choice("from", localized("Fondo de origen"), existing.map { it.purposeId to "${it.name} · ${decimal(it.minor)}" }) else ""
   val funds = snapshot.funds.filter { it.id == it.purposeId && !it.archived &&
    it.kind != ReserveFundKind.SAVING && (it.currency == null || it.currency == current?.currency) }
   val selected = when {
    newApart -> "new"
    action == "release" -> from
    action == "reserve" && selectedFund != null -> selectedFund.purposeId
    else -> f.choice("purpose", localized("Fondo de destino"), listOf("new" to localized("Crear propósito")) +
     funds.filter { it.purposeId != from }.map { it.purposeId to it.name })
   }
   val target = funds.find { it.purposeId == selected }
   if (selected == "new" && !newApart) f.text("name", localized("Nombre del propósito"))
   f.text("amount", localized(when (action) {
    "apartMoney" -> "Monto a apartar"
    "release" -> "Monto/Importe a liberar"
    else -> "Monto/Importe a reservar"
   }), numeric = true)
   if (newApart) {
    saveLabel = localized("Apartar dinero")
    readyToSave = account.isNotBlank()
    if (eligible.isEmpty()) Text(localized("No hay dinero disponible para apartar."))
   } else Text(localized("Asignar y liberar no son ingresos ni gastos. Solo se reserva dinero disponible real."))
   command = { require(account.isNotBlank()) { localized("Selecciona una cuenta.") }; val amount = f.amount(); val id = if (selected == "new") "purpose-${draft.request()}" else selected; val name = if (selected == "new") f.required("name", localized("nombre del propósito")) else target?.name ?: existing.find { it.purposeId == from }?.name.orEmpty(); require(id.isNotBlank()) { localized("Selecciona un propósito.") }; if (action == "redistribute") F05Command.Redistribute(draft.request(), account, from, id, name, amount) else F05Command.FundReserve(draft.request(), account, id, name, if (action == "release") -amount else amount) }
  }
 }
 return F05Submission(command, label = saveLabel, enabled = readyToSave)
}

@Composable
private fun ReconciliationFormFields(action: String, subject: String, snapshot: F05Snapshot, f: Fields, onSubmit: (F05Command) -> Unit, onCancel: () -> Unit, preview: (suspend (F05Command.Reconcile) -> ReconciliationDetail)?): F05Submission {
 val draft = f.draft
 val busy = f.busy
 val active = snapshot.accounts.filter { !it.archived }
 val hold = snapshot.holds.find { it.id == subject }
 var command: (() -> F05Command)? = null
 var saveLabel = localized("Guardar")
 when (action) {
  "deleteReconciliation" -> {
   val comparison = snapshot.reconciliations.find { it.id == subject } ?: return F05Submission(showCancel = false)
   AlertDialog(onDismissRequest = onCancel,
    title = { Text(localized("¿Eliminar esta conciliación sin aplicar?")) },
    text = { Text("${comparison.cutDate} · ${snapshot.accounts.find { it.id == comparison.accountId }?.name.orEmpty()}") },
    dismissButton = { TextButton(onClick = onCancel) { Text(localized("Cancelar")) } },
    confirmButton = { TextButton(enabled = !busy, onClick = { onSubmit(F05Command.DeleteReconciliation(draft.request(), subject)) }) {
     Text(localized("Eliminar conciliación"))
    } })
   return F05Submission(showCancel = false)
  }
  "reconcile", "editReconciliation" -> {
   val previous = snapshot.reconciliations.find { action == "editReconciliation" && it.id == subject }
   val accountId = previous?.accountId ?: subject
   val account = snapshot.accounts.find { it.id == accountId }
   val initialDate = previous?.cutDate ?: today()
   val initialAmount = previous?.let { decimal(it.observedMinor) }.orEmpty()
   Text("${account?.name} · ${account?.currency}")
   f.calendar("date", localized("Fecha de corte"), initialDate)
   val balanceType = f.choice("balanceType", localized("Base de saldo"), listOf("BOOKED" to localized("Contable"), "AVAILABLE" to localized("Disponible")), previous?.balanceType ?: "BOOKED")
   f.text("observed", localized("Saldo en el banco"), initialAmount, numeric = true, signed = true)
   val cut = runCatching { f.date(default = initialDate) }.getOrNull()
   val observed = runCatching { f.amount("observed",localized("saldo en el banco"),initialAmount,allowZero = true,signed = true) }.getOrNull()
   val values = if (account!=null && cut!=null && observed!=null && balanceType.isNotBlank())
    F05Command.Reconcile("",accountId,cut,balanceType,observed,emptyList(),
     holdsKnown = balanceType == "BOOKED" || previous?.let {
      it.balanceType == "AVAILABLE" && it.cutDate == cut && it.status in setOf("MATCHED", "DIFFERENCE")
     } == true) else null
   val fetched by produceState<Pair<F05Command.Reconcile,Result<ReconciliationDetail>>?>(null,values,snapshot,preview) {
    value = if (values!=null && preview!=null) values to runCatching { preview(values) } else null
   }
   val result = fetched?.takeIf { it.first==values }?.second
   val comparison = result?.getOrNull()
   var confirmation by remember(accountId) { mutableStateOf<Pair<F05Command.Reconcile,ReconciliationDetail>?>(null) }
   var expanded by remember(accountId) { mutableStateOf(false) }
   fun save(input: F05Command.Reconcile) {
    val saving = input.copy(requestId = draft.request())
    onSubmit(if (previous==null) saving else F05Command.EditReconciliation(saving.requestId,previous.id,saving))
   }
   if (comparison!=null && account!=null) {
    PlanFlowRow(localized("Saldo en WealthWard"),value = plannedMoney(comparison.recordedMinor,account.currency))
    PlanFlowRow(localized("Diferencia"),value = plannedMoney(comparison.differenceMinor,account.currency))
   }
   (result?.exceptionOrNull() as? Exception)?.let { Text(userError(it)) }
   val ready = values!=null && comparison!=null && !busy
   if (comparison?.status == "PROVISIONAL") Text(localized("Usá el saldo contabilizado para aplicar un ajuste."))
   Action(localized("Comparar y ajustar saldo"), ready && comparison?.status != "PROVISIONAL", accent = true) {
    if (values!=null && comparison!=null) confirmation = values to comparison
   }
   Action(localized("Comparar sin modificar saldo"), ready) { values?.let(::save) }
   Action(localized(if (expanded) "Ocultar movimientos al corte" else "Ver movimientos al corte"), !busy) { expanded = !expanded }
   if (expanded && cut!=null && account!=null) snapshot.operations.filter {
    !it.voided && !it.previouslyDeducted && it.type!="REVERSAL" &&
     (it.accountId==accountId || it.destinationId==accountId) && (it.bookedDate ?: it.date)<=cut
   }.sortedByDescending { it.bookedDate ?: it.date }.forEach {
    val minor = when {
     it.destinationId==accountId -> it.destinationMinor ?: it.amountMinor
     it.type in setOf("EXPENSE","CREDIT_PURCHASE","TRANSFER","FX_TRANSFER","CREDIT_PAYMENT","FX_CREDIT_PAYMENT","DEBT_PAYMENT") -> -kotlin.math.abs(it.amountMinor)
     else -> it.amountMinor
    }
    PlanFlowRow(it.merchant.ifBlank { it.type },detail = ledgerDate(it.bookedDate ?: it.date),value = plannedMoney(minor,account.currency))
   }
   confirmation?.let { (input, checked) ->
    if (account!=null) AlertDialog(
     onDismissRequest = { confirmation = null },
     title = { Text(localized("Confirmar conciliación")) },
     text = {
      Column {
       Text(localized("Diferencia: {0}",plannedMoney(checked.differenceMinor,account.currency)))
       Text(localized("Saldo al corte después de conciliar: {0}",plannedMoney(checked.observedMinor,account.currency)))
      }
     },
     dismissButton = { TextButton(onClick = { confirmation = null }) { Text(localized("Volver")) } },
     confirmButton = { TextButton(enabled = !busy, onClick = {
      confirmation = null
      save(input.copy(adjustFromRecordedMinor = checked.recordedMinor))
     }) { Text(localized(if (checked.differenceMinor==0L) "Cerrar conciliación" else "Aplicar ajuste")) } },
    )
   }
   return F05Submission()
  }
  "resolve" -> {
   val reconciliation = snapshot.reconciliations.find { it.id == subject }
   InfoCard(localized("Vista previa del ajuste"), localized("Diferencia observado − registrado: {0}\nSe creará un ajuste separado y auditable; no se clasificará como salario ni ahorro ganado.", reconciliation?.let { decimal(it.differenceMinor) }), 3)
   f.text("reason", localized("Explicación del ajuste"), lines = 3)
   val confirmed = f.check("confirmed", localized("Confirmo que esta diferencia debe ajustar el libro"))
   command = { require(confirmed) { localized("Confirma el ajuste después de revisarlo.") }; F05Command.ResolveDifference(draft.request(), subject, f.required("reason", localized("explicación"))) }
   saveLabel = localized("Crear ajuste explícito")
  }
  "hold" -> {
   val eligible = active.filter { it.expenseMethod != ExpenseMethod.CASH && (subject.isBlank() || it.id == subject) }
   val account = f.account("account", localized("Cuenta o tarjeta"), eligible, subject)
   f.text("merchant", localized("Comercio"))
   f.text("amount", localized("Monto/Importe retenido"), numeric = true)
   f.calendar("date", localized("Fecha de autorización"), today())
   Text(localized("El banco ya redujo tu saldo disponible, pero aún no procesó el cargo. Confirmalo cuando se contabilice o liberalo si se cancela."))
   command = { require(account.isNotBlank()) { localized("Selecciona una cuenta.") }; F05Command.CreateHold(draft.request(), account, f.amount(), f.required("merchant", localized("comercio")), f.date()) }
  }
  "confirmHold", "releaseHold" -> {
   val holdStatus = when (hold?.status) {
    "PENDING", "AUTHORIZED", "ACTIVE" -> localized("Pendiente")
    "CONFIRMED" -> localized("Confirmada")
    "RELEASED" -> localized("Liberada")
    else -> hold?.status.orEmpty()
   }
   Text(localized("{0} · {1}\nEstado: {2}", hold?.merchant, hold?.let { decimal(it.minor) }, holdStatus))
   if (action == "confirmHold") { f.category("category", localized("Categoría del cargo"), snapshot.categories); f.calendar("date", localized("Fecha del cargo"), today()); f.text("notes", localized("Notas (opcional)"), lines = 2) }
   val confirmed = f.check("confirmed", if (action == "confirmHold") localized("Verifiqué que el cargo está contabilizado; sustituye la retención") else localized("Verifiqué que la autorización fue liberada sin cargo"))
   command = { require(confirmed) { localized("Confirma el estado real de la retención.") }; if (action == "confirmHold") F05Command.ConfirmHold(draft.request(), subject, f.required("category", localized("categoría")), f.date(), f.value("notes"), null) else F05Command.ReleaseHold(draft.request(), subject) }
  }
 }
 return F05Submission(command, label = saveLabel)
}

internal data class ReserveUsePreview(val name: String, val balance: Long, val release: Long)

private fun List<ExpenseSplit>.reserveTotal(purpose: String): Long =
 filter { it.purposeId == purpose }.fold(0L) { total, split -> Math.addExact(total, kotlin.math.abs(split.minor)) }

private fun OperationDetail?.reserveRestored(accountId: String, purposeId: String): Long =
 this?.reserveEffects.orEmpty().filter { it.accountId == accountId && it.purposeId == purposeId }.sumOf { it.minor }

@Composable internal fun ReserveUseDialog(account: AccountDetail, uses: List<ReserveUsePreview>, dismiss: () -> Unit, confirm: () -> Unit, unassignedMinor: Long = 0L) {
 AlertDialog(
  onDismissRequest = dismiss,
  title = { Text(localized("Confirmar uso de fondos")) },
  text = {
   Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(account.name)
    uses.forEach { use ->
     Text(use.name, style = MaterialTheme.typography.titleSmall)
     Text(localized("Saldo reservado {0}\nMonto a liberar {1}\nReserva restante {2}",
      money(use.balance, account.currency), money(use.release, account.currency), money(use.balance - use.release, account.currency)))
    }
    if (unassignedMinor > 0L) Text(localized("Dinero sin asignar: {0}", money(unassignedMinor, account.currency)))
   }
  },
  dismissButton = { TextButton(onClick = dismiss) { Text(localized("Cancelar")) } },
  confirmButton = { TextButton(onClick = confirm) { Text(localized("Confirmar")) } },
 )
}

