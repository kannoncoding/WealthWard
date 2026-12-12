package io.github.kannoncoding.wealthward.ui

import io.github.kannoncoding.wealthward.domain.AccountDetail

internal enum class ExpenseMethod { ACCOUNT, CARD, CASH }

internal val AccountDetail.expenseMethod: ExpenseMethod
 get() = when {
  kind == "LIABILITY" -> ExpenseMethod.CARD
  kind == "CASH" && cashSubtype == null && productId.startsWith("cash") -> ExpenseMethod.CASH
  else -> ExpenseMethod.ACCOUNT
 }

internal fun ExpenseMethod.label() = when (this) {
 ExpenseMethod.ACCOUNT -> localized("Cuenta")
 ExpenseMethod.CARD -> localized("Tarjeta de crédito")
 ExpenseMethod.CASH -> localized("Efectivo")
}

internal fun transferLabel(source: AccountDetail, target: AccountDetail): String {
 require(source.id != target.id) { localized("Elegí una cuenta de destino diferente.") }
 val fromCash = source.expenseMethod == ExpenseMethod.CASH
 val toCash = target.expenseMethod == ExpenseMethod.CASH
 return when {
  fromCash && !toCash -> localized("Depósito")
  !fromCash && toCash -> localized("Retiro de efectivo")
  source.currency != target.currency -> localized("Conversión de moneda")
  else -> localized("Transferencia propia")
 }
}
