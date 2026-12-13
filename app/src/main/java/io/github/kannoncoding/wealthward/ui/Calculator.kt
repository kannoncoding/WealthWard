package io.github.kannoncoding.wealthward.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
import java.time.LocalDate
import io.github.kannoncoding.wealthward.domain.F05Snapshot
import io.github.kannoncoding.wealthward.domain.OperationDetail
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

internal enum class CalculatorMode(val label: String, val detail: String, val group: CalculatorGroup? = null) {
    ALL("Calcular todo", "Gastos, deudas y ahorros"),
    EXPENSES("Calcular Gastos y Apps", "Gastos y suscripciones del mes", CalculatorGroup.EXPENSES),
    DEBTS("Calcular Deudas", "Cuotas, saldos de préstamos y tarjetas", CalculatorGroup.DEBTS),
    SAVINGS("Calcular Ahorros", "Reservas y metas de ahorro", CalculatorGroup.SAVINGS),
    MOVEMENTS("Calcular movimientos", "Últimos 30 días"),
    OTHER("Calcular «Otros»", "Gastos de una lista personalizada"),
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
private fun calculatorMuted(): Color {
    val p = LocalPalette.current
    return p.classicColor(if (p.isDark) Color(0xFFC8BDA7) else Color(0xFF5F574B), p.muted)
}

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
                .calculatorPanel(12, p.classicColor(calculatorInk, p.accent), if (p.isClassic && p.isDark) p.divider else Color.Transparent)
                .clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(painterResource(R.drawable.ic_calculator_calc), null, tint = p.classicColor(calculatorIvory, p.onAccent))
            CalculatorText(localized("Calculadora"), 14, p.classicColor(calculatorIvory, p.onAccent), Modifier.weight(1f), FontWeight.SemiBold)
            Icon(painterResource(R.drawable.ic_calculator_entry_next), null, tint = p.classicColor(calculatorIvory, p.onAccent))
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
    ledger: F05Snapshot = F05Snapshot(),
) {
    if (mode == CalculatorMode.OTHER) {
        key(month) { OtherCalculatorScreen(isDark, onBack, onToggleAppearance) }
        return
    }
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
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
        else if (mode == CalculatorMode.MOVEMENTS) MovementCalculator(ledger)
        else key(mode, month) {
            CalculatorSelection(mode, items.filter { mode.group == null || it.group == mode.group }, ready, isDark)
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
            val fill = if (primary) p.classicColor(calculatorInk, p.accent) else p.panel
            val ink = if (primary) p.classicColor(calculatorIvory, p.onAccent) else p.ink
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp).heightIn(min = 74.dp)
                    .calculatorPanel(16, fill, if (primary && (!p.isClassic || !p.isDark)) Color.Transparent else p.divider)
                    .clickable(role = Role.Button) { onMode(mode) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    CalculatorText(localized(mode.label), 16, ink, weight = FontWeight.Bold)
                    CalculatorText(localized(mode.detail), 12, if (primary) p.classicColor(Color(0xFFEEE3CC), p.onAccent) else calculatorMuted())
                }
                Icon(painterResource(R.drawable.ic_calculator_next), null, tint = ink)
            }
        }
        item {
            CalculatorText(localized(calculatorNote), 12, calculatorMuted(), Modifier.padding(top = 15.dp))
        }
    }
}

private data class OtherExpenseDraft(val id: Int, val name: String = "", val amount: String = "") {
    val minor get() = otherCalculatorMinor(amount)
    val empty get() = name.isBlank() && amount.isBlank()
}

private val otherExpenseSaver = listSaver<List<OtherExpenseDraft>, Any>(
    save = { rows -> rows.flatMap { listOf(it.id, it.name, it.amount) } },
    restore = { entries ->
        entries.chunked(3).map { OtherExpenseDraft(it[0] as Int, it[1] as String, it[2] as String) }
    },
)

private val otherCalculatorAmount = Regex("[0-9]+(?:[.,][0-9]{1,2})?")

internal fun otherCalculatorMinor(amount: String): BigInteger? {
    val value = amount.trim()
    if (!otherCalculatorAmount.matches(value)) return null
    return BigDecimal(value.replace(',', '.')).movePointRight(2).toBigIntegerExact()
        .takeIf { it.signum() > 0 }
}

private val Currency.calculatorSymbol get() = if (this == Currency.CRC) "₡" else "US$"

private fun Currency.otherCalculatorNumber(amount: BigInteger): String =
    ledgerAmount(BigDecimal(amount, 2), this)

private data class SavedOtherList(
    val id: String, val name: String, val currency: Currency, val expenses: List<OtherExpenseDraft>,
)

private fun readOtherLists(json: String?): List<SavedOtherList> = runCatching {
    val array = JSONArray(json ?: "[]")
    List(array.length()) { index ->
        val entry = array.getJSONObject(index)
        val rows = entry.getJSONArray("expenses")
        SavedOtherList(entry.getString("id"), entry.getString("name"), Currency.valueOf(entry.getString("currency")),
            List(rows.length()) { row ->
                val expense = rows.getJSONObject(row)
                OtherExpenseDraft(row, expense.getString("name"), expense.getString("amount"))
            })
    }.filter { it.name.isNotBlank() && it.expenses.isNotEmpty() && it.expenses.all { row ->
        row.name.isNotBlank() && row.minor != null
    } }
}.getOrDefault(emptyList())

private fun List<SavedOtherList>.asJson(): String = JSONArray(map { entry ->
    JSONObject().put("id", entry.id).put("name", entry.name).put("currency", entry.currency.name)
        .put("expenses", JSONArray(entry.expenses.map { expense ->
            JSONObject().put("name", expense.name).put("amount", expense.amount)
        }))
}).toString()

@Composable
private fun OtherCalculatorScreen(dark: Boolean, onBack: () -> Unit, toggleAppearance: () -> Unit) {
    val p = LocalPalette.current
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("calculator_lists", 0) }
    var saved by remember(preferences) { mutableStateOf(readOtherLists(preferences.getString("lists", null))) }
    var library by rememberSaveable { mutableStateOf(true) }
    var editingId by rememberSaveable { mutableStateOf("") }
    var listName by rememberSaveable { mutableStateOf("") }
    var pendingDelete by rememberSaveable { mutableStateOf("") }
    var draft by rememberSaveable(stateSaver = otherExpenseSaver) {
        mutableStateOf<List<OtherExpenseDraft>>(listOf(OtherExpenseDraft(0)))
    }
    var nextId by rememberSaveable { mutableIntStateOf(1) }
    var currencyName by rememberSaveable { mutableStateOf(Currency.CRC.name) }
    var result by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(arrayListOf<Int>()) }
    val currency = Currency.valueOf(currencyName)
    val entered = draft.filterNot { it.empty }
    val canFinish = entered.isNotEmpty() && entered.all { it.name.isNotBlank() && it.minor != null }
    fun persist(lists: List<SavedOtherList>) {
        preferences.edit().putString("lists", lists.asJson()).apply()
        saved = lists
    }
    fun openList(entry: SavedOtherList?, showResult: Boolean) {
        editingId = entry?.id.orEmpty()
        listName = entry?.name.orEmpty()
        currencyName = (entry?.currency ?: Currency.CRC).name
        draft = entry?.expenses ?: listOf(OtherExpenseDraft(0))
        nextId = (draft.maxOfOrNull { it.id } ?: 0) + 1
        selection = ArrayList(if (showResult) draft.map { it.id } else emptyList())
        result = showResult
        library = false
    }
    val back = {
        when {
            library -> onBack()
            result && editingId.isEmpty() -> result = false
            else -> library = true
        }
    }
    BackHandler(enabled = !library, onBack = back)
    saved.firstOrNull { it.id == pendingDelete }?.let { target ->
        AlertDialog(onDismissRequest = { pendingDelete = "" },
            title = { Text(localized("Eliminar lista")) },
            text = { Text(localized("¿Eliminar la lista «{0}»?", target.name)) },
            confirmButton = { TextButton(onClick = {
                persist(saved.filterNot { it.id == target.id })
                pendingDelete = ""
            }) { Text(localized("Eliminar")) } },
            dismissButton = { TextButton(onClick = { pendingDelete = "" }) { Text(localized("Cancelar")) } },
        )
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            CalculatorIconButton(R.drawable.ic_calculator_back, localized("Volver"), back)
            CalculatorText(localized("Calcular «Otros»"), 22, p.ink, Modifier.weight(1f), FontWeight.Bold)
            CalculatorIconButton(
                if (dark) R.drawable.ic_calculator_sun else R.drawable.ic_calculator_moon,
                localized(if (dark) "Ver Claro" else "Ver Oscuro"),
                toggleAppearance,
            )
        }
        if (library) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    CalculatorText(localized("Listas guardadas"), 18, p.ink, weight = FontWeight.Bold)
                    Spacer(Modifier.height(16.dp))
                    CalculatorAction(localized("Nueva lista"), { openList(null, false) }, primary = true)
                }
                if (saved.isEmpty()) item {
                    CalculatorText(localized("Aún no hay listas guardadas."), 14, p.muted)
                }
                items(saved, key = { it.id }) { entry ->
                    Column(Modifier.fillMaxWidth().calculatorPanel(12, p.panel, p.divider).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { openList(entry, true) }
                            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            CalculatorText(entry.name, 16, p.ink, Modifier.weight(1f), FontWeight.SemiBold)
                            CalculatorText(entry.currency.name, 13, p.muted)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                CalculatorAction(localized("Editar"), { openList(entry, false) })
                            }
                            Box(Modifier.weight(1f)) {
                                CalculatorAction(localized("Eliminar"), { pendingDelete = entry.id })
                            }
                        }
                    }
                }
            }
        } else if (result) {
            OtherCalculatorResult(currency, entered, selection.toSet(), dark, onEdit = { result = false }) { id, checked ->
                selection = ArrayList(if (checked) selection + id else selection - id)
            }
        } else {
            OtherCalculatorForm(
                currency = currency,
                draft = draft,
                canFinish = canFinish,
                listName = listName,
                onName = { listName = it },
                editing = editingId.isNotEmpty(),
                onSave = {
                    focusManager.clearFocus()
                    val entry = SavedOtherList(editingId.ifEmpty(::newId), listName.trim(), currency,
                        entered.mapIndexed { index, expense -> expense.copy(id = index, name = expense.name.trim()) })
                    val exists = saved.any { it.id == entry.id }
                    persist(if (exists) saved.map { if (it.id == entry.id) entry else it } else listOf(entry) + saved)
                    openList(entry, showResult = true)
                },
                onCancel = { library = true },
                onCurrency = { currencyName = it.name },
                onChange = { changed -> draft = draft.map { if (it.id == changed.id) changed else it } },
                onAdd = { draft = draft + OtherExpenseDraft(nextId++) },
                onRemove = { id -> draft = draft.filterNot { it.id == id } },
                onFinish = {
                    focusManager.clearFocus()
                    draft = entered
                    selection = ArrayList(entered.map { it.id })
                    result = true
                },
            )
        }
    }
}

@Composable
private fun OtherCalculatorForm(
    currency: Currency,
    draft: List<OtherExpenseDraft>,
    canFinish: Boolean,
    listName: String,
    onName: (String) -> Unit,
    editing: Boolean,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onCurrency: (Currency) -> Unit,
    onChange: (OtherExpenseDraft) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    onFinish: () -> Unit,
) {
    val p = LocalPalette.current
    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val nameLabel = localized("Nombre de la lista")
                OtherCalculatorField(nameLabel, localized("Lista"), listName, onValueChange = onName)
                CalculatorText(localized("MONEDA DE LA LISTA · {0}", currency.name), 11, p.accent, weight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Currency.entries.forEach { choice ->
                        val selected = currency == choice
                        val label = if (choice == Currency.CRC) "CRC · Colones costarricenses" else "USD · Dólares estadounidenses"
                        Box(
                            Modifier.weight(1f).heightIn(min = 44.dp)
                                .calculatorPanel(12, p.panel, if (selected) p.accent else p.divider)
                                .selectable(selected, role = Role.RadioButton) { onCurrency(choice) }
                                .semantics { contentDescription = localized(label) },
                            contentAlignment = Alignment.Center,
                        ) {
                            CalculatorText(choice.name, 13, if (selected) p.accent else p.ink, weight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        itemsIndexed(draft, key = { _, row -> row.id }) { index, row ->
            val title = localized("Gasto {0}", index + 1)
            val name = localized("Nombre")
            val amount = localized("Monto ({0})", currency.calculatorSymbol)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CalculatorText(title, 14, p.ink, Modifier.weight(1f), FontWeight.SemiBold)
                    if (draft.size > 1) {
                        Box(
                            Modifier.size(44.dp)
                                .clickable(role = Role.Button) { onRemove(row.id) }
                                .semantics { contentDescription = localized("Eliminar gasto {0}", index + 1) },
                            contentAlignment = Alignment.Center,
                        ) {
                            CalculatorText("×", 20, calculatorMuted())
                        }
                    }
                }
                OtherCalculatorField(name, title, row.name, onValueChange = { onChange(row.copy(name = it)) })
                OtherCalculatorField(amount, title, row.amount, numeric = true, onValueChange = { onChange(row.copy(amount = it)) })
                if (row.amount.isNotBlank() && row.minor == null) {
                    CalculatorText(localized("Ingresa un monto mayor a cero con hasta dos decimales."), 12, p.red.text)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CalculatorAction(localized("Agregar otro gasto"), onAdd)
                CalculatorAction(localized("Finalizar lista"), onFinish, primary = true, enabled = canFinish)
                CalculatorAction(localized(if (editing) "Guardar cambios" else "Guardar lista"), onSave,
                    enabled = canFinish && listName.isNotBlank())
                CalculatorAction(localized("Cancelar"), onCancel)
            }
        }
    }
}

@Composable
private fun OtherCalculatorField(
    label: String,
    rowLabel: String,
    value: String,
    numeric: Boolean = false,
    onValueChange: (String) -> Unit,
) {
    val p = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)
            .calculatorPanel(12, p.panel, p.divider)
            .semantics { contentDescription = "$rowLabel · $label" },
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = p.ink),
        singleLine = true,
        cursorBrush = SolidColor(p.accent),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
            imeAction = ImeAction.Next,
        ),
        decorationBox = { input ->
            Column(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                CalculatorText(label, 11, calculatorMuted())
                input()
            }
        },
    )
}

@Composable
private fun OtherCalculatorResult(
    currency: Currency,
    rows: List<OtherExpenseDraft>,
    selection: Set<Int>,
    dark: Boolean,
    onEdit: () -> Unit,
    onSelect: (Int, Boolean) -> Unit,
) {
    val p = LocalPalette.current
    val selected = rows.filter { it.id in selection }.map { it.name.trim() to requireNotNull(it.minor) }
    val total = selected.fold(BigInteger.ZERO) { sum, (_, amount) -> sum + amount }
    val download = rememberCalculatorImageDownload(currency, selected, dark)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Column(
            Modifier.fillMaxWidth().calculatorPanel(16, p.classicColor(calculatorIvory, p.panel), p.classicColor(Color(0xFFD3BD91), p.ornament)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CalculatorText(localized("Total seleccionado"), 16, p.classicColor(calculatorInk, p.ink), weight = FontWeight.Bold)
            HorizontalDivider(color = p.classicColor(Color(0xFFE0CDA6), p.divider))
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f)) {
                    CalculatorText(localized(if (currency == Currency.CRC) "CRC · Colones" else "USD · Dólares"),
                        11, p.classicColor(calculatorTeal, p.accent), weight = FontWeight.Bold)
                    CalculatorText(currency.otherCalculatorNumber(total), 32, p.classicColor(calculatorInk, p.ink), weight = FontWeight.Bold)
                }
                CalculatorText(localized("{0} de {1} incluidos", selected.size, rows.size), 12, p.classicColor(Color(0xFF5F574B), p.muted))
            }
        }
        LazyColumn(
            Modifier.weight(1f, fill = false).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CalculatorText(localized("Gastos de la lista"), 16, p.ink, weight = FontWeight.Bold)
                    CalculatorText(localized("Marca los gastos que quieres incluir en el total."), 12, calculatorMuted())
                }
            }
            items(rows, key = { it.id }) { row ->
                val checked = row.id in selection
                val fill = when {
                    !checked -> p.panel
                    dark -> p.green.background
                    else -> p.classicColor(Color(0xFFD2E3DC), p.green.background)
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp)
                        .calculatorPanel(14, fill, if (checked) p.accent else p.divider)
                        .toggleable(checked, role = Role.Checkbox) { onSelect(row.id, it) }
                        .padding(horizontal = 13.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(24.dp).calculatorPanel(7, if (checked) p.accent else p.panel,
                            if (checked) p.accent else p.actionOutline),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (checked) CalculatorCheck(p.classicColor(if (p.isDark) calculatorInk else calculatorIvory, p.onAccent))
                    }
                    CalculatorText(row.name.trim(), 14, p.ink, Modifier.weight(1f), FontWeight.SemiBold)
                    CalculatorText(currency.otherCalculatorNumber(requireNotNull(row.minor)), 13, p.ink,
                        Modifier.widthIn(max = 126.dp), FontWeight.SemiBold, TextAlign.End)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CalculatorAction(localized("Descargar imagen del cálculo"), download, primary = true,
                enabled = selected.isNotEmpty())
            CalculatorAction(localized("Editar gastos"), onEdit)
        }
    }
}

@Composable
private fun CalculatorAction(label: String, action: () -> Unit, primary: Boolean = false, enabled: Boolean = true) {
    val p = LocalPalette.current
    val fill = if (primary && enabled) p.accent else p.panel
    val ink = if (primary && enabled) {
        p.classicColor(if (p.isDark) calculatorInk else calculatorIvory, p.onAccent)
    } else p.ink
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).calculatorPanel(12, fill, if (primary && enabled) fill else p.divider)
            .clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CalculatorText(label, 14, ink.copy(alpha = if (enabled) 1f else .55f), weight = FontWeight.SemiBold, align = TextAlign.Center)
    }
}

@Composable
private fun ColumnScope.CalculatorSelection(mode: CalculatorMode, items: List<CalculatorItem>, ready: Boolean, dark: Boolean) {
    var checked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var alternate by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var full by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val selected = checked.toSet()
    val alternatives = alternate.toSet()
    val fullRows = full.toSet()
    val totals = calculatorTotal(items, selected, alternatives, fullRows)
    val visibleGroups = mode.group?.let(::listOf)
        ?: listOf(CalculatorGroup.DEBTS, CalculatorGroup.EXPENSES, CalculatorGroup.SAVINGS)
    val groups = items.groupBy { it.group }
    val selectedRows = if (ready) visibleGroups.flatMap { groups[it].orEmpty() }
        .filter { it.id in selected }.distinctBy { it.id } else emptyList()
    val download = rememberCalculatorImageDownload(mode, selectedRows, alternatives, totals, dark, fullRows)
    CalculatorTotals(totals, clear = {
        checked = arrayListOf()
        alternate = arrayListOf()
        full = arrayListOf()
    })
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp),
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
                CalculatorRow(item, item.id in selected, item.id in alternatives, item.id in fullRows,
                    toggle = { checked = ArrayList(if (it) selected + item.id else selected - item.id) },
                    chooseAlternative = { alternate = ArrayList(if (it) alternatives + item.id else alternatives - item.id) },
                    chooseFull = { full = ArrayList(if (it) fullRows + item.id else fullRows - item.id) })
            }
        }
        item {
            CalculatorText(localized(calculatorNote), 12, calculatorMuted(), Modifier.padding(top = 6.dp, bottom = 8.dp))
        }
    }
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        CalculatorAction(localized("Descargar imagen del cálculo"), download, primary = true,
            enabled = selectedRows.isNotEmpty())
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
    val outline = p.classicColor(if (p.isDark) Color(0xFF6E675D) else Color(0xFF8B806C), p.actionOutline)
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

private fun WealthPalette.calculatorCardButtonOutline() =
    classicColor(if (isDark) Color(0xFF746C5D) else Color(0xFF8A7E68), actionOutline)

@Composable
private fun CalculatorTotals(totals: Map<Currency, BigInteger>, clear: () -> Unit) {
    val p = LocalPalette.current
    val line = p.classicColor(Color(0xFFE0CDA6), p.divider)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 145.dp)
            .calculatorPanel(16, p.classicColor(calculatorIvory, p.panel), p.classicColor(Color(0xFFD3BD91), p.ornament)).padding(horizontal = 14.dp).padding(bottom = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 55.dp), verticalAlignment = Alignment.CenterVertically) {
            CalculatorText(localized("TOTAL SELECCIONADO"), 11, p.classicColor(calculatorInk, p.ink), Modifier.weight(1f), FontWeight.Bold)
            Box(
                Modifier.widthIn(min = 138.dp).heightIn(min = 44.dp)
                    .calculatorPanel(13, p.insetButtonFill, p.calculatorCardButtonOutline())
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
                    CalculatorText(currency.name, 11, p.classicColor(calculatorTeal, p.accent), weight = FontWeight.Bold)
                    CalculatorText(totals.getOrDefault(currency, BigInteger.ZERO).calculatorNumber(), 24, p.classicColor(calculatorInk, p.ink),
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
    useFull: Boolean,
    toggle: (Boolean) -> Unit,
    chooseAlternative: (Boolean) -> Unit,
    chooseFull: (Boolean) -> Unit,
) {
    val p = LocalPalette.current
    val dark = p.isDark
    val amount = item.amount(useAlternative, useFull)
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
                else -> p.classicColor(calculatorIvory, p.panel)
            }
            Box(
                Modifier.size(24.dp).calculatorPanel(7, tickFill,
                    if (selected) p.accent else p.classicColor(if (dark) Color(0xFF8C867B) else Color(0xFF8B806C), p.actionOutline)),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) CalculatorCheck(p.classicColor(if (p.isDark) calculatorInk else calculatorIvory, p.onAccent))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CalculatorText(item.name, 14, p.ink, weight = FontWeight.SemiBold)
                CalculatorText(localized(item.detail), 11, calculatorMuted())
            }
            CalculatorText("${item.currency.name} ${amount.minor.calculatorNumber()}", 13, p.ink,
                Modifier.widthIn(max = 126.dp), FontWeight.SemiBold, TextAlign.End)
        }
        if (item.alternative != null) {
            Row(
                Modifier.fillMaxWidth().selectableGroup().padding(start = 10.dp, end = 10.dp, bottom = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf(item.amount(false, useFull), item.amount(true, useFull)).forEachIndexed { index, option ->
                    val active = (index == 1) == useAlternative
                    val fill = if (item.group == CalculatorGroup.DEBTS) p.insetButtonFill
                        else if (!active) p.base
                        else p.green.background
                    val outline = when {
                        item.group != CalculatorGroup.DEBTS -> p.divider
                        active -> p.accent
                        else -> p.calculatorCardButtonOutline()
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
        if (item.shared) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp).heightIn(min = 44.dp)
                    .calculatorPanel(10, p.insetButtonFill, p.calculatorCardButtonOutline())
                    .toggleable(value = useFull, role = Role.Checkbox, onValueChange = chooseFull)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(21.dp).calculatorPanel(5, if (useFull) p.accent else p.panel,
                        if (useFull) p.accent else p.calculatorCardButtonOutline()),
                    contentAlignment = Alignment.Center,
                ) {
                    if (useFull) CalculatorCheck(p.onAccent)
                }
                CalculatorText(localized("Calcular el 100 %"), 12, p.ink, Modifier.weight(1f), FontWeight.SemiBold)
                CalculatorText(localized(if (useFull) "Importe total" else "Mi aporte"), 11, calculatorMuted())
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
    val p = LocalPalette.current
    val line = p.classicColor(if (p.isDark) Color(0xFF755E38) else Color(0xFFBEA372), p.ornament)
    Row(
        Modifier.fillMaxWidth().height(18.dp),
        horizontalArrangement = Arrangement.spacedBy(5.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f), color = line)
        Icon(painterResource(R.drawable.ic_calculator_gold), null, tint = p.classicColor(Color.Unspecified, p.ornament))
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

internal data class MovementLine(val operation: OperationDetail, val currency: Currency, val minor: BigInteger) {
    val day get() = operation.bookedDate ?: operation.date
}

internal fun recentMovements(ledger: F05Snapshot, end: LocalDate): List<MovementLine> {
    val period = end.minusDays(29).toString()..end.toString()
    val accounts = ledger.accounts.associateBy { it.id }
    return ledger.operations.asReversed().mapNotNull { op ->
        if (op.voided || (op.bookedDate ?: op.date) !in period) return@mapNotNull null
        val currency = accounts[op.accountId]?.currency ?: return@mapNotNull null
        val amount = op.amountMinor.toBigInteger()
        val signed = when (op.type) {
            "EXPENSE", "CREDIT_PURCHASE", "DEBT_PAYMENT" -> -amount.abs()
            "INCOME", "REFUND", "ADJUSTMENT" -> amount
            // Internal transfers and card settlements move existing funds. Fees have their own expense.
            else -> return@mapNotNull null
        }
        MovementLine(op, currency, signed)
    }.sortedByDescending { it.day }
}

internal data class MovementTotals(val incoming: BigInteger, val outgoing: BigInteger) {
    val net get() = incoming - outgoing
}

internal fun movementTotals(lines: List<MovementLine>, selected: Set<String>, currency: Currency): MovementTotals {
    val amounts = lines.filter { it.currency == currency && it.operation.id in selected }.map { it.minor }
    return MovementTotals(amounts.filter { it.signum() > 0 }.sumOf { it },
        -amounts.filter { it.signum() < 0 }.sumOf { it })
}

@Composable
private fun MovementCalculator(ledger: F05Snapshot) {
    val end = LocalDate.parse(today())
    val lines = remember(ledger, end) { recentMovements(ledger, end) }
    val accounts = remember(ledger) { ledger.accounts.associateBy { it.id } }
    var selected by remember(end) { mutableStateOf(emptySet<String>()) }
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalculatorText(ledgerDate(end.minusDays(29)) + " – " + ledgerDate(end), 14, palette.ink)
        Column(Modifier.fillMaxWidth().calculatorPanel(14, palette.card).padding(12.dp)) {
            for (currency in Currency.entries) {
                val totals = movementTotals(lines, selected, currency)
                if (currency == Currency.USD) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = palette.cardInk.copy(alpha = .3f))
                for ((label, amount) in listOf("Entradas" to totals.incoming, "Salidas" to totals.outgoing, "Neto" to totals.net)) {
                    Row(Modifier.fillMaxWidth()) {
                        CalculatorText(localized(label), 14, palette.cardInk, Modifier.weight(1f))
                        CalculatorText(ledgerAmount(BigDecimal(amount, 2), currency, true), 15, palette.cardInk,
                            weight = if (label == "Neto") FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                CalculatorAction(localized("Seleccionar todo"), { selected = lines.map { it.operation.id }.toSet() }, enabled = lines.isNotEmpty())
            }
            Box(Modifier.weight(1f)) {
                CalculatorAction(localized("Limpiar selección"), { selected = emptySet() }, enabled = selected.isNotEmpty())
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                CalculatorText(localized(if (lines.isEmpty()) "Sin movimientos en los últimos 30 días"
                    else "Las transferencias propias y los pagos de tarjeta no afectan el neto."), 13, calculatorMuted())
            }
            items(lines, key = { it.operation.id }) { line ->
                val op = line.operation
                val checked = op.id in selected
                Row(Modifier.fillMaxWidth().calculatorPanel(12, palette.panel, if (checked) palette.accent else palette.divider)
                    .toggleable(checked, role = Role.Checkbox) { selected = if (it) selected + op.id else selected - op.id }
                    .padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.material3.Checkbox(checked, onCheckedChange = null)
                    Column(Modifier.weight(1f)) {
                        CalculatorText(op.merchant.ifBlank { op.typeLabel(accounts[op.destinationId]) }, 15, palette.ink)
                        CalculatorText(ledgerDate(line.day) + " · " + accounts.getValue(op.accountId).name, 12, calculatorMuted())
                    }
                    CalculatorText(ledgerAmount(BigDecimal(line.minor, 2), line.currency, true), 14,
                        palette.balanceColor(line.minor.signum()), weight = FontWeight.SemiBold)
                }
            }
        }
    }
}
