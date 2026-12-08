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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal data class CompactAction(
    val label: String,
    val shortLabel: String,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

internal fun recordAction(title: String, subject: String, enabled: Boolean = true, onClick: () -> Unit): CompactAction =
    CompactAction("$title · $subject", title, enabled, onClick = onClick)

@Composable
internal fun MovementActions(open: (String, String) -> Unit) {
    val palette = LocalPalette.current
    val spacing = LocalUiSize.current.spacingScale
    val dark = palette.isDark
    val primary = MovementAction(localized("Registrar gasto"), R.drawable.ic_ww_movement_registrar_gasto, "expense")
    val actions = listOf(
        MovementAction(localized("Registrar ingreso"), R.drawable.ic_ww_movement_registrar_ingreso, "income"),
        MovementAction(localized("Compra a crédito"), R.drawable.ic_ww_movement_compra_acredito, "credit", localized("Compra con tarjeta de crédito")),
        MovementAction(localized("Pagar tarjeta"), R.drawable.ic_ww_movement_pagar_tarjeta, CARD_PAYMENT_OPTIONS, localized("Pagar tarjeta de crédito")),
        MovementAction(localized("Transferir"), R.drawable.ic_ww_movement_transferir, "transfer", localized("Transferencia entre cuentas")),
        MovementAction(localized("Retirar efectivo"), R.drawable.ic_ww_movement_retirar_efectivo, "withdraw"),
        MovementAction(localized("Conversión de moneda"), R.drawable.ic_ww_movement_conversion_crc_usd, "fx"),
        MovementAction(localized("Autorizar\nretención").replace('\n', ' '), R.drawable.ic_ww_movement_autorizar_retencion, "hold", localized("Autorizar retención pendiente")),
    )
    val fill = palette.classicColor(if (dark) Color(0xFF242322) else Color(0xFFFAF1E1), palette.panel)
    val textColor = palette.classicColor(if (dark) Color(0xFFF6EDDD) else Color(0xFF151515), palette.ink)
    val iconColor = palette.classicColor(if (dark) Color(0xFF00BFB7) else Color(0xFF006563), palette.accent)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp * spacing)) {
        val primaryInk = palette.classicColor(Color(0xFF151515), palette.onAccent)
        MovementActionTile(primary, Modifier.fillMaxWidth().heightIn(min = 54.dp),
            palette.classicColor(Color(0xFF00BFB7), palette.accent), primaryInk, primaryInk, open)
        actions.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { action ->
                    MovementActionTile(action, Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp),
                        fill, textColor, iconColor, open)
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MovementActionTile(action: MovementAction, modifier: Modifier, fill: Color, textColor: Color,
    iconColor: Color, open: (String, String) -> Unit) {
    Row(
        modifier.panelShape(fill, radius = 11).clickable(role = Role.Button) { open(action.route, "") }
            .semantics { contentDescription = action.accessibilityLabel }
            .padding(horizontal = 11.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(action.icon), null, Modifier.size(if (action.route == "expense") 22.dp else 20.dp), tint = iconColor)
        Text(action.label, Modifier.weight(1f).clearAndSetSemantics { }, color = textColor,
            style = MaterialTheme.typography.labelLarge.copy(lineHeight = 17.sp))
    }
}

private data class MovementAction(val label: String, val icon: Int, val route: String, val accessibilityLabel: String = label)
@Composable
internal fun AccountActions(actions: List<CompactAction>) {
    ActionGridRows(actions, 2, 6.dp * LocalUiSize.current.spacingScale, LocalPalette.current.ink, Int.MAX_VALUE,
        radius = 11, fontSize = 13.sp)
}

@Composable
internal fun AccountMonthActions(open: (String) -> Unit) {
    val palette = LocalPalette.current
    val spacing = LocalUiSize.current.spacingScale
    val outline = palette.classicColor(if (palette.base == Color(0xFF151515)) Color(0xFF8C867B) else Color(0xFF898175), palette.actionOutline)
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
    radius: Int = 10,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
) {
    val spacing = LocalUiSize.current.spacingScale
    val destructiveColor = LocalPalette.current.red.text
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        actions.chunked(columns).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                row.forEach { action ->
                    val color = if (action.destructive) destructiveColor else textColor
                    Box(
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                            .actionSurface(radius = radius)
                            .clickable(enabled = action.enabled, role = Role.Button, onClick = action.onClick)
                            .semantics { contentDescription = action.label }
                            .padding(horizontal = 4.dp, vertical = 6.dp * spacing),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            action.shortLabel,
                            modifier = Modifier.clearAndSetSemantics { },
                            color = if (action.enabled) color else color.copy(alpha = 0.45f),
                            fontSize = fontSize,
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

internal fun WealthPalette.classicColor(classic: Color, themed: Color): Color =
    if (isClassic) classic else themed
