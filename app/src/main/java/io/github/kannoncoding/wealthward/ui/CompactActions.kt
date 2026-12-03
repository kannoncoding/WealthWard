package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import io.github.kannoncoding.wealthward.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal data class CompactAction(val label: String, val shortLabel: String, val enabled: Boolean = true, val onClick: () -> Unit)

internal fun recordAction(title: String, subject: String, enabled: Boolean = true, onClick: () -> Unit): CompactAction =
    CompactAction("$title · $subject", title, enabled, onClick)

@Composable
internal fun MovementActions(open: (String, String) -> Unit) {
    CompactActionGrid(listOf(
        CompactAction(localized("Registrar gasto"), localized("Gasto")) { open("expense", "") },
        CompactAction(localized("Registrar ingreso"), localized("Registrar\ningreso")) { open("income", "") },
        CompactAction(localized("Compra con tarjeta de crédito"), localized("Compra\na crédito")) { open("credit", "") },
        CompactAction(localized("Pagar tarjeta de crédito"), localized("Pagar\ntarjeta")) { open(CARD_PAYMENT_OPTIONS, "") },
        CompactAction(localized("Transferencia entre cuentas"), localized("Transferencia\nentre cuentas")) { open("transfer", "") },
        CompactAction(localized("Retirar efectivo"), localized("Retirar\nefectivo")) { open("withdraw", "") },
        CompactAction(localized("Conversión CRC / USD"), localized("Cambio\nCRC / USD")) { open("fx", "") },
        CompactAction(localized("Autorizar retención pendiente"), localized("Autorizar\nretención")) { open("hold", "") },
    ))
}

@Composable
internal fun AccountActions(actions: List<CompactAction>) {
    ActionGridRows(actions, 2, 6.dp * LocalUiSize.current.spacingScale, LocalPalette.current.ink, Int.MAX_VALUE)
}

@Composable
internal fun AccountMonthActions(open: (String) -> Unit) {
    val palette = LocalPalette.current
    val spacing = LocalUiSize.current.spacingScale
    val outline = if (palette.base == Color(0xFF151515)) Color(0xFF8C867B) else Color(0xFF898175)
    val shape = RoundedCornerShape(12.dp * spacing)
    val actions = listOf(
        Triple(localized("Gastos y apps del mes"), R.drawable.ic_account_month_receipt, "accountBills"),
        Triple(localized("Movimientos del mes"), R.drawable.ic_account_month_arrows, "accountMovements"),
    )
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp * spacing)) {
        actions.forEach { (label, icon, route) ->
            Row(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                    .panelShape(palette.panel, radius = 12)
                    .border(1.dp, outline, shape)
                    .clickable(role = Role.Button) { open(route) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp), tint = palette.ink)
                Text(label, color = palette.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun CompactActionGrid(actions: List<CompactAction>) {
    val palette = LocalPalette.current
    val spacing = LocalUiSize.current.spacingScale
    val gap = 6.dp * spacing
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium
    val labelWidth = actions.maxOfOrNull { action ->
        textMeasurer.measure(action.shortLabel, style = labelStyle, softWrap = false).size.width
    } ?: 0
    val readableCell = (with(density) { labelWidth.toDp() } + 8.dp).coerceAtLeast(48.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= readableCell * 4 + gap * 3 -> 4
            maxWidth >= readableCell * 2 + gap -> 2
            else -> 1
        }
        ActionGridRows(actions, columns, gap, palette.ink, if (columns == 1) Int.MAX_VALUE else 2)
    }
}

@Composable
internal fun RecordActionGrid(actions: List<CompactAction>) {
    if (actions.isEmpty()) return
    val palette = LocalPalette.current
    val color = if (LocalCardSurface.current != null) palette.insetAccent else palette.accent
    ActionGridRows(actions, 2, 6.dp * LocalUiSize.current.spacingScale, color, Int.MAX_VALUE)
}

@Composable
private fun ActionGridRows(
    actions: List<CompactAction>,
    columns: Int,
    gap: androidx.compose.ui.unit.Dp,
    textColor: androidx.compose.ui.graphics.Color,
    maxLines: Int,
) {
    val spacing = LocalUiSize.current.spacingScale
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        actions.chunked(columns).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                row.forEach { action ->
                    Box(
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                            .actionSurface()
                            .clickable(enabled = action.enabled, role = Role.Button, onClick = action.onClick)
                            .semantics { contentDescription = action.label }
                            .padding(horizontal = 4.dp, vertical = 6.dp * spacing),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            action.shortLabel,
                            modifier = Modifier.clearAndSetSemantics { },
                            color = if (action.enabled) textColor else textColor.copy(alpha = 0.45f),
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                            maxLines = maxLines,
                        )
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun RecordCard(
    title: String,
    detail: String,
    actions: List<CompactAction>,
    centeredTitle: Boolean = false,
    content: @Composable () -> Unit = {},
) {
    Panel {
        Text(
            title,
            modifier = Modifier.fillMaxWidth(),
            textAlign = if (centeredTitle) TextAlign.Center else TextAlign.Start,
            style = if (centeredTitle) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(detail, style = MaterialTheme.typography.bodyMedium)
        RecordActionGrid(actions)
        content()
    }
}

@Composable
internal fun outlineActionColors(): ButtonColors {
    val palette = LocalPalette.current
    val fill = if (LocalCardSurface.current == null) palette.panel else palette.insetButtonFill
    return ButtonDefaults.outlinedButtonColors(
        containerColor = fill,
        contentColor = palette.ink,
        disabledContainerColor = fill,
        disabledContentColor = palette.ink.copy(alpha = .45f),
    )
}

@Composable
internal fun CompactRecordAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val spacing = LocalUiSize.current.spacingScale
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        shape = RoundedCornerShape(9.dp * spacing),
        colors = outlineActionColors(),
        border = BorderStroke(1.dp, palette.actionOutline.copy(alpha = if (enabled) 1f else 0.45f)),
        contentPadding = PaddingValues(horizontal = 10.dp * spacing, vertical = 4.dp * spacing),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
