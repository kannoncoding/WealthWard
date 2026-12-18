package io.github.kannoncoding.wealthward.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.domain.*
import java.math.BigDecimal

internal fun summaryCurrencyLabel(currency: Currency): String = localized(
    if (currency == Currency.CRC) "Colones · CRC" else "Dólares · USD"
)

@Composable
internal fun SummaryDetailCard(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(15.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(palette.summaryOption)
        .border(1.dp, palette.summaryOutline, shape).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp), content = content)
}

@Composable
internal fun SummaryDetailAction(
    label: String, filled: Boolean = false, enabled: Boolean = true,
    turquoise: Boolean = false, neutral: Boolean = false, onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    val dark = palette.isDark
    val fill = when {
        turquoise || filled && dark -> palette.classicColor(Turquoise, palette.accent)
        filled -> palette.classicColor(Color(0xFF005653), palette.accent)
        neutral -> palette.summaryField
        else -> palette.summaryOption
    }
    val outline = if (neutral) palette.summaryFieldOutline else palette.summaryOutline
    val ink = when {
        turquoise || filled && dark -> palette.classicColor(Color(0xFF151515), palette.onAccent)
        filled -> palette.classicColor(Color(0xFFEEE3CC), palette.onAccent)
        neutral -> palette.ink
        else -> palette.insetAccent
    }
    val border = if (filled || turquoise) Modifier else Modifier.border(1.dp, outline, shape)
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
        .background(if (enabled) fill else palette.panel).then(border)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.CenterStart) {
        Text(label, color = if (enabled) ink else palette.muted, style = MaterialTheme.typography.labelLarge)
    }
}

private val WealthPalette.summaryOption: Color
    get() = classicColor(if (isDark) Color(0xFF242322) else Color(0xFFF8EFDE), panel)
private val WealthPalette.summaryOutline: Color
    get() = classicColor(if (isDark) Color(0xFF786240) else Color(0xFFBEA177), actionOutline)
private val WealthPalette.summaryField: Color
    get() = classicColor(if (isDark) panel else Color(0xFFF6F1E7), base)
private val WealthPalette.summaryFieldOutline: Color
    get() = classicColor(if (isDark) Color(0xFF4E4538) else Color(0xFFDBC7A9), divider)

@Composable
private fun GoalField(
    label: String, option: Boolean = false, enabled: Boolean = true,
    onClick: (() -> Unit)? = null, content: @Composable () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    val click = if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    Column(Modifier.fillMaxWidth().heightIn(min = if (option) 60.dp else 55.dp).clip(shape)
        .background(if (option) palette.summaryOption else palette.summaryField)
        .border(1.dp, if (option) palette.summaryOutline else palette.summaryFieldOutline, shape)
        .then(click).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.Center) {
        Text(label, color = palette.ink.copy(alpha = .82f), style = MaterialTheme.typography.bodyMedium)
        content()
    }
}

@Composable
internal fun GoalInput(
    fields: Fields, key: String, label: String, default: String = "", currency: Currency? = null,
    numeric: Boolean = currency != null,
) {
    val palette = LocalPalette.current
    GoalField(label) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (currency != null) Text(if (currency == Currency.CRC) "₡ " else "US$ ", style = MaterialTheme.typography.titleMedium)
            BasicTextField(fields.value(key, default), { fields.draft.set(key, it) }, Modifier.weight(1f)
                .semantics { contentDescription = label }, enabled = !fields.busy, singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(color = palette.ink), cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text))
        }
    }
}

@Composable
internal fun GoalCurrencyField(fields: Fields, default: Currency, fixed: Boolean = false): Currency {
    var expanded by remember { mutableStateOf(false) }
    val currency = if (fixed) default else Currency.entries.find { it.name == fields.value("currency") } ?: default
    Box {
        GoalField(localized("Moneda"), option = true, enabled = !fields.busy,
            onClick = if (fixed) null else ({ expanded = true })) {
            Text(summaryCurrencyLabel(currency), style = MaterialTheme.typography.titleMedium)
        }
        DropdownMenu(expanded, { expanded = false }) {
            Currency.entries.forEach { choice ->
                DropdownMenuItem(text = { Text(summaryCurrencyLabel(choice)) }, onClick = {
                    fields.draft.set("currency", choice.name)
                    expanded = false
                })
            }
        }
    }
    return currency
}

@Composable
internal fun SavingGoalEditor(
    goal: SavingGoal?, fund: ReserveFund?, fields: Fields, extraIncomes: List<ExtraIncomeVersion>, accounts: List<AccountDetail>,
    onError: (String) -> Unit, create: (F07Command) -> Unit, edit: (F05Command) -> Unit, cancel: () -> Unit,
) {
    var moreOptions by rememberSaveable { mutableStateOf(false) }
    var monthlyPicker by rememberSaveable { mutableStateOf(false) }
    var monthlyDraft by rememberSaveable { mutableStateOf("") }
    val monthlyDefault = goal?.monthlyMinor?.let(::decimal).orEmpty()
    val monthly = fields.value("monthly", monthlyDefault)
    val targetDefault = goal?.targetMinor?.let(::decimal).orEmpty()
    val dateDefault = goal?.targetDate.orEmpty()
    val groupDefault = goal?.group ?: "Ahorro"
    val priorityDefault = (goal?.priority ?: 1).toString()

    GoalInput(fields, "name", localized("Nombre"), goal?.name.orEmpty())
    val currency = GoalCurrencyField(fields, goal?.currency ?: Currency.CRC, fixed = goal != null)
    GoalInput(fields, "target", localized("Monto objetivo"), targetDefault, currency)
    fields.calendar("targetDate", localized("Fecha objetivo · Opcional"), dateDefault, optional = true,
        emptyLabel = localized("Sin fecha"))
    GoalField(localized("Aporte mensual · Opcional"), enabled = !fields.busy, onClick = {
        monthlyDraft = monthly
        monthlyPicker = true
    }) {
        Text(monthly.amountInput().toBigDecimalOrNull()?.let { ledgerAmount(it, currency) } ?: localized("Sin definir"),
            style = MaterialTheme.typography.titleMedium)
    }
    if (monthlyPicker) {
        BackHandler { monthlyPicker = false }
        AlertDialog(onDismissRequest = { monthlyPicker = false }, title = { Text(localized("Aporte mensual")) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(localized("Podés dejar el aporte sin definir o fijar un monto, incluso cero."))
                SummaryDetailAction(localized("Dejar sin definir")) {
                    fields.draft.set("monthly", "")
                    monthlyPicker = false
                }
                SummaryDetailAction(localized("{0} · Cero explícito", ledgerAmount(BigDecimal.ZERO, currency))) {
                    fields.draft.set("monthly", "0")
                    monthlyPicker = false
                }
                fields.input(monthlyDraft, localized("Aporte mensual"), numeric = true) { monthlyDraft = it }
            }
        }, confirmButton = {
            TextButton(onClick = {
                val amount = monthlyDraft.amountInput().toBigDecimalOrNull()
                val valid = amount?.let { runCatching { it.movePointRight(2).longValueExact() }.getOrNull() }?.let { it >= 0 } == true
                if (valid) {
                    fields.draft.set("monthly", monthlyDraft)
                    monthlyPicker = false
                }
            }) { Text(localized("Guardar")) }
        }, dismissButton = { TextButton(onClick = { monthlyPicker = false }) { Text(localized("Cancelar")) } })
    }
    SummaryDetailAction(localized(if (moreOptions) "Ocultar opciones" else "Más opciones"), enabled = !fields.busy) {
        moreOptions = !moreOptions
    }
    val originalLink = goal?.extraIncomeId.orEmpty()
    val eligible = extraIncomes.filter { it.currency == currency && (!it.paused || it.id == originalLink) }
    if (moreOptions) {
        GoalInput(fields, "group", localized("Grupo visual"), groupDefault)
        GoalInput(fields, "priority", localized("Prioridad (1 es la mayor)"), priorityDefault, numeric = true)
        if (eligible.isNotEmpty()) fields.choice("extraIncome", localized("Vincular ingreso extra"),
            listOf("" to localized("Sin vincular")) + eligible.map { it.id to it.name }, originalLink)
    }
    val selectedIncome = eligible.find { it.id == fields.value("extraIncome", originalLink) }
    selectedIncome?.let { income ->
        val receivingAccount = accounts.find { it.id == income.accountId && !it.archived }?.name
            ?: localized("Sin cuenta asignada")
        Text(localized("Ingreso extra vinculado · {0}", income.name))
        Text("$receivingAccount · ${plannedMoney(income.expectedMinor, income.currency)}")
    }
    val eligibleLink = selectedIncome?.id
    SummaryDetailAction(localized(if (goal == null) "Crear meta" else "Guardar cambios"),
        turquoise = true, enabled = !fields.busy) {
        runCatching {
            val name = fields.required("name", localized("nombre"), goal?.name.orEmpty())
            val group = fields.required("group", localized("grupo visual"), groupDefault)
            val target = fields.amount("target", localized("objetivo"), targetDefault)
            val date = fields.optionalDate("targetDate", dateDefault)
            val priority = fields.value("priority", priorityDefault).toIntOrNull()?.takeIf { it > 0 }
            require(priority != null) { localized("Ingresá una prioridad positiva.") }
            val amount = monthly.takeIf { it.isNotBlank() }?.let {
                fields.amount("monthly", localized("aporte mensual"), monthlyDefault, allowZero = true)
            }
            val id = fields.draft.request()
            if (goal == null) create(F07Command.SaveGoal(id, SavingGoal(id, name, group, currency, target, date, priority, amount, eligibleLink)))
            else if (fund != null) edit(F05Command.EditFund(id, fund.id,
                ReserveFundDetails(name, fund.preferredAccountId, group, target, date, priority, amount,
                    fields.value("extraIncome", originalLink).takeIf { it != originalLink }?.let { eligibleLink.orEmpty() })))
        }.onFailure { onError(it.message ?: localized("Revisa los datos.")) }
    }
    SummaryDetailAction(localized("Cancelar"), neutral = true, enabled = !fields.busy, onClick = cancel)
}
