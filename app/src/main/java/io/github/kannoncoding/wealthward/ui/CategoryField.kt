package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.domain.LedgerCategory
import io.github.kannoncoding.wealthward.domain.categoryKey

@Composable
internal fun Fields.category(
    key: String,
    label: String,
    categories: List<LedgerCategory>,
    default: String = "",
    required: Boolean = false,
    error: String? = null,
) {
    val storageKey = "${draft.scope}:$key"
    var expanded by remember(storageKey) { mutableStateOf(false) }
    var accepted by remember(storageKey) { mutableStateOf<String?>(null) }
    var anchorWidth by remember { mutableIntStateOf(0) }
    val menuOpen = expanded && !busy
    val menuWidth = with(LocalDensity.current) { anchorWidth.toDp() }
    val pickerLabel = localized("Elegir categoría para {0}", label)
    val current = value(key, default)
    val typed = current.trim()
    val exact = typed.takeIf { it.isNotEmpty() }?.let { name ->
        categories.firstOrNull { categoryKey(it.name) == categoryKey(name) }
    }
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    if (!required) {
        LaunchedEffect(storageKey) {
            if (!draft.values.containsKey(storageKey)) draft.values[storageKey] = default
        }
    }
    LaunchedEffect(busy) { if (busy) expanded = false }

    Box(Modifier.fillMaxWidth().onSizeChanged { anchorWidth = it.width }) {
        OutlinedTextField(
            value = current,
            onValueChange = {
                accepted = null
                draft.set(key, it)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .semantics { contentDescription = label },
            enabled = !busy,
            label = { Text(if (required) "$label *" else label) },
            placeholder = if (required) ({ Text(localized("Seleccionar categoría")) }) else null,
            isError = error != null,
            singleLine = true,
            shape = shape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = palette.panel,
                unfocusedContainerColor = palette.panel,
                disabledContainerColor = palette.panel,
                errorContainerColor = palette.panel,
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = if (menuOpen) palette.accent else palette.actionOutline,
            ),
            trailingIcon = {
                IconToggleButton(
                    checked = menuOpen,
                    onCheckedChange = { expanded = it },
                    enabled = !busy,
                    modifier = Modifier.semantics { contentDescription = pickerLabel },
                ) {
                    val color = if (busy) MaterialTheme.colorScheme.onSurface.copy(alpha = .38f) else palette.accent
                    Canvas(Modifier.size(18.dp)) {
                        val sideY = size.height * if (menuOpen) .62f else .38f
                        val tipY = size.height - sideY
                        val tip = Offset(center.x, tipY)
                        val stroke = 1.75.dp.toPx()
                        drawLine(color, Offset(size.width * .24f, sideY), tip, stroke, StrokeCap.Round)
                        drawLine(color, tip, Offset(size.width * .76f, sideY), stroke, StrokeCap.Round)
                    }
                }
            },
        )
        DropdownMenu(
            expanded = menuOpen && anchorWidth > 0,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(menuWidth).heightIn(max = 360.dp),
            shape = shape,
            containerColor = palette.panel,
            tonalElevation = 0.dp,
        ) {
            categories.forEach { category ->
                val isSelected = exact?.id == category.id
                DropdownMenuItem(
                    text = {
                        Text(category.name, color = if (isSelected) palette.green.text else palette.ink)
                    },
                    onClick = {
                        draft.set(key, category.name)
                        expanded = false
                    },
                    modifier = Modifier
                        .background(if (isSelected) palette.green.background else palette.panel)
                        .semantics { selected = isSelected },
                )
            }
            if (categories.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(localized("Todavía no hay categorías")) },
                    enabled = false,
                    onClick = {},
                )
            }
            if (typed.isNotEmpty() && exact == null) {
                DropdownMenuItem(
                    text = { Text(localized("Crear «{0}»", typed)) },
                    onClick = {
                        draft.set(key, typed)
                        accepted = typed
                        expanded = false
                    },
                )
            }
        }
    }
    error?.let { InlineFieldError(it) }
    if (required && categories.isEmpty() && typed.isEmpty()) Text(localized("Todavía no hay categorías"))
    if (required && typed.isNotEmpty() && accepted != typed && (exact == null || exact.name != typed)) {
        CompactRecordAction(
            if (exact == null) localized("Crear «{0}»", typed) else localized("Usar «{0}»", exact.name),
            enabled = !busy,
        ) {
            val selected = exact?.name ?: typed
            draft.set(key, selected)
            accepted = selected
        }
    }
}

@Composable
internal fun CategoryOrder(
    categories: List<LedgerCategory>,
    savedOrder: List<String>,
    busy: Boolean,
    onSave: (List<String>) -> Unit,
) {
    val byId = categories.associateBy { it.id }
    val initial = (savedOrder.filter(byId::containsKey) + byId.keys).distinct()
    var order by rememberSaveable { mutableStateOf(ArrayList(initial)) }
    val visible = (order.filter(byId::containsKey) + byId.keys).distinct()
    val palette = LocalPalette.current

    fun move(id: String, direction: Int): Boolean {
        val current = (order.filter(byId::containsKey) + byId.keys).distinct()
        val index = current.indexOf(id)
        val destination = index + direction
        if (index < 0 || destination !in current.indices) return false
        order = ArrayList(current).apply { add(destination, removeAt(index)) }
        return true
    }

    Text(localized("Arrastrá las categorías para cambiar el orden."),
        color = palette.muted, style = MaterialTheme.typography.bodyMedium)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        visible.forEachIndexed { index, id ->
            key(id) {
                var rowHeight by remember { mutableIntStateOf(0) }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp)
                        .onSizeChanged { rowHeight = it.height }
                        .panelShape(radius = 11)
                        .semantics(mergeDescendants = true) {
                            customActions = buildList {
                                if (!busy && index > 0) add(CustomAccessibilityAction(localized("Subir categoría")) { move(id, -1) })
                                if (!busy && index < visible.lastIndex) add(CustomAccessibilityAction(localized("Bajar categoría")) { move(id, 1) })
                            }
                        }.padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(byId.getValue(id).name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Box(
                        Modifier.size(48.dp).pointerInput(id, busy, rowHeight, byId.keys) {
                            if (busy || rowHeight == 0) return@pointerInput
                            val distance = rowHeight + 12.dp.toPx()
                            var remaining = 0f
                            detectDragGestures(onDragStart = { remaining = 0f }) { change, amount ->
                                change.consume()
                                remaining += amount.y
                                while (remaining >= distance && move(id, 1)) remaining -= distance
                                while (remaining <= -distance && move(id, -1)) remaining += distance
                                remaining = remaining.coerceIn(-distance, distance)
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.size(20.dp)) {
                            for (column in 1..2) for (row in 1..3) {
                                drawCircle(
                                    palette.muted, 1.2.dp.toPx(),
                                    Offset(size.width * (column + 1) / 5f, size.height * row / 4f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    AccountOrderPrimaryAction(localized("Guardar orden"), enabled = !busy && visible.isNotEmpty()) { onSave(visible) }
}
