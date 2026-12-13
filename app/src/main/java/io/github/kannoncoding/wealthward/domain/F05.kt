package io.github.kannoncoding.wealthward.domain

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

private val dotDecimal = Regex("""(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)""")
private val commaDecimal = Regex("""(?:[0-9]+|[0-9]{1,3}(?:\.[0-9]{3})+),[0-9]+""")

internal fun parseFxDecimal(input: String, signed: Boolean = false): BigDecimal? {
 val value = input.trim().replace('−', '-')
 val magnitude = if (signed) value.removePrefix("-") else value
 return when {
  dotDecimal.matches(magnitude) -> value.toBigDecimalOrNull()
  commaDecimal.matches(magnitude) -> value.replace(".", "").replace(',', '.').toBigDecimalOrNull()
  else -> null
 }
}

internal class CrcPerUsdRate(private val rate: BigDecimal) {
 init {
  require(rate.signum() > 0)
 }

 fun convert(amount: Money): Money = when (amount.currency) {
  Currency.USD -> amount.convert(Currency.CRC, rate)
  Currency.CRC -> Money(
   BigDecimal.valueOf(amount.minor).divide(rate, 0, RoundingMode.HALF_UP).longValueExact(),
   Currency.USD,
  )
 }

 fun destinationPerOrigin(origin: Currency): String = when (origin) {
  Currency.USD -> rate
  Currency.CRC -> BigDecimal.ONE.divide(rate, MathContext.DECIMAL128)
 }.stripTrailingZeros().toPlainString()
}

data class ExpenseSplit(val category: String, val minor: Long, val purposeId: String? = null)
data class ExpenseExchange(val currency: Currency, val originalMinor: Long, val rateCrcPerUsd: String) {
 fun debitMinor(): Long {
  require(originalMinor > 0)
  return CrcPerUsdRate(requireNotNull(parseFxDecimal(rateCrcPerUsd))).convert(Money(originalMinor,currency)).minor.also {
   require(it > 0)
  }
 }

 internal fun remainingOriginalMinor(debitMinor: Long, refundedMinor: Long): Long =
  BigDecimal.valueOf(originalMinor).multiply(BigDecimal.valueOf(Math.subtractExact(debitMinor,refundedMinor)))
   .divide(BigDecimal.valueOf(debitMinor),0,RoundingMode.HALF_UP).longValueExact()
}
data class CreditPaymentAllocation(val purchaseId: String, val minor: Long, val purposeId: String? = null, val sourceMinor: Long? = null)
enum class CashAccountSubtype { SAVINGS, PENSION, ASSOCIATION, OTHER }
data class AccountDetail(val id: String, val productId: String, val name: String, val currency: Currency, val kind: String, val openingDate: String?, val archived: Boolean, val balanceMinor: Long, val reservedMinor: Long, val unassignedMinor: Long, val heldMinor: Long, val reserves: List<ReserveBalance>, val lastReconciliation: ReconciliationDetail?, val creditLimitMinor: Long = 0, val openingMinor: Long = 0, val cashSubtype: CashAccountSubtype? = null, val customTypeName: String? = null, val hiddenFromSummary: Boolean = false, val deleted: Boolean = false)
data class ReserveBalance(val accountId: String, val purposeId: String, val name: String, val minor: Long)
data class ReserveEffect(val accountId: String, val purposeId: String, val minor: Long)

data class OperationDetail(val id: String, val date: String, val type: String, val accountId: String, val destinationId: String?, val amountMinor: Long, val destinationMinor: Long?, val merchant: String, val category: String, val notes: String, val splits: List<ExpenseSplit>, val originalId: String?, val voided: Boolean, val refundedMinor: Long, val expenseMinor: Long, val feeMinor: Long = 0, val rate: String? = null, val rateSource: String? = null, val bookedDate: String? = null, val rateDate: String? = null, val fundingAccountId: String? = null, val fundingPurposeId: String? = null, val settledMinor: Long = 0, val creditAllocations: List<CreditPaymentAllocation> = emptyList(), val previouslyDeducted: Boolean = false, val reserveEffects: List<ReserveEffect> = emptyList(), val fullCardPayment: Boolean = false, val unallocatedCardPrincipalMinor: Long = 0, val exchange: ExpenseExchange? = null, val scheduledSavingGoalId: String? = null, val cashWithdrawal: Boolean? = null)
data class HoldDetail(val id: String, val accountId: String, val minor: Long, val merchant: String, val date: String, val status: String)
data class ReconciliationDetail(val id: String, val accountId: String, val cutDate: String, val balanceType: String, val observedMinor: Long, val recordedMinor: Long, val differenceMinor: Long, val reviewedIds: List<String>, val status: String, val reason: String, val applied: Boolean = false)
data class AuditDetail(val requestId: String, val action: String, val subjectId: String, val reason: String)
enum class ReserveFundKind { PURPOSE, SAVING, PROJECT }

data class ReserveFund(
 val id: String,
 val purposeId: String,
 val name: String,
 val kind: ReserveFundKind,
 val balances: List<ReserveBalance>,
 val preferredAccountId: String? = null,
 val archived: Boolean = false,
 val currency: Currency? = null,
 val group: String? = null,
 val targetMinor: Long? = null,
 val targetDate: String? = null,
 val priority: Int? = null,
 val monthlyMinor: Long? = null,
)

data class ReserveBalanceEdit(val accountId: String, val expectedMinor: Long, val amountMinor: Long)

data class ReserveFundDetails(
 val name: String,
 val preferredAccountId: String?,
 val group: String? = null,
 val targetMinor: Long? = null,
 val targetDate: String? = null,
 val priority: Int? = null,
 val monthlyMinor: Long? = null,
 val extraIncomeId: String? = null,
)

data class ConfirmedReserveUse(val purposeId: String, val balanceMinor: Long)

data class F05Snapshot(val accounts: List<AccountDetail> = emptyList(), val operations: List<OperationDetail> = emptyList(), val holds: List<HoldDetail> = emptyList(), val reconciliations: List<ReconciliationDetail> = emptyList(), val audit: List<AuditDetail> = emptyList(), val categories: List<LedgerCategory> = emptyList(), val funds: List<ReserveFund> = emptyList(), val customCategoryOrder: Boolean = false, val savedCategoryOrder: List<String> = emptyList())
data class ImportRow(val rowId: String, val rawAccount: String, val rawContent: String, val rawNotes: String, val accountId: String?, val confirmedOpeningMinor: Long?, val openingDate: String?, val confirmedReserveMinor: Long? = null, val purposeId: String? = null, val purposeName: String? = null, val confirmed: Boolean = false, val editedContent: String? = null, val editedNotes: String? = null)
data class ImportIssue(val rowId: String, val message: String)
data class BalanceUpdate(val accountId: String, val currency: Currency, val kind: String, val expectedMinor: Long, val targetMinor: Long)

internal fun AccountDetail.protectedShortfall(target: Long): BigDecimal {
 if (kind != "CASH" || (reservedMinor == 0L && heldMinor == 0L)) return BigDecimal.ZERO
 return (BigDecimal.valueOf(reservedMinor, 2) + BigDecimal.valueOf(heldMinor, 2) -
     BigDecimal.valueOf(target, 2)).max(BigDecimal.ZERO)
}

sealed interface F05Command {
 data class UpdateBalances(override val requestId: String, val rows: List<BalanceUpdate>): F05Command
 val requestId: String
 data class CreateAccount(override val requestId: String, val id: String, val productId: String, val name: String, val currency: Currency, val kind: String, val openingMinor: Long, val openingDate: String, val creditLimitMinor: Long = 0, val cashSubtype: CashAccountSubtype? = null, val customTypeName: String? = null, val hiddenFromSummary: Boolean = false): F05Command
 data class DeleteCategory(override val requestId: String, val categoryId: String): F05Command
 data class RenameCategory(override val requestId: String, val categoryId: String, val name: String): F05Command
 data class ReorderCategories(override val requestId: String, val categoryIds: List<String>): F05Command
 data class ResetCategoryOrder(override val requestId: String): F05Command
 data class RenameAccount(override val requestId: String, val accountId: String, val name: String): F05Command
 data class EditAccount(
  override val requestId: String,
  val accountId: String,
  val name: String,
  val currency: Currency,
  val kind: String,
  val openingDate: String?,
  val creditLimitMinor: Long,
  val conversionRate: String? = null,
  val expectedCurrency: Currency,
  val expectedBalanceMinor: Long,
  val cashSubtype: CashAccountSubtype? = null,
  val customTypeName: String? = null,
  val hiddenFromSummary: Boolean? = null,
 ): F05Command
 data class ArchiveAccount(override val requestId: String, val accountId: String, val archived: Boolean = true, val delete: Boolean = false): F05Command
 data class ReorderAccounts(override val requestId: String, val accountIds: List<String>): F05Command
 data class Record(override val requestId: String, val accountId: String, val type: String, val amountMinor: Long, val date: String, val merchant: String, val category: String, val notes: String = "", val splits: List<ExpenseSplit> = emptyList(), val bookedDate: String? = null, val fundingAccountId: String? = null, val fundingPurposeId: String? = null, val previouslyDeducted: Boolean = false, val confirmedReserveUses: List<ConfirmedReserveUse> = emptyList(), val linkedOccurrenceId: String? = null, val linkedOccurrenceMinor: Long? = null, val exchange: ExpenseExchange? = null): F05Command
 data class EditFund(override val requestId: String, val fundId: String, val details: ReserveFundDetails, val balanceEdit: ReserveBalanceEdit? = null): F05Command
 data class ArchiveFund(override val requestId: String, val fundId: String): F05Command
 data class Correct(override val requestId: String, val operationId: String, val replacement: Record, val reason: String): F05Command
 data class CorrectTransfer(
  override val requestId: String, val operationId: String, val amountMinor: Long,
  val destinationMinor: Long, val reason: String, val creditAllocations: List<CreditPaymentAllocation>? = null
 ): F05Command
 data class Void(override val requestId: String, val operationId: String, val reason: String): F05Command
 data class Refund(override val requestId: String, val operationId: String, val amountMinor: Long, val date: String, val reason: String, val bookedDate: String? = null): F05Command
 data class PayFullCard(override val requestId:String, val sourceId:String, val cardId:String,
  val expectedDebtMinor:Long, val date:String): F05Command
 data class Transfer(override val requestId: String, val sourceId: String, val destinationId: String, val amountMinor: Long, val destinationMinor: Long, val date: String, val feeMinor: Long = 0, val purposeId: String? = null, val rate: String? = null, val rateSource: String? = null, val notes: String = "", val bookedDate: String? = null, val rateDate: String? = null, val creditAllocations: List<CreditPaymentAllocation> = emptyList(), val cashWithdrawal: Boolean? = null): F05Command
 data class FundReserve(override val requestId: String, val accountId: String, val purposeId: String, val name: String, val amountMinor: Long): F05Command
 data class Redistribute(override val requestId: String, val accountId: String, val fromPurposeId: String, val toPurposeId: String, val toName: String, val amountMinor: Long): F05Command
 data class Reconcile(override val requestId: String, val accountId: String, val cutDate: String, val balanceType: String, val observedMinor: Long, val reviewedIds: List<String>, val holdsKnown: Boolean = false, val adjustFromRecordedMinor: Long? = null): F05Command
 data class EditReconciliation(override val requestId: String, val reconciliationId: String, val values: Reconcile): F05Command
 data class DeleteReconciliation(override val requestId: String, val reconciliationId: String): F05Command
 data class ResolveDifference(override val requestId: String, val reconciliationId: String, val reason: String): F05Command
 data class CreateHold(override val requestId: String, val accountId: String, val amountMinor: Long, val merchant: String, val date: String): F05Command
 data class ReleaseHold(override val requestId: String, val holdId: String): F05Command
 data class ConfirmHold(override val requestId: String, val holdId: String, val category: String, val date: String, val notes: String = "", val bookedDate: String? = null): F05Command
 data class ImportBatch(override val requestId: String, val rows: List<ImportRow>): F05Command
}






