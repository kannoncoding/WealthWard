package io.github.kannoncoding.wealthward.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kannoncoding.wealthward.data.AppContainer
import io.github.kannoncoding.wealthward.domain.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

internal fun money(minor: Long, currency: Currency) = "${currency.name} ${BigDecimal.valueOf(minor, 2).toPlainString()}"
internal fun decimal(minor: Long) = BigDecimal.valueOf(minor, 2).toPlainString()
internal fun total(values: Iterable<Long>) = values.fold(BigDecimal.ZERO) { sum, value -> sum.add(BigDecimal.valueOf(value, 2)) }.toPlainString()
internal fun debt(minor: Long) = BigDecimal.valueOf(minor, 2).negate().toPlainString()
internal fun purchaseRemainder(operation: OperationDetail): BigDecimal = BigDecimal.valueOf(operation.expenseMinor, 2).subtract(BigDecimal.valueOf(operation.refundedMinor, 2)).subtract(BigDecimal.valueOf(operation.settledMinor, 2))
internal fun today() = LocalDate.now(BusinessTime.zone).toString()
internal fun newId() = UUID.randomUUID().toString()

/** Saveable drafts survive navigation and recreation; request identities survive retry. */
internal class Drafts(val values: MutableMap<String, String>, private val persistence: android.content.SharedPreferences? = null) {
 var scope: String = ""
 fun get(key: String, default: String = "") = values["$scope:$key"] ?: default
 fun set(key: String, value: String) { val path = "$scope:$key"; values[path] = value; persistence?.edit()?.putString(path, value)?.apply() }
 fun request(): String = get("request").ifBlank { newId().also { set("request", it) } }
 fun clear() {
  val edit = persistence?.edit()
  values.keys.filter { it.startsWith("$scope:") }.toList().forEach { values.remove(it); edit?.remove(it) }
  edit?.apply()
 }
}

@Composable fun WealthWardApp(container: AppContainer) {
 val context = LocalContext.current
 val preferences = remember(context) { context.getSharedPreferences("appearance", 0) }
 var simplified by remember { mutableStateOf(preferences.getBoolean("simplified", false)) }
 val tabs = listOf(localized("Resumen"), if (simplified) localized("Cuentas") else localized("Movimientos"), localized("Finanzas"), localized("Config"))
 var appearance by remember { mutableStateOf(Appearance.entries.firstOrNull { it.name == preferences.getString("mode", null) } ?: Appearance.SYSTEM) }
 var uiSize by remember { mutableStateOf(UiSize.entries.firstOrNull { it.name == preferences.getString("ui_size", null) } ?: UiSize.STANDARD) }
 var colorTheme by remember {
  mutableStateOf(ColorTheme.entries.firstOrNull { it.name == preferences.getString("color_theme", null) } ?: ColorTheme.WEALTHWARD)
 }
 val isDark = appearance == Appearance.DARK || appearance == Appearance.SYSTEM && isSystemInDarkTheme()
 WealthTheme(isDark, uiSize, colorTheme) {
  val palette = LocalPalette.current
  val scope = rememberCoroutineScope()
  val repository = container.repository.workspace
  val ledgerSnapshot by repository.observe.collectAsStateWithLifecycle(initialValue = F05Snapshot())
  val snapshot = remember(ledgerSnapshot) {
   ledgerSnapshot.copy(accounts = ledgerSnapshot.accounts.filter { it.kind != "TERM_DEBT" })
  }
  val planning = container.repository.planning
  val planningEvent by planning.observe.collectAsStateWithLifecycle(initialValue = F06Snapshot())
  val commitments = container.repository.commitments
  val commitmentEvent by commitments.observe.collectAsStateWithLifecycle(initialValue = null)
  var currentDay by remember { mutableStateOf(LocalDate.now(BusinessTime.zone)) }
  val currentMonth = java.time.YearMonth.from(currentDay).toString()
  val reminderHorizon = java.time.YearMonth.from(currentDay.plusDays(31)).toString()
  val planningMonth = currentMonth
  var loadedPlan by remember { mutableStateOf<F06Snapshot?>(null) }
  val plan = loadedPlan ?: F06Snapshot()
  var commitmentPlan by remember { mutableStateOf(F07Snapshot()) }
  var commitmentError by remember { mutableStateOf("") }
  val reminders = remember(context) { io.github.kannoncoding.wealthward.notifications.LocalReminders(context) }
  LaunchedEffect(planningEvent, planningMonth, snapshot) { runCatching { planning.snapshot(planningMonth) }.onSuccess { loadedPlan = it } }
  LaunchedEffect(commitmentEvent, planningMonth, snapshot) {
   try {
    commitmentPlan = commitments.snapshot(planningMonth)
    commitmentError = ""
   } catch (e: kotlinx.coroutines.CancellationException) {
    throw e
   } catch (e: Exception) {
    commitmentError = localized("No se pudieron cargar las deudas, metas y proyectos.")
   }
  }
  LaunchedEffect(loadedPlan, reminderHorizon, AppLanguage.current) {
   if (loadedPlan == null) return@LaunchedEffect
   val reminderPlan = try {
    planning.snapshot(reminderHorizon)
   } catch (e: CancellationException) {
    throw e
   } catch (_: Exception) {
    return@LaunchedEffect
   }
   reminders.save(io.github.kannoncoding.wealthward.notifications.ReminderPreferences(reminderPlan.reminders.enabled, reminderPlan.reminders.daysBefore, reminderPlan.reminders.hour, reminderPlan.reminders.additionalDays))
   reminders.update(reminderPlan.occurrences.filter { it.paymentPendingMinor > 0 }.map { io.github.kannoncoding.wealthward.notifications.ReminderItem(it.id, it.displayName(), it.dueDate, localized("{0} · Pendiente {1}", it.dueDate, money(it.paymentPendingMinor,it.currency))) })
  }
  val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
   val observer = androidx.lifecycle.LifecycleEventObserver { _, event -> if(event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) reminders.reconcile() }
   lifecycleOwner.lifecycle.addObserver(observer)
   onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  var selected by rememberSaveable { mutableIntStateOf(0) }
  var screen by rememberSaveable { mutableStateOf("") }
  var creditPurchaseReceipt by rememberSaveable(stateSaver = CreditPurchaseReceipt.Saver) {
   mutableStateOf<CreditPurchaseReceipt?>(null)
  }
  val calculatorActive = screen == "calculator" || screen == "calculatorSelection"
  var calculatorDarkOverride by rememberSaveable(calculatorActive) { mutableStateOf<Boolean?>(null) }
  val cardPaymentActive = screen in cardPaymentScreens
  val nextPeriodActive = screen == "nextPeriod"
  val debtArchiveActive = screen in setOf("sectionDebt", "debtDetail", "debtArchiveHistory", "debtArchiveDetail", "debtArchiveConfirm")
  val classicSpecialScreen = palette.isClassic && (cardPaymentActive || nextPeriodActive || debtArchiveActive)
  val screenDark = when {
   calculatorActive -> calculatorDarkOverride ?: isDark
   classicSpecialScreen -> true
   else -> isDark
  }
  val screenPalette = remember(screenDark, colorTheme) { wealthPalette(screenDark, colorTheme) }
  SideEffect {
   (context as? android.app.Activity)?.window?.let { window ->
    if (android.os.Build.VERSION.SDK_INT < 35) {
     @Suppress("DEPRECATION")
     window.statusBarColor = screenPalette.base.toArgb()
     @Suppress("DEPRECATION")
     window.navigationBarColor = screenPalette.gradientEnd.toArgb()
    }
    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
     isAppearanceLightStatusBars = !screenDark
     isAppearanceLightNavigationBars = !screenDark
    }
   }
  }
  var backStack by rememberSaveable { mutableStateOf(arrayListOf<ArrayList<String>>()) }
  var paymentFromSummary by rememberSaveable { mutableStateOf(false) }
  var paymentIsIncome by rememberSaveable { mutableStateOf(false) }
  var summaryPaymentReceipt by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
  var verifiedAccountIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
  val verificationDraft = rememberSaveableStateHolder()
  var creditPurchaseId by rememberSaveable { mutableStateOf("") }
  var purchasePaymentReceipt by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
  var conversionReceipt by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
  var salaryScheduleReceipt by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
  val reviewSummaryPayment = screen == "f06pay" && backStack.lastOrNull()?.let { page ->
   page[1] in setOf("upcoming", "summaryPayments") || (page[0] == "0" && page[1].isEmpty())
  } == true
  var formMonth by rememberSaveable { mutableStateOf(currentMonth) }
  var occurrenceMonth by rememberSaveable(currentMonth) { mutableStateOf(currentMonth) }
  var subject by rememberSaveable { mutableStateOf("") }
  val editingBillForMonth = screen == "f06template" && backStack.lastOrNull()?.getOrNull(1) == "sectionBillsEdit"
  val installmentMonth = subject.substringBefore("/").takeIf { screen == "f07installment" && it > planningMonth }
  var futureInstallment by remember(installmentMonth, subject) { mutableStateOf<PlannedOccurrence?>(null) }
  LaunchedEffect(installmentMonth, subject, commitmentEvent) {
   if (installmentMonth != null) {
    futureInstallment = try {
     commitments.installment(installmentMonth, subject.substringAfter("/"))
    } catch (e: CancellationException) {
     throw e
    } catch (_: Exception) {
     null
    }
   }
  }
  var accountId by rememberSaveable { mutableStateOf("") }
  val accountSection = screen == "sectionFinancialAccounts" || (simplified && selected == 1 && screen.isEmpty())
  val accountDetail = accountSection && accountId.isNotEmpty()
  val accountHistoryTitle = when (screen) {
   "accountBills" -> localized("Gastos y apps del mes")
   "accountMovements" -> localized("Movimientos del mes")
   "accountStatements" -> localized("Conciliaciones y estados de cuenta")
   else -> null
  }
  var filter by rememberSaveable { mutableStateOf("") }
  var movementCategory by rememberSaveable { mutableStateOf("") }
  var previousMovementMonth by rememberSaveable(currentMonth) { mutableStateOf(false) }
  var accountMovementCategory by rememberSaveable(accountId) { mutableStateOf("") }
  var failure by rememberSaveable { mutableStateOf("") }
  var success by rememberSaveable { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var fullCardSource by rememberSaveable { mutableStateOf("") }
  var fullCardDebt by rememberSaveable { mutableLongStateOf(0L) }
  var ready by remember { mutableStateOf(false) }
  var deferredSalaries by rememberSaveable(currentDay.toString()) { mutableStateOf(arrayListOf<String>()) }
  var salarySaving by remember { mutableStateOf(false) }
  var salaryError by remember { mutableStateOf("") }
  val projectionLimits by container.files.projectionLimits.collectAsStateWithLifecycle(emptyMap())
  LaunchedEffect(Unit) {
   while (true) {
    currentDay = java.time.LocalDate.now(BusinessTime.zone)
    kotlinx.coroutines.delay(30_000)
   }
  }
  var projectionDraft by rememberProjectionSettings(planningMonth)
  val projectionSettings = projectionDraft.copy(limits = projectionLimits)
  val summary = (selected == 0 && (screen.isEmpty() || screen == "upcoming")) || screen in summaryDetailScreens
  val projection = if (ready && (summary || screen == "f08")) {
   loadProjection(container.repository.projections, if (summary) currentMonth else planningMonth,
    if (summary) projectionSettings.copy(cutoff = currentDay) else projectionSettings, listOf(ledgerSnapshot, planningEvent, commitmentEvent))
  } else ProjectionLoading()
  val draftPreferences = remember(context) { context.getSharedPreferences("form-drafts", 0) }
  val saved = remember(draftPreferences) { mutableStateMapOf<String, String>().apply {
   draftPreferences.all.forEach { (key, value) -> if (value is String) put(key, value) }
  } }
  val encodedSubject = android.net.Uri.encode(subject)
  val draftScope = when {
   screen == "f08" -> "$screen:$encodedSubject:$planningMonth"
   screen.startsWith("f06") || screen.startsWith("f07") -> "$screen:$encodedSubject:$formMonth"
   else -> "$screen:$encodedSubject"
  }
  val drafts = remember(saved, draftScope) { Drafts(saved, draftPreferences).apply { this.scope = draftScope } }
  var confirmClear by remember(draftScope) { mutableStateOf(false) }
  var formRevision by remember(draftScope) { mutableIntStateOf(0) }
  val missingMovement = if (ready && screen != "fx") missingMovementProduct(screen, subject, snapshot, drafts) else null
  val conversionPicker = if (screen == "fx") drafts.get("picker") else ""
  val hasDraftForm = screen !in setOf("verifyBalances", "balancesSaved") && (screen !in summaryDetailScreens || screen == "summaryTargetEdit") && screen.isNotEmpty() && missingMovement == null && accountHistoryTitle == null && !screen.startsWith("section") &&
   !screen.startsWith("f10") && screen !in setOf("upcoming", "f08", "creditPurchaseReceipt", "summaryPaymentReceipt", "salaryScheduleReceipt", "purchasePaymentSaved", "accountOrder", "accountOrderSaved")
  val errorFocus = remember { FocusRequester() }
  val exportMessages = remember { SnackbarHostState() }
  LaunchedEffect(container) { try { container.initialize(); ready = true } catch (e: Exception) { failure = localized("No se pudieron abrir los datos: {0}", e.message) } }
  LaunchedEffect(ready, currentMonth, reminderHorizon) {
   if (ready) {
    try {
     planning.execute(F06Command.OpenPeriod("summary-period-v3:$currentMonth", currentMonth))
     planning.execute(F06Command.OpenPeriod("summary-period-v3:$reminderHorizon", reminderHorizon))
    }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { failure = localized("No se pudo preparar el mes.") }
   }
  }
  LaunchedEffect(failure) { if (failure.isNotEmpty()) runCatching { errorFocus.requestFocus() } }
  LaunchedEffect(screen, failure, success) {
   val message = failure.ifEmpty { success }
   if (screen == "f10Summary" && message.isNotEmpty()) {
    exportMessages.showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Long)
   }
  }
  fun rememberPage() {
   backStack = ArrayList(backStack + listOf(arrayListOf(selected.toString(), screen, subject, accountId, filter, formMonth)))
  }
  fun previousPage() {
   if (backStack.isNotEmpty()) {
    val page = backStack.last()
    backStack = ArrayList(backStack.dropLast(1))
    selected = page[0].toInt()
    screen = page[1]
    subject = page[2]
    accountId = page[3]
    filter = page[4]
    formMonth = page[5]
   } else {
    selected = 0
    screen = ""
    subject = ""
    accountId = ""
    filter = ""
   }
   failure = ""
  }
  fun open(action: String, id: String = "") {
   if (action == "verifyBalances") verificationDraft.removeState("balanceInputs")
   val targetMonth = if (action == "f06template" && screen in setOf("sectionBills", "sectionBillsEdit")) {
    occurrenceMonth
   } else currentMonth
   rememberPage()
   screen = action
   subject = id
   formMonth = targetMonth
   failure = ""
   success = ""
  }
  fun showAccounts(cardId: String = "") {
   open("sectionFinancialAccounts")
   selected = 2
   accountId = cardId
   filter = ""
  }
  fun previewThemeInSummary() {
   open("")
   selected = 0
   accountId = ""
   filter = ""
  }
  fun openSummaryRoute(action: String, id: String) {
   if (action == "canonicalAccountDetail") showAccounts(id) else open(action, id)
  }
  val dueSalary = if (ready && screen.isEmpty()) {
   plan.occurrences.asSequence().filter {
    it.templateId == "salary" && it.id !in deferredSalaries && it.paymentPendingMinor > 0 && it.dueDate <= currentDay.toString()
   }.minByOrNull { it.dueDate }
  } else null
  dueSalary?.let { salary ->
   val eligible = snapshot.accounts.filter { !it.archived && it.kind == "CASH" && it.currency == salary.currency }
   val account = eligible.firstOrNull { it.id == salary.suggestedAccountId }
   var receivedAmount by rememberSaveable(salary.id, salary.paymentPendingMinor) { mutableStateOf(decimal(salary.paymentPendingMinor)) }
   AlertDialog(
    onDismissRequest = { if (!salarySaving) { deferredSalaries = ArrayList(deferredSalaries + salary.id); salaryError = "" } },
    title = { Text(localized("Confirmación de salario")) },
    text = {
     Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(localized("¿Recibiste este salario programado para el {0}?", salary.dueDate))
      Text(localized("Importe estimado {0}", money(salary.expectedMinor, salary.currency)))
      if (account != null) OutlinedTextField(
       value = receivedAmount,
       onValueChange = { receivedAmount = it },
       enabled = !salarySaving,
       label = { Text(localized("Importe recibido")) },
       singleLine = true,
       keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
      )
      if (account != null) Text(localized("En la cuenta: {0}", account.name))
      else if (eligible.isEmpty()) Text(localized("Crea una cuenta de recepción en {0}.", salary.currency))
      if (salaryError.isNotEmpty()) Text(salaryError, color = MaterialTheme.colorScheme.error)
     }
    },
    dismissButton = { TextButton(enabled = !salarySaving, onClick = { deferredSalaries = ArrayList(deferredSalaries + salary.id); salaryError = "" }) { Text(localized("Ahora no")) } },
    confirmButton = {
     if (account == null) {
      CompactRecordAction(localized(if (eligible.isEmpty()) "Crear cuenta" else "Elegir cuenta de recepción")) {
       deferredSalaries = ArrayList(deferredSalaries + salary.id)
       if (eligible.isEmpty()) open("account") else open("f06pay", salary.id)
      }
     } else TextButton(enabled = !salarySaving, onClick = {
      salarySaving = true
      salaryError = ""
      scope.launch {
       try {
        val parsed = parseFxDecimal(receivedAmount)
        require(parsed != null && parsed.scale() <= 2) { localized("Ingresa un importe positivo con hasta dos decimales.") }
        val receivedMinor = parsed.movePointRight(2).longValueExact()
        require(receivedMinor > 0) { localized("Ingresa un importe positivo con hasta dos decimales.") }
        planning.confirmSalary(salary.id, account.id, salary.paymentPendingMinor, receivedMinor)
        loadedPlan = planning.snapshot(planningMonth)
       } catch (e: CancellationException) {
        throw e
       } catch (e: Exception) {
        salaryError = userError(e)
       } finally {
        salarySaving = false
       }
      }
     }) { Text(localized("Confirmar ingreso")) }
    },
   )
  }
  fun selectTab(index: Int) {
   if (index == selected) {
    if (accountId.isNotEmpty()) previousPage()
    return
   }
   if (index == 0) backStack = arrayListOf() else rememberPage()
   selected = index
   accountId = ""
   filter = ""
   failure = ""
   success = ""
  }
  fun back() {
   if (busy) return
   if (conversionPicker.isNotEmpty()) {
    drafts.set("picker", "")
    failure = ""
    return
   }
   val returnFromThemePreview = backStack.lastOrNull()?.getOrNull(1) in setOf("sectionAppearance", "sectionColorTheme")
   if (selected == 0 && screen.isEmpty() && !returnFromThemePreview) (context as? android.app.Activity)?.finish()
   else {
    previousPage()
    success = ""
   }
  }
  BackHandler { back() }
  fun submit(command: F05Command) {
   if (busy) return
   val creditAccount = (command as? F05Command.Record)?.takeIf {
    screen in setOf("credit", "expense") && it.type == "CREDIT_PURCHASE" && !it.previouslyDeducted
   }?.let { purchase -> snapshot.accounts.firstOrNull { it.id == purchase.accountId } }
   busy = true; failure = ""
   scope.launch {
    try {
     repository.execute(command)
     drafts.clear()
     if (command is F05Command.VerifyBalances) {
      screen = "balancesSaved"
      verifiedAccountIds = command.rows.mapTo(arrayListOf()) { it.accountId }
     } else if (command is F05Command.CreateAccount && screen == "account" && subject.startsWith("movement-origin:")) {
      val field = subject.substringAfterLast(':')
      previousPage()
      if (screen == CARD_PAYMENT_OPTIONS && field == "destination") subject = command.id
      else Drafts(saved, draftPreferences).apply {
       this.scope = "$screen:${android.net.Uri.encode(subject)}"
       set(field, command.id)
       if (screen == "fx") set("picker", "")
      }
     } else if (command is F05Command.CreateAccount && screen == "account" && subject == "credit-origin") {
      previousPage()
      Drafts(saved, draftPreferences).apply {
       this.scope = "$screen:${android.net.Uri.encode(subject)}"
       if (screen == "expense") {
        set("expenseMethod", ExpenseMethod.CARD.name)
        set("account-CARD", command.id)
       } else set("account", command.id)
      }
     } else if (command is F05Command.CreateAccount && screen == "account" && subject.startsWith("saving-origin:")) {
      previousPage()
      Drafts(saved, draftPreferences).apply {
       this.scope = "f07contribute:${android.net.Uri.encode(subject)}:$formMonth"
       set("account", command.id)
      }
     } else if (command is F05Command.ArchiveAccount && command.delete) {
      previousPage()
      success = localized("Cuenta eliminada. El historial se conserva.")
     } else if (command is F05Command.ReorderCategories) {
      previousPage()
     } else if (command is F05Command.ResetCategoryOrder) {
      success = localized("Orden alfabético restaurado.")
     } else if (command is F05Command.ReorderAccounts) {
      previousPage()
      val firstExpenseAccount = command.accountIds.firstOrNull { id ->
       snapshot.accounts.any { it.id == id && it.kind == "CASH" }
      }
      open("accountOrderSaved", firstExpenseAccount.orEmpty())
     } else if (command is F05Command.PayFullCard) {
      previousPage()
      previousPage()
      open(CARD_PAYMENT_RECEIPT, command.cardId)
     } else if (command is F05Command.Record && creditAccount != null) {
      val applied = command.linkedOccurrenceMinor
      val linked = command.linkedOccurrenceId?.let { id ->
       try {
        planning.snapshot(planningMonth).occurrences.find { it.id == id }
       } catch (e: CancellationException) {
        throw e
       } catch (_: Exception) {
        null
       }
      }
      creditPurchaseId = command.requestId
      creditPurchaseReceipt = CreditPurchaseReceipt(
       creditAccount.name, creditAccount.currency, kotlin.math.abs(command.amountMinor),
       linked?.displayName(), linked?.periodAndDueDate(), applied, linked?.paymentPendingMinor,
      )
      previousPage()
      open("creditPurchaseReceipt", creditAccount.id)
     } else if (command is F05Command.Transfer && screen == "fx") {
      val origin = snapshot.accounts.first { it.id == command.sourceId }
      val target = snapshot.accounts.first { it.id == command.destinationId }
      conversionReceipt = arrayListOf(
       "${plannedMoney(kotlin.math.abs(command.amountMinor), origin.currency)} · ${origin.name}",
       "${plannedMoney(kotlin.math.abs(command.destinationMinor), target.currency)} · ${target.name}",
      )
      previousPage()
      open("conversionReceipt")
     } else if (command is F05Command.Transfer && screen == "purchasePayment") {
      val updated = repository.snapshot()
      val card = updated.accounts.first { it.id == command.destinationId }
      val origin = updated.accounts.first { it.id == command.sourceId }
      val purchase = updated.operations.first { it.id == subject }
      purchasePaymentReceipt = arrayListOf(
       purchase.merchant, origin.name, plannedMoney(command.destinationMinor, card.currency),
       ledgerAmount(BigDecimal.valueOf(card.balanceMinor, 2).negate().max(BigDecimal.ZERO), card.currency, accountBalance = true),
      )
      previousPage()
      open("purchasePaymentSaved", card.id)
     } else {
      success = localized("Guardado. Los saldos están actualizados.")
      previousPage()
     }
    }
    catch (e: CancellationException) { throw e }
    catch (e: Exception) { failure = userError(e) }
    finally { busy = false }
   }
  }
  fun submitPlan(command: F06Command) {
   if(busy) return
   val receipt = if (screen == "f06pay") {
    val occurrence = plan.occurrences.find { it.id == subject }
    val accountId = when (command) {
     is F06Command.Pay -> command.accountId
     is F06Command.ConfirmPreviouslyDeducted -> command.accountId
     else -> null
    }
    val account = snapshot.accounts.find { it.id == accountId }
    if (occurrence != null && account != null) arrayListOf(
     occurrence.displayName(),
     plannedMoney((command as? F06Command.Pay)?.minor ?: occurrence.paymentPendingMinor, occurrence.currency),
     account.name,
     ledgerDate(when (command) {
      is F06Command.Pay -> command.date
      is F06Command.ConfirmPreviouslyDeducted -> command.date
      else -> occurrence.dueDate
     }),
     (occurrence.nature == PlanNature.INCOME).toString(),
     (command as? F06Command.Pay)?.let { payment ->
      payment.rateCrcPerUsd?.let { rate ->
       val exchange = ExpenseExchange(occurrence.currency,payment.minor,rate)
       runCatching { plannedMoney(exchange.debitMinor(),account.currency) }.getOrNull()
      }
     }.orEmpty(),
    ) else null
   } else null
   val fromSummary = reviewSummaryPayment
   busy = true; failure = ""
   scope.launch {
    try {
     planning.execute(command)
     loadedPlan = planning.snapshot(planningMonth)
     drafts.clear()
     previousPage()
     if (command is F06Command.SaveTemplate && screen == "sectionBillsEdit" &&
      backStack.lastOrNull()?.getOrNull(1) == "sectionBills") previousPage()
     if (receipt != null) {
      if (fromSummary && screen in setOf("upcoming", "summaryPayments")) previousPage()
      paymentFromSummary = fromSummary
      paymentIsIncome = receipt[4].toBoolean()
      summaryPaymentReceipt = receipt
      open("summaryPaymentReceipt")
     } else if (command is F06Command.SaveSalary) {
      val salary = command.salary
      val scheduled = loadedPlan?.occurrences.orEmpty().filter {
       it.templateId == "salary" && it.salaryRevisionId == salary.id && it.paymentPendingMinor > 0L
      }.minByOrNull { it.dueDate }
      val effective = YearMonth.parse(salary.effectiveMonth)
      val anchorMonth = maxOf(effective, salary.anchorDate?.let { YearMonth.parse(it.take(7)) } ?: effective)
      val date = scheduled?.dueDate ?: PlanningMath.salaryDates(anchorMonth, salary).firstOrNull()?.toString()
       ?: PlanningMath.salaryDates(anchorMonth.plusMonths(1), salary).firstOrNull()?.toString().orEmpty()
      val account = snapshot.accounts.find { it.id == salary.accountId }
      salaryScheduleReceipt = arrayListOf(ledgerDate(date), plannedMoney(salary.netMinor, salary.currency), scheduled?.id.orEmpty(), account?.name.orEmpty())
      open("salaryScheduleReceipt")
     } else success = localized(if (command is F06Command.SetReminders) "Preferencias guardadas" else "Guardado. Plan y movimientos actualizados.")
    }
    catch(e:Exception) { failure = userError(e) }
    finally { busy = false }
   }
  }
  fun submitCommitment(command: F07Command) {
   if (busy) return
   busy = true; failure = ""
   scope.launch {
    try {
     commitments.execute(command)
     drafts.clear()
     if (command is F07Command.ArchiveDebt) {
      commitmentPlan = commitments.snapshot(currentMonth)
      previousPage()
      previousPage()
      open("debtArchiveDetail", command.debtId)
     } else {
      success = localized("Guardado.")
      previousPage()
     }
    } catch (e: kotlinx.coroutines.CancellationException) {
     throw e
    } catch (e: Exception) {
     failure = userError(e)
    } finally {
     busy = false
    }
   }
  }
  val scroll = key(selected, screen, subject, accountId) { rememberScrollState() }
  val compactMenuHome = screen.isEmpty() && selected in 2..3
  val movementHome = screen.isEmpty() && selected == 1 && !simplified
  val savingsHome = screen == "sectionFinancialSavings" || screen == "sectionFinancialProjects"
  val conversionHome = screen == "fx" || screen == "conversionReceipt"
  val compactWorkspace = movementHome || savingsHome || conversionHome
  val billsOverview = screen == "sectionBills"
  val aboutConfiguration = screen == ABOUT_CONFIGURATION
  val revisedMenuLayout = compactMenuHome || billsOverview || aboutConfiguration
  val background = when {
   classicSpecialScreen && cardPaymentActive -> SolidColor(CardPaymentBackground)
   classicSpecialScreen -> SolidColor(DebtReviewBackground)
   calculatorActive && !screenPalette.isClassic ->
    Brush.verticalGradient(screenPalette.backgroundStops)
   calculatorActive -> SolidColor(screenPalette.base)
   palette.isClassic && (revisedMenuLayout || compactWorkspace) ->
    SolidColor(if (screenDark) Color(0xFF161616) else Color(0xFFF1E4D1))
   else -> Brush.verticalGradient(palette.backgroundStops)
  }
  Scaffold(containerColor = palette.gradientEnd, contentColor = palette.ink, snackbarHost = { SnackbarHost(exportMessages) }, bottomBar = {
   if (screen.isEmpty()) WealthNavigationBar(tabs, selected.coerceAtMost(tabs.lastIndex), icons = listOf(0, if (simplified) 3 else 1, 2, 4), onSelect = ::selectTab)
  }) { padding ->
   Box(Modifier.fillMaxSize().background(background).padding(padding), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
    if (cardPaymentActive && missingMovement == null) {
     FullCardPaymentScreen(screen, subject, snapshot, commitmentPlan.statements, fullCardSource, fullCardDebt, busy, failure,
      ::back, ::open, returnToCard = {
       while (screen in cardPaymentScreens && screen != CARD_PAYMENT_OPTIONS) previousPage()
      }, returnToAccounts = { showAccounts() }, chooseSource = { from, amount ->
       fullCardSource = from
       fullCardDebt = amount
       open(CARD_PAYMENT_PREVIEW, subject)
      }, confirm = {
       submit(F05Command.PayFullCard(drafts.request(), fullCardSource, subject, fullCardDebt, today()))
      })
    } else if (debtArchiveActive) {
     DebtArchiveScreen(screen, subject, commitmentPlan, snapshot, drafts, busy,
      failure.ifBlank { commitmentError }, ::back, ::open, showHistory = {
       previousPage()
       if (screen != "debtArchiveHistory") open("debtArchiveHistory")
      }, submit = ::submitCommitment)
    } else if (nextPeriodActive) {
     NextPeriodScreen(currentMonth, currentDay, planning, plan, commitmentPlan, snapshot, ::back) { month, debtId ->
      open("f07installment", "$month/$debtId")
     }
    } else if (calculatorActive) {
     val mode = CalculatorMode.entries.firstOrNull { it.name == subject }
     val calculatorItems = remember(currentMonth, snapshot, plan, commitmentPlan) {
      calculatorItems(currentMonth, snapshot, plan, commitmentPlan)
     }
     WealthTheme(screenDark, colorTheme = colorTheme) {
      CompositionLocalProvider(LocalUiSize provides uiSize) {
       CalculatorScreen(currentMonth, mode, calculatorItems, ready && loadedPlan != null, screenDark, ::back,
        { open("calculatorSelection", it.name) }, { calculatorDarkOverride = !screenDark })
      }
     }
    } else if (aboutConfiguration) {
     AboutConfiguration(::back)
    } else Column(
     Modifier.widthIn(max = 800.dp).fillMaxWidth().verticalScroll(scroll).imePadding()
      .padding(horizontal = if (compactWorkspace) 18.dp else if (revisedMenuLayout) 16.dp else 16.dp * uiSize.spacingScale,
       vertical = if (revisedMenuLayout || compactWorkspace) 16.dp else 16.dp * uiSize.spacingScale),
     verticalArrangement = Arrangement.spacedBy(when {
      compactWorkspace -> 10.dp
      compactMenuHome -> 8.dp
      billsOverview -> 12.dp
      else -> 12.dp * uiSize.spacingScale
     }),
    ) {
     val summaryHome = screen.isEmpty() && selected == 0
     val savingsSection = screen == "sectionFinancialSavings"
     val savingsProjects = screen == "sectionFinancialProjects"
     val inlineSectionTitle = savingsHome || conversionHome || screen in setOf(
      "sectionBills", "sectionBillsEdit", "sectionMonthPlan", "sectionAppearance", "sectionColorTheme",
      "sectionCategories", "sectionCategoryOrder", "sectionPreferences",
     )
     if (savingsHome || conversionHome) Row(Modifier.heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(44.dp, 48.dp).clickable(enabled = !busy, role = Role.Button, onClick = ::back)
       .semantics { contentDescription = localized("Volver") }, contentAlignment = Alignment.CenterStart) {
       Icon(androidx.compose.ui.res.painterResource(io.github.kannoncoding.wealthward.R.drawable.ic_calculator_back),
        contentDescription = null, modifier = Modifier.padding(start = 7.dp).size(20.dp), tint = WorkspaceColors.ink)
      }
      val heading = when {
       savingsProjects -> "Proyectos"
       savingsSection -> "Ahorros y Metas"
       screen == "conversionReceipt" -> "Conversión registrada"
       conversionPicker == "source" -> "Cuenta de origen"
       conversionPicker == "destination" -> "Cuenta de destino"
       else -> "Conversión de moneda"
      }
      Text(localized(heading), color = WorkspaceColors.ink, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 25.sp, lineHeight = 30.sp))
     } else if (accountDetail || inlineSectionTitle) Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = ::back, enabled = !busy, modifier = if (billsOverview) Modifier.width(40.dp) else Modifier) {
       Icon(androidx.compose.ui.res.painterResource(io.github.kannoncoding.wealthward.R.drawable.ic_calculator_back),
        contentDescription = localized("Volver"), tint = palette.ink)
      }
      Text(when {
       accountDetail -> localized("Detalle de cuenta")
       screen == "sectionAppearance" -> localized("Apariencia")
       screen == "sectionColorTheme" -> localized("Tema de color")
       screen == "sectionCategoryOrder" -> localized("Reordenar categorías")
       else -> configurationTitle(screen)
      },
       style = if (inlineSectionTitle) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
       fontSize = when {
        billsOverview -> (22 / uiSize.fontScale).sp
        screen == "sectionBillsEdit" -> 18.sp
        else -> androidx.compose.ui.unit.TextUnit.Unspecified
       },
       fontWeight = FontWeight.Bold)
     } else if (screen.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      CompactRecordAction(localized("Volver"), enabled = !busy) { back() }
      if (hasDraftForm) CompactRecordAction(localized("Limpiar datos"), enabled = !busy) { confirmClear = true }
     }
     if (confirmClear) AlertDialog(
      onDismissRequest = { confirmClear = false },
      text = { Text(localized("¿Seguro que desea borrar los datos ingresados en esta pantalla?")) },
      confirmButton = { TextButton(onClick = { drafts.clear(); formRevision++; failure = ""; confirmClear = false }) { Text(localized("Limpiar datos")) } },
      dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(localized("Cancelar")) } },
     )
     if (!summaryHome && !accountDetail && !inlineSectionTitle) Text(when {
      screen in summaryDetailScreens -> summaryDetailTitle(screen)
      accountHistoryTitle != null -> accountHistoryTitle
      screen.startsWith("section") -> configurationTitle(screen)
      screen.isEmpty() -> tabs[selected.coerceAtMost(tabs.lastIndex)]
      screen == "verifyBalances" -> localized("Actualizar saldos")
      screen == "balancesSaved" -> localized("Saldos actualizados")
      screen == "upcoming" -> localized("Próximamente")
      screen == "summaryPaymentReceipt" -> localized(if (paymentIsIncome) "Recepción registrada" else "Pago registrado")
      screen == "accountOrder" -> localized("Orden de cuentas")
      screen == "accountOrderSaved" -> localized("Cuentas")
      screen == "f06pay" -> plan.occurrences.find { it.id == subject }?.let {
       if (it.nature == PlanNature.INCOME) localized("Registrar recepción") else localized("Registrar pago de {0}", it.displayName())
      } ?: localized("Registrar pago")
      screen == "salaryScheduleReceipt" -> localized("Salario programado")
      screen == "purchasePayment" -> localized("Pagar esta compra")
      screen == "purchasePaymentSaved" -> localized("Compra pagada")
      screen in cardPaymentScreens -> localized("Pagar tarjeta")
      screen == "account" && subject.startsWith("movement-origin:card:") -> localized("Agregar tarjeta")
      screen == "f08" -> localized("Pronóstico de cierre")
      screen == "f10Backup" -> localized("Crear respaldo")
      screen == "f10Restore" -> localized("Restaurar desde respaldo")
      screen == "f10Summary" -> localized("Exportar resumen")
      screen == "correctTransfer" -> localized("Corrección auditada")
      screen == "creditPurchaseReceipt" -> localized("Compra registrada")
      screen == "apartMoney" -> localized("Apartar dinero")
      screen == "credit" -> localized("Compra a crédito")
      screen == "transfer" -> localized("Transferir entre cuentas")
      screen == "hold" -> localized("Registrar cargo pendiente")
      screen == "account" && subject == "credit-origin" -> localized("Crear tarjeta")
      screen == "account" && subject == "summary-first-account" -> localized("Nueva cuenta")
      screen == "f06template" -> {
       val template = if (editingBillForMonth) plan.billRevision(subject, formMonth)
        else plan.templates.filter { it.id == subject }.maxByOrNull { it.version }
       template?.name ?: localized("Crear gasto fijo o suscripción")
      }
      screen.startsWith("f06") -> f06Title(screen)
      screen.startsWith("f07") -> f07Title(screen)
      else -> actionTitle(screen)
     }, modifier = if (movementHome) Modifier.padding(vertical = 12.dp)
        else Modifier.padding(horizontal = if (compactMenuHome || savingsProjects) 0.dp else 5.dp, vertical = 6.dp),
      style = when {
       movementHome -> MaterialTheme.typography.headlineSmall.copy(fontSize = 25.sp, lineHeight = 30.sp)
       compactMenuHome || savingsProjects -> MaterialTheme.typography.headlineSmall
       else -> MaterialTheme.typography.headlineLarge
      },
      fontSize = if (compactMenuHome) (22 / uiSize.fontScale).sp else androidx.compose.ui.unit.TextUnit.Unspecified,
      fontWeight = FontWeight.Bold)
     if (!summaryHome && (!ready || busy)) LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = localized("Procesando") })
     if (!summaryHome && screen != "f10Summary" && failure.isNotEmpty()) Text(failure, color = MaterialTheme.colorScheme.error, modifier = Modifier.focusRequester(errorFocus).focusable().semantics { liveRegion = LiveRegionMode.Assertive })
     if (!summaryHome && screen != "f10Summary" && success.isNotEmpty()) Text(success, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
     if (!summaryHome && commitmentError.isNotEmpty() && (screen.startsWith("f07") || savingsSection || savingsProjects || screen == "sectionDebt" || accountDetail || screen == "accountStatements")) {
      Text(commitmentError, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
     }
     if (screen.isNotEmpty() && screen !in summaryDetailScreens && !accountSection && !savingsSection && !savingsProjects && accountHistoryTitle == null) key(formRevision) {
      if (screen == "fx") {
       if (ready) CurrencyConversionContent(snapshot, drafts, busy,
        onCreate = { currency, field -> open("account", "movement-origin:cash:${currency.name}:$field") },
        onSubmit = ::submit)
      } else if (screen == "conversionReceipt") {
       if (conversionReceipt.size == 2) CurrencyConversionReceipt(conversionReceipt[0], conversionReceipt[1], ::back)
      } else if (missingMovement != null) {
       MissingMovementProductContent(missingMovement, drafts, busy, { open("account", missingMovement.route) }, ::back)
      } else if (screen == "sectionPreferences") {
       DetailPreference(simplified, ::back) { choice ->
        preferences.edit().putBoolean("simplified", choice).apply()
        simplified = choice
        backStack = arrayListOf()
        selected = 0
        screen = ""
        accountId = ""
        subject = ""
       }
      } else if (screen == "verifyBalances") {
       verificationDraft.SaveableStateProvider("balanceInputs") {
        VerifyBalances(snapshot, subject, busy, ::back, ::submit, onStepChange = {
         failure = ""
         scope.launch { scroll.scrollTo(0) }
        }, reconcile = { open("reconcile", it) })
       }
      } else if (screen == "balancesSaved") {
       snapshot.accounts.filter { it.id in verifiedAccountIds }.forEach { account ->
        Panel {
         Text(account.name, fontWeight = FontWeight.Bold)
         Text(availableLabel(account))
         VerificationInfo(account, snapshot)
        }
       }
       Action(localized("Listo"), accent = true) { back() }
      } else if (screen == "accountOrder") {
       AccountOrder(snapshot.accounts.filterNot { it.archived }, busy, isDark) { orderedIds ->
        submit(F05Command.ReorderAccounts(newId(), orderedIds))
       }
      } else if (screen == "accountOrderSaved") {
       val firstExpenseAccount = snapshot.accounts.find { it.id == subject && !it.archived && it.kind == "CASH" }
       Panel {
        Text(localized("Orden guardado"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        firstExpenseAccount?.let { Text(localized("{0} es la primera cuenta elegible en {1}.", it.name, it.currency)) }
       }
       AccountOrderPrimaryAction(localized("Ver en Resumen")) {
        selected = 0
        screen = ""
        subject = ""
        accountId = ""
        backStack = arrayListOf()
       }
       if (firstExpenseAccount != null) Action(localized("Ver cuenta sugerida al crear gasto")) { open("expense") }
       Action(localized("Volver a editar el orden")) {
        previousPage()
        open("accountOrder")
       }
      } else if (screen == "creditPurchaseReceipt") {
       val cardId = subject
       val purchase = snapshot.operations.firstOrNull { it.id == creditPurchaseId }
       CreditPurchaseReceiptContent(creditPurchaseReceipt, onNewPurchase = {
        previousPage()
        open("credit", cardId)
       }, onPayPurchase = if (purchase != null && !purchase.voided && purchaseRemainder(purchase).signum() > 0) {
        { open("purchasePayment", purchase.id) }
       } else null)
       Action(localized("Volver a la tarjeta")) { showAccounts(cardId) }
       Action(localized("Volver a Cuentas")) { showAccounts() }
      } else if (screen == "purchasePayment") {
       val purchase = snapshot.operations.firstOrNull { it.id == subject }
       PurchasePaymentReview(purchase, snapshot, drafts, busy, { failure = it }, ::submit,
        createSource = { currency -> open("account", "movement-origin:cash:${currency.name}:source") },
        leavePending = ::back,
       )
      } else if (screen == "purchasePaymentSaved") {
       GoldClasp()
       if (purchasePaymentReceipt.size == 4) {
        val (purchase, origin, amount, remaining) = purchasePaymentReceipt
        PlanFlowRow(purchase, localized("Pagada desde {0} · Deuda restante {1}", origin, remaining), amount)
       }
       Action(localized("Volver a la tarjeta"), accent = true) { showAccounts(subject) }
       Action(localized("Volver a Cuentas")) { showAccounts() }
      } else if (screen == "salaryScheduleReceipt") {
       if (salaryScheduleReceipt.size >= 4) {
        val (date, amount, occurrenceId, account) = salaryScheduleReceipt
        var more by rememberSaveable(occurrenceId) { mutableStateOf(false) }
        GoldClasp()
        PlanFlowRow(localized("Fecha programada"), listOf(localized("{0} previstos", amount), account)
         .filter(String::isNotBlank).joinToString(" · "), date)
        Text(localized("El saldo se acreditará cuando registres la recepción."))
        if (occurrenceId.isNotEmpty()) {
         Action(localized("Registrar recepción"), accent = true) { open("f06pay", occurrenceId) }
         Action(localized("Más opciones")) { more = !more }
         if (more) {
          Action(localized("Cambiar monto previsto")) { open("f06confirm", occurrenceId) }
          Action(localized("Relacionar un movimiento existente")) { open("f06link", occurrenceId) }
         }
        }
       }
       Action(localized("Volver")) { back() }
      } else if (screen == "summaryPaymentReceipt") {
       if (summaryPaymentReceipt.size >= 4) {
        val (name, amount, account, date) = summaryPaymentReceipt
        Panel { Text(localized(if (paymentIsIncome) "Recibiste {0}" else "Pagaste {0}", name), color = palette.green.text, style = MaterialTheme.typography.titleMedium) }
        Panel {
         Text(localized(if (paymentIsIncome) "Monto recibido: {0}" else "Monto pagado: {0}", amount))
         Text(localized(if (paymentIsIncome) "Cuenta de recepción: {0}" else "Cuenta de pago: {0}", account))
         Text(localized(if (paymentIsIncome) "Fecha de recepción: {0}" else "Fecha del pago: {0}", date))
         summaryPaymentReceipt.getOrNull(5)?.takeIf { it.isNotBlank() }?.let {
          Text(localized("Sale de la cuenta: {0}",it))
         }
        }
       }
       Action(localized(if (paymentFromSummary) "Volver al resumen" else "Volver"), accent = true) { back() }
      } else if (screen == "upcoming") {
       MonthlySummary(currentMonth, currentDay, snapshot, plan, commitmentPlan, projection.result, showAllPayments = true, open = ::open)
      } else if (screen == "sectionAppearance") {
       AppearanceSettings(
        current = appearance,
        uiSize = uiSize,
        select = { mode ->
         preferences.edit().putString("mode", mode.name).apply()
         appearance = mode
        },
        selectSize = { size ->
         preferences.edit().putString("ui_size", size.name).apply()
         uiSize = size
        },
        colorTheme = colorTheme,
        openThemes = { open("sectionColorTheme") },
        viewSummary = ::previewThemeInSummary,
       )
       Action("Idioma / Language", menu = true) { open("sectionLanguage") }
      } else if (screen == "sectionColorTheme") {
       ColorThemeSettings(
        current = colorTheme,
        select = { theme ->
         preferences.edit().putString("color_theme", theme.name).apply()
         colorTheme = theme
        },
        viewSummary = ::previewThemeInSummary,
       )
      } else if (screen == "sectionLanguage") {
       LanguageSettings(context)
      } else if (screen == "sectionCategoryOrder") {
       CategoryOrder(snapshot.categories, snapshot.savedCategoryOrder, busy) { ids ->
        submit(F05Command.ReorderCategories(newId(), ids))
       }
      } else if (screen.startsWith("section")) {
       ConfigurationSection(screen, occurrenceMonth, { occurrenceMonth = it }, plan, commitmentPlan, snapshot, ::open,
        back = ::back, resetCategoryOrder = { submit(F05Command.ResetCategoryOrder(newId())) })
      } else if (screen == "f08") {
       ProjectionScreen(planningMonth, projection, projectionSettings, {
        val updated = it
        val submitted = drafts.values.filterKeys { key -> key.startsWith("${drafts.scope}:") }
        scope.launch {
         try {
          container.files.saveProjectionLimits(updated.base, updated.limits.getValue(updated.base))
          projectionDraft = updated
          if (drafts.values.filterKeys { key -> key.startsWith("${drafts.scope}:") } == submitted) drafts.clear()
         } catch (e: CancellationException) {
          throw e
         } catch (_: Exception) {
          failure = localized("No se pudieron guardar los ajustes del pronóstico.")
         }
        }
       }, plan, commitmentPlan, snapshot, ::open, draft = drafts)
      } else if (screen.startsWith("f10")) {
       if (ready) F10Screen(screen, container.files, busy, { busy = it }, { failure = it }, { success = it })
      } else if(screen.startsWith("f06")) F06Form(screen,subject,formMonth,plan,snapshot,drafts,busy,{ failure=it },::submitPlan,{ back() },
       editingBillForMonth = editingBillForMonth)
      else if(screen.startsWith("f07")) {
       val formPlan = futureInstallment?.let { future ->
        commitmentPlan.copy(installments = commitmentPlan.installments.filterNot { it.id == future.id } + future)
       } ?: commitmentPlan
       F07Form(screen,subject,formMonth,formPlan,snapshot,drafts,busy,{ failure=it },::submitCommitment,{ back() },
        createSavingsAccount = { currency -> open("account", "saving-origin:${currency.name}") },
        createDebtAccount = { currency -> open("account", "debt-origin:${currency.name}") },
        editSavingsGoal = ::submit, extraIncomes = plan.savingsIncomeSources, accountDetails = snapshot.accounts)
      }
      else F05Form(screen, subject, snapshot, drafts, busy, onError = { failure = it }, onSubmit = ::submit, onCancel = { back() }, preview = { rows -> repository.previewImport(rows) }, plan = plan, onCreateCard = { open("account", "credit-origin") }, reconciliationPreview = repository::previewReconciliation, onLinkPayment = ::submitPlan)
     } else when {
      screen in summaryDetailScreens -> MonthlySummary(currentMonth, currentDay, snapshot, plan, commitmentPlan,
       projection.result, detail = screen, drafts = drafts, busy = busy,
       submitPlan = ::submitPlan, onError = { failure = it }, back = ::back, open = ::open)
      screen.isEmpty() && selected == 0 -> MonthlySummary(currentMonth,currentDay,snapshot,plan,commitmentPlan,projection.result,ready = ready, open = ::openSummaryRoute)
      movementHome -> {
       val month = YearMonth.parse(currentMonth).minusMonths(if (previousMovementMonth) 1L else 0L)
       val monthKey = month.toString()
       val holds = snapshot.holds.filter { it.visibleInMonth(monthKey) }
       val historyExists = snapshot.operations.isNotEmpty()
       val hasFilter = movementCategory.isNotEmpty() || filter.isNotBlank()
       val movements = snapshot.operations.filter { operation ->
        (operation.bookedDate ?: operation.date).startsWith(monthKey) &&
         operation.inCategory(movementCategory) &&
         (listOf(operation.historyTitle(), operation.date, ledgerDate(operation.date), operation.notes).any { it.contains(filter.trim(), true) } ||
          operation.matchesCategory(filter.trim()))
       }
       MovementActions(moreContent = { MoreMovementOperations(snapshot, ::open) }, open = ::open)
       if (historyExists || snapshot.holds.isNotEmpty()) {
        Text(ledgerMonth(month), style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 22.sp))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
         MovementCategoryFilter(snapshot.categories, movementCategory, Modifier.weight(1f).fillMaxHeight(),
          search = filter, onSearch = { filter = it }) { movementCategory = it }
         val monthAction = if (previousMovementMonth) localized("Ver mes actual") else localized("Ver mes anterior")
         val monthActionFill = when {
          !palette.isClassic -> palette.selection.background
          screenDark -> Color(0xFFEEE3CC)
          else -> Color(0xFF171B1C)
         }
         Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
          .panelShape(monthActionFill, radius = 10)
          .clickable(role = Role.Button) { previousMovementMonth = !previousMovementMonth }
          .padding(horizontal = 13.dp, vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
          Text(monthAction, color = if (palette.isClassic) palette.base else palette.selection.text,
           style = MaterialTheme.typography.labelMedium)
         }
        }
        GoldClasp()
       }
       if (movements.isEmpty() && holds.isEmpty() && ready) {
        MovementEmptyState(historyExists, hasFilter) {
         movementCategory = ""
         filter = ""
        }
       }
       OperationCards(snapshot, movements, ::open, compact = true)
       if (movements.isNotEmpty() && holds.isNotEmpty()) GoldClasp()
       HoldCards(snapshot.copy(holds = holds), ::open)
      }
      accountHistoryTitle != null -> {
       snapshot.accounts.find { it.id == accountId }?.let { account ->
        Text("${account.name} · ${account.currency}", style = MaterialTheme.typography.titleMedium)
        when (screen) {
         "accountBills" -> AccountMonthlyBills(monthlyAccountBills(plan, currentMonth)[account.id].orEmpty(), plan.templates, showTitle = false, open = ::open)
         "accountMovements" -> {
          OutlinedTextField(filter, { filter = it }, label = { Text(localized("Filtrar historial de esta cuenta")) }, modifier = Modifier.fillMaxWidth())
          MovementCategoryFilter(snapshot.categories, accountMovementCategory) { accountMovementCategory = it }
          val history = snapshot.operations.filter { it.accountId == account.id || it.destinationId == account.id }
          val movements = history.filter {
           (it.bookedDate ?: it.date).startsWith(currentMonth) && it.inCategory(accountMovementCategory) &&
            (it.matchesCategory(filter.trim()) || listOf(it.merchant, it.date, ledgerDate(it.date), it.type).any { part -> part.contains(filter.trim(), true) })
          }
          val holds = snapshot.holds.filter { it.accountId == account.id && it.visibleInMonth(currentMonth) }
          if (movements.isEmpty() && holds.isEmpty()) MovementEmptyState(history.isNotEmpty(), accountMovementCategory.isNotEmpty() || filter.isNotBlank()) {
           accountMovementCategory = ""
           filter = ""
          }
          OperationCards(snapshot, movements, ::open)
          HoldCards(snapshot.copy(holds = holds), ::open)
         }
         "accountStatements" -> AccountStatementHistory(snapshot, commitmentPlan, account, ::open)
        }
       }
      }
      accountSection -> {
       val monthlyBills = monthlyAccountBills(plan, currentMonth)
       if (accountDetail) {
        snapshot.accounts.find { it.id == accountId }?.let { account ->
         var confirmDelete by rememberSaveable(account.id) { mutableStateOf(false) }
         val bills = monthlyBills[account.id].orEmpty()
         AccountCard(account, bills, detailed = true)
         if (!account.archived) VerificationInfo(account, snapshot) {
          open(if (account.kind == "CASH") "verifyBalances" else "reconcile", account.id)
         }
         AccountMonthActions { route -> open(route) }
         val pendingCharges = snapshot.holds.filter {
          it.accountId == account.id && it.isOutstanding
         }
         if (pendingCharges.isNotEmpty()) {
          Text(localized("Cargos pendientes"), style = MaterialTheme.typography.titleMedium)
          HoldCards(snapshot.copy(holds = pendingCharges), ::open)
         }
         GoldClasp()
         Text(localized("Más opciones"), style = MaterialTheme.typography.titleLarge)
         AccountActions(buildList {
          add(CompactAction(localized("Editar cuenta"), localized("Editar cuenta")) { open("editAccount", account.id) })
          add(CompactAction(if (account.archived) localized("Restaurar cuenta archivada") else localized("Archivar cuenta"), if (account.archived) localized("Restaurar") else localized("Archivar")) { open("archive", account.id) })
          if (!account.archived) {
           add(CompactAction(localized("Comparar con el banco"), localized("Conciliar")) { open("reconcile", account.id) })
           if (account.expenseMethod != ExpenseMethod.CASH) {
            add(CompactAction(localized("Registrar cargo pendiente"), localized("Registrar cargo pendiente")) { open("hold", account.id) })
           }
           if (account.kind == "LIABILITY") {
            add(CompactAction(localized("Registrar compra en esta tarjeta"), localized("Compra")) { open("credit", account.id) })
            add(CompactAction(localized("Opciones de pago de tarjeta"), localized("Pagar tarjeta")) { open(CARD_PAYMENT_OPTIONS, account.id) })
           }
           else {
            add(CompactAction(localized("Registrar gasto en esta cuenta"), localized("Gasto")) { open("expense", account.id) })
            add(CompactAction(localized("Registrar ingreso en esta cuenta"), localized("Ingreso")) { open("income", account.id) })
            add(CompactAction(localized("Transferir desde esta cuenta"), localized("Transferir")) { open("transfer", account.id) })
            add(CompactAction(localized("Gestionar reserva de esta cuenta"), localized("Reservas")) { open("reserve", account.id) })
           }
          }
          add(CompactAction(localized("Eliminar cuenta"), localized("Eliminar cuenta"),
           enabled = !busy, destructive = true) { confirmDelete = true })
         })
         val linkedExpenses = plan.templates.groupBy { it.id }.values.map { it.maxBy { version -> version.version } }
          .filter { !it.cancelled && it.suggestedAccountId == account.id && it.nature != PlanNature.INCOME }.map { it.name }
         val linkedSavings = snapshot.funds.filter { !it.archived && it.preferredAccountId == account.id }.map { it.name }
         if (confirmDelete) DeleteAccountDialog(account, linkedExpenses, linkedSavings, busy,
          onDismiss = { confirmDelete = false }) {
          confirmDelete = false
          val request = F05Command.ArchiveAccount(newId(), account.id, delete = true)
          submit(request)
         }
         GoldClasp()
         AccountMonthlySavings(account, commitmentPlan, currentMonth)
         GoldClasp()
         Text(localized("Historial de conciliaciones y ajustes"), style = MaterialTheme.typography.titleLarge)
         Text(localized("Última conciliación: ") + (account.lastReconciliation?.let { localized("{0} · {1} · {2}\nDiferencia {3}", it.cutDate, comparisonLabel(it.balanceType), comparisonLabel(it.status), money(it.differenceMinor, account.currency)) } ?: localized("Sin comparar")))
         Action(localized("Conciliaciones y estados de cuenta"), menu = true) { open("accountStatements") }
        }
       } else {
        Action(localized("Crear cuenta"), accent = true) { open("account") }
        if (snapshot.accounts.any { it.canVerifyBalance }) {
         Action(localized("Actualizar saldos"), accentText = true) { open("verifyBalances") }
        }
        Action(localized("Importar cuentas")) { open("import") }
        snapshot.accounts.filterNot { it.deleted }.forEachIndexed { index, account ->
         if (index > 0) GoldClasp()
         AccountCard(account, monthlyBills[account.id].orEmpty()) { rememberPage(); accountId = account.id; filter = ""; success = "" }
         if (!account.archived) VerificationInfo(account, snapshot) {
          open(if (account.canVerifyBalance) "verifyBalances" else "reconcile", account.id)
         }
        }
        Action(localized("Reordenar cuentas"), enabled = snapshot.accounts.count { !it.archived } > 1) { open("accountOrder") }
       }
      }
      savingsSection -> if (ready) {
       Action(localized("Meta Sobrante"), menu = true) { open("summaryTarget") }
       SavingsWorkspace(commitmentPlan, snapshot, ::open)
      }
      savingsProjects -> if (ready) SavingsProjects(commitmentPlan, snapshot, ::open)
      selected == 2 -> {
       FinanceMenu(::open)
      }
      else -> ConfigurationMenu(::open)
     }
     Spacer(Modifier.height(24.dp))
    }
   }
  }
 }
}

@Composable internal fun InfoCard(title: String, detail: String, tint: Int) {
 Panel {
  Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
  Text(detail, style = MaterialTheme.typography.bodyMedium)
 }
}
@Composable internal fun Action(title: String, enabled: Boolean = true, accent: Boolean = false, menu: Boolean = false, accentText: Boolean = false, onClick: () -> Unit) {
 val p = LocalPalette.current
 Row(Modifier.fillMaxWidth().heightIn(min = if (menu) 55.dp else 48.dp)
  .actionSurface(accent = accent, enabled = enabled, radius = 11)
  .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
  verticalAlignment = Alignment.CenterVertically,
  horizontalArrangement = if (menu) Arrangement.SpaceBetween else Arrangement.Center) {
  Text(title, modifier = if (menu) Modifier.weight(1f) else Modifier,
   color = (if (accent) p.selection.text else if (accentText && LocalCardSurface.current != null) p.insetAccent else if (accentText) p.accent else p.ink).copy(alpha = if (enabled) 1f else .5f),
   fontWeight = FontWeight.SemiBold)
  if (menu) Text("›", modifier = Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleLarge)
 }
}
@Composable private fun AccountCard(account: AccountDetail, bills: List<PlannedOccurrence>, detailed: Boolean = false, onClick: (() -> Unit)? = null) {
 val palette = LocalPalette.current
 val cardSurface = if (detailed) Modifier.panelShape(palette.card).padding(16.dp) else Modifier
 val click = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
 Column(Modifier.fillMaxWidth().then(cardSurface).then(click), verticalArrangement = Arrangement.spacedBy(6.dp)) {
  CompositionLocalProvider(LocalContentColor provides if (detailed) palette.cardInk else palette.ink) {
   Text(account.name + if (account.archived) localized(" · Archivada") else "",
    style = if (detailed) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge)
   val detailsSurface = if (detailed) Modifier else Modifier.panelShape().padding(14.dp)
   Column(Modifier.fillMaxWidth().then(detailsSurface), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(account.accountTypeLabel(), style = MaterialTheme.typography.titleMedium)
    val label = when {
     account.kind != "LIABILITY" -> localized("Saldo contabilizado")
     account.balanceMinor >= 0 -> localized("Saldo a favor en tarjeta")
     else -> localized("Deuda")
    }
    val amount = if (account.kind == "LIABILITY" && account.balanceMinor < 0) {
     account.currency.name + " " + debt(account.balanceMinor)
    } else money(account.balanceMinor, account.currency)
    val amountColor = when {
     !detailed -> palette.balanceColor(account.balanceMinor.compareTo(0L))
     account.balanceMinor < 0 -> palette.cardNegative
     account.balanceMinor > 0 -> palette.cardPositive
     else -> palette.cardInk
    }
    Text(androidx.compose.ui.text.buildAnnotatedString {
     append(label)
     append(" ")
     pushStyle(androidx.compose.ui.text.SpanStyle(color = amountColor))
     append(amount)
     pop()
    }, style = MaterialTheme.typography.titleLarge)
    if (account.kind != "LIABILITY") {
     val assigned = pendingOutsideReserves(account, bills)
     val unassigned = BigDecimal.valueOf(account.unassignedMinor, 2) - assigned
     Text(localized("Reservado para Ahorros ") + money(account.reservedMinor, account.currency))
     if (assigned.signum() > 0) Text(localized("Asignado a gastos y apps ") + account.currency + " " + assigned.toPlainString())
     Text(localized("Sin Asignar - Sobrante ") + account.currency + " " + unassigned.toPlainString())
    } else if (detailed) {
     val creditAvailable = BigDecimal.valueOf(account.creditLimitMinor, 2)
      .add(BigDecimal.valueOf(account.balanceMinor, 2))
      .subtract(BigDecimal.valueOf(account.heldMinor, 2))
     Text(localized("Límite {0} · No es dinero propio", money(account.creditLimitMinor, account.currency)))
     Text(localized("Crédito disponible tras retenciones {0} {1}", account.currency, creditAvailable.toPlainString()))
    }
    if (detailed) Text(localized("Retenciones pendientes {0}", money(account.heldMinor, account.currency)))
    if (detailed && account.kind != "LIABILITY") {
     val available = BigDecimal.valueOf(account.balanceMinor, 2).subtract(BigDecimal.valueOf(account.heldMinor, 2))
     Text(localized("Disponible tras retenciones {0} {1}", account.currency, available.toPlainString()))
    }
   }
  }
 }
}
private fun OperationDetail.inCategory(id: String) =
 id.isEmpty() || categoryId(category) == id || splits.any { categoryId(it.category) == id }

private fun OperationDetail.historyTitle() =
 if (id.startsWith("salary-receipt:")) localized("Ingreso de salario") else merchant.ifBlank { operationLabel(this) }

@Composable private fun MovementEmptyState(historyExists: Boolean, hasFilter: Boolean, clearFilter: () -> Unit) {
 val title = when {
  !historyExists -> localized("Todavía no hay movimientos registrados")
  hasFilter -> localized("No hay movimientos con este filtro")
  else -> localized("No hay movimientos registrados en este mes")
 }
 Panel {
  Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
  if (!historyExists) Text(localized("Cuando registres un movimiento, aparecerá en este historial."), style = MaterialTheme.typography.bodySmall)
 }
 if (historyExists && hasFilter) Action(localized("Quitar filtro"), onClick = clearFilter)
}

@Composable private fun MovementCategoryFilter(categories: List<LedgerCategory>, selected: String, modifier: Modifier = Modifier,
 search: String = "", onSearch: ((String) -> Unit)? = null, select: (String) -> Unit) {
 var expanded by remember { mutableStateOf(false) }
 val all = localized("Todas las categorías")
 Box(modifier, propagateMinConstraints = true) {
  val label = categories.firstOrNull { it.id == selected }?.name ?: all
  if (onSearch != null) {
   val p = LocalPalette.current
   val outline = if (!p.isClassic) p.divider else if (p.isDark) Color(0xFF4D463C) else Color(0xFFD8C6B3)
   val fill = if (!p.isClassic) p.panel else if (p.isDark) Color(0xFF262422) else Color(0xFFF8F5EE)
   Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)
    .panelShape(fill, radius = 10)
    .border(1.dp, outline, RoundedCornerShape(10.dp * LocalUiSize.current.spacingScale))
    .clickable(role = Role.Button) { expanded = true }.padding(horizontal = 13.dp, vertical = 6.dp),
    contentAlignment = Alignment.CenterStart) {
    Text(search.ifBlank { label }, style = MaterialTheme.typography.labelMedium)
   }
  } else OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
   shape = MaterialTheme.shapes.extraSmall, colors = outlineActionColors(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
   Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
   Text("⌄", Modifier.clearAndSetSemantics { })
  }
  DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
   if (onSearch != null) OutlinedTextField(search, onSearch,
    label = { Text(localized("Filtrar historial: comercio, fecha o categoría")) },
    modifier = Modifier.width(280.dp).padding(horizontal = 12.dp), singleLine = true)
   DropdownMenuItem(text = { Text(all) }, onClick = { select(""); expanded = false })
   categories.forEach { category ->
    DropdownMenuItem(text = { Text(category.name) }, onClick = { select(category.id); expanded = false })
   }
  }
 }
}

private fun OperationDetail.canManage() = !voided && !id.endsWith(":fee") &&
 type !in setOf("REFUND", "REVERSAL", "ADJUSTMENT", "DEBT_PAYMENT", "DEBT_ADJUSTMENT", "DEBT_REVERSAL")

@Composable private fun MoreMovementOperations(snapshot: F05Snapshot, open: (String, String) -> Unit) {
 val candidates = snapshot.operations.filter { it.canManage() }.sortedByDescending { it.bookedDate ?: it.date }
 if (candidates.isEmpty()) {
  Text(localized("No hay movimientos para editar, anular o reembolsar."))
  return
 }
 var expanded by remember { mutableStateOf(false) }
 var selectedId by rememberSaveable { mutableStateOf("") }
 Box {
  Action(localized("Elegir movimiento para editar, anular o reembolsar")) { expanded = true }
  DropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
   candidates.forEach { item ->
    val account = snapshot.accounts.find { it.id == item.accountId }
    DropdownMenuItem(text = {
     Text(listOf(item.historyTitle(), ledgerDate(item.bookedDate ?: item.date), account?.name.orEmpty(),
      money(item.amountMinor, account?.currency ?: Currency.CRC)).joinToString(" · "))
    }, onClick = { selectedId = item.id; expanded = false })
   }
  }
 }
 candidates.find { it.id == selectedId }?.let { OperationCards(snapshot, listOf(it), open) }
}

@Composable private fun OperationCards(snapshot: F05Snapshot, operations: List<OperationDetail>, open: (String, String) -> Unit, compact: Boolean = false) {
 val categoryNames = snapshot.categories.associate { it.id to it.name }
 fun categoryLabel(value: String) = categoryNames[categoryId(value)] ?: value
 Column(verticalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 5.dp)) {
 operations.asReversed().sortedByDescending { it.bookedDate ?: it.date }.forEachIndexed { index, operation ->
  if (index > 0 && !compact) GoldClasp()
  val account = snapshot.accounts.find { it.id == operation.accountId }
  key(operation.id) {
   var expanded by rememberSaveable { mutableStateOf(false) }
   val currency = account?.currency ?: Currency.CRC
   fun amount(minor: Long) = ledgerAmount(BigDecimal.valueOf(minor, 2), currency)
   val displayedAmount = when (operation.type) {
    "EXPENSE", "CREDIT_PURCHASE" -> if (operation.amountMinor > 0L) -operation.amountMinor else operation.amountMinor
    else -> operation.amountMinor
   }
   val effectiveDate = operation.bookedDate ?: operation.date
   val historyHeader: @Composable (Modifier) -> Unit = { modifier ->
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 0.dp)) {
     Text(operation.historyTitle(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
     Text(ledgerDate(effectiveDate), color = if (compact) LocalPalette.current.muted else LocalPalette.current.ink,
      style = if (compact) MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 16.sp) else MaterialTheme.typography.bodySmall)
    }
    Text(amount(displayedAmount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
     color = LocalPalette.current.balanceColor(displayedAmount.compareTo(0L)))
    }
   }
   if (compact) {
    val p = LocalPalette.current
    val fill = if (!p.isClassic) p.panel else if (p.isDark) Color(0xFF202020) else Color(0xFFF8F2E9)
    val outline = if (!p.isClassic) p.divider else if (p.isDark) Color(0xFF4D463C) else Color(0xFFD8C6B3)
    historyHeader(Modifier.panelShape(fill, radius = 12)
     .border(1.dp, outline, RoundedCornerShape(12.dp * LocalUiSize.current.spacingScale))
     .clickable(role = Role.Button) { expanded = !expanded }.padding(horizontal = 15.dp, vertical = 13.dp))
   }
   if (!compact || expanded) Panel {
   if (!compact) historyHeader(Modifier)
   val detail = listOf(
    account?.name.orEmpty(),
    listOf(categoryLabel(operation.category), operationLabel(operation)).filter { it.isNotBlank() }.distinct().joinToString(" · ") +
     if (operation.voided) localized(" · ANULADO") else "",
    operation.notes,
   ).filter { it.isNotBlank() }.joinToString("\n")
   if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall)
   if (operation.refundedMinor > 0) Text(localized("Reembolsado {0}", amount(operation.refundedMinor)))
   if (effectiveDate != operation.date) Text(localized("Fecha de operación: {0}", ledgerDate(operation.date)))
   operation.destinationId?.let { id -> snapshot.accounts.find { it.id == id }?.let { target ->
    Text(localized("Destino {0} · {1}", target.name, operation.destinationMinor?.let { ledgerAmount(BigDecimal.valueOf(it, 2), target.currency) }.orEmpty()))
   } }
   if (operation.rate != null) Text(localized("Tasa registrada {0} · {1} · {2}", operation.rate, operation.rateSource.orEmpty(), ledgerDate(operation.rateDate ?: operation.date)))
   operation.exchange?.let { exchange ->
    Text(localized("Importe original: {0}", money(exchange.originalMinor,exchange.currency)))
    Text(localized("Tipo de cambio manual · US$ 1 = ₡ {0}",exchange.rateCrcPerUsd))
   }
   if (operation.previouslyDeducted && operation.type != "REVERSAL") Text(localized("Ya descontado de la cuenta"))
   if (operation.type == "CREDIT_PURCHASE" && !operation.previouslyDeducted) {
    val remainder = purchaseRemainder(operation)
    Text(localized("Pagado {0} · Pendiente {1}", amount(operation.settledMinor), ledgerAmount(remainder.max(BigDecimal.ZERO), currency)))
    if (remainder.signum() < 0) Text(localized("Reembolso de compra pagada: {0} a favor en tarjeta; no aumenta dinero propio.", ledgerAmount(remainder.negate(), currency)))
    Text(localized("Origen previsto: ") + (snapshot.accounts.find { it.id == operation.fundingAccountId }?.name ?: localized("Sin confirmar")) + (operation.fundingPurposeId?.let { purpose -> " · " + (snapshot.accounts.flatMap { it.reserves }.find { it.purposeId == purpose }?.name ?: localized("Reserva prevista")) } ?: ""))
   }
   val allocationCurrency = snapshot.accounts.find { it.id == operation.destinationId }?.currency ?: currency
   operation.creditAllocations.forEach { allocation -> Text(localized("Aplicado a {0}: {1} · ", snapshot.operations.find { it.id == allocation.purchaseId }?.merchant ?: localized("Compra"), ledgerAmount(BigDecimal.valueOf(allocation.minor, 2), allocationCurrency)) + if (allocation.purposeId == null) localized("Sin asignar") else localized("Reserva financiada")) }
   operation.splits.forEach { Text("${categoryLabel(it.category)}: ${amount(it.minor)}", style = MaterialTheme.typography.bodySmall) }
   if (operation.canManage()) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
     if (operation.type in listOf("EXPENSE", "INCOME", "CREDIT_PURCHASE")) CompactRecordAction(localized("Editar")) { open("correct", operation.id) }
     if (!operation.fullCardPayment && operation.type in listOf("TRANSFER", "FX_TRANSFER", "CREDIT_PAYMENT", "FX_CREDIT_PAYMENT")) CompactRecordAction(localized("Editar")) { open("correctTransfer", operation.id) }
     CompactRecordAction(localized("Anular")) { open("void", operation.id) }
     if (!operation.previouslyDeducted && operation.type in listOf("EXPENSE", "CREDIT_PURCHASE")) CompactRecordAction(localized("Reembolsar")) { open("refund", operation.id) }
    }
   }
   }
  }
 }
 }
}
internal val HoldDetail.isOutstanding: Boolean
 get() = status == "PENDING" || status == "AUTHORIZED" || status == "ACTIVE"

internal fun HoldDetail.visibleInMonth(month: String) =
 date.startsWith(month) || (isOutstanding && date < month)

@Composable private fun HoldCards(snapshot: F05Snapshot, open: (String, String) -> Unit) {
 snapshot.holds.forEachIndexed { index, hold ->
  if (index > 0) GoldClasp()
  val account = snapshot.accounts.find { it.id == hold.accountId }
  Panel {
   val status = when (hold.status) {
    "PENDING", "AUTHORIZED", "ACTIVE" -> localized("Pendiente")
    "CONFIRMED" -> localized("Confirmada")
    else -> localized("Liberada")
   }
   val amount = ledgerAmount(BigDecimal.valueOf(hold.minor, 2), account?.currency ?: Currency.CRC)
   RecordHeading(localized("Retención · {0}", status), "${hold.merchant}\n${account?.name.orEmpty()} · $amount\n${ledgerDate(hold.date)} · " + when (hold.status) { "PENDING", "AUTHORIZED", "ACTIVE" -> localized("Autorización pendiente, separada del libro"); "CONFIRMED" -> localized("Sustituida por un único cargo contabilizado"); else -> localized("Liberada sin cargo") })
   if (hold.isOutstanding) { Action(localized("Confirmar cargo contabilizado"), onClick = { open("confirmHold", hold.id) }); Action(localized("Liberar retención"), onClick = { open("releaseHold", hold.id) }) }
  }
 }
}
@Composable private fun RecordHeading(title: String, detail: String, amount: String? = null, amountSign: Int = 0) {
 Text(title, color = LocalPalette.current.accent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
 if (amount != null) Text(amount, color = LocalPalette.current.balanceColor(amountSign), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
 Text(detail.trimEnd(), style = MaterialTheme.typography.bodyMedium)
}
internal fun userError(error: Exception): String = localized(
 localized("No se guardó. {0}"),
 error.message?.let { AppLanguage.current.backendMessage(it) } ?: localized("Revisa los datos e inténtalo de nuevo."),
)
internal fun actionTitle(action: String): String = mapOf("deleteCategory" to localized("Eliminar categoría"), "editCategory" to localized("Editar categoría"), "editReconciliation" to localized("Editar conciliación"), "deleteReconciliation" to localized("Eliminar conciliación"), "account" to localized("Crear cuenta"), "editAccount" to localized("Editar cuenta"), "rename" to localized("Editar nombre"), "archive" to localized("Archivar / restaurar"), "expense" to localized("Registrar gasto"), "income" to localized("Registrar ingreso"), "credit" to localized("Compra con crédito"), "payment" to localized("Pago de tarjeta"), "transfer" to localized("Transferencia propia"), "withdraw" to localized("Retiro de efectivo"), "fx" to localized("Conversión real"), "correct" to localized("Corrección auditada"), "void" to localized("Anular con motivo"), "refund" to localized("Reembolso parcial"), "reserve" to localized("Asignar reserva"), "release" to localized("Liberar reserva"), "redistribute" to localized("Redistribuir reserva"), "moveReserve" to localized("Mover reserva y dinero"), "reconcile" to localized("Comparar con el banco"), "resolve" to localized("Ajuste explícito"), "hold" to localized("Retención pendiente"), "confirmHold" to localized("Confirmar cargo"), "releaseHold" to localized("Liberar retención"), "import" to localized("Importación asistida"))[action] ?: action

internal fun comparisonLabel(code: String): String = when (code) {
 "BOOKED" -> localized("Saldo contabilizado")
 "AVAILABLE" -> localized("Disponible")
 "DIFFERENCE" -> localized("Diferencia")
 "ADJUSTED" -> localized("Saldo ajustado")
 "MATCHED" -> localized("Saldo coincidente")
 "INVALIDATED" -> localized("Requiere revisión")
 "PROVISIONAL" -> localized("Provisional")
 else -> code
}
