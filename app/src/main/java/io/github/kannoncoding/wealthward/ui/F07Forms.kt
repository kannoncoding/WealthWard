package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.data.projectFundId
import io.github.kannoncoding.wealthward.data.savingPurpose
import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal
import java.time.LocalDate

internal fun f07Title(action: String) = when (action) {
 "f07debt" -> localized("Crear deuda")
 "f07maturity" -> localized("Editar vencimiento")
 "f07editLoan" -> localized("Editar préstamo")
 "f07terms" -> localized("Cuota y día de cobro")
 "f07debtShare" -> localized("Editar aporte en calculadora")
 "f07verify" -> localized("Verificar saldo del acreedor")
 "f07installment" -> localized("Pagar cuota")
 "f07extra" -> localized("Registrar abono extraordinario")
 "f07goal" -> localized("Nueva meta")
 "f07editGoal" -> localized("Editar meta")
 "f07contribute" -> localized("Agregar ahorro")
 "f07withdraw" -> localized("Retirar ahorro")
 "f07reallocate" -> localized("Reasignar ahorro")
 "f07transfer" -> localized("Transferir ahorro entre cuentas propias")
 "f07external" -> localized("Registrar aporte externo")
 "f07project" -> localized("Proyecto")
 "f07item" -> localized("Partida del proyecto")
 "f07projectlink" -> localized("Vincular pago al proyecto")
 "f07projectpay" -> localized("Registrar pago del proyecto")
 "f07statement" -> localized("Corte de tarjeta")
 "f07statementpay" -> localized("Vincular pago al corte")
 "f07evidence" -> localized("Vincular correo o comprobante")
 else -> localized("Deudas, metas y proyectos")
}

@Composable internal fun F07Form(
 action: String, subject: String, month: String, plan: F07Snapshot, ledger: F05Snapshot,
 draft: Drafts, busy: Boolean, onError: (String) -> Unit, submit: (F07Command) -> Unit, cancel: () -> Unit,
 createSavingsAccount: ((Currency) -> Unit)? = null,
 createDebtAccount: ((Currency) -> Unit)? = null,
 editSavingsGoal: (F05Command) -> Unit = {},
 extraIncomes: List<ExtraIncomeVersion> = emptyList(),
 accountDetails: List<AccountDetail> = emptyList(),
) {
 val f = Fields(draft, busy)
 val cash = ledger.accounts.filter { !it.archived && it.kind == "CASH" }
 if (action == "f07installment" && createDebtAccount != null) {
  val debt = plan.debts.find { it.debt.id == subject.substringAfter("/") }?.debt
  val installment = debt?.let { item ->
   plan.installments.firstOrNull {
    it.nominalMonth == subject.substringBefore("/") && it.templateId == "term-debt:${item.id}" && it.pendingMinor > 0
   }
  }
  if (debt != null && installment != null && cash.none { it.currency == debt.currency }) {
   MissingDebtAccount(debt, installment, busy, { createDebtAccount(debt.currency) }, cancel)
   return
  }
 }
 var pendingPayment by remember(action, subject) { mutableStateOf<F07Command.RecordProjectPayment?>(null) }
 val savingsGoal = plan.savings.find { it.goal.id == subject }?.goal
 if (action == "f07goal" || action == "f07editGoal") {
  val fund = savingsGoal?.let { goal -> ledger.funds.find { it.id == savingPurpose(goal.id) && !it.archived } }
  if (action == "f07editGoal" && (savingsGoal == null || fund == null)) Text(localized("El registro solicitado no está disponible."))
  else {
   val activeAccount = fund?.preferredAccountId?.takeIf { id -> cash.any { it.id == id } }
   SavingGoalEditor(savingsGoal, fund?.copy(preferredAccountId = activeAccount), f, extraIncomes, accountDetails, onError, submit, editSavingsGoal, cancel)
  }
  return
 }
 val missingSavingsFunding = action == "f07contribute" && savingsGoal != null &&
  savingsFundingAccounts(savingsGoal, cash, ledger.funds).isEmpty()
 val command = when (action) {
  "f07debt", "f07maturity", "f07verify", "f07installment", "f07extra" -> DebtFields(action, subject, plan, cash, f)
  "f07editLoan" -> plan.debts.find { it.debt.id == subject && it.debt.kind == DebtKind.PERSONAL_LOAN }
   ?.let { EditLoanFields(it, ledger.accounts.filter { account -> account.kind == "CASH" }, f) }
  "f07terms" -> plan.debts.find { it.debt.id == subject }?.let { PaymentTerms(it.debt, f) }
  "f07debtShare" -> plan.debts.find { it.debt.id == subject }?.let { DebtCalculatorShareFields(it, f) }
  "f07contribute", "f07withdraw", "f07reallocate", "f07transfer", "f07external" -> SavingFields(action, subject, month, plan, cash, ledger.funds, f, createSavingsAccount)
  "f07project", "f07item", "f07projectlink", "f07projectpay" -> ProjectFields(action, subject, plan, ledger, cash, f)
  "f07statement", "f07statementpay", "f07evidence" -> CreditFields(action, subject, plan, ledger, f)
  else -> null
 }
 if (command == null && !missingSavingsFunding) Text(localized("El registro solicitado no está disponible."))
 else if (command != null) Action(localized(when (action) {
  "f07contribute" -> "Agregar ahorro"
  else -> "Guardar"
 }), enabled = !busy, accent = action == "f07debt") {
  runCatching(command).onSuccess {
   if (it is F07Command.RecordProjectPayment && (it.reserveBalanceMinor ?: 0L) > 0L) pendingPayment = it
   else submit(it)
  }.onFailure { onError(it.message ?: localized("Revisa los datos.")) }
 }
 pendingPayment?.let { payment ->
  val account = cash.find { it.id == payment.accountId }
  val project = plan.projects.find { it.items.any { item -> item.item.id == payment.itemId } }?.project
  if (account != null && project != null) {
   val balance = requireNotNull(payment.reserveBalanceMinor)
   ReserveUseDialog(account, listOf(ReserveUsePreview(project.name, balance, minOf(balance, payment.minor))),
    dismiss = { pendingPayment = null }, confirm = { pendingPayment = null; submit(payment) },
    unassignedMinor = (payment.minor - balance).coerceAtLeast(0L))
  }
 }
 if (action != "f07debt") Action(localized(if (missingSavingsFunding) "Cancelar" else "Volver"), enabled = !busy, onClick = cancel)
}

@Composable
private fun MissingDebtAccount(
 debt: Debt, installment: PlannedOccurrence, busy: Boolean, create: () -> Unit, cancel: () -> Unit,
) {
 val date = LocalDate.parse(installment.dueDate)
 Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
  Column(Modifier.weight(1f)) {
   Text(debt.name, style = MaterialTheme.typography.titleSmall)
   Text(ledgerDate(date), style = MaterialTheme.typography.bodySmall)
   if (date.toString() == today()) Text(localized("Vence hoy"), style = MaterialTheme.typography.labelMedium)
   else if (date.toString() < today()) Text(localized("Vencido"), style = MaterialTheme.typography.labelMedium)
  }
  Text(ledgerAmount(BigDecimal.valueOf(installment.pendingMinor, 2), debt.currency),
   color = LocalPalette.current.accent, style = MaterialTheme.typography.titleSmall)
 }
 val currency = localized(if (debt.currency == Currency.CRC) "colones" else "dólares")
 Panel {
  Text(localized("Falta una cuenta en {0}", currency), style = MaterialTheme.typography.titleMedium)
  Text(localized("Para pagar la cuota de {0}, agregá una cuenta en {1} con fondos disponibles.", debt.name, currency),
   style = MaterialTheme.typography.bodyMedium)
 }
 Action(localized("Crear cuenta en {0}", currency), enabled = !busy, accent = true, onClick = create)
 Action(localized("Cancelar"), enabled = !busy, onClick = cancel)
}

@Composable private fun PaymentTerms(debt: Debt, f: Fields): () -> F07Command {
 Text(debt.name)
 f.text("installment", localized("Cuota total"), BigDecimal.valueOf(debt.installmentMinor, 2).toPlainString(), numeric = true)
 val applyTerms = SharedTerms(f, debt.currency, debt)
 return { F07Command.EditLoan(f.draft.request(), applyTerms(debt.copy(
  installmentMinor = f.amount("installment", localized("cuota"), BigDecimal.valueOf(debt.installmentMinor, 2).toPlainString())
 ))) }
}

@Composable private fun SharedTerms(f: Fields, currency: Currency, debt: Debt? = null): (Debt) -> Debt {
 val day = debt?.let { it.collectionDay ?: LocalDate.parse(it.firstDueDate).dayOfMonth }.toString()
 if (debt != null) f.text("collectionDay", localized("Día de cobro (1 a 31)"), day, numeric = true)
 val shared = f.check("sharedDebt", localized("Deuda compartida"), debt?.sharedPayment == true)
 val fixed = shared && f.choice("shareMode", localized("Mi aporte por cuota"),
  listOf("percent" to localized("Porcentaje"), "fixed" to localized("Monto fijo")),
  if (debt?.fixedContributionMinor != null) "fixed" else "percent") == "fixed"
 val amount = debt?.fixedContributionMinor?.let { BigDecimal.valueOf(it, 2).toPlainString() }.orEmpty()
 val percent = debt?.contributionBps?.let { BigDecimal.valueOf(it.toLong(), 2).stripTrailingZeros().toPlainString() }.orEmpty()
 if (fixed) f.text("shareFixed", localized("Mi aporte"), amount, numeric = true)
 else if (shared) f.text("sharePercent", localized("Mi aporte (%)"), percent, numeric = true)
 fun parts(total: Long): Pair<Int?, Long?> {
  if (!shared) return null to null
  if (fixed) {
   val own = f.amount("shareFixed", localized("Mi aporte"), amount)
   require(own <= total) { localized("El aporte no puede superar la cuota total.") }
   return null to own
  }
  val bps = runCatching { BigDecimal(f.value("sharePercent", percent).trim().replace(',', '.')).movePointRight(2).intValueExact() }.getOrNull()
  require(bps != null && bps in 1..10000) { localized("Ingresá un porcentaje de 0,01 a 100.") }
  return bps to null
 }
 if (shared) {
  val preview = runCatching {
   val total = f.amount("installment", localized("cuota"), debt?.let { BigDecimal.valueOf(it.installmentMinor, 2).toPlainString() }.orEmpty())
   val (bps, own) = parts(total)
   own ?: BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(checkNotNull(bps).toLong(), 4)).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
  }.getOrNull()
  if (preview != null) Text(localized("Mi aporte por cuota") + " · " + money(preview, currency))
 }
 return { item ->
  val (bps, own) = parts(item.installmentMinor)
  val selected = if (debt == null) null else f.value("collectionDay", day).toIntOrNull()?.takeIf { it in 1..31 }
   ?: throw IllegalArgumentException(localized("Día de cobro (1 a 31)"))
  item.copy(contributionBps = bps, fixedContributionMinor = own,
   collectionDay = if (selected?.toString() == day) debt?.collectionDay else selected)
 }
}

private const val debtShareField = "ownSharePercent"

@Composable private fun DebtShareField(f: Fields, basisPoints: Int? = null) {
 f.text(debtShareField, localized("Mi aporte para la calculadora en % (opcional)"),
  basisPoints?.let { BigDecimal.valueOf(it.toLong(), 2).stripTrailingZeros().toPlainString() }.orEmpty(), numeric = true)
}

private fun Fields.debtShare(basisPoints: Int? = null): Int? {
 val default = basisPoints?.let { BigDecimal.valueOf(it.toLong(), 2).stripTrailingZeros().toPlainString() }.orEmpty()
 val entered = value(debtShareField, default).trim()
 if (entered.isEmpty()) return null
 return runCatching { BigDecimal(entered.replace(',', '.')).movePointRight(2).intValueExact() }
  .getOrNull()?.takeIf { it in 0..10000 }
  ?: throw IllegalArgumentException(localized("Ingresá un aporte entre 0 y 100 %, con hasta dos decimales."))
}

@Composable private fun DebtCalculatorShareFields(status: DebtStatus, f: Fields): () -> F07Command {
 val share = status.calculatorShareBasisPoints
 Text(status.debt.name)
 DebtShareField(f, share)
 return { F07Command.SetDebtCalculatorShare(f.draft.request(), status.debt.id, f.debtShare(share)) }
}

@Composable private fun EditLoanFields(status: DebtStatus, accounts: List<AccountDetail>, f: Fields): () -> F07Command {
 val debt = status.debt
 fun Long.amountText() = BigDecimal.valueOf(this, 2).toPlainString()
 val opening = debt.openingMinor.amountText()
 val installment = debt.installmentMinor.amountText()
 val final = debt.finalInstallmentMinor?.amountText().orEmpty()
 val charges = debt.installmentChargesMinor?.amountText().orEmpty()
 val rate = debt.annualRatePercent.orEmpty()
 val count = debt.remainingMonths.toString()
 f.text("name", localized("Nombre de la deuda"), debt.name)
 f.text("group", localized("Grupo visual"), debt.group)
 if (status.hasHistory) {
  Text(localized("Apertura del préstamo · {0} · {1}", debt.openingDate, money(debt.openingMinor, debt.currency)))
  Text(localized("Para corregir el principal registrado, usa Verificar saldo del acreedor."))
 } else {
  f.text("opening", localized("Saldo total pendiente de la deuda"), opening, numeric = true)
  f.calendar("openingDate", localized("Fecha de apertura"), debt.openingDate)
 }
 val frequency = listOf("1" to localized("Mensual"), "2" to localized("Cada dos meses"), "3" to localized("Trimestral"),
  "6" to localized("Semestral"), "12" to localized("Anual"))
 val interval = if (status.hasScheduledPayments) {
  Text(localized("Primera cuota · {0}", debt.firstDueDate))
  debt.intervalMonths
 } else {
  f.calendar("due", localized("Primera cuota"), debt.firstDueDate)
  val current = debt.intervalMonths.toString()
  val options = if (frequency.any { it.first == current }) frequency else frequency + (current to localized("Cada {0} meses", current))
  f.choice("frequency", localized("Frecuencia de cobro"), options, current).toInt()
 }
 val amortization = if (interval != 1) DebtAmortization.MANUAL else DebtAmortization.valueOf(
  f.choice("amortization", localized("Modo de amortización"),
   listOf(DebtAmortization.MANUAL.name to localized("Seguimiento manual"), DebtAmortization.FIXED_MONTHLY.name to localized("Tasa fija mensual")),
   debt.amortization.name))
 f.text("rate", if (amortization == DebtAmortization.MANUAL) localized("Interés anual aproximado % (opcional)")
  else localized("Tasa anual confirmada en %"), rate, numeric = true)
 f.text("installment", localized("Monto por cuota"), installment, numeric = true)
 f.text("installmentCharges", localized("Cargos incluidos en cada cuota (opcional)"), charges, numeric = true)
 f.text("final", localized("Última cuota si es distinta (opcional)"), final, numeric = true)
 val modes = listOf("COUNT" to localized("Cantidad de cuotas"), "DATE" to localized("Fecha de fin"))
 val endMode = f.choice("endMode", localized("Cómo termina la deuda"),
  if (debt.estimateTermFromBalance) modes + ("BALANCE" to localized("Estimar con saldo y cuota")) else modes,
  when {
   debt.maturityDate != null -> "DATE"
   debt.estimateTermFromBalance -> "BALANCE"
   else -> "COUNT"
  })
 if (endMode == "COUNT") f.text("months", localized("Cantidad de cuotas"), count, numeric = true)
 if (endMode == "DATE") f.calendar("endDate", localized("Fecha de fin"), debt.maturityDate.orEmpty())
 debtEstimateExplanation(endMode, amortization)?.let { Text(it) }
 val applyTerms = SharedTerms(f, debt.currency, debt)
 val policy = f.choice("policy", localized("Condiciones para abonos extras"),
  ExtraPaymentPolicy.entries.map { it.name to extraPolicyName(it) }, debt.extraPaymentPolicy.name)
 val account = f.choice("account", localized("Cuenta de pago sugerida"),
  listOf("" to localized("Elegir al pagar")) + accounts.filter {
   it.currency == debt.currency && (!it.archived || it.id == debt.suggestedAccountId)
  }.map { it.id to it.name }, debt.suggestedAccountId.orEmpty())
 return {
  val openingMinor = if (status.hasHistory) debt.openingMinor else f.amount("opening", localized("principal"), opening)
  val due = if (status.hasScheduledPayments) debt.firstDueDate else f.date("due", debt.firstDueDate)
  val maturity = if (endMode == "DATE") f.date("endDate", debt.maturityDate.orEmpty()) else null
  val regularPayment = f.amount("installment", localized("cuota"), installment)
  val recurringCharges = f.value("installmentCharges", charges).takeIf { it.isNotBlank() }
   ?.let { f.amount("installmentCharges", localized("cargos"), charges, allowZero = true) }
  val annualRate = f.value("rate", rate).trim().takeIf { it.isNotEmpty() }?.let {
   if (it == rate) rate else normalizedDebtRate(it)?.toPlainString()
    ?: throw IllegalArgumentException(AppLanguage.current.backendMessage(DEBT_RATE_ERROR))
  }
  val remaining = when (endMode) {
   "DATE" -> {
    val firstDue = LocalDate.parse(due)
    val lastDue = LocalDate.parse(checkNotNull(maturity))
    require(lastDue >= firstDue) { AppLanguage.current.backendMessage(DEBT_DATE_ERROR) }
    val installments = installmentsThrough(firstDue, lastDue, interval)
    require(installments in 1L..debtInstallmentLimit(interval).toLong()) { AppLanguage.current.backendMessage(DEBT_TERM_LIMIT) }
    installments.toInt()
   }
   "BALANCE" -> {
    val netPayment = regularPayment - (recurringCharges ?: 0)
    val appliedRate = annualRate?.let(::normalizedDebtRate).takeIf { amortization == DebtAmortization.FIXED_MONTHLY }
    require(netPayment > 0) { AppLanguage.current.backendMessage("Recurring charges must be less than the installment and final installment.") }
    require(appliedRate == null || debtMonthInterest(openingMinor, appliedRate) < BigDecimal.valueOf(netPayment)) {
     AppLanguage.current.backendMessage(DEBT_PAYMENT_INTEREST)
    }
    debtPayoff(openingMinor, netPayment, appliedRate, debtInstallmentLimit(interval))?.installments
     ?: throw IllegalArgumentException(AppLanguage.current.backendMessage(DEBT_TERM_LIMIT))
   }
   else -> f.positiveInt("months", localized("cantidad de cuotas"), count)
  }
  val updated = debt.copy(
   name = f.required("name", localized("nombre"), debt.name),
   group = f.required("group", localized("grupo visual"), debt.group),
   openingMinor = openingMinor,
   openingDate = if (status.hasHistory) debt.openingDate else f.date("openingDate", debt.openingDate),
   estimatedOpeningPrincipal = debt.estimatedOpeningPrincipal && openingMinor == debt.openingMinor,
   firstDueDate = due,
   installmentMinor = regularPayment,
   installmentChargesMinor = recurringCharges,
   finalInstallmentMinor = f.value("final", final).takeIf { it.isNotBlank() }
    ?.let { f.amount("final", localized("última cuota"), final) },
   maturityDate = maturity,
   estimateTermFromBalance = endMode == "BALANCE",
   remainingMonths = remaining,
   annualRatePercent = annualRate,
   extraPaymentPolicy = ExtraPaymentPolicy.valueOf(policy),
   suggestedAccountId = account.ifBlank { null },
   amortization = amortization,
   intervalMonths = interval,
  )
  F07Command.EditLoan(f.draft.request(), applyTerms(updated))
 }
}

@Composable
private fun DebtFieldRow(first: @Composable () -> Unit, second: @Composable () -> Unit) {
 Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
  Column(Modifier.weight(1f)) { first() }
  Column(Modifier.weight(1f)) { second() }
 }
}

@Composable private fun DebtFields(
 action: String, subject: String, plan: F07Snapshot, cash: List<AccountDetail>, f: Fields,
): (() -> F07Command)? {
 if (action == "f07debt") {
  var advanced by rememberSaveable(f.draft.scope) { mutableStateOf(false) }
  val kinds = DebtKind.entries.map { it.name to debtKindName(it) }
  val kind = f.choice("kind", localized("Tipo financiero"), kinds, visible = false)
  val mortgage = kind == DebtKind.MORTGAGE.name
  val endModes = listOf("COUNT" to localized("Cantidad de cuotas"), "DATE" to localized("Fecha de fin"))
  val endings = if (mortgage) endModes + ("BALANCE" to localized("Estimar con saldo y cuota")) else endModes
  val endDefault = if (mortgage) "DATE" else "COUNT"
  val endMode = f.choice("endMode", localized("Termina por"), endings, endDefault, visible = false)
  val canEstimateOpening = mortgage && endMode == "DATE"
  val currencyChoices = Currency.entries.map { it.name to localized(if (it == Currency.CRC) "CRC · Colones" else "USD · Dólares") }
  val currency = Currency.valueOf(f.choice("currency", localized("Moneda"), currencyChoices, visible = false))
  val frequencies = listOf("1" to localized("Mensual"), "2" to localized("Cada dos meses"), "3" to localized("Trimestral"), "6" to localized("Semestral"), "12" to localized("Anual"))
  val interval = f.choice("frequency", localized("Frecuencia"), frequencies, visible = false).toInt()
  DebtFieldRow({ f.text("name", localized("Nombre")) },
   { f.choice("currency", localized("Moneda"), currencyChoices) })
  DebtFieldRow({
   f.text("opening", localized(if (canEstimateOpening) "Saldo pendiente (opcional si deseas estimarlo)" else "Saldo pendiente"), numeric = true)
  }, { f.text("installment", localized("Cuota"), numeric = true) })
  DebtFieldRow({ f.choice("frequency", localized("Frecuencia"), frequencies) },
   { f.calendar("due", localized("Primer vencimiento"), today()) })
  DebtFieldRow({ f.choice("endMode", localized("Termina por"), endings, endDefault) }, {
   if (endMode == "COUNT") f.text("months", localized("Cantidad"), numeric = true)
   if (endMode == "DATE") f.calendar("endDate", localized("Fecha de fin"))
  })
  val applyTerms = SharedTerms(f, currency)
  val basisDate = runCatching { LocalDate.parse(f.date("due")) }.getOrNull()
  val previewCount = when (endMode) {
   "COUNT" -> f.value("months").trim().toLongOrNull()
   "DATE" -> runCatching {
    val first = checkNotNull(basisDate)
    val end = LocalDate.parse(f.date("endDate", ""))
    require(end >= first)
    installmentsThrough(first, end, interval)
   }.getOrNull()
   else -> null
  }?.takeIf { it in 1L..debtInstallmentLimit(interval).toLong() }
  val previewPayment = runCatching { f.amount("installment", localized("cuota")) }.getOrNull()
  if (previewCount != null && previewPayment != null && basisDate != null) {
   Panel {
    val amount = ledgerAmount(BigDecimal.valueOf(previewPayment, 2), currency)
    Text(if (previewCount == 1L) localized("1 cuota de {0}", amount) else localized("{0} cuotas de {1}", previewCount, amount),
     style = MaterialTheme.typography.titleMedium)
    Text(localized("{0} · Primera cuota {1}", frequencies.first { it.first == interval.toString() }.second, ledgerDate(basisDate)),
     style = MaterialTheme.typography.bodySmall)
   }
  }
  Action(localized(if (advanced) "Ocultar opciones" else "Más opciones"), enabled = !f.busy) { advanced = !advanced }
  if (advanced) {
   f.choice("kind", localized("Tipo financiero"), kinds)
   f.text("group", localized("Grupo visual"), "Deudas")
   f.calendar("openingDate", localized("Fecha de apertura"), today())
   if (mortgage) f.text("installmentCharges", localized("Cargos incluidos en cada cuota (opcional)"), numeric = true)
  }
  val amortization = if (interval != 1) DebtAmortization.MANUAL else DebtAmortization.valueOf(f.choice("amortization", localized("Modo de amortización"),
   listOf(DebtAmortization.MANUAL.name to localized("Seguimiento manual"), DebtAmortization.FIXED_MONTHLY.name to localized("Tasa fija mensual")), visible = advanced))
  if (advanced) {
   f.text("rate", if (amortization == DebtAmortization.MANUAL) localized("Interés anual aproximado % (opcional)") else localized("Tasa anual confirmada en %"), numeric = true)
   if (endMode != "BALANCE") f.text("final", localized("Última cuota si es distinta (opcional)"), numeric = true)
  }
  val policy = f.choice("policy", localized("Condiciones para abonos extras"), ExtraPaymentPolicy.entries.map { it.name to extraPolicyName(it) }, ExtraPaymentPolicy.MANUAL.name, visible = advanced)
  val account = f.choice("account", localized("Cuenta de pago sugerida"),
   listOf("" to localized("Elegir al pagar")) + cash.filter { it.currency == currency }.map { it.id to it.name }, visible = advanced)
  if (advanced) debtEstimateExplanation(endMode, amortization)?.let { Text(it) }
  if (canEstimateOpening) {
   Text(localized("Si dejas el saldo pendiente vacío, se guardará un saldo de apertura estimado según las cuotas, la amortización y los cargos indicados."))
   Text(debtOpeningAssumption(amortization))
  }
  return {
   val id = f.draft.request()
   val enteredOpening = if (canEstimateOpening && f.value("opening").isBlank()) null else f.amount("opening", localized("principal"))
   val payment = f.amount("installment", localized("cuota"))
   val finalPayment = if (endMode == "BALANCE") null else f.optionalAmount("final", localized("última cuota"))
   val charges = if (mortgage && f.value("installmentCharges").isNotBlank())
    f.amount("installmentCharges", localized("cargos"), allowZero = true) else null
   val chargeAmount = charges ?: 0L
   require(chargeAmount < payment && (finalPayment == null || chargeAmount < finalPayment)) {
    AppLanguage.current.backendMessage("Recurring charges must be less than the installment and final installment.")
   }
   val netPayment = payment - chargeAmount
   val due = LocalDate.parse(f.date("due"))
   val maturity = if (endMode == "DATE") f.date("endDate", "") else null
   val rate = f.value("rate").trim().takeIf { it.isNotEmpty() }?.let {
    normalizedDebtRate(it) ?: throw IllegalArgumentException(AppLanguage.current.backendMessage(DEBT_RATE_ERROR))
   }
   require(amortization == DebtAmortization.MANUAL || rate != null) { localized("Completa la tasa anual confirmada.") }
   val appliedRate = rate.takeIf { amortization == DebtAmortization.FIXED_MONTHLY }
   val limit = debtInstallmentLimit(interval)
   val count = when (endMode) {
    "DATE" -> {
     val end = LocalDate.parse(maturity!!)
     require(end >= due) { AppLanguage.current.backendMessage(DEBT_DATE_ERROR) }
     val installments = installmentsThrough(due, end, interval)
     require(installments in 1L..limit.toLong()) { AppLanguage.current.backendMessage(DEBT_TERM_LIMIT) }
     installments.toInt()
    }
    "BALANCE" -> {
     val opening = checkNotNull(enteredOpening)
     require(appliedRate == null || debtMonthInterest(opening, appliedRate) < BigDecimal.valueOf(netPayment)) {
      AppLanguage.current.backendMessage(DEBT_PAYMENT_INTEREST)
     }
     debtPayoff(opening, netPayment, appliedRate, limit)?.installments
      ?: throw IllegalArgumentException(AppLanguage.current.backendMessage(DEBT_TERM_LIMIT))
    }
    else -> f.positiveInt("months", localized("cantidad de cuotas"))
   }
   val opening = enteredOpening ?: try {
    debtPrincipalFromPayments(netPayment, (finalPayment ?: payment) - chargeAmount, count, appliedRate)
   } catch (_: ArithmeticException) {
    throw IllegalArgumentException(localized("El saldo estimado excede el importe admitido. Revisa la cuota y la fecha de fin."))
   }
   require(opening > 0) { localized("El saldo estimado debe ser positivo. Revisa la cuota, la tasa y los cargos.") }
   F07Command.CreateDebt(id, applyTerms(Debt(id, f.required("name", localized("nombre")), f.required("group", localized("grupo visual"), "Deudas"), currency, DebtKind.valueOf(kind),
    opening, f.date("openingDate"), due.toString(), payment,
    count, rate?.toPlainString(),
    finalPayment, ExtraPaymentPolicy.valueOf(policy), account.ifBlank { null },
    amortization, interval, maturity, endMode == "BALANCE", enteredOpening == null, charges)))
  }
 }
 val installmentMonth = subject.substringBefore("/").takeIf { action == "f07installment" }
 val status = plan.debts.find { it.debt.id == subject.substringAfter("/") } ?: return null
 val debt = status.debt
 Text(localized("{0} · {1} · Principal registrado {2}", debt.name, debt.currency, money(status.principalMinor, debt.currency)))
 if (action == "f07maturity") {
  f.calendar("endDate", localized("Fecha de fin"), debt.maturityDate.orEmpty())
  debtEstimateExplanation("DATE", debt.amortization)?.let { Text(it) }
  return { F07Command.UpdateDebtMaturity(f.draft.request(), debt.id, f.date("endDate", debt.maturityDate.orEmpty())) }
 }
 if (action == "f07verify") {
  Text(localized("El principal registrado se actualizará al saldo que confirmes. Se conservará la referencia de la verificación."))
  f.text("observed", localized("Principal informado por el acreedor"), numeric = true)
  f.calendar("date", localized("Fecha del saldo"), today())
  f.text("reference", localized("Referencia del acreedor"))
  val confirmed = f.check("confirmed", localized("Confirmo el saldo informado por el acreedor"))
  return {
   require(confirmed) { localized("Confirma el saldo del acreedor.") }
   val id = f.draft.request()
   F07Command.VerifyBalance(id, CreditorBalance(id, debt.id, f.date(), f.amount("observed", "principal", allowZero = true), f.required("reference", localized("referencia"))))
  }
 }
 val occurrence = plan.installments.find { it.nominalMonth == installmentMonth && it.templateId == "term-debt:${debt.id}" }
 val expected = occurrence?.pendingMinor?.takeIf { it > 0 }
 if (installmentMonth != null) {
  Text(localized("Cuota de {0}", installmentMonth))
  if (expected != null) Text(localized("Cuota estimada {0}", money(expected, debt.currency)))
 } else Text(localized("Abono extraordinario · {0}", extraPolicyName(debt.extraPaymentPolicy)))
 val account = f.account("account", localized("Cuenta de origen"), cash.filter { it.currency == debt.currency }, debt.suggestedAccountId.orEmpty())
 f.calendar("date", localized("Fecha real del pago"), today())
 f.text("principal", localized("Principal pagado"), "0", numeric = true)
 f.text("interest", localized("Intereses pagados"), "0", numeric = true)
 f.text("charges", localized("Cargos pagados"), "0", numeric = true)
 fun enteredAmount(key: String, label: String) = f.amount(key, label, "0", allowZero = true)
 val actual = runCatching {
  Math.addExact(Math.addExact(enteredAmount("principal", localized("principal")), enteredAmount("interest", localized("intereses"))),
   enteredAmount("charges", localized("cargos")))
 }.getOrNull()
 val difference = if (expected != null && actual != null && actual > 0) expected - actual else null
 if (expected != null && actual != null && actual > 0) Text(localized("Monto pagado {0}", money(actual, debt.currency)))
 val resolution = if (difference != null && difference > 0) {
  Text(localized("Diferencia {0}", money(difference, debt.currency)))
  f.choice("shortfall", localized("¿Cómo manejar la diferencia?"), listOf(
   "" to localized("Elige una opción"),
   "OPEN" to localized("Dejar pendiente en esta cuota"),
   InstallmentShortfall.CARRY_FORWARD.name to localized("Trasladar a próxima cuota"),
   InstallmentShortfall.KEEP_IN_DEBT.name to localized("Mantener en saldo total de deuda"),
  )).takeIf { it.isNotEmpty() }
 } else null
 val shortfall = resolution?.takeUnless { it == "OPEN" }?.let(InstallmentShortfall::valueOf)
 val appliesExtraPolicy = installmentMonth == null || (difference != null && difference < 0)
 if (installmentMonth != null && difference != null && difference < 0) {
  Text(localized("Excedente {0} · {1}", money(-difference, debt.currency), extraPolicyName(debt.extraPaymentPolicy)))
 }
 if (appliesExtraPolicy) {
  f.text("nextInstallment", localized("Nueva cuota confirmada (opcional)"), numeric = true)
  f.text("newTerm", localized("Nueva cantidad de cuotas confirmada (opcional)"), numeric = true)
 }
 return {
  require(account.isNotEmpty()) { localized("Elige una cuenta de origen.") }
  require(installmentMonth == null || expected != null) { localized("Elige una cuota pendiente.") }
  require(difference == null || difference <= 0 || resolution != null) { localized("Elige cómo manejar la diferencia de la cuota.") }
  val id = f.draft.request()
  F07Command.PayDebt(id, DebtPayment(id, debt.id, account, f.date(), installmentMonth,
   enteredAmount("principal", localized("principal")), enteredAmount("interest", localized("intereses")),
   enteredAmount("charges", localized("cargos")),
   if (appliesExtraPolicy) f.optionalAmount("nextInstallment", localized("nueva cuota")) else null,
   f.value("newTerm").takeIf { appliesExtraPolicy && it.isNotBlank() }?.let { f.positiveInt("newTerm", localized("nuevo plazo")) },
   expected.takeUnless { resolution == "OPEN" }, shortfall))
 }
}

private fun savingsFundingAccounts(goal: SavingGoal, cash: List<AccountDetail>, funds: List<ReserveFund>): List<AccountDetail> {
 val linked = funds.find { it.id == "saving-goal:${goal.id}" }?.preferredAccountId
 return cash.filter { it.currency == goal.currency && (!it.hiddenFromSummary || it.id == linked) }
}

@Composable private fun SavingFields(
 action: String, subject: String, month: String, plan: F07Snapshot, cash: List<AccountDetail>, funds: List<ReserveFund>, f: Fields, createSavingsAccount: ((Currency) -> Unit)?,
): (() -> F07Command)? {
 val status = plan.savings.find { it.goal.id == subject }
 val goal = status?.goal
 if (status == null || goal == null) return null
 val type = when (action) {
  "f07contribute" -> SavingAction.CONTRIBUTE
  "f07withdraw" -> SavingAction.WITHDRAW
  "f07reallocate" -> SavingAction.REALLOCATE
  "f07transfer" -> SavingAction.TRANSFER
  else -> SavingAction.EXTERNAL
 }
 val accounts = cash.filter { it.currency == goal.currency }
 val eligibleFunding = savingsFundingAccounts(goal, cash, funds)
 if (type == SavingAction.CONTRIBUTE && eligibleFunding.isEmpty()) {
  val inColones = goal.currency == Currency.CRC
  Panel {
   Text(localized(if (inColones) "Para aportar a {0}, agregá una cuenta en colones." else "Para aportar a {0}, agregá una cuenta en dólares.", goal.name))
   Text(localized("El aporte necesita una cuenta en {0}.", goal.currency))
  }
  if (createSavingsAccount != null) Action(localized(if (inColones) "Crear cuenta en colones" else "Crear cuenta en dólares"), enabled = !f.busy, accent = true) {
   createSavingsAccount(goal.currency)
  }
  return null
 }
 val origin = when (type) {
  SavingAction.CONTRIBUTE, SavingAction.EXTERNAL -> eligibleFunding
  else -> accounts.filter { account -> status.accounts.any { it.accountId == account.id && it.minor > 0 } }
 }
 Text("${goal.name} · ${goal.group} · ${goal.currency}")
 when (type) {
  SavingAction.CONTRIBUTE -> Text(goal.monthlyMinor?.let {
   localized("Aparta dinero disponible. Aporte adicional estimado para {0}: {1}.", month, money(status.attainableThisMonthMinor, goal.currency))
  } ?: localized("Aporte mensual sin definir"))
  SavingAction.WITHDRAW -> Text(localized("Libera dinero de la meta al saldo disponible de la misma cuenta."))
  SavingAction.REALLOCATE -> Text(localized("Mueve la reserva a otra meta en la misma cuenta."))
  SavingAction.TRANSFER -> Text(localized("Confirma un traslado de dinero y su reserva entre cuentas propias."))
  SavingAction.EXTERNAL -> Text(localized("Registra un gasto a favor de otra persona o entidad. El aporte conserva el grupo visual de la meta."))
 }
 val account = f.account("account", localized("Cuenta de origen"), origin)
 val destination = if (type == SavingAction.TRANSFER) f.account("destination", localized("Cuenta propia de destino"), eligibleFunding.filter { it.id != account }) else null
 val target = if (type == SavingAction.REALLOCATE) f.choice("goal", localized("Meta de destino"),
  plan.savings.filter { it.goal.id != goal.id && it.goal.currency == goal.currency }.map { it.goal.id to it.goal.name }) else null
 if (type == SavingAction.EXTERNAL) f.text("recipient", localized("Beneficiario externo"))
 f.text("amount", localized("Monto/Importe"), numeric = true)
 f.calendar("date", localized("Fecha del aporte o movimiento"), today())
 val confirmed = when (type) {
  SavingAction.EXTERNAL -> f.check("confirmed", localized("Confirmo el aporte externo real"))
  else -> true
 }
 return {
  require(confirmed) { localized("Confirma el movimiento real.") }
  require(account.isNotEmpty()) { localized("Elige una cuenta de origen.") }
  require(destination != "" && target != "") { localized("Elige el destino.") }
  val id = f.draft.request()
  F07Command.MoveSaving(id, SavingEvent(id, type, goal.id, account, f.date(), f.amount(),
   destination, target, if (type == SavingAction.EXTERNAL) f.required("recipient", localized("beneficiario")) else null))
 }
}

@Composable private fun Fields.currency() =
 Currency.valueOf(choice("currency", localized("Moneda"), Currency.entries.map { it.name to it.name }))

private fun Fields.positiveInt(key: String, label: String, default: String = "") =
 value(key, default).trim().toIntOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException(localized("Revisa {0}. Usa un número entero positivo.", label))

private fun Fields.optionalAmount(key: String, label: String): Long? =
 if (value(key).isBlank()) null else amount(key, label)

@Composable private fun ProjectFields(
 action: String, subject: String, plan: F07Snapshot, ledger: F05Snapshot, cash: List<AccountDetail>, f: Fields,
): (() -> F07Command)? {
 if (action == "f07project") {
  f.text("name", localized("Nombre del proyecto"))
  f.text("group", localized("Grupo visual"), "Proyectos")
  val currency = f.currency()
  f.text("target", localized("Objetivo de financiación"), numeric = true)
  val goal = f.choice("goal", localized("Meta de ahorro vinculada"), listOf("" to localized("Sin meta vinculada")) +
   plan.savings.filter { it.goal.currency == currency }.map { it.goal.id to it.goal.name })
  return {
   val id = f.draft.request()
   F07Command.SaveProject(id, Project(id, f.required("name", localized("nombre")), f.required("group", localized("grupo visual")),
    currency, f.amount("target", localized("objetivo")), goal.ifBlank { null }))
  }
 }
 val owner = plan.projects.find { if (action == "f07item") it.project.id == subject else it.items.any { item -> item.item.id == subject } } ?: return null
 val item = owner.items.find { it.item.id == subject }?.item
 val project = owner.project
 Text("${project.name} · ${project.currency}")
 if (action == "f07item") {
  f.text("name", localized("Nombre de la partida"))
  f.text("estimated", localized("Importe estimado"), numeric = true)
  return {
   val id = f.draft.request()
   F07Command.SaveProjectItem(id, ProjectItem(id, project.id, f.required("name", localized("nombre")), f.amount("estimated", localized("estimación"), allowZero = true)))
  }
 }
 if (item == null) return null
 Text(item.name)
 if (action == "f07projectlink") {
  val alreadyLinked = plan.projects.flatMap { it.items }.flatMap { it.payments }.map { it.operationId }.toSet()
  val accounts = ledger.accounts.filter { it.currency == project.currency }.map { it.id }.toSet()
  val operations = ledger.operations.filter {
   it.accountId in accounts && it.type in setOf("EXPENSE", "CREDIT_PURCHASE") &&
    !it.voided && it.originalId == null && it.id !in alreadyLinked && !it.id.endsWith(":fee")
  }
  Text(localized("Vincula el gasto registrado para que cuente en la partida."))
  val operation = f.choice("operation", localized("Pago registrado"), operations.reversed().map { it.id to operationChoice(it, project.currency) })
  return {
   require(operation.isNotBlank()) { localized("Elige un pago registrado.") }
   val id = f.draft.request()
   F07Command.LinkProjectPayment(id, ProjectPayment(id, item.id, operation))
  }
 }
 Text(localized("Registra el pago una sola vez. Si ya aparece en Movimientos, usa Vincular pago existente."))
 val account = f.account("account", localized("Cuenta de origen"), cash.filter { it.currency == project.currency })
 val reserved = ledger.funds.find { it.id == projectFundId(project.id) }?.balances
  ?.find { it.accountId == account }?.minor ?: 0L
 f.calendar("date", localized("Fecha real del pago"), today())
 f.text("amount", localized("Importe pagado"), numeric = true)
 val useReserve = reserved > 0L && f.check("useReserve:$account", localized("Usar la reserva del proyecto"))
 return {
  require(account.isNotBlank()) { localized("Elige una cuenta de origen.") }
  F07Command.RecordProjectPayment(f.draft.request(), item.id, account, f.date(), f.amount(),
   reserveBalanceMinor = if (useReserve) reserved else 0L)
 }
}

@Composable private fun CreditFields(
 action: String, subject: String, plan: F07Snapshot, ledger: F05Snapshot, f: Fields,
): (() -> F07Command)? {
 val old = plan.statements.find { it.statement.id == subject }?.statement
 val accountId = if (action == "f07statementpay") old?.accountId ?: return null else subject
 val account = ledger.accounts.find { it.id == accountId && it.kind == "LIABILITY" && !it.archived } ?: return null
 val purchases = ledger.operations.filter { it.type == "CREDIT_PURCHASE" && it.accountId == account.id }
 val payments = ledger.operations.filter { it.type in setOf("CREDIT_PAYMENT", "FX_CREDIT_PAYMENT") && it.destinationId == account.id }
 Text("${account.name} · ${account.currency}")
 val linked = plan.statements.flatMap { it.statement.purchaseIds + it.statement.paymentIds }.toSet()
 if (action == "f07statementpay" && old != null) {
  Text(localized("Corte {0} · Vence {1}", old.cutoffDate, old.dueDate))
  val candidates = payments.filter { (it.bookedDate ?: it.date) >= old.cutoffDate && it.id !in linked }
  val operation = f.choice("operation", localized("Pago registrado"), candidates.reversed().map { it.id to operationChoice(it, account.currency) })
  return {
   require(operation.isNotBlank()) { localized("Elige un pago registrado.") }
   F07Command.LinkStatementPayment(f.draft.request(), old.id, operation)
  }
 }
 if (action == "f07evidence") {
  Text(localized("Pega una referencia del correo o comprobante y elige el movimiento que respalda."))
  val kind = CreditEvidenceKind.valueOf(f.choice("kind", localized("Qué documenta"), CreditEvidenceKind.entries.map { it.name to creditEvidenceName(it) }))
  val operations = if (kind == CreditEvidenceKind.PURCHASE) purchases else payments
  val operation = f.choice("operation", localized("Movimiento de la tarjeta"), operations.reversed().map { it.id to operationChoice(it, account.currency) })
  f.text("reference", localized("Referencia del correo o comprobante"))
  return {
   require(operation.isNotBlank()) { localized("Elige el movimiento de la tarjeta.") }
   val id = f.draft.request()
   F07Command.LinkCreditEvidence(id, CreditEvidence(id, account.id, operation, kind, f.required("reference", localized("referencia"))))
  }
 }
 f.calendar("cutoff", localized("Fecha de corte"), today())
 f.calendar("due", localized("Fecha de vencimiento"), today())
 f.text("amount", localized("Saldo informado al corte"), numeric = true)
 Text(localized("Marca los movimientos incluidos por el emisor en este corte."))
 val cutoff = f.value("cutoff", today())
 val purchaseIds = StatementOperations(purchases.filter { (it.bookedDate ?: it.date) <= cutoff && it.id !in linked }, account.currency, localized("Compra"), f)
 val paymentIds = StatementOperations(payments.filter { (it.bookedDate ?: it.date) >= cutoff && it.id !in linked }, account.currency, localized("Pago"), f)
 return {
  val id = f.draft.request()
  F07Command.SaveStatement(id, CreditStatement(id, account.id, f.date("cutoff"), f.date("due"),
   f.amount("amount", localized("saldo"), allowZero = true, signed = true), purchaseIds, paymentIds))
 }
}

@Composable private fun StatementOperations(
 operations: List<OperationDetail>, currency: Currency, label: String, f: Fields,
): List<String> {
 val selected = mutableListOf<String>()
 operations.reversed().forEach { operation ->
  if (f.check("include-${operation.id}", "$label · ${operationChoice(operation, currency)}")) {
   selected.add(operation.id)
  }
 }
 return selected
}

private fun operationChoice(operation: OperationDetail, currency: Currency): String {
 val amount = if (operation.type == "FX_CREDIT_PAYMENT") operation.destinationMinor ?: operation.amountMinor else operation.amountMinor
 return "${operation.date} · ${operationLabel(operation)} · ${money(amount, currency)}${if (operation.voided) localized(" · Anulado") else ""}"
}
