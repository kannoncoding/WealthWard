package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kannoncoding.wealthward.R
import io.github.kannoncoding.wealthward.domain.Currency
import java.math.BigDecimal
import java.math.BigInteger
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal enum class CalculatorMode(val label: String, val detail: String, val group: CalculatorGroup? = null) {
    ALL("Calcular todo", "Gastos, deudas y ahorros"),
    EXPENSES("Calcular Gastos y Apps", "Gastos y suscripciones del mes", CalculatorGroup.EXPENSES),
    DEBTS("Calcular Deudas", "Cuotas, saldos de préstamos y tarjetas", CalculatorGroup.DEBTS),
    SAVINGS("Calcular Ahorros", "Reservas y metas de ahorro", CalculatorGroup.SAVINGS),
}

private val calculatorIvory = Color(0xFFFFF5DF)
private val calculatorInk = Color(0xFF151515)
private val calculatorTeal = Color(0xFF007E7D)
private const val calculatorNote = "Consulta únicamente. Tu selección no registra movimientos ni modifica saldos."

private fun BigInteger.calculatorNumber(): String {
    val locale = AppLanguage.current.locale
    val symbols = DecimalFormatSymbols.getInstance(locale).apply {
        if (AppLanguage.current == AppLanguage.SPANISH) groupingSeparator = '.'
    }
    return DecimalFormat("#,##0.00", symbols).format(BigDecimal(this, 2))
}

@Composable
private fun CalculatorText(
    text: String,
    size: Int,
    color: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign = TextAlign.Start,
) {
    Text(text, modifier = modifier, color = color, textAlign = align,
        style = MaterialTheme.typography.bodyMedium.copy(
            fontSize = size.sp, lineHeight = (size + 4).sp, fontWeight = weight,
            letterSpacing = if (weight == FontWeight.Bold && size == 11) .66.sp else 0.sp,
        ))
}

@Composable
private fun calculatorMuted() =
    if (LocalPalette.current.base == calculatorInk) Color(0xFFC8BDA7) else Color(0xFF5F574B)

@Composable
private fun Modifier.calculatorPanel(radius: Int, fill: Color, outline: Color = Color.Transparent): Modifier {
    val shape = RoundedCornerShape(radius.dp * LocalUiSize.current.spacingScale)
    return clip(shape).background(fill).border(1.dp, outline, shape)
}

@Composable
internal fun CalculatorEntry(month: String, onOpen: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalculatorMonth(month)
        CalculatorText(localized("Plan del mes"), 30, p.ink, weight = FontWeight.Bold)
        CalculatorText(localized("Consulta las obligaciones, deudas y ahorros de este período."), 12, calculatorMuted())
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp)
                .calculatorPanel(12, calculatorInk, if (p.base == calculatorInk) p.divider else Color.Transparent)
                .clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(painterResource(R.drawable.ic_calculator_calc), null, tint = calculatorIvory)
            CalculatorText(localized("Calculadora"), 14, calculatorIvory, Modifier.weight(1f), FontWeight.SemiBold)
            Icon(painterResource(R.drawable.ic_calculator_entry_next), null, tint = calculatorIvory)
        }
    }
}

@Composable
private fun CalculatorMonth(month: String) {
    val locale = AppLanguage.current.locale
    val label = YearMonth.parse(month).format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)).uppercase(locale)
    CalculatorText(label, 11, LocalPalette.current.accent, weight = FontWeight.Bold)
}

@Composable
internal fun CalculatorScreen(
    month: String,
    mode: CalculatorMode?,
    items: List<CalculatorItem>,
    ready: Boolean,
    isDark: Boolean,
    onBack: () -> Unit,
    onMode: (CalculatorMode) -> Unit,
    onToggleAppearance: () -> Unit,
) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.base)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            CalculatorIconButton(R.drawable.ic_calculator_back, localized("Volver"), onBack)
            CalculatorText(localized(mode?.label ?: "Calculadora"), 22, p.ink, Modifier.weight(1f), FontWeight.Bold)
            if (mode == CalculatorMode.ALL) CalculatorIconButton(
                if (isDark) R.drawable.ic_calculator_sun else R.drawable.ic_calculator_moon,
                localized(if (isDark) "Ver Claro" else "Ver Oscuro"),
                onToggleAppearance,
            )
        }
        if (mode == null) CalculatorMenu(month, onMode)
        else key(mode, month) {
            CalculatorSelection(mode, items.filter { mode.group == null || it.group == mode.group }, ready)
        }
    }
}

@Composable
private fun CalculatorMenu(month: String, onMode: (CalculatorMode) -> Unit) {
    val p = LocalPalette.current
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CalculatorMonth(month)
                CalculatorText(localized("¿Qué quieres calcular?"), 26, p.ink, weight = FontWeight.Bold)
                CalculatorText(localized("Selecciona los importes que quieres consultar."), 12, calculatorMuted())
                Spacer(Modifier.height(25.dp))
            }
        }
        items(CalculatorMode.entries) { mode ->
            val primary = mode == CalculatorMode.ALL
            val fill = if (primary) calculatorInk else p.panel
            val ink = if (primary) calculatorIvory else p.ink
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp).heightIn(min = 74.dp)
                    .calculatorPanel(16, fill, if (primary && p.base != calculatorInk) Color.Transparent else p.divider)
                    .clickable(role = Role.Button) { onMode(mode) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    CalculatorText(localized(mode.label), 16, ink, weight = FontWeight.Bold)
                    CalculatorText(localized(mode.detail), 12, if (primary) Color(0xFFEEE3CC) else calculatorMuted())
                }
                Icon(painterResource(R.drawable.ic_calculator_next), null, tint = ink)
            }
        }
        item {
            CalculatorText(localized(calculatorNote), 12, calculatorMuted(), Modifier.padding(top = 15.dp))
        }
    }
}

@Composable
private fun CalculatorSelection(mode: CalculatorMode, items: List<CalculatorItem>, ready: Boolean) {
    var checked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var alternate by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val selected = checked.toSet()
    val alternatives = alternate.toSet()
    CalculatorTotals(calculatorTotal(items, selected, alternatives), clear = {
        checked = arrayListOf()
        alternate = arrayListOf()
    })
    val groups = items.groupBy { it.group }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
    ) {
        if (mode == CalculatorMode.ALL) {
            item(key = "all-categories") {
                CalculatorGroupSelection(
                    title = "Todas las categorías",
                    ids = items.map { it.id }.toSet(),
                    selected = selected,
                    ready = ready,
                    update = { checked = ArrayList(it) },
                )
            }
        }
        val visibleGroups = mode.group?.let(::listOf)
            ?: listOf(CalculatorGroup.DEBTS, CalculatorGroup.EXPENSES, CalculatorGroup.SAVINGS)
        visibleGroups.forEachIndexed { index, group ->
            val rows = groups[group].orEmpty()
            item(key = group.name) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (index > 0) CalculatorClasp()
                    CalculatorGroupSelection(group.label, rows.map { it.id }.toSet(), selected, ready) {
                        checked = ArrayList(it)
                    }
                }
            }
            if (rows.isEmpty()) item {
                CalculatorText(localized(if (ready) "Sin importes para este período." else "Cargando importes…"),
                    12, calculatorMuted())
            }
            items(rows, key = { it.id }) { item ->
                CalculatorRow(item, item.id in selected, item.id in alternatives,
                    toggle = { checked = ArrayList(if (it) selected + item.id else selected - item.id) },
                    chooseAlternative = { alternate = ArrayList(if (it) alternatives + item.id else alternatives - item.id) })
            }
        }
        item {
            CalculatorText(localized(calculatorNote), 12, calculatorMuted(), Modifier.padding(top = 6.dp, bottom = 8.dp))
        }
    }
}

@Composable
private fun CalculatorGroupSelection(
    title: String,
    ids: Set<String>,
    selected: Set<String>,
    ready: Boolean,
    update: (Set<String>) -> Unit,
) {
    val p = LocalPalette.current
    val enabled = ready && ids.isNotEmpty()
    val allSelected = ids.isNotEmpty() && selected.containsAll(ids)
    val label = localized(if (allSelected) "Deseleccionar todo" else "Seleccionar todo")
    val heading = localized(title)
    val outline = if (p.base == calculatorInk) Color(0xFF6E675D) else Color(0xFF8B806C)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val actionWidth = minOf(150.dp, maxWidth * (150f / 358f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CalculatorText(heading, 16, p.ink, Modifier.weight(1f), FontWeight.Bold)
            Box(
                Modifier.width(actionWidth).heightIn(min = 44.dp)
                    .calculatorPanel(22, p.panel, outline)
                    .semantics { contentDescription = "$label · $heading" }
                    .clickable(enabled = enabled, role = Role.Button) {
                        update(if (allSelected) selected - ids else selected + ids)
                    }.padding(horizontal = 9.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                CalculatorText(label, 12, p.ink.copy(alpha = if (enabled) 1f else .5f),
                    weight = FontWeight.SemiBold, align = TextAlign.Center)
            }
        }
    }
}

private fun calculatorCardButtonFill(dark: Boolean) =
    if (dark) Color(0xFF514F4F) else Color(0xFFDCCCAF)

private fun calculatorCardButtonOutline(dark: Boolean) =
    if (dark) Color(0xFF746C5D) else Color(0xFF8A7E68)

@Composable
private fun CalculatorTotals(totals: Map<Currency, BigInteger>, clear: () -> Unit) {
    val p = LocalPalette.current
    val dark = p.base == calculatorInk
    val line = Color(0xFFE0CDA6)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 145.dp)
            .calculatorPanel(16, calculatorIvory, Color(0xFFD3BD91)).padding(horizontal = 14.dp).padding(bottom = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 55.dp), verticalAlignment = Alignment.CenterVertically) {
            CalculatorText(localized("TOTAL SELECCIONADO"), 11, calculatorInk, Modifier.weight(1f), FontWeight.Bold)
            Box(
                Modifier.widthIn(min = 138.dp).heightIn(min = 44.dp)
                    .calculatorPanel(13, calculatorCardButtonFill(dark), calculatorCardButtonOutline(dark))
                    .clickable(role = Role.Button, onClick = clear).padding(horizontal = 9.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                CalculatorText(localized("Limpiar selección"), 12, p.ink, weight = FontWeight.SemiBold)
            }
        }
        HorizontalDivider(color = line)
        Row(Modifier.fillMaxWidth().padding(top = 11.dp).height(IntrinsicSize.Min)) {
            listOf(Currency.CRC, Currency.USD).forEachIndexed { index, currency ->
                if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(line))
                Column(Modifier.weight(if (index == 0) 159f else 170f)
                    .heightIn(min = 56.dp).padding(start = if (index == 0) 0.dp else 14.dp)) {
                    CalculatorText(currency.name, 11, calculatorTeal, weight = FontWeight.Bold)
                    CalculatorText(totals.getOrDefault(currency, BigInteger.ZERO).calculatorNumber(), 24, calculatorInk,
                        Modifier.padding(top = 5.dp), FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun CalculatorRow(
    item: CalculatorItem,
    selected: Boolean,
    useAlternative: Boolean,
    toggle: (Boolean) -> Unit,
    chooseAlternative: (Boolean) -> Unit,
) {
    val p = LocalPalette.current
    val dark = p.base == calculatorInk
    val amount = item.amount(useAlternative)
    Column(Modifier.fillMaxWidth().calculatorPanel(14, p.panel, p.divider)) {
        val state = localized(if (selected) "ON" else "OFF")
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .toggleable(value = selected, role = Role.Checkbox, onValueChange = toggle)
                .semantics { stateDescription = state }.padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val tickFill = when {
                selected -> p.accent
                dark -> p.panel
                else -> calculatorIvory
            }
            Box(
                Modifier.size(24.dp).calculatorPanel(7, tickFill,
                    if (selected) p.accent else if (dark) Color(0xFF8C867B) else Color(0xFF8B806C)),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) CalculatorCheck(if (dark) calculatorInk else calculatorIvory)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CalculatorText(item.name, 14, p.ink, weight = FontWeight.SemiBold)
                CalculatorText(localized(item.detail), 11, calculatorMuted())
            }
            CalculatorText("${item.currency.name} ${amount.minor.calculatorNumber()}", 13, p.ink,
                Modifier.widthIn(max = 126.dp), FontWeight.SemiBold, TextAlign.End)
        }
        item.alternative?.let { alternative ->
            Row(
                Modifier.fillMaxWidth().selectableGroup().padding(start = 10.dp, end = 10.dp, bottom = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf(item.primary, alternative).forEachIndexed { index, option ->
                    val active = (index == 1) == useAlternative
                    val fill = if (item.group == CalculatorGroup.DEBTS) calculatorCardButtonFill(dark)
                        else if (!active) p.base
                        else if (dark) Color(0xFF183B36)
                        else Color(0xFFD4E5DD)
                    val outline = when {
                        item.group != CalculatorGroup.DEBTS -> p.divider
                        active -> p.accent
                        else -> calculatorCardButtonOutline(dark)
                    }
                    Column(
                        Modifier.weight(1f).heightIn(min = 44.dp).calculatorPanel(10, fill, outline)
                            .selectable(active, role = Role.RadioButton) { chooseAlternative(index == 1) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        CalculatorText(localized(option.label), 11, p.ink, weight = FontWeight.SemiBold)
                        CalculatorText("${item.currency.name} ${option.minor.calculatorNumber()}", 11, calculatorMuted())
                    }
                }
            }
        }
    }
}

@Composable
private fun CalculatorIconButton(icon: Int, label: String, action: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.size(44.dp).calculatorPanel(12, p.panel, p.divider)
            .clickable(role = Role.Button, onClick = action).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, tint = p.ink) }
}

@Composable
private fun CalculatorClasp() {
    val line = if (LocalPalette.current.base == calculatorInk) Color(0xFF755E38) else Color(0xFFBEA372)
    Row(
        Modifier.fillMaxWidth().height(18.dp),
        horizontalArrangement = Arrangement.spacedBy(5.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f), color = line)
        Icon(painterResource(R.drawable.ic_calculator_gold), null, tint = Color.Unspecified)
        HorizontalDivider(Modifier.weight(1f), color = line)
    }
}

@Composable
private fun CalculatorCheck(color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val path = Path().apply {
            moveTo(size.width * .2f, size.height * .5f)
            lineTo(size.width * .4f, size.height * .7f)
            lineTo(size.width * .8f, size.height * .3f)
        }
        drawPath(path, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
