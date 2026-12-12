package io.github.kannoncoding.wealthward.ui

import io.github.kannoncoding.wealthward.domain.AccountDetail
import io.github.kannoncoding.wealthward.domain.CashAccountSubtype
import io.github.kannoncoding.wealthward.domain.Currency
import org.junit.Assert.assertEquals
import org.junit.Test

class MovementMethodsTest {
 private val bank = AccountDetail("a", "deposit-a", "Efectivo futuro", Currency.CRC, "CASH",
  null, false, 10000, 0, 10000, 0, emptyList(), null)
 private val cash = bank.copy(id = "b", productId = "cashLegacy", name = "Billetera")

 @Test fun productAndSubtypeDetermineMethodRegardlessOfAccountName() {
  assertEquals(ExpenseMethod.ACCOUNT, bank.expenseMethod)
  assertEquals(ExpenseMethod.CASH, cash.expenseMethod)
  assertEquals(ExpenseMethod.CASH, cash.copy(productId = "cash-new").expenseMethod)
  assertEquals(ExpenseMethod.CARD, cash.copy(kind = "LIABILITY").expenseMethod)
  assertEquals(ExpenseMethod.ACCOUNT, cash.copy(cashSubtype = CashAccountSubtype.SAVINGS).expenseMethod)
 }

 @Test fun transfersDetectDirectionAndCurrency() {
  val savings = bank.copy(id = "savings")
  assertEquals(localized("Retiro de efectivo"), transferLabel(bank, cash))
  assertEquals(localized("Depósito"), transferLabel(cash, bank))
  assertEquals(localized("Transferencia propia"), transferLabel(bank, savings))
  assertEquals(localized("Conversión de moneda"), transferLabel(bank, savings.copy(currency = Currency.USD)))
 }

 @Test(expected = IllegalArgumentException::class)
 fun sameAccountIsNotATransfer() {
  transferLabel(bank, bank.copy(name = "Nueva etiqueta"))
 }
}
