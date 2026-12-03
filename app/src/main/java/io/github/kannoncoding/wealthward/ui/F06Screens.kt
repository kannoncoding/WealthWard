package io.github.kannoncoding.wealthward.ui

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import io.github.kannoncoding.wealthward.domain.*
import io.github.kannoncoding.wealthward.notifications.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.math.BigDecimal

internal fun natureName(value: PlanNature) = when(value) {
 PlanNature.INCOME -> localized("Ingresos"); PlanNature.FIXED -> localized("Gastos fijos"); PlanNature.SUBSCRIPTION -> localized("Suscripciones / apps"); PlanNature.VARIABLE_NEED -> localized("Necesidades variables"); PlanNature.FREE -> localized("Gasto libre"); PlanNature.SAVING -> localized("Ahorro financiado"); PlanNature.DEBT -> localized("Deudas"); PlanNature.TARGET -> localized("Meta Sobrante")
}
internal fun f06Title(action:String) = mapOf("f06salary" to localized("Configurar ingreso neto"), "f06extra" to localized("Ingreso extraordinario esperado"), "f06template" to localized("Obligación recurrente"), "f06budget" to localized("Presupuesto por periodo"), "f06target" to localized("Meta Sobrante"), "f06pay" to localized("Confirmar pago o ingreso real"), "f06confirm" to localized("Confirmar Monto/Importe real"), "f06fund" to localized("Financiar reserva anual"), "f06purpose" to localized("Aportar a reserva anual"), "f06financing" to localized("Periodo de financiación"), "f06copy" to localized("Preparar otro periodo"), "f06reminders" to localized("Recordatorios locales"), "f06link" to localized("Vincular movimiento existente"))[action] ?: action

@Composable internal fun PlanningDashboard(month:String, changeMonth:(String)->Unit, plan:F06Snapshot, ledger:F05Snapshot, open:(String,String)->Unit, execute:(F06Command)->Unit, projection: @Composable () -> Unit = {}) {
 var monthDraft by androidx.compose.runtime.saveable.rememberSaveable(month) { mutableStateOf(month) }
 var monthError by remember { mutableStateOf("") }
 Text(localized("Tu mes en un vistazo: ingresos previstos, gastos, próximos pagos y cuánto podría quedarte al cierre."))
 OutlinedTextField(monthDraft, { monthDraft=it; monthError="" }, label={ Text(localized("Periodo · AAAA-MM")) })
 Action(localized("Ver periodo")) { runCatching { YearMonth.parse(monthDraft).toString() }.onSuccess { changeMonth(it) }.onFailure { monthError=localized("Mes inválido. Usa AAAA-MM.") } }
 if(monthError.isNotEmpty()) Text(monthError,color=MaterialTheme.colorScheme.error)
 Text(localized("Periodo mostrado: {0}", month))
 projection()
 Action(localized("Cargar ingresos y pagos del mes")) { execute(F06Command.OpenPeriod(newId(),month)) }
 Action(localized("Configurar Meta Sobrante")) { open("f06target","") }
 Action(localized("Editar presupuesto por categoría")) { open("f06budget","") }
 Action(localized("Preparar / copiar periodo")) { open("f06copy","") }
 Text(localized("Presupuesto / Real / Diferencia"), style=MaterialTheme.typography.titleLarge)
 Text(localized("Diferencia = presupuesto menos real. Un valor negativo indica exceso. Las reservas financiadas se muestran separadas del gasto; transferencias propias no son gasto."))
 plan.comparisons.forEach { row ->
  val usage = when(row.nature) {
   PlanNature.SAVING -> localized("Aporte financiado")
   PlanNature.DEBT -> localized("Aplicado a deuda")
   else -> localized("Consumo económico")
  }
  InfoCard("${row.group} · ${natureName(row.nature)} · ${row.currency}", localized("Presupuesto {0}\nReal pagado {1}\n{2} {3}\nDiferencia de caja {4}", money(row.budgetMinor,row.currency), money(row.actualMinor,row.currency), usage, money(row.consumptionMinor,row.currency), money(row.differenceMinor,row.currency)), 2)
  if(row.nature in setOf(PlanNature.VARIABLE_NEED,PlanNature.FREE)) {
   val remaining=BigDecimal.valueOf(row.budgetMinor,2).subtract(BigDecimal.valueOf(row.consumptionMinor,2))
   Text(localized("Restante por consumo: {0} {1}{2}", row.currency, remaining.toPlainString(), if(remaining.signum()<0) localized(" · Exceso de presupuesto") else ""))
   Text(localized("El consumo incluye compras a crédito pendientes. El restante por consumo indica lo que queda en el sobre; la diferencia de caja compara solo pagos reales."))
  }
 }
 if(plan.comparisons.isEmpty()) Text(localized("Sin líneas para este periodo. Crea un presupuesto o una obligación recurrente."))
 plan.plans.filter { it.month==month }.maxByOrNull { it.version }?.let { version ->
  InfoCard(localized("Versión {0} · Meta Sobrante", version.version), if(version.targetMinor==0L) localized("Sin meta") else localized("Meta {0}. Es un objetivo separado: no genera un gasto ni una reserva.", money(version.targetMinor,version.targetCurrency)), 1)

 }
 plan.plans.filter { it.month==month }.sortedBy { it.version }.forEach { version ->
  var expanded by remember(version.month,version.version) { mutableStateOf(false) }
  Action(localized("{0} · versión {1} · ver historial", if(version.version==1) localized("Presupuesto inicial") else localized("Revisión"), version.version)) { expanded=!expanded }
  if(expanded) {
   InfoCard(localized("Versión {0} · solo lectura", version.version), localized("Vigente {0}\nMotivo: {1}\nMeta Sobrante {2}", version.effectiveDate, version.reason, money(version.targetMinor,version.targetCurrency)),0)
   version.rows.forEach { row -> Text("${row.group} · ${natureName(row.nature)} · ${row.name}: ${money(row.minor,row.currency)}${if(row.accumulate) localized(" · Acumula sobrante") else localized(" · Reinicia cada mes")}") }
  }
 }
 Text(localized("Próximos y vencidos · calendario"), style=MaterialTheme.typography.titleLarge)
 Text(localized("Cada fecha conserva su obligación original. Los vencidos pendientes siguen visibles al cambiar de mes."))
 val visibleOccurrences = plan.occurrences.visibleInMonth(month)
 visibleOccurrences.forEach { occurrence ->
  val account=ledger.accounts.find { it.id==occurrence.suggestedAccountId }
  val termDebt = occurrence.templateId.startsWith("term-debt:")
  val applied = if(termDebt) localized("Aplicado a cuota") else localized("Consumo vinculado")
  val actions = if (occurrence.paymentPendingMinor > 0) occurrenceActions(occurrence, open, calendar = true) else emptyList()
  RecordCard("${ledgerDate(occurrence.dueDate)} · ${occurrence.displayName()}", localized("{0} · {1}\nCuenta sugerida: {2}\nEstimado {3}\nConfirmado {4}\nReal pagado {5}\n{6} {7}\nTu pendiente {8} · {9}", natureName(occurrence.nature), if (occurrence.nature == PlanNature.INCOME) localized("Ingresos") else occurrence.group, account?.name ?: localized("Sin elegir"), money(occurrence.expectedMinor,occurrence.currency), occurrence.confirmedMinor?.let { money(it,occurrence.currency) } ?: localized("Por confirmar"), money(occurrence.cashPaidMinor,occurrence.currency), applied, money(occurrence.paidMinor,occurrence.currency), money(occurrence.pendingMinor,occurrence.currency), if(occurrence.pendingMinor==0L && occurrence.paidMinor==0L) localized("Sin saldo pendiente") else if(occurrence.pendingMinor==0L) if(occurrence.nature==PlanNature.INCOME) localized("Recibido") else localized("Pagado") else if(occurrence.overdue) localized("Vencido") else if(occurrence.paidMinor>0) localized("Parcial") else localized("Pendiente")), actions)
 }
 if(visibleOccurrences.isEmpty()) Text(localized("Sin vencimientos generados. Abre el periodo después de configurar ingresos y obligaciones."))
}

private val financeSections get() = linkedMapOf(
 "sectionFinancialAccounts" to localized("Cuentas"),
 "sectionBills" to localized("Gastos fijos y suscripciones"),
 "sectionIncome" to localized("Ingresos Fijos"),
 "sectionDebt" to localized("Deudas y Préstamos"),
 "sectionFinancialSavings" to localized("Ahorros y Metas"),
)

private val configSections get() = linkedMapOf(
 "nextPeriod" to localized("Adelantar mes financiero"),
 "f06reminders" to localized("Recordatorios - Preferencias y Permisos"),
 "sectionBackup" to localized("Respaldo y exportar"),
 "sectionAppearance" to localized("Configuración"),
 "sectionCategories" to localized("Editar Categorías"),
)
internal fun configurationTitle(screen: String) = when (screen) {
 "sectionLanguage" -> "Idioma / Language"
 "sectionBillsEdit" -> localized("Editar obligaciones")
 else -> (financeSections[screen] ?: configSections[screen]).orEmpty()
}

@Composable internal fun FinanceMenu(open: (String, String) -> Unit) {
 Panel {
  financeSections.entries.forEachIndexed { index, (route, title) ->
   if (index > 0) GoldClasp()
   Action(title, menu = true) { open(route, "") }
  }
 }
}

private fun IncomeFrequency.incomeLabel() = when (this) {
 IncomeFrequency.MONTHLY -> localized("Mensual")
 IncomeFrequency.WEEKLY -> localized("Semanal")
 IncomeFrequency.EVERY_14_DAYS -> localized("Quincenal (cada 14 días)")
 IncomeFrequency.DAYS_15_30 -> localized("Quincenal (15 y 30)")
 IncomeFrequency.DAYS_10_25 -> localized("Quincenal (10 y 25)")
}

@Composable private fun Fields.payWeekday(anchor: String): java.time.DayOfWeek {
 val days = java.time.DayOfWeek.entries
 val options = days.map { day ->
  day.name to day.getDisplayName(java.time.format.TextStyle.FULL, AppLanguage.current.locale)
   .replaceFirstChar { it.titlecase(AppLanguage.current.locale) }
 }
 return java.time.DayOfWeek.valueOf(choice("payWeekday", localized("Día de pago"), options, LocalDate.parse(anchor).dayOfWeek.name))
}

private fun LocalDate.onWeekday(day: java.time.DayOfWeek?): LocalDate =
 if (day == null) this else with(java.time.temporal.TemporalAdjusters.nextOrSame(day))

@Composable internal fun ConfigurationMenu(open: (String,String) -> Unit) {
 configSections.forEach { (id,label) ->
  if(id=="nextPeriod") NextPeriodEntry { open(id,"") }
  else Action(label, menu = true) { open(id, "") }
 }
}

@Composable internal fun ConfigurationSection(
 screen: String,
 month: String,
 changeMonth: (String) -> Unit,
 plan: F06Snapshot,
 commitments: F07Snapshot,
 ledger: F05Snapshot,
 open: (String,String) -> Unit,
) {
 when (screen) {
  "sectionIncome" -> {
   Action(localized("Configurar salario neto")) { open("f06salary", "") }
   Action(localized("Crear ingreso extraordinario")) { open("f06extra", "") }
   OccurrenceMonth(month, changeMonth)
   MonthlyOccurrenceCards(plan.occurrences.filter { it.nature == PlanNature.INCOME }, month, plan, ledger) {
    occurrenceActions(it, open)
   }
   if (plan.salaries.isNotEmpty() || plan.extraIncomes.isNotEmpty()) {
    var settings by remember { mutableStateOf(false) }
    Action(localized("Gestionar ingresos recurrentes")) { settings = !settings }
    if (settings) {
     plan.salaries.sortedByDescending { it.effectiveMonth }.forEach {
      InfoCard(localized("Salario neto · {0}", it.effectiveMonth),
       "${money(it.netMinor,it.currency)} · ${it.frequency.incomeLabel()}" +
        it.reason.takeIf(String::isNotBlank)?.let { reason -> "\n${localized("Motivo de este ajuste")} · $reason" }.orEmpty(), 0)
     }
     plan.extraIncomes.groupBy { it.id }.values.forEach { versions ->
      val income = versions.maxBy { it.version }
      val status = if (income.paused) localized("Pausada") else localized("Activa")
      RecordCard(income.name, "${money(income.expectedMinor,income.currency)} · ${income.frequency.incomeLabel()} · $status",
       listOf(recordAction(localized("Editar ingreso recurrente"), income.name) { open("f06extra", income.id) }))
     }
    }
   }
  }
  "sectionBills" -> {
   Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    BillMenuAction(localized("Crear gasto fijo o suscripción"), Modifier.weight(1f)) { open("f06template", "") }
    BillMenuAction(localized("Editar gastos fijos y suscripciones"), Modifier.weight(1f)) { open("sectionBillsEdit", "") }
   }
   GoldClasp()
   ExpenseSectionTitle(localized("Lista de gastos fijos y suscripciones"))
   val bills = plan.occurrences.filter { it.nature in billNatures }
   val visible = bills.visibleInMonth(month).groupBy { it.templateId }
   val templates = plan.templates.filter { it.nature in billNatures }.groupBy { it.id }
   if (templates.isEmpty() && visible.isEmpty()) Text(localized("Todavía no hay gastos fijos ni suscripciones."))
   for (id in templates.keys + visible.keys) key(id) {
    val item = templates[id]?.maxByOrNull { it.version }
    val occurrences = visible[id].orEmpty()
    val first = occurrences.firstOrNull()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val label = item?.name ?: first?.displayName().orEmpty()
    BillListCard(label, item?.nature ?: checkNotNull(first).nature, item?.frequency,
     item?.minor ?: checkNotNull(first).expectedMinor, item?.currency ?: checkNotNull(first).currency,
     if (occurrences.isEmpty()) null else ({ expanded = !expanded }))
    if (expanded) MonthlyOccurrenceCards(bills.filter { it.templateId == id }, month, plan, ledger) { occurrenceActions(it, open) }
   }
   if (visible.isNotEmpty() || bills.isNotEmpty()) OccurrenceMonth(month, changeMonth)
  }
  "sectionBillsEdit" -> {
   Text(localized("Seleccioná una obligación para editarla."))
   val templates = plan.templates.filter { it.nature in billNatures }.groupBy { it.id }
   if (templates.isEmpty()) Text(localized("Todavía no hay gastos fijos ni suscripciones."))
   templates.values.forEach { versions ->
    val item=versions.maxBy { it.version }
    BillListCard(item.name, item.nature, item.frequency, item.minor, item.currency) { open("f06template", item.id) }
    if (item.frequency == Recurrence.ANNUAL && item.purposeId != null) {
     CompactRecordAction(localized("Aportar a reserva anual")) { open("f06purpose", item.id) }
    }
   }
  }
  "sectionDebt" -> {
   TermDebtCards(commitments, ledger, open) { debtId ->
    PendingPayments(commitments.installments.filter { it.templateId == "term-debt:$debtId" }, open)
   }
  }
  "sectionCategories" -> {
   if (ledger.categories.isEmpty()) Text(localized("Aún no hay categorías."))
   ledger.categories.sortedBy { categoryKey(it.name) }.forEach { category ->
    RecordCard(category.name, "", listOf(recordAction(localized("Editar"), category.name) {
     open("editCategory", category.id)
    }, recordAction(localized("Eliminar"), category.name) {
     open("deleteCategory", category.id)
    }))
   }
  }
  "sectionBackup" -> F10Configuration { open(it, "") }
 }
}

@Composable private fun ExpenseSectionTitle(title: String) {
 Text(title, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
}

@Composable internal fun PendingPayments(
 occurrences: List<PlannedOccurrence>,
 open: (String, String) -> Unit,
 centeredTitle: Boolean = false,
) {
 occurrences.sortedBy { it.dueDate }.forEach { item ->
  val status = if (item.pendingMinor == 0L) {
   if (item.previouslyDeducted) localized("Pagado · ya descontado") else localized("Registrado")
  } else localized("Pendiente {0}", money(item.pendingMinor, item.currency))
  RecordCard(item.displayName(), "${ledgerDate(item.dueDate)} · $status",
   if (item.pendingMinor > 0) occurrenceActions(item, open) else emptyList(), centeredTitle)
 }
}

private fun occurrenceActions(
 item: PlannedOccurrence,
 open: (String, String) -> Unit,
 calendar: Boolean = false,
): List<CompactAction> {
 val name = item.displayName()
 if (item.templateId.startsWith("term-debt:")) {
  return listOf(recordAction(localized("Pagar cuota"), name) {
   open("f07installment", "${item.nominalMonth}/${item.templateId.removePrefix("term-debt:")}")
  })
 }
 val paymentLabel = when {
  item.nature == PlanNature.INCOME -> localized("Registrar recepción")
  calendar -> localized("Pagar")
  else -> localized("Registrar pago")
 }
 return buildList {
  add(recordAction(paymentLabel, name) { open("f06pay", item.id) })
  add(recordAction(localized("Confirmar Monto/Importe"), name) { open("f06confirm", item.id) })
  add(recordAction(localized("Vincular movimiento"), name) { open("f06link", item.id) })
  add(recordAction(localized("Cambiar periodo de financiación"), name) { open("f06financing", item.id) })
  if (calendar && item.purposeId != null) {
   add(recordAction(localized("Financiar reserva"), name) { open("f06fund", item.id) })
  }
 }
}

@Composable internal fun F06Form(action:String, subject:String, month:String, snapshot:F06Snapshot, ledger:F05Snapshot, draft:Drafts, busy:Boolean, onError:(String)->Unit, onSubmit:(F06Command)->Unit, onCancel:()->Unit, reviewPayment: Boolean = false) {
 val f=Fields(draft,busy)
 val cash=ledger.accounts.filter { !it.archived && it.kind!="LIABILITY" }
 var command:(()->F06Command)?=null
 var templateReady = true
 val occurrence=snapshot.occurrences.find { it.id==subject }
 var paymentToReview by remember(draft.scope) { mutableStateOf<F06Command?>(null) }
 when(action) {
  "f06salary" -> {
   Text(localized("Solo una recepción confirmada modifica el saldo."))
   val latest=snapshot.salaries.withIndex().maxWithOrNull(compareBy({ it.value.effectiveMonth }, { it.index }))?.value
   f.text("effective",localized("Vigente desde · AAAA-MM"),month); f.text("amount",localized("Salario neto"),latest?.netMinor?.let(::decimal).orEmpty(),true)
   val currency=f.choice("currency",localized("Moneda"),Currency.entries.map { it.name to it.name },latest?.currency?.name ?: "CRC")
   val account=f.account("account",localized("Cuenta de recepción sugerida"),cash.filter { it.currency.name==currency },latest?.accountId.orEmpty())
   val frequency = IncomeFrequency.valueOf(f.choice("frequency",localized("Frecuencia"),
    IncomeFrequency.entries.map { it.name to it.incomeLabel() },latest?.frequency?.name ?: IncomeFrequency.MONTHLY.name))
   val schedule = if (frequency == IncomeFrequency.MONTHLY) {
    f.choice("schedule",localized("Fecha nominal"),listOf("LAST" to localized("Último lunes–viernes"),
     "DAY" to localized("Día fijo del mes")),if(latest?.scheduleDay==null) "LAST" else "DAY")
   } else ""
   val anchor = latest?.anchorDate ?: today()
   if (frequency.intervalDays != null) f.calendar("anchor",localized("Fecha de referencia"),anchor)
   val weekday = if (frequency == IncomeFrequency.WEEKLY) f.payWeekday(anchor) else null
   if (schedule=="DAY") f.text("day",localized("Día nominal de recepción (1–31)"),(latest?.scheduleDay ?: 1).toString(),true)
   val reasonDefault = f.adjustmentReason(latest != null)
   command = {
    F06Command.SaveSalary(draft.request(),SalaryVersion(
     draft.get("entity").ifBlank { newId().also { draft.set("entity",it) } },
     YearMonth.parse(f.required("effective",localized("mes"),month)).toString(),
     f.amount(label=localized("salario neto")),Currency.valueOf(currency),account.ifBlank { null },
     f.required("reason",localized("motivo"),reasonDefault),if(schedule=="DAY") f.required("day",localized("día"),"1").toInt() else null,
     frequency,if (frequency.intervalDays != null) LocalDate.parse(f.date("anchor",anchor)).onWeekday(weekday).toString() else null,
    ))
   }
  }
  "f06extra" -> {
   val previous = snapshot.extraIncomes.filter { it.id==subject }.maxByOrNull { it.version }
   val anchor = previous?.anchorDate ?: today()
   f.text("name",localized("Nombre del ingreso"),previous?.name.orEmpty())
   val recurring = previous != null || f.choice("recurring",localized("Recurrente"),
    listOf("NO" to localized("No"),"YES" to localized("Sí"))) == "YES"
   val frequency = if (recurring) f.choice("frequency",localized("Frecuencia"),
    IncomeFrequency.entries.map { it.name to it.incomeLabel() },
    previous?.frequency?.name ?: IncomeFrequency.MONTHLY.name) else "ONCE"
   f.calendar("date",if (recurring) localized("Fecha de referencia") else localized("Fecha esperada"),anchor)
   val weekday = if (frequency == IncomeFrequency.WEEKLY.name) f.payWeekday(anchor) else null
   f.text("amount",localized("Importe esperado"),previous?.expectedMinor?.let(::decimal).orEmpty(),numeric=true)
   val currency=f.choice("currency",localized("Moneda"),Currency.entries.map { it.name to it.name },previous?.currency?.name ?: "CRC")
   val account=f.account("account",localized("Cuenta de recepción sugerida"),cash.filter { it.currency.name==currency },previous?.accountId.orEmpty())
   val paused = if (previous == null) false else f.choice("status",localized("Estado"),
    listOf("ACTIVE" to localized("Activa"),"PAUSED" to localized("Pausada")),if (previous.paused) "PAUSED" else "ACTIVE") == "PAUSED"
   Text(localized("Este registro es una expectativa. Confirma la recepción en el calendario cuando recibas el dinero."))
   command = {
    val date = f.date("date",anchor)
    val id = previous?.id ?: draft.get("entity").ifBlank { newId().also { draft.set("entity",it) } }
    val name = f.required("name",localized("nombre"))
    val amount = f.amount()
    val native = Currency.valueOf(currency)
    val accountId = account.ifBlank { null }
    if (frequency == "ONCE") F06Command.ExtraordinaryIncome(draft.request(),id,name,date.take(7),date,amount,native,accountId)
    else F06Command.SaveExtraIncome(draft.request(),ExtraIncomeVersion(
     id,(previous?.version ?: 0) + 1,name,
     if (previous == null) date else maxOf(today(),previous.effectiveDate),
     LocalDate.parse(date).onWeekday(weekday).toString(),IncomeFrequency.valueOf(frequency),amount,native,accountId,paused,
    ))
   }
  }
  "f06template" -> {
   val old=snapshot.templates.filter { it.id==subject }.maxByOrNull { it.version }
   var moreOptions by rememberSaveable(draft.scope) { mutableStateOf(false) }
   val natureDefault = old?.nature?.name ?: if (subject == "SUBSCRIPTION") "SUBSCRIPTION" else "FIXED"
   val nature = PlanNature.valueOf(f.value("nature", natureDefault))
   val categoryDefault = old?.category.orEmpty()
   val amountDefault = old?.minor?.let(::decimal).orEmpty()
   val dayDefault = (old?.day ?: 1).toString()
   val secondDefault = (old?.secondDay ?: 15).toString()
   val intervalDefault = (old?.intervalMonths ?: 1).toString()
   val groupDefault = old?.group ?: "Hogar"
   val currencyDefault = old?.currency?.name ?: "CRC"
   BillTypeSelector(nature, !busy) { draft.set("nature", it.name) }
   f.text("name",localized("Nombre *"),old?.name.orEmpty())
   f.text("amount",localized("Monto *"),amountDefault,true)
   val currency = f.choice("currency",localized("Moneda"),Currency.entries.map { it.name to it.name },currencyDefault)
   val paymentAccounts = ledger.accounts.filter { !it.archived && it.kind in setOf("CASH", "LIABILITY") && it.currency.name == currency }
   val accountDefault = if (old == null) paymentAccounts.firstOrNull()?.id.orEmpty() else old.suggestedAccountId.orEmpty()
   val account = f.billPaymentAccount(currency, paymentAccounts, accountDefault, suggest = old == null)
   val days = (1..31).map { it.toString() to it.toString() }
   val day = f.value("day", dayDefault).toIntOrNull()?.takeIf { it in 1..31 } ?: dayDefault.toInt()
   val recurrenceDefault = old?.frequency ?: Recurrence.MONTHLY
   val recurrence = Recurrence.entries.firstOrNull { it.name == f.value("recurrence", recurrenceDefault.name) } ?: recurrenceDefault
   Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Box(Modifier.weight(1f)) { f.choice("day",localized("Día de cobro"),days,dayDefault) }
    Box(Modifier.weight(1f)) {
     f.choice("recurrence",localized("Frecuencia"),Recurrence.entries.map { it.name to it.billLabel() },recurrenceDefault.name)
    }
   }
   val second = if (recurrence == Recurrence.TWO_SLOTS) f.choice("second",localized("Segunda fecha fija (1–31)"),days,secondDefault).toInt() else secondDefault.toInt()
   if(recurrence == Recurrence.EVERY_N_MONTHS) f.text("interval",localized("Intervalo en meses"),intervalDefault,true)
   val interval = if (recurrence == Recurrence.EVERY_N_MONTHS) f.value("interval", intervalDefault).trim().toIntOrNull() else intervalDefault.toInt()
   val effective = f.billStartMonth(YearMonth.parse(month))
   val currentDay = LocalDate.now(BusinessTime.zone)
   val schedule = PlanningMath.dueDays(effective, recurrence, day, second)
   val firstDue = if (interval == null || interval <= 0) null else if (old == null) schedule.minOrNull() else {
    val anchor = YearMonth.parse(old.anchorMonth)
    val months = java.time.temporal.ChronoUnit.MONTHS.between(anchor, effective).coerceAtLeast(0)
    val step = when (recurrence) { Recurrence.ANNUAL -> 12; Recurrence.EVERY_N_MONTHS -> interval; else -> 1 }
    val scheduledMonth = anchor.plusMonths(months + (step - months % step) % step)
    PlanningMath.dueDays(scheduledMonth, recurrence, day, second).minOrNull()
   }
   val approvalKey = "$effective/$recurrence/$day/$second/$interval"
   val past = old == null && firstDue != null && firstDue < currentDay
   val pastApproved = past && f.value("pastFirstDue") == approvalKey
   if (firstDue != null) Panel {
    Text(localized("Primer vencimiento: {0}", ledgerDate(firstDue)), fontWeight = FontWeight.SemiBold)
    if (pastApproved) Text(localized("Elegiste registrar un vencimiento anterior."))
    if (past && !pastApproved) {
     val nextMonth = YearMonth.from(currentDay).plusMonths(1)
     val monthLabel = nextMonth.format(DateTimeFormatter.ofPattern("MMMM", AppLanguage.current.locale))
     val monthYear = nextMonth.format(DateTimeFormatter.ofPattern("MMMM uuuu", AppLanguage.current.locale))
     Text(localized("Esta fecha ya pasó. ¿Iniciar en {0}?", monthYear))
     Action(localized("Empezar en {0}", monthLabel), enabled = !busy, accent = true) { draft.set("effective", nextMonth.toString()) }
     TextButton(enabled = !busy, onClick = { draft.set("pastFirstDue", approvalKey) }) {
      Text(localized("Usar el {0}", ledgerDate(firstDue)))
     }
    }
   }
   templateReady = firstDue != null && (!past || pastApproved)
   val purposes=ledger.accounts.filter { it.currency.name==currency }.flatMap { it.reserves }.distinctBy { it.purposeId }
   val purposeChoices = listOf("" to localized("Sin reserva vinculada")) + purposes.map { it.purposeId to it.name }
   val purposeDefault = old?.purposeId.orEmpty()
   val purpose = if (recurrence == Recurrence.ANNUAL) f.value("purpose", purposeDefault).takeIf { id -> purposeChoices.any { it.first == id } }.orEmpty() else ""
   val contributionDefault = decimal(old?.monthlyContributionMinor ?: 0)
   Action(localized(if (moreOptions) "Ocultar opciones" else "Más opciones"),!busy) { moreOptions = !moreOptions }
   val householdDefault = (old?.householdTotalMinor != null).toString()
   val shareDefault = if(old?.ownPercent!=null) "PERCENT" else "FIXED"
   val totalDefault = old?.householdTotalMinor?.let(::decimal).orEmpty()
   val percentDefault = old?.ownPercent ?: "50"
   val ownDefault = old?.ownFixedMinor?.let(::decimal).orEmpty()
   val household = f.value("household",householdDefault) == "true"
   val share = f.value("share",shareDefault)
   val reasonDefault = f.adjustmentReason(old != null, shown = moreOptions, compact = true)
   if (moreOptions) {
    f.category("category",localized("Categoría (opcional)"),ledger.categories,categoryDefault)
    f.text("group",localized("Grupo visual personalizado"),groupDefault)
    if (recurrence == Recurrence.ANNUAL) {
     f.choice("purpose",localized("Reserva anual existente"),purposeChoices,purposeDefault)
     Text(localized("Crea y financia un propósito desde Ahorros para vincularlo aquí. La contribución prevista no crea fondos."))
     f.text("contribution",localized("Aporte mensual previsto"),contributionDefault,true)
    }
    f.check("household",localized("Es un gasto compartido del hogar"),old?.householdTotalMinor != null)
    if (household) {
     f.text("total",localized("Total del hogar"),totalDefault,true)
     f.choice("share",localized("Cómo calcular mi parte"),listOf("FIXED" to localized("Monto/Importe fijo propio"),"PERCENT" to localized("Porcentaje propio")),shareDefault)
     if(share=="PERCENT") f.text("percent",localized("Mi porcentaje (0–100)"),percentDefault,true)
     else f.text("own",localized("Mi Monto/Importe fijo"),ownDefault,true)
     Text(localized("Tu parte se usa en el presupuesto. Registrá el pago por el total del hogar."))
    }
    Text(localized("Un día que no existe se ajusta al último día del mes; el siguiente mes conserva el día nominal. Dos fechas fijas no equivalen a cada 15 días."))
    if (old != null) BillRevisionHistory(snapshot.templates.filter { it.id == old.id })
   }
   val paused = old != null && f.check("paused",localized("Pausar desde la vigencia elegida"),old.paused)
   val cancelled = old != null && f.check("cancelled",localized("Cancelar desde la vigencia elegida"),old.cancelled)
   command={
    val reason = f.required("reason",localized("motivo"),reasonDefault)
    val total=if(household) f.amount("total",localized("total hogar"),totalDefault) else null
    val percent=if(household && share=="PERCENT") f.required("percent",localized("porcentaje"),percentDefault) else null
    val fixed=if(household && share=="FIXED") f.amount("own",localized("parte propia"),ownDefault,allowZero=true) else null
    val own=if(total!=null) PlanningMath.ownShare(total,percent,fixed) else f.amount(default=amountDefault)
    F06Command.SaveTemplate(draft.request(),RecurringTemplate(old?.id ?: draft.get("entity").ifBlank { newId().also { draft.set("entity",it) } },(old?.version ?: 0)+1,f.required("name",localized("nombre")),f.required("group",localized("grupo"),groupDefault),nature,own,Currency.valueOf(currency),effective.toString(),recurrence,day,second,requireNotNull(interval),account.ifBlank { null },purpose.ifBlank { null },paused,cancelled,total,percent,fixed,if(recurrence == Recurrence.ANNUAL) f.amount("contribution",localized("aporte mensual"),contributionDefault,allowZero=true) else 0,reason,category=f.value("category",categoryDefault).trim().ifBlank { null }), includePastFirstOccurrence = pastApproved)
   }
  }
  "f06pay", "f06confirm", "f06fund", "f06link" -> {
   if(occurrence==null) { Text(localized("Vuelve al calendario y sincroniza el periodo para elegir la obligación.")); return }
   InfoCard(occurrence.displayName(),localized("Fecha {0}\nTu pendiente {1}", occurrence.dueDate, money(occurrence.pendingMinor,occurrence.currency)) + if (occurrence.shared) localized("\nTotal pendiente del hogar {0}", money(occurrence.paymentPendingMinor, occurrence.currency)) else "",2)
   when(action) {
    "f06confirm" -> { f.text("amount",localized("Monto/Importe real total"),decimal(occurrence.paymentTotalMinor),true); Text(localized("Confirma el total real, conservando el estimado y los pagos ya registrados.")); command={ F06Command.ConfirmAmount(draft.request(),subject,f.amount(allowZero=true)) } }
    "f06link" -> {
     val operations=ledger.operations.filter { !it.voided && it.type in (if(occurrence.nature==PlanNature.INCOME) setOf("INCOME") else setOf("EXPENSE","CREDIT_PURCHASE")) && ledger.accounts.any { account -> account.id==it.accountId && account.currency==occurrence.currency } }
     val operation=f.choice("operation",localized("Movimiento ya registrado"),operations.map { it.id to "${it.date} · ${it.merchant} · ${decimal(it.amountMinor)}" })
     Text(localized("Vincular reconoce un movimiento existente; no registra otro pago."))
     command={ F06Command.LinkPayment(draft.request(),subject,operation) }
    }
    else -> {
     val canUseCard = action=="f06pay" && occurrence.nature in setOf(PlanNature.FIXED, PlanNature.SUBSCRIPTION)
     val receipt = action == "f06pay" && occurrence.nature == PlanNature.INCOME
     val assigned = occurrence.suggestedAccountId.takeIf { receipt }
     val eligible = if (canUseCard) ledger.accounts.filter { !it.archived && it.kind in setOf("CASH", "LIABILITY") } else cash
     val accounts = eligible.filter { it.currency == occurrence.currency && (assigned == null || it.id == assigned) }
     val account = f.account("account",if (canUseCard) localized("Cuenta o tarjeta usada") else if(action=="f06fund") localized("Cuenta de financiación") else localized("Cuenta del movimiento real"),accounts,occurrence.suggestedAccountId.orEmpty())
     val alreadyDeducted = canUseCard && occurrence.paymentPendingMinor > 0 && f.check("alreadyDeducted", localized("Este pago ya se había descontado de la cuenta seleccionada"))
     val partial = canUseCard && !alreadyDeducted && f.check("partial",localized("Registrar abono parcial"))
     if (action == "f06pay" && !alreadyDeducted && (canUseCard || receipt)) {
      Text(localized("Importe estimado {0}", money(occurrence.expectedMinor, occurrence.currency)))
      if (occurrence.shared) Text(localized("Importe total pendiente del hogar {0}", money(occurrence.paymentPendingMinor, occurrence.currency)))
      if (!partial) Text(localized(if (receipt) "El importe recibido liquida este ingreso programado." else "El importe pagado liquida esta obligación."))
     }
     if (!alreadyDeducted && eligible.any { it.id == account && it.kind == "LIABILITY" }) Text(localized("Se registra el cargo en la tarjeta. Pagá la tarjeta por separado desde tu cuenta de débito."))
     if (alreadyDeducted) Text(localized("Monto/Importe a descontar: 0. Se marcará como pagado sin cambiar el saldo."))
     else f.text("amount",if(action=="f06fund") localized("Monto/Importe a reservar") else if (occurrence.shared) localized("Importe total del hogar pagado") else localized("Monto/Importe real recibido o pagado"),decimal(if (action == "f06pay") occurrence.paymentPendingMinor else occurrence.pendingMinor),true)
     if(action!="f06fund") f.calendar("date",localized("Fecha real del movimiento"),today())
     val confirmed = action != "f06fund" || f.check("confirmed", localized("Confirmo asignar dinero existente a la reserva"))
     if (action == "f06fund") Text(localized("Financiar reserva protege dinero existente y no paga la obligación. Puedes liberarlo desde Metas."))
     command = {
      require(confirmed) { localized("Confirmá la asignación a la reserva.") }
      when {
       action == "f06fund" -> F06Command.FundAnnual(draft.request(),subject,account,f.amount())
       alreadyDeducted -> F06Command.ConfirmPreviouslyDeducted(draft.request(),subject,account,f.date())
       else -> {
        val closingPending = occurrence.paymentPendingMinor.takeIf { receipt || canUseCard && !partial }
        F06Command.Pay(draft.request(),subject,account,f.amount(),f.date(),closingPending)
       }
      }
     }
    }
   }
  }
  "f06financing" -> {
   f.text("month",localized("Periodo que financia esta obligación"),occurrence?.financingMonth ?: month)
   Text(localized("Cambia el periodo de planificación, conservando la fecha de vencimiento y los pagos originales."))
   command={ F06Command.AssignFundingPeriod(draft.request(),subject,YearMonth.parse(f.required("month",localized("periodo"),month)).toString()) }
  }
  "f06purpose" -> {
   val template=snapshot.templates.filter { it.id==subject }.maxByOrNull { it.version }
   val account=f.account("account",localized("Cuenta de financiación"),cash.filter { it.currency==template?.currency },template?.suggestedAccountId.orEmpty())
   f.text("amount",localized("Aporte real a reserva"),template?.monthlyContributionMinor?.let(::decimal).orEmpty(),true)
   val confirmed=f.check("confirmed",localized("Confirmo asignar dinero existente a la reserva"))
   command={ require(confirmed) { localized("Confirma la asignación de dinero existente.") }; F06Command.FundPurpose(draft.request(),subject,account,f.amount()) }
  }
  "f06copy" -> {
   f.text("source",localized("Periodo de origen"),month); f.text("target",localized("Periodo a preparar"),runCatching { YearMonth.parse(month).plusMonths(1).toString() }.getOrDefault(month))
   Text(localized("Copia constantes, meta y cuentas sugeridas. No copia pagos, saldos ni reservas financiadas; regenerar el mismo periodo no duplica obligaciones."))
   command={ F06Command.CopyPeriod(draft.request(),YearMonth.parse(f.required("source",localized("origen"),month)).toString(),YearMonth.parse(f.required("target",localized("destino"))).toString()) }
  }
  "f06target" -> {
   val old = snapshot.plans.filter { it.month == month }.maxByOrNull { it.version }
   Text(localized("¿Cuánto querés que te sobre al cierre de {0}? Usá 0 para quitar la meta.", month))
   f.text("target",localized("Monto de la meta"),decimal(old?.targetMinor ?: 0),true)
   val currency = f.choice("currency",localized("Moneda"),Currency.entries.map { it.name to it.name },old?.targetCurrency?.name ?: "CRC")
   command = {
    F06Command.SavePlan(draft.request(), PeriodPlan(month,(old?.version ?: 0)+1,old?.rows.orEmpty(),
     f.amount("target",localized("monto de la meta"),allowZero=true),Currency.valueOf(currency),
     localized("Actualización de Meta Sobrante"),today()))
   }
  }
  "f06budget" -> {
   BudgetEditor(f,month,snapshot,ledger,draft,onSubmit,onError)
  }
  "f06reminders" -> ReminderEditor(f,snapshot,onSubmit,onError)
 }
 command?.let { build ->
  val save = {
   try {
    val next = build()
    if (reviewPayment) {
     val id = when (next) {
      is F06Command.Pay -> next.accountId
      is F06Command.ConfirmPreviouslyDeducted -> next.accountId
      else -> ""
     }
     require(ledger.accounts.any { it.id == id && !it.archived }) { localized("Selecciona una cuenta elegible.") }
     paymentToReview = next
    } else onSubmit(next)
   } catch(e:Exception) { onError(userError(e)) }
  }
  if (action == "f06template") {
   val editing = snapshot.templates.any { it.id == subject }
   AdjustmentSaveButton(localized(if (editing) "Guardar cambios" else "Guardar"), busy || !templateReady, save)
  } else if (action == "f06salary") AdjustmentSaveButton(localized("Guardar"), busy, save)
  else if (reviewPayment) AdjustmentSaveButton(localized("Revisar pago"), busy, save)
  else Action(localized("Guardar"), !busy, onClick = save)
 }
 Action(localized("Cancelar"),!busy, onClick = onCancel)
 val pending = paymentToReview
 if (pending != null && occurrence != null) {
  val payment = pending as? F06Command.Pay
  val accountId = payment?.accountId ?: (pending as F06Command.ConfirmPreviouslyDeducted).accountId
  val account = ledger.accounts.firstOrNull { it.id == accountId }
  val amount = payment?.minor ?: occurrence.paymentPendingMinor
  if (account != null) AlertDialog(
   onDismissRequest = { paymentToReview = null },
   title = { Text(localized("Confirmar pago")) },
   text = {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
     Text("${occurrence.displayName()} · ${displayOccurrenceMonth(occurrence.nominalMonth)}",
      style = MaterialTheme.typography.titleMedium)
     Text(localized("Cuenta de pago: {0}", account.name))
     Text(localized("Importe: {0}", money(amount, account.currency)))
     val balanceAfter = BigDecimal.valueOf(account.balanceMinor, 2) - BigDecimal.valueOf(payment?.minor ?: 0L, 2)
     Text(localized("Saldo de la cuenta después: {0}", "${account.currency} ${balanceAfter.toPlainString()}"))
    }
   },
   confirmButton = { TextButton(onClick = { paymentToReview = null; onSubmit(pending) }, enabled = !busy) { Text(localized("Confirmar pago")) } },
   dismissButton = { TextButton(onClick = { paymentToReview = null }) { Text(localized("Volver")) } },
  )
 }
}

private val billNatures = setOf(PlanNature.FIXED, PlanNature.SUBSCRIPTION)

private fun PlanNature.billLabel() = when (this) {
 PlanNature.FIXED -> localized("Gasto fijo")
 PlanNature.SUBSCRIPTION -> localized("Suscripción")
 else -> natureName(this)
}

private fun Recurrence.billLabel() = when (this) {
 Recurrence.MONTHLY -> localized("Mensual")
 Recurrence.ANNUAL -> localized("Anual")
 Recurrence.EVERY_N_MONTHS -> localized("Cada N meses")
 Recurrence.TWO_SLOTS -> localized("Dos fechas fijas cada mes")
}

@Composable
private fun BillMenuAction(label: String, modifier: Modifier, onClick: () -> Unit) {
 val palette = LocalPalette.current
 Box(modifier.heightIn(min = 62.dp).panelShape(palette.card, radius = 11)
  .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
  contentAlignment = Alignment.CenterStart) {
  Text(label, color = palette.cardInk, style = MaterialTheme.typography.labelLarge)
 }
}

@Composable
private fun BillListCard(name: String, nature: PlanNature, recurrence: Recurrence?, amount: Long, currency: Currency, onClick: (() -> Unit)?) {
 val palette = LocalPalette.current
 val interaction = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
 Column(Modifier.fillMaxWidth().actionSurface(radius = 11).then(interaction).padding(horizontal = 14.dp, vertical = 12.dp),
  verticalArrangement = Arrangement.spacedBy(4.dp)) {
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
   Text(name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
   Text(ledgerAmount(BigDecimal.valueOf(amount, 2), currency), fontWeight = FontWeight.SemiBold)
  }
  Text(listOfNotNull(nature.billLabel(), recurrence?.billLabel()).joinToString(" · "),
   color = palette.ink.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall)
 }
}

@Composable
private fun BillTypeSelector(selected: PlanNature, enabled: Boolean, select: (PlanNature) -> Unit) {
 Text(localized("Tipo de registro"), style = MaterialTheme.typography.labelLarge)
 Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
  billNatures.forEach { nature ->
   Row(Modifier.weight(1f).heightIn(min = 48.dp).actionSurface(enabled = enabled, selected = selected == nature)
    .selectable(selected == nature, enabled = enabled, role = Role.RadioButton) { select(nature) }
    .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    RadioButton(selected == nature, null, enabled = enabled)
    Text(nature.billLabel(), style = MaterialTheme.typography.labelLarge)
   }
  }
 }
}

@Composable
private fun Fields.billPaymentAccount(currency: String, accounts: List<AccountDetail>, default: String, suggest: Boolean): String {
 val storageKey = "billAccount-$currency"
 val validDefault = default.takeIf { id -> accounts.any { it.id == id } }.orEmpty()
 val manual = value(storageKey, value("account", validDefault))
 val selected = manual.takeIf { id -> id.isEmpty() || accounts.any { it.id == id } }.orEmpty()
 val account = accounts.find { it.id == selected }
 val unassigned = localized("Sin cuenta asignada")
 val options = accounts.map { it.id to "${it.name} · ${it.currency}${if (it.kind == "LIABILITY") localized(" · Crédito") else ""}" } + ("" to unassigned)
 val selectionText = options.first { it.first == selected }.second
 var showAccounts by rememberSaveable(draft.scope, currency) { mutableStateOf(false) }
 Column(Modifier.fillMaxWidth().actionSurface().clickable(enabled = !busy, role = Role.Button) { showAccounts = true }
  .padding(horizontal = 14.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
  Text(localized("Cuenta de pago"), style = MaterialTheme.typography.labelLarge)
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
   Text(selectionText, Modifier.weight(1f))
   Text("⌄")
  }
 }
 if (showAccounts) {
  var pending by rememberSaveable(draft.scope, currency) { mutableStateOf(selected) }
  AlertDialog(
   onDismissRequest = { showAccounts = false },
   title = { Text(localized("Cambiar cuenta")) },
   text = {
    Column(Modifier.heightIn(max = 360.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()).selectableGroup()) {
     if (suggest && manual == validDefault && account != null) {
      Text(localized(if (accounts.size == 1) "Seleccionada por defecto: única cuenta elegible." else "Seleccionada por defecto según el orden de tus cuentas."))
     }
     options.forEach { (id, title) ->
      Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(pending == id, role = Role.RadioButton) { pending = id },
       verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
       RadioButton(pending == id, null)
       Text(title)
      }
     }
    }
   },
   confirmButton = { TextButton(enabled = !busy, onClick = { draft.set(storageKey, pending); showAccounts = false }) { Text(localized("Confirmar cuenta")) } },
   dismissButton = { TextButton(onClick = { showAccounts = false }) { Text(localized("Cancelar")) } },
  )
 }
 return selected
}

@Composable
private fun Fields.billStartMonth(default: YearMonth): YearMonth {
 val month = runCatching { YearMonth.parse(value("effective", default.toString())) }.getOrDefault(default)
 val locale = AppLanguage.current.locale
 val label = localized("Vigente desde")
 var selectMonth by rememberSaveable(draft.scope) { mutableStateOf(false) }
 Column(Modifier.fillMaxWidth().actionSurface().clickable(enabled = !busy, role = Role.Button) { selectMonth = true }
  .padding(horizontal = 14.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
  Text(label, style = MaterialTheme.typography.labelLarge)
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
   Text(month.format(DateTimeFormatter.ofPattern("MMM uuuu", locale)).replace(".", "").replaceFirstChar { it.titlecase(locale) })
   Text("⌄")
  }
 }
 if (selectMonth) {
  var year by rememberSaveable { mutableIntStateOf(month.year) }
  AlertDialog(onDismissRequest = { selectMonth = false }, title = { Text(label) }, text = {
   Column {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
     TextButton(onClick = { year-- }, modifier = Modifier.semantics { contentDescription = localized("Año anterior") }) { Text("‹") }
     Text(year.toString())
     TextButton(onClick = { year++ }, modifier = Modifier.semantics { contentDescription = localized("Año siguiente") }) { Text("›") }
    }
    for (quarter in 0..3) {
     Row(Modifier.fillMaxWidth()) {
      for (offset in 1..3) {
       val candidate = YearMonth.of(year, quarter * 3 + offset)
       TextButton(onClick = { draft.set("effective", candidate.toString()); selectMonth = false }, modifier = Modifier.weight(1f)) {
        Text(candidate.month.getDisplayName(java.time.format.TextStyle.SHORT, locale).replace(".", ""))
       }
      }
     }
    }
   }
  }, confirmButton = { TextButton(onClick = { selectMonth = false }) { Text(localized("Cancelar")) } })
 }
 return month
}

@Composable
private fun BillRevisionHistory(versions: List<RecurringTemplate>) {
 var showHistory by rememberSaveable { mutableStateOf(false) }
 CompactRecordAction(localized("Historial de revisiones")) { showHistory = !showHistory }
 if (showHistory) versions.sortedBy { it.version }.forEach { revision ->
  val days = if (revision.frequency == Recurrence.TWO_SLOTS) localized(" y {0}", revision.secondDay) else ""
  val state = when {
   revision.cancelled -> localized("Cancelada")
   revision.paused -> localized("Pausada")
   else -> localized("Activa")
  }
  InfoCard(localized("Versión {0} · desde {1}", revision.version, revision.effectiveMonth),
   localized("{0} · {1}\nGrupo {2} · {3}\nDías nominales {4}{5}\n{6} · {7}\nMotivo: {8}", revision.name,
    money(revision.minor, revision.currency), revision.group, revision.nature.billLabel(), revision.day, days, revision.frequency.billLabel(), state, revision.reason) +
    if (revision.householdTotalMinor != null) localized("\nTotal hogar {0} · mi porcentaje {1}", money(revision.householdTotalMinor, revision.currency), revision.ownPercent ?: localized("Monto/Importe fijo")) else "", 4)
 }
}

@Composable
private fun Fields.adjustmentReason(revising: Boolean, shown: Boolean = true, compact: Boolean = false): String {
 val scope = draft.scope
 val date = remember(scope) { LocalDate.now() }
 val default = if (revising) {
  val formatted = date.format(DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT))
  localized("ajuste {0}", formatted)
 } else localized("configuración inicial")
 if (!shown) return default
 val label = localized("Motivo de este ajuste")
 if (compact) {
  text("reason", label, default, lines = 3)
  return default
 }
 val ink = Color(0xFF151515)
 val teal = Color(0xFF007D79)
 val shape = RoundedCornerShape(12.dp)
 Column(
  Modifier.fillMaxWidth().background(Color(0xFFF5EFE6), RoundedCornerShape(16.dp))
   .padding(start = 15.dp, end = 15.dp, top = 23.dp, bottom = 22.dp),
 ) {
  Text(label, color = ink, style = MaterialTheme.typography.bodyMedium.copy(
   fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
  ))
  Spacer(Modifier.height(23.dp))
  BasicTextField(
   value("reason", default), { draft.set("reason", it) },
   modifier = Modifier.fillMaxWidth().heightIn(min = 94.dp).background(Color(0xFFFFFCF7), shape)
    .border(1.dp, Color(0xFFD7CDBF), shape).semantics { contentDescription = label }
    .padding(horizontal = 14.dp, vertical = 21.dp),
   enabled = !busy,
   textStyle = MaterialTheme.typography.bodyMedium.copy(
    color = teal, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
   ),
   cursorBrush = SolidColor(teal),
  )
  Spacer(Modifier.height(25.dp))
  Text(localized("Editable por el usuario"), color = Color(0xFF596666),
   style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp))
 }
 return default
}

@Composable
private fun AdjustmentSaveButton(label: String, busy: Boolean, onSave: () -> Unit) {
 Box(
  Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
   .background(Color(0xFF13B9B7).copy(alpha = if (busy) .5f else 1f))
   .clickable(enabled = !busy, role = Role.Button, onClick = onSave).padding(horizontal = 12.dp, vertical = 6.dp),
  contentAlignment = Alignment.Center,
 ) {
  Text(label, color = Color(0xFF151515), style = MaterialTheme.typography.bodyMedium.copy(
   fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
  ))
 }
}

@Composable private fun BudgetEditor(f:Fields,month:String,snapshot:F06Snapshot,ledger:F05Snapshot,draft:Drafts,onSubmit:(F06Command)->Unit,onError:(String)->Unit) {
 val old=snapshot.plans.filter { it.month==month }.maxByOrNull { it.version }
 Text(localized("Versión inicial conservada; guardar crea una revisión para {0}. Las necesidades y el gasto libre tienen sobres separados por categoría y moneda.", month))
 f.calendar("effective",localized("Fecha efectiva de la versión"),old?.effectiveDate ?: "$month-01")
 val reasonDefault = f.adjustmentReason(old != null)
 val count=f.value("count",(old?.rows?.size ?: 1).coerceAtLeast(1).toString()).toIntOrNull() ?: 1
 val rows=mutableListOf<()->PlanRow>()
 repeat(count) { index ->
  val row=old?.rows?.getOrNull(index); Text(localized("Línea {0}", index+1),style=MaterialTheme.typography.titleMedium)
  f.category("name$index",localized("Categoría {0}", index+1),ledger.categories,row?.name.orEmpty())
  f.text("group$index",localized("Grupo visual {0}", index+1),row?.group ?: "Variables")
  val nature=f.choice("nature$index",localized("Tipo financiero {0}", index+1),listOf(PlanNature.VARIABLE_NEED,PlanNature.FREE,PlanNature.INCOME,PlanNature.FIXED,PlanNature.SUBSCRIPTION,PlanNature.SAVING,PlanNature.DEBT).map { it.name to natureName(it) },row?.nature?.name ?: "VARIABLE_NEED")
  f.text("amount$index",localized("Presupuesto {0}", index+1),row?.minor?.let(::decimal).orEmpty(),true)
  val currency=f.choice("currency$index",localized("Moneda {0}", index+1),Currency.entries.map { it.name to it.name },row?.currency?.name ?: "CRC")
  val account=f.account("account$index",localized("Cuenta sugerida {0}", index+1),ledger.accounts.filter { !it.archived && it.currency.name==currency },row?.suggestedAccountId.orEmpty())
  val accumulate=f.check("accumulate$index",localized("Acumular sobrante positivo de esta categoría"),row?.accumulate ?: false)
  rows.add { PlanRow(row?.id ?: "line-$index",f.required("name$index",localized("categoría")),f.required("group$index",localized("grupo"),"Variables"),PlanNature.valueOf(nature),f.amount("amount$index",localized("presupuesto"),allowZero=true),Currency.valueOf(currency),account.ifBlank { null },accumulate) }
 }
 Action(localized("Añadir categoría")) { draft.set("count",(count+1).toString()) }
 if(count>1) Action(localized("Quitar última categoría")) { draft.set("count",(count-1).toString()) }
 AdjustmentSaveButton(localized("Guardar presupuesto"),f.busy) { try { onSubmit(F06Command.SavePlan(draft.request(),PeriodPlan(month,(old?.version ?: 0)+1,rows.map { it() },old?.targetMinor ?: 0,old?.targetCurrency ?: Currency.CRC,f.required("reason",localized("motivo"),reasonDefault),f.date("effective","$month-01")))) } catch(e:Exception) { onError(userError(e)) } }
}

@Composable private fun ReminderEditor(f:Fields,snapshot:F06Snapshot,onSubmit:(F06Command)->Unit,onError:(String)->Unit) {
 val context=LocalContext.current
 val reminders=remember { LocalReminders(context) }
 var permission by remember { mutableStateOf(reminders.allowed()) }
 var testStatus by remember { mutableStateOf("") }
 val owner=androidx.lifecycle.compose.LocalLifecycleOwner.current
 DisposableEffect(owner) {
  val observer=androidx.lifecycle.LifecycleEventObserver { _, event -> if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME) { permission=reminders.allowed(); reminders.reconcile() } }
  owner.lifecycle.addObserver(observer)
  onDispose { owner.lifecycle.removeObserver(observer) }
 }
 val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permission=reminders.allowed(); reminders.reconcile() }
 Text(if(permission) localized("Permiso del sistema: disponible") else localized("Permiso del sistema: denegado o desactivado. El calendario y los pagos siguen disponibles."))
 val enabled=f.check("enabled",localized("Activar recordatorios locales"),snapshot.reminders.enabled)
 val leadsDefault = snapshot.reminders.leads.joinToString(", ")
 f.text("days",localized("Días de anticipación (0–31, separados por coma)"),leadsDefault)
 Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
  listOf(7 to localized("Una semana"), 1 to localized("Un día"), 0 to localized("Mismo día")).forEach { (days, label) ->
   val current = f.value("days", leadsDefault).split(",").map { it.trim() }.filter { it.isNotBlank() }
   FilterChip(days.toString() in current, onClick = {
    f.draft.set("days", (if (days.toString() in current) current - days.toString() else current + days.toString()).joinToString(", "))
   }, label = { Text(label) }, modifier = Modifier.weight(1f))
  }
 }
 f.text("hour",localized("Hora local (0–23)"),snapshot.reminders.hour.toString(),true)
 Text(localized("America/Costa_Rica. Android puede retrasar la entrega para ahorrar batería; no se garantiza la hora exacta."))
 if(Build.VERSION.SDK_INT>=33) Action(localized("Solicitar permiso de notificaciones")) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
 Action(localized("Abrir ajustes de notificaciones del sistema")) { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,context.packageName)) }
 Action(localized("Enviar notificación de prueba")) { permission=reminders.allowed(); testStatus=if(reminders.test()) localized("Notificación de prueba enviada al sistema.") else localized("No se envió: permiso denegado o notificaciones desactivadas.") }
 if(testStatus.isNotEmpty()) Text(testStatus)
 Action(localized("Guardar preferencias")) { try { val days=f.value("days",leadsDefault).split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { it.toInt() }; val hour=f.required("hour",localized("hora"),"9").toInt(); require(days.all { it in 0..31 } && days.distinct().size == days.size && hour in 0..23) { localized("Revisa anticipación y hora.") }; onSubmit(F06Command.SetReminders(f.draft.request(),ReminderPreference(enabled,days.firstOrNull() ?: -1,hour,days.drop(1)))) } catch(e:Exception) { onError(userError(e)) } }
}

internal fun Collection<PlannedOccurrence>.visibleInMonth(month: String): List<PlannedOccurrence> =
    filter { it.nominalMonth == month || (it.nominalMonth < month && it.paymentPendingMinor > 0) }
        .sortedWith(compareBy({ it.dueDate }, { it.id }))

internal fun Collection<PlannedOccurrence>.byConceptAndMonth() =
    groupBy { it.templateId to it.nominalMonth }

@Composable
internal fun OccurrenceMonth(month: String, changeMonth: (String) -> Unit) {
    val period = YearMonth.parse(month)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompactRecordAction(localized("Mes anterior")) { changeMonth(period.minusMonths(1).toString()) }
        Text(displayOccurrenceMonth(month))
        CompactRecordAction(localized("Mes siguiente"), period < YearMonth.now(BusinessTime.zone)) { changeMonth(period.plusMonths(1).toString()) }
    }
}

@Composable
internal fun MonthlyOccurrenceCards(
    occurrences: List<PlannedOccurrence>,
    month: String,
    plan: F06Snapshot,
    ledger: F05Snapshot,
    actions: (PlannedOccurrence) -> List<CompactAction>,
) {
    val visible = occurrences.visibleInMonth(month)
    if (visible.isEmpty()) Text(localized("No hay registros para este mes."))
    val history = occurrences.byConceptAndMonth()
    visible.byConceptAndMonth().forEach { (identity, items) ->
        key(identity) {
            var showHistory by rememberSaveable { mutableStateOf(false) }
            val origin = identity.second
            val name = items.first().displayName()
            val monthLabel = displayOccurrenceMonth(origin)
            val period = if (origin < month) localized("Pendiente · Mes de origen {0}", monthLabel) else monthLabel
            RecordCard(name, period, emptyList()) {
                items.forEach { item ->
                    val status = when {
                        item.paymentPendingMinor > 0 -> localized("Pendiente {0}", money(item.paymentPendingMinor, item.currency))
                        item.previouslyDeducted -> localized("Pagado · ya descontado")
                        item.nature == PlanNature.INCOME -> localized("Recibido")
                        else -> localized("Registrado")
                    }
                    Text("${ledgerDate(item.dueDate)} · $status")
                    if (item.paymentPendingMinor > 0) RecordActionGrid(actions(item))
                }
                CompactRecordAction(localized(if (showHistory) "Ocultar historial del mes" else "Ver historial del mes")) {
                    showHistory = !showHistory
                }
                if (showHistory) {
                    // Include all slots in the origin month's history, including ones paid before this view.
                    history.getValue(identity)
                        .sortedWith(compareBy({ it.dueDate }, { it.id }))
                        .forEach { OccurrenceHistory(it, plan, ledger) }
                }
            }
        }
    }
}

@Composable
private fun OccurrenceHistory(item: PlannedOccurrence, plan: F06Snapshot, ledger: F05Snapshot) {
    Text(localized("Fecha prevista {0} · Estimado {1}", ledgerDate(item.dueDate), money(item.expectedMinor, item.currency)))
    val expense = plan.templates.filter {
        it.id == item.templateId && (it.version == item.templateVersion || it.effectiveMonth == item.nominalMonth)
    }
    val extra = plan.extraIncomes.filter {
        "recurring-extra:${it.id}" == item.templateId &&
            (it.version == item.templateVersion || it.effectiveDate.startsWith(item.nominalMonth))
    }
    val salary = plan.salaries.filter {
        item.templateId == "salary" && (it.id == item.salaryRevisionId || it.effectiveMonth == item.nominalMonth)
    }
    expense.sortedBy { it.version }.forEach {
        Text(localized("Versión {0} · desde {1}", it.version, it.effectiveMonth))
        if (it.reason.isNotBlank()) Text(it.reason)
    }
    extra.sortedBy { it.version }.forEach { Text(localized("Versión {0} · desde {1}", it.version, it.effectiveDate)) }
    salary.sortedBy { it.effectiveMonth }.forEach {
        Text(localized("Salario neto · {0}", it.effectiveMonth))
        if (it.reason.isNotBlank()) Text(it.reason)
    }
    item.confirmedAmounts.forEach { Text(localized("Importe confirmado {0}", money(it, item.currency))) }
    item.confirmedMinor?.let { actual ->
        val difference = Math.subtractExact(actual,item.expectedMinor)
        val signedAmount = if (difference > 0) "+${decimal(difference)}" else decimal(difference)
        Text(localized("Variación frente al estimado {0}", "${item.currency.name} $signedAmount"))
    }
    if (item.financingMonth != item.nominalMonth) {
        Text(localized("Periodo de financiación: {0}", item.financingMonth))
    }
    item.confirmations.forEach { confirmation ->
        val account = ledger.accounts.find { it.id == confirmation.accountId }
        Text(listOfNotNull(confirmation.date, money(confirmation.minor, item.currency),
            localized("Ya descontado de la cuenta"), account?.name).joinToString(" · "))
    }
    val movements = occurrenceMovements(item.paymentIds, ledger.operations)
    val movementIds = movements.map { it.id }.toSet()
    movements.forEach { movement ->
        val account = ledger.accounts.find { it.id == movement.accountId }
        val label = when {
            movement.type == "REVERSAL" -> localized("Anulación")
            movement.type == "REFUND" -> localized("Reembolso parcial")
            movement.originalId?.let(movementIds::contains) == true -> localized("Corrección auditada")
            item.nature == PlanNature.INCOME -> localized("Recibido")
            else -> localized("Pago")
        }
        Text(listOfNotNull(movement.date, label, money(movement.amountMinor, account?.currency ?: item.currency),
            account?.name).joinToString(" · "))
        if (movement.notes.isNotBlank()) Text(movement.notes)
    }
}

private fun occurrenceMovements(ids: List<String>, operations: List<OperationDetail>): List<OperationDetail> {
    val idsAndAdjustments = ids.toMutableSet()
    val children = operations.groupBy { it.originalId }
    val remaining = ArrayDeque(ids)
    while (remaining.isNotEmpty()) {
        children[remaining.removeFirst()].orEmpty().forEach {
            if (idsAndAdjustments.add(it.id)) remaining.addLast(it.id)
        }
    }
    return operations.filter { it.id in idsAndAdjustments }.sortedBy { it.bookedDate ?: it.date }
}

private fun displayOccurrenceMonth(month: String): String = YearMonth.parse(month).format(
    java.time.format.DateTimeFormatter.ofPattern("MMMM uuuu", AppLanguage.current.locale)
)
