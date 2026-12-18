package io.github.kannoncoding.wealthward.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kannoncoding.wealthward.domain.AccountDetail
import io.github.kannoncoding.wealthward.domain.F05Snapshot
import io.github.kannoncoding.wealthward.domain.CreditStatementStatus
import java.math.BigDecimal

internal const val CARD_PAYMENT_OPTIONS = "cardPaymentOptions"
internal const val CARD_PAYMENT_SOURCE = "cardPaymentSource"
internal const val CARD_PAYMENT_PREVIEW = "cardPaymentPreview"
internal const val CARD_PAYMENT_REVIEW = "cardPaymentReview"
internal const val CARD_PAYMENT_RECEIPT = "cardPaymentReceipt"
internal val cardPaymentScreens = setOf(CARD_PAYMENT_OPTIONS, CARD_PAYMENT_SOURCE, CARD_PAYMENT_PREVIEW, CARD_PAYMENT_REVIEW, CARD_PAYMENT_RECEIPT)
internal val CardPaymentBackground = Color(0xFF151515)

private val cardPanel: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFF202020), LocalPalette.current.panel)
private val cardOutline: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFF484542), LocalPalette.current.divider)
private val cardInk: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFFEEE3CC), LocalPalette.current.ink)
private val cardMuted: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFFC8BDA7), LocalPalette.current.muted)
private val cardDebt: Color
    @Composable get() = LocalPalette.current.classicColor(Color(0xFFF08080), LocalPalette.current.red.text)

@Composable
internal fun FullCardPaymentScreen(
    screen: String,
    cardId: String,
    ledger: F05Snapshot,
    statements: List<CreditStatementStatus>,
    sourceId: String,
    expectedDebt: Long,
    busy: Boolean,
    error: String,
    back: () -> Unit,
    open: (String, String) -> Unit,
    returnToCard: () -> Unit,
    returnToAccounts: () -> Unit = back,
    chooseSource: (String, Long) -> Unit,
    confirm: () -> Unit,
) {
    val cards = ledger.accounts.filter { !it.archived && it.kind == "LIABILITY" }
    val card = cards.find { it.id == cardId }
    val source = ledger.accounts.find { it.id == sourceId && !it.archived && it.kind == "CASH" }
    val postedBalance = card?.balanceMinor ?: 0L
    val due = if (postedBalance < 0L && postedBalance != Long.MIN_VALUE) -postedBalance else 0L
    val latestComparison = card?.let { account ->
        ledger.reconciliations.asReversed().filter {
            it.accountId == account.id && it.balanceType == "BOOKED"
        }.maxByOrNull { it.cutDate }
    }
    val comparison = latestComparison?.takeIf {
        it.status == "DIFFERENCE" && it.recordedMinor == postedBalance
    }
    val statementMismatch = statements.filter {
        it.statement.accountId == cardId && it.statement.cutoffDate <= today()
    }.maxByOrNull { it.statement.cutoffDate }?.takeIf { statement ->
        statement.pendingMinor > due && latestComparison?.let {
            it.status in setOf("MATCHED", "ADJUSTED") &&
                it.cutDate >= statement.statement.cutoffDate && it.observedMinor == postedBalance
        } != true
    }
    val mismatch = comparison != null || statementMismatch != null
    val title = localized(when (screen) {
        CARD_PAYMENT_SOURCE -> "Pagar deuda total"
        CARD_PAYMENT_PREVIEW -> if (mismatch) "Revisar saldo" else "Confirmar pago"
        CARD_PAYMENT_REVIEW -> "Conciliación"
        CARD_PAYMENT_RECEIPT -> "Pago registrado"
        else -> "Pagar tarjeta de crédito"
    })
    Column(Modifier.widthIn(max = 800.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaymentButton("‹", back, Modifier.width(38.dp).semantics {
                contentDescription = localized("Volver")
            }, minHeight = 40)
            PaymentText(if (screen == CARD_PAYMENT_OPTIONS) card?.name ?: title else title, 22, weight = FontWeight.Bold)
        }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            PaymentText(error, 13, cardDebt)
        }
        if (card == null) {
            Spacer(Modifier.height(22.dp))
            if (cards.isEmpty()) PaymentText(localized("No hay tarjetas de crédito disponibles."), 13, cardMuted)
            cards.forEach { item ->
                PaymentButton("${item.name} · ${item.currency.name}", {
                    open(CARD_PAYMENT_OPTIONS, item.id)
                }, Modifier.fillMaxWidth().padding(bottom = 10.dp))
            }
            return@Column
        }
        if (postedBalance == Long.MIN_VALUE) {
            Spacer(Modifier.height(16.dp))
            PaymentText(localized("El saldo de la tarjeta excede el importe admitido."), 13, cardDebt)
            return@Column
        }
        val matchingSource = source?.takeIf { it.currency == card.currency }
        val currency = card.currency
        when (screen) {
            CARD_PAYMENT_OPTIONS, CARD_PAYMENT_SOURCE -> {
                Spacer(Modifier.height(12.dp))
                PaymentText(localized("Tarjeta de crédito · {0}", currency.name), 13, cardMuted)
                Spacer(Modifier.height(16.dp))
                DebtBalance(card, due)
                if (screen == CARD_PAYMENT_OPTIONS) {
                    Spacer(Modifier.height(19.dp))
                    if (due > 0) {
                        PaymentButton(localized("Pagar deuda total"), { open(CARD_PAYMENT_SOURCE, card.id) },
                            Modifier.fillMaxWidth(), primary = true, minHeight = 56)
                    } else {
                        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).paymentSurface(cardPanel, 12),
                            contentAlignment = Alignment.Center) {
                            PaymentText(localized("Saldo total pagado"), 13, LocalPalette.current.classicColor(Turquoise, LocalPalette.current.accent), FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (due > 0) {
                        PaymentButton(localized("Pagar compras individuales"), { open("payment", card.id) },
                            Modifier.fillMaxWidth())
                    } else Spacer(Modifier.height(52.dp))
                    Spacer(Modifier.height(19.dp))
                    PaymentText(localized("Importe contabilizado en WealthWard"), 12, cardMuted)
                } else {
                    Spacer(Modifier.height(21.dp))
                    PaymentText(localized("Cuenta de origen"), 16, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    val sources = ledger.accounts.filter { !it.archived && it.kind == "CASH" && it.currency == currency }
                    if (sources.isEmpty()) PaymentText(localized("No hay una cuenta de origen en esta moneda."), 13, cardMuted)
                    sources.forEachIndexed { index, account ->
                        val label = "${account.name} · ${money(account.balanceMinor, account.currency)}"
                        PaymentButton(if (index == 0) localized("{0} · Sugerida", label) else label,
                            { chooseSource(account.id, due) }, Modifier.fillMaxWidth().padding(bottom = 10.dp),
                            primary = index == 0, enabled = due > 0L && !busy)
                    }
                    Spacer(Modifier.height(10.dp))
                    PaymentText(localized("Elegí una cuenta en {0} para pagar este saldo.", currency.name), 12, cardMuted)
                }
            }
            CARD_PAYMENT_PREVIEW -> {
                Spacer(Modifier.height(17.dp))
                if (mismatch) {
                    val bank = comparison?.let { negativeMoney(it.observedMinor, currency.name) }
                        ?: money(checkNotNull(statementMismatch).pendingMinor, currency)
                    val difference = comparison?.let { negativeMoney(it.differenceMinor, currency.name) }
                        ?: money(checkNotNull(statementMismatch).pendingMinor - due, currency)
                    Column(Modifier.fillMaxWidth().heightIn(min = 235.dp).paymentSurface(cardPanel, 14).padding(14.dp)) {
                        PaymentText(localized("El saldo del banco es distinto"), 16, cardDebt, FontWeight.Bold)
                        Spacer(Modifier.height(24.dp))
                        PaymentValue(localized("Saldo en WealthWard"), money(due, currency), if (due > 0) cardDebt else cardInk)
                        PaymentValue(localized("Saldo indicado por el banco"), bank)
                        PaymentValue(localized("Diferencia"), difference)
                    }
                    Spacer(Modifier.height(24.dp))
                    PaymentButton(localized("Abrir conciliación"), {
                        open(if (comparison != null) CARD_PAYMENT_REVIEW else "reconcile", card.id)
                    },
                        Modifier.fillMaxWidth(), primary = true, minHeight = 54, enabled = !busy)
                    Spacer(Modifier.height(12.dp))
                    PaymentButton(localized("Volver a la tarjeta"), returnToCard, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(20.dp))
                    PaymentText(localized("Revisá la diferencia antes de registrar un pago total."), 12, cardMuted)
                } else {
                    Column(Modifier.fillMaxWidth().heightIn(min = 239.dp).paymentSurface(cardPanel, 14).padding(14.dp)) {
                        PaymentText(localized("Vista previa de confirmación"), 16, weight = FontWeight.Bold)
                        Spacer(Modifier.height(15.dp))
                        PaymentValue(localized("Cuenta de origen"), matchingSource?.name.orEmpty())
                        PaymentValue(localized("Importe a pagar"), money(due, currency))
                        PaymentValue(localized("Nuevo saldo deudor"), money(0, currency))
                        Spacer(Modifier.height(12.dp))
                        PaymentText("${card.name} · ${currency.name}", 12, cardMuted)
                    }
                    val changed = due != expectedDebt
                    Spacer(Modifier.height(24.dp))
                    PaymentButton(localized("Confirmar pago"), confirm, Modifier.fillMaxWidth(), primary = true,
                        enabled = !busy && due > 0L && !changed && matchingSource != null, minHeight = 54)
                    Spacer(Modifier.height(12.dp))
                    PaymentButton(localized("Comparar con el banco"), { open("reconcile", card.id) },
                        Modifier.fillMaxWidth(), enabled = !busy)
                    Spacer(Modifier.height(20.dp))
                    PaymentText(if (changed) localized("El saldo cambió. Volvé a elegir la cuenta de origen.")
                        else localized("Confirmá solo si {0} coincide con el saldo deudor del banco.", money(due, currency)),
                        12, cardMuted)
                }
            }
            CARD_PAYMENT_REVIEW -> {
                Spacer(Modifier.height(18.dp))
                PaymentText("${card.name} · ${currency.name}", 13, cardMuted)
                Spacer(Modifier.height(29.dp))
                if (comparison != null) {
                    PaymentText(localized("Saldo observado"), 14, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().heightIn(min = 54.dp).paymentSurface(cardPanel, 12)
                        .padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                        PaymentText(negativeMoney(comparison.observedMinor, currency.name), 16)
                    }
                    Spacer(Modifier.height(26.dp))
                    PaymentText(localized("Diferencia con el saldo contabilizado · {0}",
                        negativeMoney(comparison.differenceMinor, currency.name)), 13, cardMuted)
                    Spacer(Modifier.height(29.dp))
                    PaymentText(localized("Revisá cargos o intereses antes de resolver la diferencia."), 13, cardMuted)
                    Spacer(Modifier.height(35.dp))
                }
                PaymentButton(localized("Volver a la tarjeta"), returnToCard, Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                if (comparison != null) {
                    PaymentButton(localized("Resolver diferencia con ajuste explícito"), { open("resolve", comparison.id) },
                        Modifier.fillMaxWidth(), enabled = !busy)
                } else {
                    PaymentButton(localized("Comparar con el banco"), { open("reconcile", card.id) }, Modifier.fillMaxWidth())
                }
            }
            CARD_PAYMENT_RECEIPT -> {
                Spacer(Modifier.height(24.dp))
                Column(Modifier.fillMaxWidth().heightIn(min = 245.dp).paymentSurface(cardPanel, 14).padding(14.dp)) {
                    PaymentText(card.name, 16, weight = FontWeight.Bold)
                    Spacer(Modifier.height(21.dp))
                    PaymentValue(localized("Pago vinculado"), money(expectedDebt, currency))
                    PaymentValue(localized("Saldo deudor"), money(due, currency), if (due > 0) cardDebt else cardInk)
                    PaymentValue(localized("Crédito disponible"), "${currency.name} ${BigDecimal.valueOf(card.creditLimitMinor, 2).add(BigDecimal.valueOf(card.balanceMinor, 2)).subtract(BigDecimal.valueOf(card.heldMinor, 2)).displayMoneyNumber()}")
                }
                Spacer(Modifier.height(27.dp))
                PaymentButton(localized("Volver a Cuentas"), returnToAccounts, Modifier.fillMaxWidth())
            }
        }
    }
}

private fun negativeMoney(minor: Long, currency: String) = "$currency ${BigDecimal.valueOf(minor, 2).negate().displayMoneyNumber()}"

@Composable
private fun DebtBalance(card: AccountDetail, due: Long) {
    Column(Modifier.fillMaxWidth().heightIn(min = 115.dp).paymentSurface(LocalPalette.current.classicColor(Color(0xFF111111), LocalPalette.current.base), 14).padding(14.dp)) {
        PaymentText(localized("Saldo deudor total"), 13, cardMuted)
        Spacer(Modifier.height(10.dp))
        PaymentText(money(due, card.currency), 36, if (due > 0) cardDebt else cardInk, FontWeight.Bold)
    }
}

@Composable
private fun PaymentValue(label: String, value: String, color: Color = cardInk) {
    Row(Modifier.fillMaxWidth().heightIn(min = 41.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PaymentText(label, 13, cardMuted, modifier = Modifier.weight(1f))
        PaymentText(value, 13, color, FontWeight.SemiBold, Modifier.weight(1f), TextAlign.End)
    }
}

@Composable
private fun PaymentButton(label: String, action: () -> Unit, modifier: Modifier = Modifier,
    primary: Boolean = false, enabled: Boolean = true, minHeight: Int = 52) {
    Box(modifier.heightIn(min = minHeight.dp).paymentSurface(if (primary && enabled) LocalPalette.current.classicColor(Turquoise, LocalPalette.current.accent) else cardPanel, 12,
        outlined = !primary || !enabled).clickable(role = Role.Button, enabled = enabled, onClick = action)
        .padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        PaymentText(label, 13, if (primary && enabled) LocalPalette.current.classicColor(CardPaymentBackground, LocalPalette.current.onAccent) else if (enabled) cardInk else cardMuted,
            FontWeight.SemiBold, align = TextAlign.Center)
    }
}

@Composable
private fun Modifier.paymentSurface(fill: Color, radius: Int, outlined: Boolean = true): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return clip(shape).background(fill).then(if (outlined) Modifier.border(1.dp, cardOutline, shape) else Modifier)
}

@Composable
private fun PaymentText(value: String, size: Int, color: Color = cardInk, weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    Text(value, modifier = modifier, color = color, textAlign = align,
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size + 5).sp,
            letterSpacing = 0.sp))
}
