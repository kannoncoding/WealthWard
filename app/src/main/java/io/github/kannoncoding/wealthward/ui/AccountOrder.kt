package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.kannoncoding.wealthward.R
import io.github.kannoncoding.wealthward.domain.AccountDetail

@Composable
internal fun AccountOrder(
    accounts: List<AccountDetail>,
    busy: Boolean,
    dark: Boolean,
    save: (List<String>) -> Unit,
) {
    val initialOrder = accounts.map { it.id }
    var order by rememberSaveable(initialOrder) { mutableStateOf(ArrayList(initialOrder)) }
    val palette = LocalPalette.current
    val muted = palette.ink.copy(alpha = .72f)
    val byId = accounts.associateBy { it.id }

    fun move(accountId: String, offset: Int): Boolean {
        val index = order.indexOf(accountId)
        val target = index + offset
        if (index < 0 || target !in order.indices) return false
        order = ArrayList(order).apply { add(target, removeAt(index)) }
        return true
    }

    Text(localized("Arrastrá las cuentas para cambiar su prioridad."),
        color = muted, style = MaterialTheme.typography.bodySmall)
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        order.filter { it in byId }.forEachIndexed { index, accountId ->
            key(accountId) {
                val account = byId.getValue(accountId)
                var rowHeight by remember { mutableIntStateOf(0) }
                val moveUp = localized("Subir cuenta")
                val moveDown = localized("Bajar cuenta")
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 66.dp).onSizeChanged { rowHeight = it.height }
                        .panelShape(radius = 12)
                        .semantics(mergeDescendants = true) {
                            customActions = buildList {
                                if (!busy && index > 0) add(CustomAccessibilityAction(moveUp) { move(accountId, -1) })
                                if (!busy && index < order.lastIndex) add(CustomAccessibilityAction(moveDown) { move(accountId, 1) })
                            }
                        }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(width = 32.dp, height = 48.dp).pointerInput(accountId, busy, rowHeight) {
                            if (busy || rowHeight == 0) return@pointerInput
                            val distance = rowHeight + 9.dp.toPx()
                            var remaining = 0f
                            detectDragGestures(onDragStart = { remaining = 0f }) { change, amount ->
                                change.consume()
                                remaining += amount.y
                                if (amount.y > 0) {
                                    while (remaining >= distance / 2 && move(accountId, 1)) remaining -= distance
                                } else {
                                    while (remaining <= -distance / 2 && move(accountId, -1)) remaining += distance
                                }
                                remaining = remaining.coerceIn(-distance, distance)
                            }
                        },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Image(
                            painterResource(if (dark) R.drawable.ic_account_order_drag_dark else R.drawable.ic_account_order_drag_light),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(account.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            when (index) {
                                0 -> localized("1.ª opción predeterminada")
                                1 -> localized("2.ª opción")
                                2 -> localized("3.ª opción")
                                else -> localized("Opción {0}", index + 1)
                            },
                            color = if (index == 0) palette.accent else muted,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
    Text(localized("El mismo orden se utiliza en Finanzas y Resumen."),
        color = muted, style = MaterialTheme.typography.bodySmall)
    AccountOrderPrimaryAction(localized("Guardar orden"), enabled = !busy && order.isNotEmpty()) { save(order) }
}

@Composable
internal fun AccountOrderPrimaryAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(11.dp),
        colors = ButtonDefaults.buttonColors(containerColor = LocalPalette.current.classicColor(Turquoise, LocalPalette.current.accent), contentColor = LocalPalette.current.classicColor(androidx.compose.ui.graphics.Color(0xFF151515), LocalPalette.current.onAccent)),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
    }
}
