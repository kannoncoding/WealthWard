package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import io.github.kannoncoding.wealthward.data.projectFundId
import io.github.kannoncoding.wealthward.data.savingPurpose
import io.github.kannoncoding.wealthward.domain.*

internal fun debtKindName(kind: DebtKind) = when (kind) {
 DebtKind.PERSONAL_LOAN -> localized("Préstamo")
 DebtKind.INSTALLMENT -> localized("Compra en cuotas")
 DebtKind.MORTGAGE -> localized("Hipoteca")
 DebtKind.OTHER -> localized("Otra deuda")
}

internal fun extraPolicyName(policy: ExtraPaymentPolicy) = when (policy) {
 ExtraPaymentPolicy.REDUCE_TERM -> localized("Reducir plazo")
 ExtraPaymentPolicy.REDUCE_INSTALLMENT -> localized("Reducir cuota")
 ExtraPaymentPolicy.MANUAL -> localized("Condiciones por confirmar")
}

internal fun savingActionName(action: SavingAction) = when (action) {
 SavingAction.CONTRIBUTE -> localized("Aporte a ahorro propio")
 SavingAction.WITHDRAW -> localized("Retiro de ahorro a disponible")
 SavingAction.REALLOCATE -> localized("Reasignación entre metas")
 SavingAction.TRANSFER -> localized("Transferencia propia de ahorro")
 SavingAction.EXTERNAL -> localized("Aporte externo · gasto")
}

internal fun creditEvidenceName(kind: CreditEvidenceKind) = when (kind) {
 CreditEvidenceKind.PURCHASE -> localized("Compra con tarjeta")
 CreditEvidenceKind.PAYMENT -> localized("Pago de tarjeta")
}

internal fun debtOpeningAssumption(amortization: DebtAmortization): String =
 if (amortization == DebtAmortization.FIXED_MONTHLY)
  localized("El saldo se estima con la tasa fija mensual. Si faltan cargos, se suponen cero.")
 else localized("Con seguimiento manual, el saldo se estima sin intereses. Si faltan cargos, se suponen cero.")

internal fun debtEstimateExplanation(mode: String, amortization: DebtAmortization): String? = when {
 mode == "DATE" -> localized("El plazo estimado cuenta las cuotas según la frecuencia hasta la fecha de fin indicada.")
 mode == "BALANCE" && amortization == DebtAmortization.FIXED_MONTHLY ->
  localized("El plazo estimado usa la tasa fija mensual y descuenta los cargos indicados de cada cuota. Si faltan cargos, se suponen cero.")
 mode == "BALANCE" -> localized("La estimación descuenta los cargos indicados y supone que el resto de cada cuota reduce el principal, sin intereses.")
 else -> null
}

@Composable internal fun TermDebtCards(plan: F07Snapshot, ledger: F05Snapshot, open: (String, String) -> Unit, showListChrome: Boolean = true, installments: @Composable (String) -> Unit) {
 if (showListChrome) {
  Action(localized("Crear deuda")) { open("f07debt", "") }
  GoldClasp()
  Text(localized("Lista de deudas actuales"), style = MaterialTheme.typography.titleLarge)
 }
 if (plan.debts.isEmpty()) Text(localized("Aún no hay deudas a plazo."))
 plan.debts.forEachIndexed { index, status ->
  if (index > 0) GoldClasp()
  val debt = status.debt
  val actions = buildList {
   if (debt.kind == DebtKind.PERSONAL_LOAN) {
    add(recordAction(localized("Editar préstamo"), debt.name) { open("f07editLoan", debt.id) })
   }
   if (debt.kind == DebtKind.MORTGAGE || debt.maturityDate != null) {
    add(recordAction(localized("Editar vencimiento"), debt.name) { open("f07maturity", debt.id) })
   }
   add(recordAction(localized("Verificar saldo"), debt.name) { open("f07verify", debt.id) })
   add(recordAction(localized("Cuota y día de cobro"), debt.name) { open("f07terms", debt.id) })
   if (!debt.sharedPayment) add(recordAction(localized("Editar aporte en calculadora"), debt.name) { open("f07debtShare", debt.id) })
   if (status.principalMinor > 0) {
    add(recordAction(localized("Registrar abono extraordinario"), debt.name) { open("f07extra", debt.id) })
   }
  }
  RecordCard(debt.name, buildString {
   appendLine("${debt.group} · ${debtKindName(debt.kind)}")
   appendLine(localized("Principal registrado {0}", money(status.principalMinor, debt.currency)))
   val opening = money(debt.openingMinor, debt.currency)
   appendLine(if (debt.estimatedOpeningPrincipal) localized("Apertura estimada {0} · {1}", debt.openingDate, opening)
    else localized("Apertura {0} · {1}", debt.openingDate, opening))
   debt.maturityDate?.let { appendLine(localized("Fecha de fin registrada {0}", it)) }
   if (status.principalMinor == 0L && status.projectedRemainingMonths == 0) appendLine(localized("Deuda liquidada"))
   else {
    appendLine(localized("Primera cuota {0} · cada {1} mes(es) · cuota inicial {2}", debt.firstDueDate, debt.intervalMonths, money(debt.installmentMinor, debt.currency)))
    appendLine(localized("Tasa anual {0} · {1}", debt.annualRatePercent?.let { "$it %" } ?: localized("Por confirmar"), extraPolicyName(debt.extraPaymentPolicy)))
    appendLine(if (debt.amortization == DebtAmortization.FIXED_MONTHLY) localized("Amortización mensual a tasa fija") else localized("Seguimiento manual"))
    if (status.estimated) appendLine(localized("Proyección estimada. Confirma las condiciones con el acreedor."))
    status.projectedInstallmentMinor?.let { appendLine(localized("Cuota proyectada {0}", money(it, debt.currency))) }
    val mode = when {
     debt.maturityDate != null -> "DATE"
     debt.estimateTermFromBalance -> "BALANCE"
     else -> "COUNT"
    }
    debtEstimateExplanation(mode, debt.amortization)?.let { appendLine(it) }
    if (debt.estimatedOpeningPrincipal) appendLine(debtOpeningAssumption(debt.amortization))
    debt.installmentChargesMinor?.let { appendLine(localized("Cargos por cuota {0}", money(it, debt.currency))) }
    if (debt.estimateTermFromBalance) status.projectedPayoffDate?.let {
     appendLine(localized("Fecha de cancelación estimada {0}", it))
    }
    status.projectedRemainingMonths?.let { appendLine(localized("Plazo restante proyectado {0} cuotas", it)) }
    debt.finalInstallmentMinor?.let { appendLine(localized("Última cuota configurada {0}", money(it, debt.currency))) }
   }
   status.creditorBalance?.let {
    append(localized("Principal informado por el acreedor: {0} · {1}\n{2}", money(it.principalMinor, debt.currency), it.date, it.reference))
   } ?: append(localized("Sin verificación del acreedor"))
  }, actions)
  status.payments.forEach { payment ->
   val account = ledger.accounts.find { it.id == payment.accountId }
   InfoCard("${payment.date} · ${if (payment.extra) localized("Abono extraordinario") else localized("Cuota {0}", payment.installmentMonth)}",
    buildString {
     append(localized("{0}\nPrincipal {1}\nIntereses {2}\nCargos {3}\nTotal pagado {4}", account?.name.orEmpty(), money(payment.principalMinor, debt.currency), money(payment.interestMinor, debt.currency), money(payment.chargesMinor, debt.currency), money(payment.totalMinor, debt.currency)))
     payment.scheduledExpectedMinor?.let {
      append("\n").append(localized("Cuota estimada {0}", money(it, debt.currency)))
      val resolution = when (payment.installmentShortfall) {
       InstallmentShortfall.CARRY_FORWARD -> localized("Diferencia trasladada a próxima cuota: {0}", money(payment.shortfallMinor, debt.currency))
       InstallmentShortfall.KEEP_IN_DEBT -> localized("Diferencia mantenida en saldo total de deuda: {0}", money(payment.shortfallMinor, debt.currency))
       null -> if (payment.hasExcess) localized("Excedente {0}", money(payment.totalMinor - it, debt.currency)) else null
      }
      resolution?.let { append("\n").append(it) }
     }
    }, 2)
  }
  installments(debt.id)
 }
}

@Composable internal fun SavingsWorkspace(plan: F07Snapshot, ledger: F05Snapshot, open: (String, String) -> Unit) {
 val funds = ledger.funds.filterNot { it.archived }
 val purposes = funds.filter { it.kind == ReserveFundKind.PURPOSE }
 val hasSavings = plan.savings.any { status -> funds.any { it.id == savingPurpose(status.goal.id) } }
 val populated = purposes.isNotEmpty() || hasSavings
 var showIntents by rememberSaveable { mutableStateOf(false) }

 if (showIntents) {
  SavingsPanel(gap = 10) {
   Text(localized("¿Qué querés hacer?"), style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 22.sp))
   Text(localized("Ahorrá poco a poco para una meta o apartá dinero que ya tenés en una cuenta."),
    color = savingsMuted(), style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 17.sp))
   WorkspaceAction("Ahorrar para una meta", primary = true) { open("f07goal", "") }
   WorkspaceAction("Apartar dinero que ya tengo", primary = true) { open("apartMoney", "") }
  }
 } else WorkspaceAction("Añadir meta o apartado") { showIntents = true }
 WorkspaceAction("Ver proyectos") { open("sectionFinancialProjects", "") }
 if (populated) SavingsDivider() else if (!showIntents) {
  SavingsPanel(gap = 10) {
   Text(localized("Todavía no hay ahorros ni metas"), style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp, lineHeight = 21.sp))
   Text(localized("Podés añadir una meta o apartar dinero de una cuenta."), color = savingsMuted(),
    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 17.sp))
  }
 }

 purposes.forEach { fund ->
  val canRelease = fund.balances.any { balance ->
   balance.minor > 0 && ledger.accounts.any { it.id == balance.accountId && !it.archived }
  }
  val accounts = fund.balances.filter { it.minor > 0 }.mapNotNull { balance ->
   ledger.accounts.find { it.id == balance.accountId }?.let { account ->
    localized("Apartado en {0} · {1}", account.name, money(balance.minor, account.currency))
   }
  }
  SavingsRecord(
   name = fund.name, summary = accounts.joinToString("\n").ifBlank { localized("Sin dinero apartado") },
   primaryLabel = if (canRelease) "Liberar dinero" else "Apartar dinero",
   primary = { open(if (canRelease) "release" else "reserve", fund.id) },
   actions = reserveFundActions(fund, ledger, open).filterNot {
    it.shortLabel == localized(if (canRelease) "Retirar" else "Aportar")
   },
   details = buildString { appendFundAccounts(fund, ledger) },
  )
 }
 plan.savings.forEach { status ->
  val goal = status.goal
  val fund = funds.find { it.id == savingPurpose(goal.id) } ?: return@forEach
  val actions = reserveFundActions(fund, ledger, open, editGoalId = goal.id) +
   recordAction(localized("Registrar aporte externo"), goal.name) { open("f07external", goal.id) }
  SavingsRecord(
   name = goal.name, summary = localized("Ahorrado · {0} de {1}", plannedMoney(status.fundedMinor, goal.currency), plannedMoney(goal.targetMinor, goal.currency)),
   primaryLabel = "Agregar ahorro", primary = { open("f07contribute", goal.id) },
   actions = actions.filterNot { it.shortLabel == localized("Aportar") },
   details = buildString {
    appendLine(localized("{0} · Ahorro propio", goal.group))
    appendLine(localized("Meta {0} para {1} · Prioridad {2}", money(goal.targetMinor, goal.currency), goal.targetDate?.let(::ledgerDate) ?: localized("Sin fecha objetivo"), goal.priority))
    appendFundAccounts(fund, ledger)
    appendLine()
    appendLine(goal.monthlyMinor?.let { localized("Aporte mensual previsto {0}", money(it, goal.currency)) } ?: localized("Aporte mensual sin definir"))
    appendLine(localized("Aportado en el periodo {0}", money(status.contributedThisMonthMinor, goal.currency)))
    if (goal.monthlyMinor != null) append(localized("Aporte adicional alcanzable en el periodo, estimado: {0}", money(status.attainableThisMonthMinor, goal.currency)))
    status.events.forEach { event ->
     appendLine()
     append("${event.date} · ${savingActionName(event.action)} · ${money(event.minor, goal.currency)}${event.recipient?.let { " · $it" }.orEmpty()}")
    }
   },
  )
 }
}

@Composable
private fun SavingsDivider() {
 val palette = LocalPalette.current
 val gold = palette.classicColor(if (palette.isDark) Color(0xFFD4B577) else Color(0xFF88693A), palette.ornament)
 Box(Modifier.fillMaxWidth().height(5.dp)) {
  Box(Modifier.align(Alignment.Center).fillMaxWidth().height(1.dp).background(gold.copy(alpha = .43f)))
  Box(Modifier.align(Alignment.TopCenter).offset(y = (-2).dp).size(5.dp).rotate(45f)
   .background(gold, RoundedCornerShape(1.dp)))
 }
}

@Composable
private fun SavingsRecord(
 name: String, summary: String, primaryLabel: String, primary: () -> Unit,
 actions: List<CompactAction>, details: String,
) {
 var expanded by rememberSaveable(name) { mutableStateOf(false) }
 SavingsPanel {
  Text(name, style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp, lineHeight = 21.sp))
  Text(summary, color = savingsMuted(), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 16.sp))
  WorkspaceAction(primaryLabel, action = primary)
  WorkspaceAction(if (expanded) "Ocultar detalles" else "Ver detalles") { expanded = !expanded }
  if (expanded) {
   Text(details, style = MaterialTheme.typography.bodyMedium)
   RecordActionGrid(actions)
  }
 }
}

@Composable
private fun savingsMuted() = WorkspaceColors.muted

@Composable
private fun SavingsPanel(gap: Int = 8, content: @Composable ColumnScope.() -> Unit) {
 val spacing = LocalUiSize.current.spacingScale
 val shape = RoundedCornerShape(14.dp * spacing)
 val fill = WorkspaceColors.fill
 androidx.compose.runtime.CompositionLocalProvider(LocalCardSurface provides fill) {
  Column(Modifier.fillMaxWidth().clip(shape).background(fill).border(1.dp, WorkspaceColors.outline, shape)
   .padding(horizontal = 14.dp * spacing, vertical = 13.dp * spacing),
   verticalArrangement = Arrangement.spacedBy(gap.dp * spacing), content = content)
 }
}

@Composable
internal fun WorkspaceAction(label: String, primary: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
 val spacing = LocalUiSize.current.spacingScale
 val palette = LocalPalette.current
 val colors = WorkspaceColors
 val fill = if (primary && enabled) colors.accent else colors.fill
 val ink = if (!enabled) colors.muted else if (primary) {
  palette.classicColor(if (palette.isDark) Color(0xFF161616) else Color.White, palette.onAccent)
 } else colors.ink
 val shape = RoundedCornerShape(12.dp * spacing)
 val outline = if (primary && enabled) Modifier else Modifier.border(1.dp, colors.outline, shape)
 Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(fill).then(outline)
  .clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 10.dp * spacing, vertical = 6.dp),
  contentAlignment = Alignment.Center) {
  Text(localized(label), color = ink, style = MaterialTheme.typography.labelLarge)
 }
}

internal object WorkspaceColors {
 val fill @Composable get() = themed(Color(0xFFFAF1E1), Color(0xFF242323), LocalPalette.current.panel)
 val outline @Composable get() = themed(Color(0xFFBAA98E), Color(0xFF746C5D), LocalPalette.current.actionOutline)
 val ink @Composable get() = themed(Color(0xFF151515), Color(0xFFF7EFDF), LocalPalette.current.ink)
 val accent @Composable get() = themed(Color(0xFF005753), Turquoise, LocalPalette.current.accent)
 val muted @Composable get() = themed(Color(0xFF655C4E), Color(0xFFC7BBA5), LocalPalette.current.muted)

 @Composable private fun themed(light: Color, dark: Color, themed: Color): Color {
  val palette = LocalPalette.current
  return palette.classicColor(if (palette.isDark) dark else light, themed)
 }
}

@Composable internal fun SavingsProjects(plan: F07Snapshot, ledger: F05Snapshot, open: (String, String) -> Unit) {
 val funds = ledger.funds.filter { !it.archived && it.kind == ReserveFundKind.PROJECT }.associateBy { it.id }
 WorkspaceAction("Crear proyecto", primary = true) { open("f07project", "") }
 if (funds.isEmpty()) {
  SavingsPanel {
   Text(localized("Todavía no hay proyectos"), style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp, lineHeight = 21.sp))
  }
 }
 plan.projects.forEach { status ->
  val project = status.project
  val fund = funds[projectFundId(project.id)] ?: return@forEach
  val goal = plan.savings.find { it.goal.id == project.goalId }?.goal
  RecordCard(project.name, buildString {
   appendLine(localized("{0} · Proyecto", project.group))
   appendLine(localized("Objetivo de financiación {0}", money(project.targetMinor, project.currency)))
   if (goal != null) appendLine(localized("Comparte la reserva de {0}", goal.name))
   appendFundAccounts(fund, ledger)
  }, reserveFundActions(fund, ledger, open) +
   recordAction(localized("Añadir partida"), project.name) { open("f07item", project.id) })
  status.items.forEach { item ->
   RecordCard(item.item.name, localized("Estimado {0}\nReal {1}", money(item.item.estimatedMinor, project.currency), money(item.actualMinor, project.currency)),
    listOf(
     recordAction(localized("Vincular pago existente"), item.item.name) { open("f07projectlink", item.item.id) },
     recordAction(localized("Registrar pago real"), item.item.name) { open("f07projectpay", item.item.id) },
    ))
   item.payments.forEach { payment ->
    ledger.operations.find { it.id == payment.operationId }?.let { Text(localized("Movimiento vinculado: {0} · {1}", it.date, it.merchant.ifBlank { it.type })) }
   }
  }
 }
}

private fun StringBuilder.appendFundAccounts(fund: ReserveFund, ledger: F05Snapshot) {
 fund.preferredAccountId?.let { id ->
  ledger.accounts.find { it.id == id }?.let {
   appendLine(if (it.deleted) localized("Esta cuenta fue eliminada.") else localized("Cuenta asociada · {0}", it.name))
  }
 }
 fund.balances.forEach { reserve ->
  ledger.accounts.find { it.id == reserve.accountId }?.let {
   appendLine("${it.name} · ${money(reserve.minor, it.currency)}")
  }
 }
 if (fund.balances.isEmpty()) fund.currency?.let { appendLine(money(0L, it)) }
 if (fund.balances.any { it.minor != 0L }) append(localized("Libera el saldo reservado antes de eliminar."))
}

private fun reserveFundActions(
 fund: ReserveFund, ledger: F05Snapshot, open: (String, String) -> Unit, editGoalId: String? = null,
): List<CompactAction> {
 val goalId = fund.purposeId.takeIf { it.startsWith("saving-goal:") }?.removePrefix("saving-goal:")
 val canAllocate = ledger.funds.any { it.id == fund.purposeId && !it.archived }
 val hasMoney = fund.balances.any { it.minor > 0 }
 val canUse = fund.balances.any { balance -> balance.minor > 0 && ledger.accounts.any { it.id == balance.accountId && !it.archived } }
 return buildList {
  if (canAllocate) add(recordAction(localized("Aportar"), fund.name) {
   if (goalId == null) open("reserve", fund.id) else open("f07contribute", goalId)
  })
  if (canUse) {
   add(recordAction(localized("Retirar"), fund.name) {
    if (goalId == null) open("release", fund.id) else open("f07withdraw", goalId)
   })
   val canReallocate = goalId == null || ledger.funds.any {
    it.kind == ReserveFundKind.SAVING && it.purposeId != fund.purposeId && !it.archived && it.currency == fund.currency
   }
   if (canReallocate) add(recordAction(localized("Reasignar"), fund.name) {
    if (goalId == null) open("redistribute", fund.id) else open("f07reallocate", goalId)
   })
   if (ledger.accounts.any { candidate -> !candidate.archived && candidate.kind == "CASH" &&
       fund.balances.any { it.accountId != candidate.id && it.minor > 0 &&
           ledger.accounts.any { owner -> owner.id == it.accountId && owner.currency == candidate.currency } } }) {
    add(recordAction(localized("Mover reserva"), fund.name) {
     if (goalId == null) open("moveReserve", fund.id) else open("f07transfer", goalId)
    })
   }
   add(recordAction(localized("Registrar gasto"), fund.name) { open("expenseFund", fund.id) })
  }
  if (fund.preferredAccountId == null || ledger.accounts.none { !it.archived && it.id == fund.preferredAccountId }) {
   add(recordAction(localized("Vincular cuenta"), fund.name) { open("editFund", fund.id) })
  }
  if (editGoalId != null) {
   add(recordAction(localized("Editar meta"), fund.name) { open("f07editGoal", editGoalId) })
   if (ledger.accounts.any { !it.archived && it.id == fund.preferredAccountId }) {
    add(recordAction(localized("Cambiar cuenta vinculada"), fund.name) { open("editFund", fund.id) })
   }
  } else add(recordAction(localized("Editar"), fund.name) { open("editFund", fund.id) })
  add(recordAction(localized("Eliminar"), fund.name, enabled = !hasMoney) { open("deleteFund", fund.id) })
 }
}

@Composable internal fun CreditStatementCards(plan: F07Snapshot, ledger: F05Snapshot, accountId: String, open: (String, String) -> Unit) {
 val account = ledger.accounts.find { it.id == accountId } ?: return
 Text(localized("Estados de cuenta y comprobantes"), style = MaterialTheme.typography.titleLarge)
 if (!account.archived) {
  Action(localized("Registrar corte de tarjeta")) { open("f07statement", accountId) }
  Action(localized("Vincular correo o comprobante")) { open("f07evidence", accountId) }
 }
 val statements = plan.statements.filter { it.statement.accountId == accountId }
 if (statements.isEmpty()) Text(localized("No hay estados de cuenta para esta cuenta."))
 statements.forEach { status ->
  val statement = status.statement
  val holds = ledger.holds.filter { it.id in status.pendingHoldIds }
  InfoCard(localized("Corte {0}", statement.cutoffDate), localized("Vencimiento {0}\nSaldo de apertura registrado {1}\nSaldo informado al corte {2}\nPendiente de pago {3}\nCompras pendientes de contabilizar {4} {5}", statement.dueDate, money(status.openingMinor, account.currency), money(statement.statementMinor, account.currency), money(status.pendingMinor, account.currency), account.currency, total(holds.map { it.minor })), 3)
  ledger.holds.filter { it.id in status.pendingHoldIds }.forEach { hold ->
   Text(localized("Pendiente · {0} · {1}", hold.merchant, money(hold.minor, account.currency)))
  }
  ledger.operations.filter { it.id in statement.purchaseIds || it.id in statement.paymentIds }.forEach { operation ->
   Text("${operation.date} · ${operationLabel(operation)}")
  }
  if (!account.archived) Action(localized("Vincular pago al corte {0}", statement.cutoffDate)) { open("f07statementpay", statement.id) }
 }
 plan.evidence.filter { it.accountId == accountId }.forEach { evidence ->
  val operation = ledger.operations.find { it.id == evidence.operationId }
  InfoCard(creditEvidenceName(evidence.kind), "${operation?.let { "${it.date} · ${operationLabel(it)}\n" }.orEmpty()}${evidence.reference}", 2)
 }
}

internal fun operationLabel(operation: OperationDetail) = when (operation.type) {
 "CREDIT_PAYMENT", "FX_CREDIT_PAYMENT" -> localized("Pago de tarjeta")
 else -> operation.merchant.ifBlank { operation.category.ifBlank { operation.type } }
}

internal val DebtReviewBackground = Color(0xFF101213)
private val debtPanel: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFF202627), LocalPalette.current.panel)
private val debtBorder: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFF384345), LocalPalette.current.divider)
private val debtWhite: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFFF7F0E6), LocalPalette.current.ink)
private val debtMuted: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFFBFCAC8), LocalPalette.current.muted)
private val debtPaper: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFFF5EFE6), LocalPalette.current.panel)
private val debtInk: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFF151515), LocalPalette.current.ink)
private val debtField: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFFFFFCF7), LocalPalette.current.base)
private val debtFieldBorder: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFFD7CDBF), LocalPalette.current.actionOutline)
private val debtFieldInk: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFF596666), LocalPalette.current.muted)
private val debtDestructive: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFFA14848), LocalPalette.current.red.background)
private val debtTeal: Color
 @Composable get() = LocalPalette.current.classicColor(Color(0xFF007D79), LocalPalette.current.accent)

private val debtDestructiveInk: Color
 @Composable get() = LocalPalette.current.classicColor(Color.White, LocalPalette.current.red.text)

private fun debtReviewMoney(minor: Long, currency: Currency): String {
 val symbols = DecimalFormatSymbols.getInstance(AppLanguage.current.locale)
 if (AppLanguage.current == AppLanguage.SPANISH) symbols.groupingSeparator = '.'
 return "${currency.name} ${DecimalFormat("#,##0.##", symbols).format(BigDecimal.valueOf(minor, 2))}"
}

private fun debtReviewDate(date: String): String = LocalDate.parse(date)
 .format(DateTimeFormatter.ofPattern(if (AppLanguage.current == AppLanguage.SPANISH) "dd/MM/uuuu" else "MM/dd/uuuu"))

@Composable
private fun DebtReviewText(value: String, size: Int, leading: Int, color: Color = debtWhite,
 weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) {
 Text(value, modifier = modifier, color = color, style = MaterialTheme.typography.bodyMedium.copy(
  fontSize = size.sp, lineHeight = leading.sp, fontWeight = weight, letterSpacing = 0.sp))
}

private fun Modifier.debtSurface(fill: Color, radius: Int, stroke: Color? = null): Modifier {
 val shape = RoundedCornerShape(radius.dp)
 return clip(shape).background(fill).then(if (stroke == null) Modifier else Modifier.border(1.dp, stroke, shape))
}

@Composable
private fun DebtReviewButton(label: String, modifier: Modifier = Modifier,
 fill: Color = debtPanel, ink: Color = debtWhite, enabled: Boolean = true, action: () -> Unit) {
 Box(modifier.heightIn(min = 48.dp).debtSurface(fill, 12)
  .clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 8.dp, vertical = 8.dp),
  contentAlignment = Alignment.Center) {
  DebtReviewText(label, 13, 18, ink, FontWeight.SemiBold)
 }
}

@Composable
internal fun DebtArchiveScreen(
 screen: String, subject: String, plan: F07Snapshot, ledger: F05Snapshot,
 draft: Drafts, busy: Boolean, failure: String, back: () -> Unit, open: (String, String) -> Unit,
 showHistory: () -> Unit, submit: (F07Command) -> Unit,
) {
 val status = plan.debts.find { it.debt.id == subject }
 val archived = plan.archivedDebts.find { it.status.debt.id == subject }
 val title = when (screen) {
  "sectionDebt" -> localized("Deudas y Préstamos")
  "debtArchiveHistory" -> localized("Deudas eliminadas")
  "debtArchiveDetail" -> localized("Deuda eliminada")
  else -> localized("Detalle de deuda")
 }
 val confirmation = screen == "debtArchiveConfirm"
 Column(Modifier.widthIn(max = 800.dp).fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(top = 21.dp, bottom = 20.dp)) {
  Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
   horizontalArrangement = Arrangement.spacedBy(12.dp)) {
   DebtReviewButton("‹", Modifier.width(40.dp).semantics { contentDescription = localized("Volver") }, action = back)
   DebtReviewText(title, 20, 27, weight = FontWeight.Bold)
  }
  if (failure.isNotBlank()) DebtReviewText(failure, 13, 18, LocalPalette.current.classicColor(Color(0xFFFFB4B4), LocalPalette.current.red.text), modifier = Modifier.padding(20.dp))
  Column(Modifier.fillMaxWidth().padding(horizontal = if (confirmation) 12.dp else 20.dp)) {
   when (screen) {
    "sectionDebt" -> {
     Spacer(Modifier.height(26.dp))
     val firstDebt = plan.debts.isEmpty() && plan.archivedDebts.isEmpty()
     val palette = LocalPalette.current
     Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
      if (plan.debts.isEmpty()) {
       Panel {
        Text(localized("Todavía no tenés deudas activas."), style = MaterialTheme.typography.titleMedium)
        Text(localized("Agregá una deuda para organizar sus cuotas y vencimientos."), style = MaterialTheme.typography.bodyMedium)
       }
      }
      DebtReviewButton(localized(if (firstDebt) "Crear mi primera deuda" else "Crear deuda"),
       Modifier.fillMaxWidth(), fill = palette.accent, ink = palette.classicColor(Color(0xFF151515), palette.onAccent)) { open("f07debt", "") }
      if (plan.debts.isNotEmpty()) {
       Text(localized("Deudas activas"), style = MaterialTheme.typography.titleMedium)
       plan.debts.forEach { debt ->
        DebtReviewListItem(debt.debt.name, debtReviewMoney(debt.principalMinor, debt.debt.currency)) {
         open("debtDetail", debt.debt.id)
        }
       }
      }
      if (plan.archivedDebts.isNotEmpty()) {
       DebtReviewButton(localized("Historial de deudas eliminadas"), Modifier.fillMaxWidth()) { open("debtArchiveHistory", "") }
      }
     }
    }
    "debtDetail" -> if (status != null) {
     val debt = status.debt
     Spacer(Modifier.height(35.dp))
     Column(Modifier.fillMaxWidth().heightIn(min = 130.dp).debtSurface(debtPanel, 16, debtBorder)
      .padding(horizontal = 16.dp, vertical = 19.dp)) {
      DebtReviewText(debt.name, 17, 23, weight = FontWeight.SemiBold)
      Spacer(Modifier.height(9.dp))
      DebtReviewText(localized("Saldo pendiente"), 12, 16, debtMuted)
      Spacer(Modifier.height(7.dp))
      DebtReviewText(debtReviewMoney(status.principalMinor, debt.currency), 24, 32, weight = FontWeight.Bold)
     }
     Spacer(Modifier.height(43.dp))
     DebtPaymentReview(status, false)
     Spacer(Modifier.height(42.dp))
     DebtReviewButton(localized("Eliminar deuda"), Modifier.fillMaxWidth(), debtDestructive, debtDestructiveInk) {
      open("debtArchiveConfirm", debt.id)
     }
     var expanded by rememberSaveable(debt.id) { mutableStateOf(false) }
     Spacer(Modifier.height(20.dp))
     DebtReviewButton(localized("Más opciones"), Modifier.fillMaxWidth()) { expanded = !expanded }
     if (expanded) TermDebtCards(plan.copy(debts = listOf(status)), ledger, open, showListChrome = false) {
      PendingPayments(plan.installments.filter { it.templateId == "term-debt:$it" }, open)
     }
    }
    "debtArchiveConfirm" -> if (status != null) {
     Spacer(Modifier.height(22.dp))
     DebtArchiveConfirmation(status, draft, busy, back, submit)
    }
    "debtArchiveHistory" -> {
     Spacer(Modifier.height(25.dp))
     DebtReviewText(localized("Registro histórico"), 17, 23, weight = FontWeight.Bold)
     Spacer(Modifier.height(14.dp))
     Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      plan.archivedDebts.forEach {
       val debt = it.status.debt
       DebtReviewListItem(debt.name, debtReviewMoney(it.principalMinor, debt.currency)) {
        open("debtArchiveDetail", debt.id)
       }
      }
     }
    }
    "debtArchiveDetail" -> if (archived != null) {
     val debt = archived.status.debt
     Spacer(Modifier.height(35.dp))
     Column(Modifier.fillMaxWidth().heightIn(min = 226.dp).debtSurface(debtPaper, 16).padding(horizontal = 15.dp, vertical = 20.dp)) {
      DebtReviewText(debt.name, 18, 24, debtInk, FontWeight.Bold)
      Spacer(Modifier.height(11.dp))
      DebtReviewText(localized("Eliminación administrativa"), 13, 18, debtTeal, FontWeight.SemiBold)
      Spacer(Modifier.height(15.dp))
      DebtReviewText(localized("Fecha de eliminación · {0}", debtReviewDate(archived.date)), 13, 18, debtInk)
      Spacer(Modifier.height(12.dp))
      DebtReviewText(localized("Saldo al eliminar · {0}", debtReviewMoney(archived.principalMinor, debt.currency)), 13, 18, debtInk)
      if (archived.reason.isNotBlank()) {
       Spacer(Modifier.height(12.dp))
       DebtReviewText(localized("Motivo · {0}", archived.reason), 13, 18, debtInk)
      }
     }
     Spacer(Modifier.height(31.dp))
     DebtPaymentReview(archived.status, true)
     Spacer(Modifier.height(33.dp))
     DebtReviewButton(localized("Ver historial de deudas eliminadas"), Modifier.fillMaxWidth(), action = showHistory)
    }
   }
  }
 }
}

@Composable
private fun DebtReviewListItem(title: String, subtitle: String, action: () -> Unit) {
 Row(Modifier.fillMaxWidth().heightIn(min = 94.dp).debtSurface(debtPanel, 14, debtBorder).padding(14.dp),
  verticalAlignment = Alignment.CenterVertically) {
  Column(Modifier.weight(1f)) {
   DebtReviewText(title, 15, 20, weight = FontWeight.SemiBold)
   Spacer(Modifier.height(16.dp))
   DebtReviewText(subtitle, 17, 23, weight = FontWeight.Bold)
  }
  DebtReviewButton(localized("Ver detalle"), Modifier.width(108.dp), fill = insetButtonFill(dark = true), action = action)
 }
}

@Composable
private fun DebtPaymentReview(status: DebtStatus, archived: Boolean) {
 DebtReviewText(localized("Historial de pagos"), if (archived) 17 else 16, if (archived) 23 else 22,
  weight = FontWeight.Bold)
 Spacer(Modifier.height(if (archived) 11.dp else 7.dp))
 Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
  status.payments.asReversed().forEach { payment ->
   val value = debtReviewMoney(payment.totalMinor, status.debt.currency)
   val date = debtReviewDate(payment.date)
   Column(Modifier.fillMaxWidth().heightIn(min = if (archived) 60.dp else 62.dp)
    .debtSurface(debtPanel, 12, debtBorder).padding(horizontal = 14.dp), verticalArrangement = Arrangement.Center) {
    if (archived) DebtReviewText("$date · $value", 14, 19)
    else {
     DebtReviewText(localized("Pago registrado · {0}", date), 13, 18)
     Spacer(Modifier.height(2.dp))
     DebtReviewText(value, 12, 16, debtMuted)
    }
   }
  }
 }
}

@Composable
private fun DebtArchiveConfirmation(status: DebtStatus, draft: Drafts, busy: Boolean,
 back: () -> Unit, submit: (F07Command) -> Unit) {
 val palette = LocalPalette.current
 val pending = status.principalMinor != 0L
 val reason = draft.get("debtArchiveReason")
 val enabled = !busy && (!pending || reason.isNotBlank())
 Column(Modifier.fillMaxWidth().debtSurface(debtPaper, 19).padding(start = 18.dp, end = 18.dp, top = 21.dp, bottom = if (pending) 26.dp else 28.dp)) {
  DebtReviewText(localized("Eliminar deuda"), 23, 31, debtInk, FontWeight.Bold)
  Spacer(Modifier.height(14.dp))
  Box(Modifier.heightIn(min = 25.dp).widthIn(min = if (pending) 112.dp else 87.dp)
   .debtSurface(if (pending) palette.classicColor(Color(0xFFF9E4E3), palette.red.background) else palette.classicColor(Color(0xFFDDF1EC), palette.green.background), 13).padding(horizontal = 10.dp, vertical = 5.dp),
   contentAlignment = Alignment.CenterStart) {
   DebtReviewText(localized(if (pending) "Saldo pendiente" else "Saldo cero"), 11, 15,
    if (pending) palette.classicColor(Color(0xFF9B4043), palette.red.text) else palette.classicColor(debtTeal, palette.green.text), FontWeight.SemiBold)
  }
  Spacer(Modifier.height(16.dp))
  Row(Modifier.fillMaxWidth().heightIn(min = 57.dp).debtSurface(debtField, 11, debtFieldBorder).padding(horizontal = 13.dp),
   horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
   DebtReviewText(status.debt.name, 13, 18, debtFieldInk, modifier = Modifier.weight(1f))
   DebtReviewText(debtReviewMoney(status.principalMinor, status.debt.currency), 14, 19, debtInk,
    FontWeight.Bold, Modifier.widthIn(min = 118.dp))
  }
  if (pending) {
   Spacer(Modifier.height(12.dp))
   val label = localized("Motivo de este ajuste · obligatorio")
   DebtReviewText(label, 13, 18, debtInk, FontWeight.SemiBold)
   Spacer(Modifier.height(7.dp))
   val focus = remember { FocusRequester() }
   val keyboard = LocalSoftwareKeyboardController.current
   BasicTextField(value = reason, onValueChange = { draft.set("debtArchiveReason", it) }, enabled = !busy,
    cursorBrush = SolidColor(debtTeal),
    modifier = Modifier.fillMaxWidth().heightIn(min = 67.dp).debtSurface(debtField, 10, debtFieldBorder)
     .focusRequester(focus).semantics { contentDescription = label }.padding(horizontal = 14.dp, vertical = 15.dp),
    textStyle = MaterialTheme.typography.bodyMedium.copy(color = debtInk, fontSize = 13.sp, lineHeight = 18.sp),
    decorationBox = { inner ->
     Box {
      if (reason.isEmpty()) DebtReviewText(localized("Ej. Registro duplicado, condonación o corrección administrativa."), 13, 18, debtFieldInk)
      inner()
     }
    })
   Spacer(Modifier.height(10.dp))
   DebtReviewButton(localized(if (reason.isEmpty()) "Escribir motivo" else "Borrar motivo"),
    Modifier.fillMaxWidth(), palette.classicColor(Color(0xFFE6DED1), palette.insetButtonFill), debtInk, enabled = !busy) {
    if (reason.isEmpty()) {
     focus.requestFocus()
     keyboard?.show()
    } else draft.set("debtArchiveReason", "")
   }
   Spacer(Modifier.height(14.dp))
  } else Spacer(Modifier.height(19.dp))
  DebtReviewText(localized(if (pending) "La deuda se retira de las obligaciones activas. Se conservan los pagos y el historial."
   else "Se conservan los pagos y el historial."), 13, 18, debtInk)
  Spacer(Modifier.height(if (pending) 7.dp else 6.dp))
  DebtReviewText(localized("El saldo de tus cuentas permanece igual."), 12, 16, debtFieldInk)
  Spacer(Modifier.height(28.dp))
  Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
   DebtReviewButton(localized("Cancelar"), Modifier.weight(1f), palette.classicColor(Color(0xFFE6DED1), palette.insetButtonFill), debtInk, !busy, back)
   DebtReviewButton(localized("Eliminar deuda"), Modifier.weight(1f),
    if (enabled) debtDestructive else palette.classicColor(Color(0xFFE9DED9), palette.insetButtonFill),
    if (enabled) debtDestructiveInk else palette.classicColor(Color(0xFF765B59), palette.muted), enabled) {
    submit(F07Command.ArchiveDebt(draft.request(), status.debt.id, today(), status.principalMinor,
     if (pending) reason.trim() else ""))
   }
  }
 }
}
