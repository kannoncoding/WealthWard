package io.github.kannoncoding.wealthward.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kannoncoding.wealthward.data.F06Repository
import io.github.kannoncoding.wealthward.data.NextPeriodPreview
import io.github.kannoncoding.wealthward.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.BigInteger
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.UUID

private val background: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFF101213), LocalPalette.current.base)
private val panel: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFF202627), LocalPalette.current.panel)
private val outline: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFF384345), LocalPalette.current.divider)
private val ink: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFFF7F0E6), LocalPalette.current.ink)
private val muted: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFFBFCAC8), LocalPalette.current.muted)
private val ivory: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFFF5EFE6), LocalPalette.current.panel)
private val charcoal: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFF151515), LocalPalette.current.ink)
private val accent: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFF13B9B7), LocalPalette.current.accent)
private val teal: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFF007D79), LocalPalette.current.accent)

@Composable
internal fun NextPeriodScreen(
    currentMonth: String,
    today: LocalDate,
    planning: F06Repository,
    plan: F06Snapshot,
    commitments: F07Snapshot,
    ledger: F05Snapshot,
    exit: () -> Unit,
    payDebt: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val month = YearMonth.parse(currentMonth)
    val next = month.plusMonths(1)
    val currentName = month.monthLabel()
    val nextName = next.monthLabel()
    val nextLower = nextName.lowercase(AppLanguage.current.locale)
    val fullNext = next.monthLabel(withYear = true)
    var preview by remember(currentMonth) { mutableStateOf<NextPeriodPreview?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var page by rememberSaveable(currentMonth) { mutableStateOf("preview") }
    var itemId by rememberSaveable(currentMonth) { mutableStateOf("") }
    var accountId by rememberSaveable(currentMonth) { mutableStateOf("") }
    var paidName by rememberSaveable(currentMonth) { mutableStateOf("") }
    var paidAmount by rememberSaveable(currentMonth) { mutableLongStateOf(0L) }
    var paidCurrency by rememberSaveable(currentMonth) { mutableStateOf(Currency.CRC.name) }
    var paidDate by rememberSaveable(currentMonth) { mutableStateOf("") }
    LaunchedEffect(currentMonth, plan, commitments, ledger, revision) {
        try {
            preview = planning.previewNextPeriod()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = userError(e)
        }
    }
    fun back() {
        if (busy) return
        page = when (page) {
            "confirm", "receipt" -> "obligations"
            "obligations" -> "preview"
            else -> { exit(); return }
        }
    }
    fun runAction(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                action()
                revision++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = userError(e)
            } finally {
                busy = false
            }
        }
    }
    BackHandler { back() }
    Column(
        Modifier.fillMaxSize().background(background).widthIn(max = 800.dp)
            .verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 21.dp, bottom = 24.dp),
    ) {
        val title = when(page) {
            "obligations", "receipt" -> fullNext
            "confirm" -> localized("Registrar pago anticipado")
            else -> localized("Preparar el próximo mes")
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AdvanceButton("‹", Modifier.width(40.dp), contentDescription = localized("Volver"), enabled = !busy, action = ::back)
            AdvanceText(title, 20, 27, FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            AdvanceText(error, 13, 18, color = LocalPalette.current.classicColor(Color(0xFFF2A6A7), LocalPalette.current.red.text))
        }
        val data = preview
        if (data == null) {
            Spacer(Modifier.height(21.dp))
            AdvanceText(localized("Cargando vista previa…"), 14, 19, color = muted)
            return@Column
        }
        when (page) {
            "obligations" -> {
                Spacer(Modifier.height(23.dp))
                AdvanceText(localized("Período preparado · {0} sigue abierto", currentName), 13, 18, color = muted)
                Spacer(Modifier.height(24.dp))
                data.bills.forEach { bill ->
                    val payment = ledger.operations.firstOrNull { it.id == bill.paymentIds.lastOrNull() }
                    Column(Modifier.fillMaxWidth().advancePanel(15, panel, outline).padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 8.dp)) {
                        AdvanceText("${bill.name} · $nextName", 17, 23, FontWeight.Bold)
                        Spacer(Modifier.height(14.dp))
                        AdvanceText(localized("Vence el {0}", displayDate(bill.dueDate)), 13, 18, color = muted)
                        Spacer(Modifier.height(6.dp))
                        AdvanceText(advanceMoney(bill.paymentPendingMinor.takeIf { it > 0 } ?: bill.paymentTotalMinor, bill.currency),
                            17, 23, FontWeight.SemiBold)
                        Spacer(Modifier.height(10.dp))
                        if (bill.paymentPendingMinor > 0L) {
                            AdvanceButton(localized("Registrar pago anticipado"), Modifier.fillMaxWidth(), primary = true, enabled = !busy) {
                                itemId = bill.id
                                accountId = bill.suggestedAccountId.orEmpty()
                                page = "confirm"
                            }
                        } else {
                            AdvanceText(payment?.let { localized("Pagado el {0}", displayDate(it.date)) } ?: localized("Pagado"),
                                13, 18, color = muted)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Spacer(Modifier.height(18.dp))
                AdvanceText(localized("Ahorros de {0} · {1}", nextLower, advanceSavings(data)), 15, 20, FontWeight.SemiBold)
                Spacer(Modifier.height(15.dp))
                AdvanceText(localized("Cuotas de {0} · {1}", nextLower, advanceTotals(data.installments)), 15, 20, FontWeight.SemiBold)
                data.installments.filter { it.paymentPendingMinor > 0L }.forEach { installment ->
                    Spacer(Modifier.height(12.dp))
                    AdvanceButton(
                        localized("Registrar pago anticipado · {0}", installment.name), Modifier.fillMaxWidth(),
                        primary = true, enabled = !busy,
                    ) { payDebt(installment.nominalMonth, installment.templateId.removePrefix("term-debt:")) }
                }
            }
            "confirm" -> {
                val bill = data.bills.firstOrNull { it.id == itemId }
                if (bill == null || bill.paymentPendingMinor <= 0) {
                    Spacer(Modifier.height(35.dp))
                    AdvanceText(localized("Esta obligación ya no tiene un pago pendiente."), 14, 19, color = muted)
                    return@Column
                }
                val eligible = ledger.accounts.filter { !it.archived && (it.kind == "CASH" || it.kind == "LIABILITY" && it.currency == bill.currency) }
                val account = eligible.firstOrNull { it.id == accountId }
                var showExistingPayment by remember(bill.id, accountId) { mutableStateOf(false) }
                val candidates = remember(ledger, plan, bill, accountId, today) {
                    matchingPayments(ledger, plan, bill, accountId, date = today.toString())
                }
                val suggested = candidates.firstOrNull {
                    likelyPayment(it, bill, today.toString(), bill.paymentPendingMinor)
                }
                val crossCurrency = account != null && account.currency != bill.currency
                var rate by rememberSaveable(bill.id, accountId) { mutableStateOf("") }
                val debit = if (crossCurrency) runCatching {
                    ExpenseExchange(bill.currency, bill.paymentPendingMinor, rate).debitMinor()
                }.getOrNull()?.takeIf { it > 0 } else null
                var accountMenu by remember { mutableStateOf(false) }
                Spacer(Modifier.height(35.dp))
                Column(Modifier.fillMaxWidth().heightIn(min = 227.dp).advancePanel(16, ivory)
                    .padding(start = 15.dp, end = 15.dp, top = 19.dp, bottom = 12.dp)) {
                    AdvanceText("${bill.name} · $nextName", 19, 26, FontWeight.Bold, charcoal)
                    Spacer(Modifier.height(16.dp))
                    AdvanceText(localized("Período de la obligación · {0}", fullNext), 13, 18, color = charcoal)
                    Spacer(Modifier.height(14.dp))
                    AdvanceText(localized("Fecha real del pago · {0}", displayDate(today.toString())), 13, 18, color = charcoal)
                    Spacer(Modifier.height(14.dp))
                    Box {
                        AdvanceText(
                            localized("Cuenta · {0}", account?.name ?: localized("Elegí la cuenta de pago")),
                            13, 18, color = charcoal,
                            modifier = Modifier.clickable(enabled = eligible.isNotEmpty()) { accountMenu = true },
                        )
                        DropdownMenu(expanded = accountMenu, onDismissRequest = { accountMenu = false }) {
                            eligible.forEach { choice ->
                                DropdownMenuItem(text = { Text(choice.name) }, onClick = {
                                    accountId = choice.id
                                    accountMenu = false
                                })
                            }
                        }
                    }
                    Spacer(Modifier.height(21.dp))
                    AdvanceText(advanceMoney(bill.paymentPendingMinor, bill.currency), 23, 31, FontWeight.Bold, charcoal)
                }
                if (crossCurrency) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(value = rate, onValueChange = { rate = it }, singleLine = true,
                        label = { Text(localized("Tipo de cambio manual")) }, prefix = { Text("US$ 1 = ₡ ") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(), enabled = !busy)
                    debit?.let { AdvanceText(localized("Débito en la cuenta · {0}", advanceMoney(it, account!!.currency)), 14, 20) }
                }
                Spacer(Modifier.height(21.dp))
                fun postNewPayment() {
                    val source = account ?: return
                    runAction {
                        planning.payPreparedBill(UUID.randomUUID().toString(), bill.id, source.id, bill.paymentPendingMinor, today, rate.takeIf { crossCurrency })
                        paidName = bill.name
                        paidAmount = bill.paymentPendingMinor
                        paidCurrency = bill.currency.name
                        paidDate = today.toString()
                        page = "receipt"
                    }
                }
                AdvanceButton(localized("Confirmar pago anticipado"), Modifier.fillMaxWidth(), primary = true,
                    enabled = !busy && account != null && (!crossCurrency || debit != null)) {
                    if (suggested == null) postNewPayment() else showExistingPayment = true
                }
                if (showExistingPayment && suggested != null) PaymentChoiceDialog(
                    title = localized("¿Ya registraste este pago?"),
                    suggested = suggested.id to paymentOption(suggested, ledger, bill.currency),
                    alternatives = candidates.filterNot { it.id == suggested.id }
                        .map { it.id to paymentOption(it, ledger, bill.currency) },
                    confirmLabel = localized("Vincular movimiento"),
                    differentLabel = localized("Registrar un pago distinto"),
                    dismiss = { showExistingPayment = false },
                    onSelect = { operationId ->
                        showExistingPayment = false
                        runAction {
                            planning.execute(F06Command.LinkPayment(UUID.randomUUID().toString(), bill.id, operationId))
                            page = "obligations"
                        }
                    },
                    onDifferent = {
                        showExistingPayment = false
                        postNewPayment()
                    },
                )
                Spacer(Modifier.height(10.dp))
                AdvanceButton(localized("Cancelar"), Modifier.fillMaxWidth(), enabled = !busy) { back() }
            }
            "receipt" -> {
                Spacer(Modifier.height(40.dp))
                Column(Modifier.fillMaxWidth().heightIn(min = 174.dp).advancePanel(16, ivory).padding(horizontal = 15.dp, vertical = 21.dp)) {
                    AdvanceText(localized("Pago anticipado registrado"), 17, 23, FontWeight.Bold, teal)
                    Spacer(Modifier.height(17.dp))
                    AdvanceText("$paidName · $nextName", 17, 23, FontWeight.SemiBold, charcoal)
                    Spacer(Modifier.height(12.dp))
                    AdvanceText(localized("{0} · Pagado el {1}", advanceMoney(paidAmount, Currency.valueOf(paidCurrency)), displayDate(paidDate)),
                        13, 18, color = charcoal)
                }
                Spacer(Modifier.height(30.dp))
                AdvanceText(localized("El movimiento usa la fecha real y liquida la obligación de {0}.", nextLower), 14, 19, color = muted)
                Spacer(Modifier.height(44.dp))
                AdvanceButton(localized("Volver a Configuración"), Modifier.fillMaxWidth(), enabled = !busy, action = exit)
            }
            else -> {
                Spacer(Modifier.height(21.dp))
                AdvanceText(localized("Prepará tus obligaciones antes del día 1. {0} sigue abierto.", currentName), 14, 19, color = muted)
                Spacer(Modifier.height(34.dp))
                Row(Modifier.fillMaxWidth().heightIn(min = 87.dp).advancePanel(13, panel, outline).padding(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    MonthColumn(localized("Mes actual"), month.monthLabel(withYear = true), Modifier.weight(146f))
                    AdvanceText("→", 20, 27, FontWeight.SemiBold, accent, Modifier.align(Alignment.CenterVertically).width(34.dp))
                    MonthColumn(localized(if (data.prepared) "Preparado" else "Preparar"), fullNext, Modifier.weight(142f))
                }
                Spacer(Modifier.height(25.dp))
                Column(Modifier.fillMaxWidth().heightIn(min = 211.dp).advancePanel(15, ivory).padding(horizontal = 14.dp, vertical = 16.dp)) {
                    AdvanceText(if (data.prepared) localized("{0} · Preparado", nextName) else localized("Vista previa · {0}", nextName), 16, 22, FontWeight.Bold, charcoal)
                    Spacer(Modifier.height(23.dp))
                    val rows = listOf(
                        localized("Gastos y Apps") to advanceTotals(data.bills),
                        localized("Deudas y Préstamos") to advanceTotals(data.installments),
                        localized("Ahorros") to advanceSavings(data),
                    )
                    rows.forEachIndexed { index, (label, amount) ->
                        if (index > 0) {
                            Spacer(Modifier.height(9.dp))
                            HorizontalDivider(color = LocalPalette.current.classicColor(Color(0xFFD7CDBF), LocalPalette.current.divider))
                            Spacer(Modifier.height(16.dp))
                        }
                        Row(Modifier.fillMaxWidth()) {
                            AdvanceText(label, 13, 18, color = charcoal, modifier = Modifier.weight(1f))
                            AdvanceText(amount, 13, 18, FontWeight.SemiBold, teal, Modifier.widthIn(min = 121.dp, max = 180.dp))
                        }
                    }
                }
                Spacer(Modifier.height(25.dp))
                AdvanceButton(
                    if (data.prepared) localized("Ver obligaciones de {0}", nextLower) else localized("Preparar el próximo mes"),
                    Modifier.fillMaxWidth(), primary = true, enabled = !busy,
                ) {
                    if(data.prepared) page = "obligations"
                    else runAction {
                        planning.execute(F06Command.PrepareNextPeriod("advance-next:${data.month}", data.month))
                        preview = planning.previewNextPeriod()
                    }
                }
                Spacer(Modifier.height(19.dp))
                AdvanceText(
                    if (data.prepared) localized("{0} sigue activo y conserva sus pendientes.", currentName)
                    else localized("La preparación deja intactos los saldos y el historial."),
                    13, 18, color = muted,
                )
            }
        }
    }
}

@Composable
private fun MonthColumn(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        AdvanceText(label, 11, 15, color = muted)
        Spacer(Modifier.height(10.dp))
        AdvanceText(value, 14, 19, FontWeight.SemiBold)
    }
}

@Composable
private fun AdvanceButton(
    label: String,
    modifier: Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    contentDescription: String? = null,
    action: () -> Unit,
) {
    val accessible = if(contentDescription == null) Modifier else Modifier.semantics { this.contentDescription = contentDescription }
    Box(modifier.heightIn(min = 48.dp).advancePanel(12, if (primary) accent else panel)
        .then(accessible).clickable(enabled = enabled, role = Role.Button, onClick = action)
        .padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        AdvanceText(label, 13, 18, FontWeight.SemiBold, (if (primary) LocalPalette.current.classicColor(Color(0xFF151515), LocalPalette.current.onAccent) else ink).copy(alpha = if(enabled) 1f else .55f))
    }
}

private fun Modifier.advancePanel(radius: Int, fill: Color, stroke: Color? = null): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    val surface = clip(shape).background(fill)
    return if (stroke == null) surface else surface.border(1.dp, stroke, shape)
}

@Composable
private fun AdvanceText(
    value: String,
    size: Int,
    height: Int,
    weight: FontWeight = FontWeight.Normal,
    color: Color = ink,
    modifier: Modifier = Modifier,
) {
    Text(value, modifier, color = color, style = MaterialTheme.typography.bodyMedium.copy(
        fontSize = size.sp, lineHeight = height.sp, fontWeight = weight, letterSpacing = 0.sp,
    ))
}

private fun YearMonth.monthLabel(withYear: Boolean = false): String {
    val locale = AppLanguage.current.locale
    return format(DateTimeFormatter.ofPattern(if(withYear) "MMMM yyyy" else "MMMM", locale))
        .replaceFirstChar { it.titlecase(locale) }
}

private fun displayDate(date: String): String = LocalDate.parse(date).format(
    DateTimeFormatter.ofPattern(if(AppLanguage.current == AppLanguage.SPANISH) "dd/MM/yyyy" else "MM/dd/yyyy"),
)

private fun advanceMoney(amount: Long, currency: Currency): String = advanceMoney(BigInteger.valueOf(amount), currency)

private fun advanceMoney(amount: BigInteger, currency: Currency): String {
    val symbols = DecimalFormatSymbols.getInstance(AppLanguage.current.locale).apply {
        if(AppLanguage.current == AppLanguage.SPANISH) groupingSeparator = '.'
    }
    return currency.name + " " + DecimalFormat("#,##0.##", symbols).format(BigDecimal(amount, 2))
}

private fun advanceTotals(rows: List<PlannedOccurrence>): String =
    rows.groupBy { it.currency }.ifEmpty { mapOf(Currency.CRC to emptyList()) }
        .toSortedMap().entries.joinToString(" · ") { (currency, values) ->
            advanceMoney(values.fold(BigInteger.ZERO) { sum, item -> sum + BigInteger.valueOf(item.paymentTotalMinor) }, currency)
        }

private fun advanceSavings(data: NextPeriodPreview): String =
    data.savings.ifEmpty { mapOf(Currency.CRC to 0L) }
        .toSortedMap().entries.joinToString(" · ") { (currency, value) -> advanceMoney(value, currency) }
