package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.kannoncoding.wealthward.domain.AccountDetail
import java.math.BigDecimal

@Composable
internal fun DeleteAccountDialog(
    account: AccountDetail,
    linkedExpenses: List<String>,
    linkedSavings: List<String>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalPalette.current
    val inUse = account.reserves.any { it.minor != 0L } || account.heldMinor != 0L
    val title = localized("¿Eliminar esta cuenta?")
    val message = if (inUse) {
        localized("Mové o liberá las reservas y resolvé las retenciones pendientes antes de eliminar la cuenta.")
    } else {
        localized(
            "{0} dejará de aparecer en los saldos activos. Saldo al eliminar: {1}. Se conserva el historial. Los gastos y ahorros vinculados podrán elegir otra cuenta.",
            account.name, ledgerAmount(BigDecimal.valueOf(account.balanceMinor, 2), account.currency, accountBalance = true),
        ) + linkedExpenses.takeIf { it.isNotEmpty() }?.let {
            "\n\n" + localized("Gastos vinculados · {0}", it.joinToString())
        }.orEmpty() + linkedSavings.takeIf { it.isNotEmpty() }?.let {
            "\n" + localized("Ahorros vinculados · {0}", it.joinToString())
        }.orEmpty()
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(horizontal = 18.dp, vertical = 16.dp).widthIn(max = 332.dp).fillMaxWidth()
                .panelShape(palette.panel, radius = 24).verticalScroll(rememberScrollState())
                .padding(start = 20.dp, top = 22.dp, end = 20.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(title, modifier = Modifier.semantics { heading() }, color = palette.ink,
                style = MaterialTheme.typography.titleMedium, fontSize = 22.sp, lineHeight = 27.sp)
            Text(message, color = palette.ink, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val button = Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp)
                DeleteDialogButton(localized("Cancelar"), button, onClick = onDismiss)
                if (!inUse) DeleteDialogButton(
                    localized("Eliminar cuenta"), button, destructive = true, enabled = !busy, onClick = onDelete,
                )
            }
        }
    }
}

@Composable
private fun DeleteDialogButton(
    label: String,
    modifier: Modifier,
    destructive: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val color = if (destructive) palette.red.text else palette.ink
    Box(
        modifier.actionSurface(enabled = enabled).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (enabled) color else color.copy(alpha = .45f), fontSize = 13.sp,
            textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
    }
}
