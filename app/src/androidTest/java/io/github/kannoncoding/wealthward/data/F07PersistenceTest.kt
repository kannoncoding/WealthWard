package io.github.kannoncoding.wealthward.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kannoncoding.wealthward.domain.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class F07PersistenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private suspend fun inDatabase(block: suspend (WealthDatabase) -> Unit) {
        val db = Room.inMemoryDatabaseBuilder(context, WealthDatabase::class.java).build()
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    private suspend fun FinanceRepository.cash(id: String, minor: Long, currency: Currency = Currency.CRC) {
        workspace.execute(F05Command.CreateAccount("new-$id", id, id, "Cash $id", currency, "CASH", minor, "2026-01-01"))
    }

    private suspend fun rejects(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected invalid command")
        } catch (_: DomainFailure) { }
    }

    @Test fun sharedInstallmentsTrackOnlyUnpaidContributionsAfterRestore() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000)
            val store = finance.commitments
            val loan = Debt("loan", "Loan", "Fixed", Currency.CRC, DebtKind.INSTALLMENT,
                60_000, "2027-01-01", "2027-01-15", 20_000, 3,
                suggestedAccountId = "cash", contributionBps = 5000)
            store.execute(F07Command.CreateDebt("open", loan))
            suspend fun checkJanuary(expected: Long) {
                val row = F06Repository(db).snapshot("2027-01").occurrences.single()
                assertEquals(expected, row.paymentPendingMinor)
                assertEquals(90_000L, finance.workspace.snapshot().accounts.single { it.id == "cash" }.balanceMinor - expected)
                assertEquals(row, store.snapshot("2027-01").installments.single())
            }
            checkJanuary(10_000)
            val payment = DebtPayment("partial", loan.id, "cash", "2027-01-10", "2027-01", 4000, 0, 0)
            store.execute(F07Command.PayDebt("post", payment))
            checkJanuary(6000)
            val changed = loan.copy(collectionDay = 31, contributionBps = null, fixedContributionMinor = 7500)
            rejects { store.execute(F07Command.EditLoan("bad", changed.copy(fixedContributionMinor = 20001))) }
            store.execute(F07Command.EditLoan("update", changed))
            checkJanuary(6000)
            store.execute(F07Command.PayDebt("finish", payment.copy(id = "paid", principalMinor = 6000, scheduledExpectedMinor = 6000)))
            finance.restoreFixture(finance.exportFixture())
            checkJanuary(0)
            val rows = store.snapshot("2027-03").installments
            assertEquals(listOf(0L, 7500L, 7500L), rows.map { it.pendingMinor })
            assertEquals(listOf("2027-01-15", "2027-02-28", "2027-03-31"), rows.map { it.dueDate })
        }
    }

    @Test fun deletingAnAccountPreservesItsHistoryAndPreventsNewPostings() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("old", 100_000)
            val today = java.time.LocalDate.now(BusinessTime.zone).toString()
            val expense = F05Command.Record("original", "old", "EXPENSE", 20_000, today, "Internet", "Services")
            finance.workspace.execute(expense)
            finance.workspace.execute(F05Command.ArchiveAccount("delete", "old", delete = true))
            finance.restoreFixture(finance.exportFixture())
            val snapshot = finance.workspace.snapshot()
            val account = snapshot.accounts.single()
            assertTrue(account.deleted && account.archived)
            assertEquals(80_000L, account.balanceMinor)
            assertEquals("original", snapshot.operations.single().id)
            rejects { finance.workspace.execute(expense.copy(requestId = "new-expense")) }
            rejects { finance.workspace.execute(F05Command.ArchiveAccount("restore", "old", archived = false)) }
        }
    }

    @Test fun scheduledIncomeCreatesOneDepositAndReservesItsActualAmount() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000)
            val today = java.time.LocalDate.now(BusinessTime.zone)
            val date = today.toString()
            val month = date.take(7)
            val income = ExtraIncomeVersion("extra", 1, "Programmed savings", date, date,
                IncomeFrequency.MONTHLY, 50_000, Currency.CRC, "cash")
            finance.planning.execute(F06Command.SaveExtraIncome("plan-extra", income))
            val goal = SavingGoal("saving", "Emergency", "Savings", Currency.CRC,
                200_000, null, 1, null, extraIncomeId = income.id)
            finance.commitments.execute(F07Command.SaveGoal("save-goal", goal))
            val expected = finance.planning.snapshot(month).occurrences.single()
            assertEquals(0L, finance.commitments.snapshot(month).savings.single().fundedMinor)
            val payment = F06Command.Pay("received", expected.id, "cash", 48_000, date, 50_000)
            finance.planning.execute(payment)
            finance.planning.execute(payment)
            finance.restoreFixture(finance.exportFixture())
            assertEquals(148_000L, finance.workspace.snapshot().accounts.single().balanceMinor)
            assertEquals(1, finance.workspace.snapshot().operations.size)
            val funded = finance.commitments.snapshot(month).savings.single()
            assertEquals(48_000L, funded.fundedMinor)
            assertEquals(income.id, funded.goal.extraIncomeId)
            rejects { finance.workspace.execute(F05Command.ArchiveAccount("blocked", "cash", delete = true)) }
            finance.workspace.execute(F05Command.Correct("correct-income", "received:ledger",
                F05Command.Record("correct-income:replacement", "cash", "INCOME", 52_000, date, "Programmed savings", "Income"),
                "Actual receipt"))
            assertEquals(52_000L, finance.commitments.snapshot(month).savings.single().fundedMinor)
            assertEquals(52_000L, finance.planning.snapshot(month).occurrences.single().paymentTotalMinor)
            finance.workspace.execute(F05Command.Void("void-receipt", "correct-income:replacement", "Incorrect receipt"))
            assertEquals(100_000L, finance.workspace.snapshot().accounts.single().balanceMinor)
            assertEquals(0L, finance.commitments.snapshot(month).savings.single().fundedMinor)
        }
    }

    @Test fun oneTimeIncomeCanBeAttachedToAnExistingGoal() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000)
            val date = java.time.LocalDate.now(BusinessTime.zone).toString()
            val month = date.take(7)
            finance.planning.execute(F06Command.ExtraordinaryIncome("plan-once", "once", "Bonus", month,
                date, 50_000, Currency.CRC, "cash"))
            val goal = SavingGoal("saving", "Emergency", "Savings", Currency.CRC, 200_000, null, 1, null)
            finance.commitments.execute(F07Command.SaveGoal("save-goal", goal))
            finance.workspace.execute(F05Command.EditFund("attach", savingPurpose(goal.id),
                ReserveFundDetails(goal.name, "cash", goal.group, goal.targetMinor, null, 1,
                    extraIncomeId = "extra:once")))
            finance.planning.execute(F06Command.Pay("paid-once", "extra:once", "cash", 50_000, date))
            assertEquals(150_000L, finance.workspace.snapshot().accounts.single().balanceMinor)
            assertEquals(50_000L, finance.commitments.snapshot(month).savings.single().fundedMinor)
        }
    }

    @Test fun unspecifiedGoalPlanAndExplicitZeroRemainDistinctAfterRestore() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            val goal = SavingGoal("trip", "Viaje", "Ahorro", Currency.CRC, 6_000_000, null, 1, null)
            finance.commitments.execute(F07Command.SaveGoal("save-trip", goal))
            finance.restoreFixture(finance.exportFixture())
            assertEquals(goal, finance.commitments.snapshot("2027-02").savings.single().goal)
            finance.workspace.execute(F05Command.EditFund(
                "plan-trip", savingPurpose(goal.id),
                ReserveFundDetails(goal.name, null, goal.group, goal.targetMinor, "2028-03-01", 1, 0),
            ))
            finance.restoreFixture(finance.exportFixture())
            val edited = finance.commitments.snapshot("2027-02").savings.single().goal
            assertEquals("2028-03-01", edited.targetDate)
            assertEquals(0L, edited.monthlyMinor)
        }
    }
    @Test fun administrativeDebtRemovalKeepsBankPostingsAndAuditAcrossRestore() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000)
            val store = finance.commitments
            val today = java.time.LocalDate.now(BusinessTime.zone)
            val beginning = today.minusMonths(1).withDayOfMonth(1)
            val month = today.toString().take(7)
            val loan = Debt("loan", "Loan", "Fixed", Currency.CRC, DebtKind.PERSONAL_LOAN,
                30_000, beginning.toString(), beginning.plusDays(15).toString(), 10_000, 3)
            store.execute(F07Command.CreateDebt("open", loan))
            val payment = DebtPayment("payment", loan.id, "cash", beginning.plusDays(15).toString(),
                beginning.toString().take(7), 10_000, 0, 0)
            store.execute(F07Command.PayDebt("pay", payment))
            finance.planning.execute(F06Command.SavePlan("debt-budget", PeriodPlan(month, 1,
                listOf(PlanRow("budgeted-loan", loan.name, loan.group, PlanNature.DEBT, 10_000, Currency.CRC)))))
            val before = finance.workspace.snapshot()
            val oldCut = F08Repository(db).snapshot(month, today.minusDays(1), Currency.CRC)
            val removal = F07Command.ArchiveDebt("remove", loan.id, today.toString(), 20_000, "Duplicate")
            rejects { store.execute(removal.copy(reason = "  ")) }
            rejects { store.execute(removal.copy(expectedPrincipalMinor = 30_000)) }
            store.execute(removal)
            store.execute(removal)
            rejects { store.execute(removal.copy(requestId = "remove-again")) }
            rejects { store.execute(F07Command.VerifyBalance("verify-removed",
                CreditorBalance("verify-removed", loan.id, today.toString(), 0, "Invalid for removed loan"))) }
            val archive = store.snapshot(month)
            assertTrue(archive.debts.isEmpty())
            assertTrue(archive.installments.isEmpty())
            assertEquals(listOf(payment), archive.archivedDebts.single().status.payments)
            assertEquals(20_000L, archive.archivedDebts.single().principalMinor)
            assertEquals("Duplicate", archive.archivedDebts.single().reason)
            val ledger = finance.workspace.snapshot()
            assertEquals(before.accounts, ledger.accounts)
            assertEquals(before.operations, ledger.operations)
            assertEquals(oldCut.lines, F08Repository(db).snapshot(month, today.minusDays(1), Currency.CRC).lines)
            assertFalse(F08Repository(db).snapshot(month, today, Currency.CRC).lines.any { it.component == ProjectionComponent.OBLIGATION })
            finance.restoreFixture(finance.exportFixture())
            assertEquals(archive.archivedDebts, store.snapshot(month).archivedDebts)
        }
    }

    @Test fun removingPaidDebtNeedsNoReasonOrLedgerAdjustment() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000)
            val today = java.time.LocalDate.now(BusinessTime.zone)
            val month = today.toString().take(7)
            val loan = Debt("paid", "Paid loan", "Fixed", Currency.CRC, DebtKind.PERSONAL_LOAN,
                10_000, today.toString(), today.toString(), 10_000, 1)
            finance.commitments.execute(F07Command.CreateDebt("open-paid", loan))
            val payment = DebtPayment("paid-in-full", loan.id, "cash", today.toString(), month, 10_000, 0, 0)
            finance.commitments.execute(F07Command.PayDebt("pay-full", payment))
            val before = finance.workspace.snapshot()
            finance.commitments.execute(F07Command.ArchiveDebt("remove-paid", loan.id, today.toString(), 0, ""))
            val debt = finance.commitments.snapshot(month).archivedDebts.single()
            assertEquals(listOf(payment), debt.status.payments)
            assertEquals("", debt.reason)
            assertEquals(before.accounts, finance.workspace.snapshot().accounts)
            assertEquals(before.operations, finance.workspace.snapshot().operations)
        }
    }

    @Test fun installmentShortfallsUpdateForecastWithoutPostingTheDifferenceAgain() = runBlocking {
        for (decision in InstallmentShortfall.entries) {
            inDatabase { db ->
                val finance = FinanceRepository(db)
                finance.cash("cash", 100_000)
                val store = finance.commitments
                val loan = Debt("loan", "Loan", "Fixed", Currency.CRC, DebtKind.PERSONAL_LOAN,
                    27_000, "2027-01-01", "2027-01-31", 10_000, 3,
                    annualRatePercent = "12", amortization = DebtAmortization.FIXED_MONTHLY)
                store.execute(F07Command.CreateDebt("open", loan))
                val payment = DebtPayment("payment", loan.id, "cash", "2027-01-31", "2027-01",
                    8_230, 270, 0, scheduledExpectedMinor = 10_000, installmentShortfall = decision)
                rejects { store.execute(F07Command.PayDebt("undecided", payment.copy(installmentShortfall = null))) }
                rejects { store.execute(F07Command.PayDebt("stale", payment.copy(scheduledExpectedMinor = 9_000))) }
                val command = F07Command.PayDebt("post", payment)
                store.execute(command)
                store.execute(command)

                val saved = store.snapshot("2027-03")
                val carry = decision == InstallmentShortfall.CARRY_FORWARD
                assertEquals(payment, saved.debts.single().payments.single())
                assertEquals(18_770L, saved.debts.single().principalMinor)
                assertEquals(91_500L, finance.workspace.snapshot().accounts.single { it.id == "cash" }.balanceMinor)
                assertEquals(listOf(0L, if (carry) 11_500L else 10_000L, if (carry) 7_533L else 9_048L),
                    saved.installments.map { it.pendingMinor })

                inDatabase { restored ->
                    val copy = FinanceRepository(restored)
                    copy.restoreFixture(finance.exportFixture())
                    assertEquals(saved, copy.commitments.snapshot("2027-03"))
                    copy.commitments.execute(F07Command.VoidDebtPayment("void", payment.id, "Correct receipt"))
                    val reversed = copy.commitments.snapshot("2027-03")
                    assertEquals(27_000L, reversed.debts.single().principalMinor)
                    assertEquals(10_000L, reversed.installments.single { it.nominalMonth == "2027-02" }.pendingMinor)
                }
            }
        }
    }

    @Test fun installmentExcessUsesTheDebtPolicyAndOneLedgerPayment() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000)
            val store = finance.commitments
            val loan = Debt("loan", "Loan", "Fixed", Currency.CRC, DebtKind.PERSONAL_LOAN,
                27_000, "2027-01-01", "2027-01-31", 10_000, 3,
                annualRatePercent = "12", amortization = DebtAmortization.FIXED_MONTHLY,
                extraPaymentPolicy = ExtraPaymentPolicy.REDUCE_TERM)
            store.execute(F07Command.CreateDebt("open", loan))
            val payment = DebtPayment("payment", loan.id, "cash", "2027-01-31", "2027-01",
                19_730, 270, 0, scheduledExpectedMinor = 10_000)
            store.execute(F07Command.PayDebt("post", payment))
            val saved = store.snapshot("2027-03")
            assertEquals(7_270L, saved.debts.single().principalMinor)
            assertEquals(1, saved.debts.single().projectedRemainingMonths)
            assertEquals("2027-02-28", saved.debts.single().projectedPayoffDate)
            assertEquals(listOf(0L, 7_343L), saved.installments.map { it.pendingMinor })
            assertEquals(80_000L, finance.workspace.snapshot().accounts.single { it.id == "cash" }.balanceMinor)
        }
    }

    @Test fun loanRevisionsPreserveOpeningHistoryAndBookedInstallmentsThroughRestore() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000)
            val store = finance.commitments
            val original = Debt("personal", "Loan", "Fixed", Currency.CRC, DebtKind.PERSONAL_LOAN,
                49_000, "2027-01-01", "2027-01-30", 10_000, 6)
            val create = F07Command.CreateDebt("open-loan", original)
            store.execute(create)
            val corrected = original.copy(openingMinor = 50_000, openingDate = "2027-01-02")
            val correctOpening = F07Command.EditLoan("correct-opening", corrected)
            store.execute(correctOpening)
            val january = DebtPayment("jan", original.id, "cash", "2027-01-30", "2027-01", 10_000, 0, 0)
            val february = DebtPayment("feb", original.id, "cash", "2027-02-28", "2027-02", 4_000, 0, 0)
            store.execute(F07Command.PayDebt("pay-jan", january))
            store.execute(F07Command.PayDebt("pay-feb", february))
            val revised = corrected.copy(name = "Renamed loan", group = "Loans", installmentMinor = 15_000)
            val edit = F07Command.EditLoan("edit-terms", revised)
            store.execute(edit)
            rejects { store.execute(F07Command.EditLoan("change-opening", revised.copy(openingMinor = 50_001))) }
            rejects { store.execute(F07Command.EditLoan("change-frequency", revised.copy(intervalMonths = 2))) }
            rejects { store.execute(F07Command.EditLoan("shorten-term", revised.copy(remainingMonths = 1))) }
            val saved = store.snapshot("2027-03")
            assertEquals(revised, saved.debts.single().debt)
            assertEquals(36_000L, saved.debts.single().principalMinor)
            assertEquals(listOf(january, february), saved.debts.single().payments)
            assertEquals(mapOf("2027-01" to 0L, "2027-02" to 6_000L, "2027-03" to 15_000L),
                saved.installments.associate { it.nominalMonth to it.pendingMinor })
            store.execute(F07Command.VerifyBalance("verify-loan",
                CreditorBalance("loan-statement", original.id, "2027-03-01", 35_500, "March statement")))
            val fixture = finance.exportFixture()
            inDatabase { restored ->
                val copy = FinanceRepository(restored)
                copy.restoreFixture(fixture)
                assertEquals(store.snapshot("2027-03"), copy.commitments.snapshot("2027-03"))
                assertEquals(35_500L, copy.commitments.snapshot("2027-03").debts.single().principalMinor)
                assertEquals(create.requestId, copy.commitments.execute(create))
                assertEquals(correctOpening.requestId, copy.commitments.execute(correctOpening))
                assertEquals(edit.requestId, copy.commitments.execute(edit))
                val bad = JSONObject(fixture)
                val rows = bad.getJSONObject("workspace").getJSONObject("f07").getJSONArray("loanEdits")
                rows.getJSONObject(1).getJSONObject("debt").put("openingMinor", 50_001)
                rejects { copy.restoreFixture(bad.toString()) }
                assertEquals(fixture, copy.exportFixture())
            }
        }
    }

    @Test fun explicitLoanTermsSupersedeOnlyEarlierExtraPaymentOverrides() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000)
            val store = finance.commitments
            val loan = Debt("override-loan", "Loan", "Fixed", Currency.CRC, DebtKind.PERSONAL_LOAN,
                80_000, "2027-01-01", "2027-01-31", 10_000, 6)
            store.execute(F07Command.CreateDebt("open-override-loan", loan))
            store.execute(F07Command.PayDebt("january-extra", DebtPayment("jan-extra", loan.id, "cash",
                "2027-01-15", null, 2_000, 0, 0, actualNextInstallmentMinor = 8_000, actualRemainingMonths = 1)))
            val renamed = loan.copy(name = "Renamed loan", group = "Loans")
            store.execute(F07Command.EditLoan("rename-override-loan", renamed))
            val afterRename = store.snapshot("2027-04")
            assertEquals(mapOf("2027-01" to 10_000L, "2027-02" to 8_000L),
                afterRename.installments.associate { it.nominalMonth to it.expectedMinor })
            store.execute(F07Command.PayDebt("february-installment", DebtPayment("feb-scheduled", loan.id, "cash",
                "2027-02-28", "2027-02", 8_000, 0, 0)))
            store.execute(F07Command.EditLoan("revise-override-loan",
                renamed.copy(installmentMinor = 15_000, remainingMonths = 5)))
            val revised = store.snapshot("2027-04")
            assertEquals(70_000L, revised.debts.single().principalMinor)
            assertEquals("2027-05-31", revised.debts.single().projectedPayoffDate)
            assertEquals(0L, revised.installments.single { it.nominalMonth == "2027-02" }.pendingMinor)
            assertEquals(15_000L, revised.installments.single { it.nominalMonth == "2027-03" }.expectedMinor)
            store.execute(F07Command.PayDebt("march-extra", DebtPayment("mar-extra", loan.id, "cash",
                "2027-03-15", null, 2_000, 0, 0, actualNextInstallmentMinor = 12_000, actualRemainingMonths = 1)))
            val saved = store.snapshot("2027-05")
            assertEquals(12_000L, saved.installments.single { it.nominalMonth == "2027-04" }.expectedMinor)
            assertEquals("2027-04-30", saved.debts.single().projectedPayoffDate)
            inDatabase { restored ->
                val copy = FinanceRepository(restored)
                copy.restoreFixture(finance.exportFixture())
                assertEquals(saved, copy.commitments.snapshot("2027-05"))
            }
        }
    }

    @Test fun mortgageMaturityKeepsTheExactDateAndEditsSurviveRestore() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            val store = finance.commitments
            val debt = Debt(
                "mortgage", "Mortgage", "Fixed", Currency.CRC, DebtKind.MORTGAGE,
                30_000, "2027-01-01", "2027-01-31", 10_000, 3,
                maturityDate = "2027-04-17",
            )
            val create = F07Command.CreateDebt("create-mortgage", debt)
            store.execute(create)
            assertEquals("2027-04-17", store.snapshot("2027-04").debts.single().debt.maturityDate)
            assertEquals(3, store.snapshot("2027-04").installments.size)
            val edit = F07Command.UpdateDebtMaturity("change-maturity", debt.id, "2027-06-19")
            store.execute(edit)
            assertEquals(edit.requestId, store.execute(edit))
            val saved = store.snapshot("2027-06")
            assertEquals("2027-06-19", saved.debts.single().debt.maturityDate)
            assertEquals(5, saved.installments.size)
            assertEquals(debt.openingMinor, saved.debts.single().principalMinor)
            inDatabase { restored ->
                val copy = FinanceRepository(restored)
                copy.restoreFixture(finance.exportFixture())
                assertEquals(saved, copy.commitments.snapshot("2027-06"))
                assertEquals(create.requestId, copy.commitments.execute(create))
                assertEquals(edit.requestId, copy.commitments.execute(edit))
            }
        }
    }

    @Test fun mortgageEstimatesHandleCommaRateAndRecurringCharges() = runBlocking {
        inDatabase { db ->
            val store = FinanceRepository(db).commitments
            val rate = normalizedDebtRate("12,0")
            assertEquals("12.0", rate?.toPlainString())
            assertEquals(28_822L, debtPrincipalFromPayments(9_800, 9_800, 3, rate))
            val estimate = checkNotNull(debtPayoff(25_000, 9_800, rate, 600))
            assertEquals(3, estimate.installments)
            val debt = Debt(
                "estimated", "Mortgage", "Fixed", Currency.CRC, DebtKind.MORTGAGE,
                25_000, "2027-01-01", "2027-01-31", 10_000, estimate.installments,
                annualRatePercent = "12,0", amortization = DebtAmortization.FIXED_MONTHLY,
                estimateTermFromBalance = true, installmentChargesMinor = 200,
            )
            store.execute(F07Command.CreateDebt("estimated-mortgage", debt))
            val saved = store.snapshot("2027-04")
            assertEquals(3, saved.debts.single().projectedRemainingMonths)
            assertEquals(estimate.finalPaymentMinor + 200, saved.installments.last().pendingMinor)
            try {
                store.execute(F07Command.CreateDebt("interest-only-mortgage",
                    debt.copy(id = "interest-only", installmentMinor = 450)))
                fail("Expected a payment and rate conflict")
            } catch (error: DomainFailure.Invalid) {
                assertEquals(DEBT_PAYMENT_INTEREST, error.message)
            }
        }
    }

    @Test fun remainingMortgageInstallmentsFollowTheirNominalMonthAndPaymentStatus() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000)
            val store = finance.commitments
            val debt = Debt(
                "mortgage-progress", "Mortgage", "Fixed", Currency.CRC, DebtKind.MORTGAGE,
                30_000, "2027-01-01", "2027-01-15", 10_000, 3, estimateTermFromBalance = true,
            )
            store.execute(F07Command.CreateDebt("create-progress-mortgage", debt))
            suspend fun pay(id: String, date: String, month: String, principal: Long) {
                store.execute(F07Command.PayDebt(id, DebtPayment(id, debt.id, "cash", date, month, principal, 0, 0)))
            }
            suspend fun checkPending(vararg months: String) {
                val snapshot = store.snapshot("2027-03")
                assertEquals(months.toList(), snapshot.installments.filter { it.pendingMinor > 0 }.map { it.nominalMonth })
                assertEquals(months.size, snapshot.debts.single().projectedRemainingMonths)
                assertEquals(months.lastOrNull()?.let { "$it-15" }, snapshot.debts.single().projectedPayoffDate)
            }
            checkPending("2027-01", "2027-02", "2027-03")
            pay("early-feb-part", "2027-01-10", "2027-02", 4_000)
            checkPending("2027-01", "2027-02", "2027-03")
            pay("early-feb-rest", "2027-01-12", "2027-02", 6_000)
            checkPending("2027-01", "2027-03")
            pay("late-jan", "2027-02-15", "2027-01", 10_000)
            checkPending("2027-03")
            pay("on-time-mar", "2027-03-15", "2027-03", 10_000)
            checkPending()
        }
    }

    @Test fun t08DebtPaymentPostsComponentsOnceClosesAndRestores() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 100_000_000)
            val store = finance.commitments
            val debt = Debt("loan", "Term loan", "Fixed", Currency.CRC, DebtKind.INSTALLMENT, 30_000_000,
                "2027-01-01", "2027-01-31", 5_000_000, 3, extraPaymentPolicy = ExtraPaymentPolicy.REDUCE_TERM)
            store.execute(F07Command.CreateDebt("create-loan", debt))
            val january = DebtPayment("jan-payment", debt.id, "cash", "2027-01-31", "2027-01", 4_000_000, 1_000_000, 0)
            val first = F07Command.PayDebt("jan-request", january)
            assertEquals(5_000_000L, finance.planning.snapshot("2027-01").occurrences.single().pendingMinor)
            assertEquals(first.requestId, store.execute(first))
            assertEquals(first.requestId, store.execute(first))
            assertEquals(26_000_000L, store.snapshot("2027-01").debts.single().principalMinor)
            assertEquals(95_000_000L, finance.workspace.snapshot().accounts.single().balanceMinor)
            assertEquals(1_000_000L, db.ledger().transactions().sumOf { it.expenseMinor })
            assertEquals(0L, finance.planning.snapshot("2027-01").occurrences.single().pendingMinor)
            assertEquals(5_000_000L, finance.planning.snapshot("2027-01").comparisons.single().actualMinor)
            val extra = DebtPayment("extra-payment", debt.id, "cash", "2027-02-02", null, 20_000_000, 0, 0, actualRemainingMonths = 1)
            store.execute(F07Command.PayDebt("extra-request", extra))
            assertEquals(20_000_000L, finance.planning.snapshot("2027-02").comparisons.single().actualMinor)
            store.execute(F07Command.VerifyBalance("verify", CreditorBalance("notice", debt.id, "2027-02-03", 5_500_000, "Synthetic statement")))
            val final = DebtPayment("last", debt.id, "cash", "2027-03-31", "2027-03", 5_500_000, 15_000, 10_000)
            store.execute(F07Command.PayDebt("last-request", final))
            val closed = store.snapshot("2027-03")
            assertEquals(0L, closed.debts.single().principalMinor)
            assertEquals(5_525_000L, closed.installments.single { it.nominalMonth == "2027-03" }.paidMinor)
            assertTrue(closed.installments.all { it.pendingMinor == 0L })
            store.execute(F07Command.VoidDebtPayment("reverse-last", final.id, "Correct payment"))
            assertEquals(5_500_000L, store.snapshot("2027-03").debts.single().principalMinor)
            assertEquals(5_000_000L, finance.planning.snapshot("2027-03").occurrences.single { it.nominalMonth == "2027-03" }.pendingMinor)
            val fixture = finance.exportFixture()
            inDatabase { restored ->
                val copy = FinanceRepository(restored)
                copy.restoreFixture(fixture)
                assertEquals(store.snapshot("2027-03"), copy.commitments.snapshot("2027-03"))
                assertEquals(first.requestId, copy.commitments.execute(first))
                val bad = JSONObject(fixture)
                bad.getJSONObject("workspace").getJSONObject("f07").getJSONArray("payments")
                    .getJSONObject(0).put("principalMinor", 4_000_001)
                rejects { copy.restoreFixture(bad.toString()) }
                assertEquals(fixture, copy.exportFixture())
            }
        }
    }

    @Test fun t09AndX07ReserveFundingPreservesCashAndTracksTheWithdrawalSourceMonth() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("a", 40_000_000)
            finance.cash("b", 10_000_000)
            val store = finance.commitments
            val goal = SavingGoal("protected", "Savings", "Fixed", Currency.CRC, 100_000_000, "2027-12-31", 1, 8_000_000)
            store.execute(F07Command.SaveGoal("goal", goal))
            suspend fun event(id: String, action: SavingAction, account: String, minor: Long, date: String, to: String? = null) {
                store.execute(F07Command.MoveSaving(id, SavingEvent(id, action, goal.id, account, date, minor, destinationAccountId = to)))
            }
            event("prior-a", SavingAction.CONTRIBUTE, "a", 8_000_000, "2027-01-01")
            event("prior-b", SavingAction.CONTRIBUTE, "b", 2_000_000, "2027-01-01")
            event("monthly", SavingAction.CONTRIBUTE, "a", 3_000_000, "2027-02-01")
            event("move", SavingAction.TRANSFER, "a", 1_000_000, "2027-02-02", "b")
            val allocated = store.snapshot("2027-02").savings.single()
            val liquid = finance.workspace.snapshot().accounts.sumOf { it.unassignedMinor }
            val pending = CommitmentMath.pendingSaving(checkNotNull(goal.monthlyMinor), allocated.contributedThisMonthMinor)
            val beforeSavings = liquid + 45_000_000L - 40_000_000L - 12_000_000L - 3_000_000L
            assertEquals(37_000_000L, liquid)
            assertEquals(5_000_000L, pending)
            assertEquals(22_000_000L, CommitmentMath.remainingMargin(beforeSavings, pending))
            assertEquals(2, allocated.accounts.size)
            event("old-withdrawal", SavingAction.WITHDRAW, "b", 1_000_000, "2027-02-03")
            assertEquals(3_000_000L, store.snapshot("2027-02").savings.single().contributedThisMonthMinor)
            event("current-withdrawal", SavingAction.WITHDRAW, "a", 8_000_000, "2027-02-04")
            assertEquals(2_000_000L, store.snapshot("2027-02").savings.single().contributedThisMonthMinor)
            assertEquals(0L, db.ledger().transactions().sumOf { it.expenseMinor })
            rejects { finance.workspace.execute(F05Command.FundReserve("untracked", "a", savingPurpose(goal.id), goal.name, 1)) }
        }
    }

    @Test fun t23AndT24ProjectUsesOneExpenseAndVisualGroupStaysIndependent() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            finance.cash("cash", 20_000_000)
            val store = finance.commitments
            val goal = SavingGoal("reserve", "Project savings", "Fixed", Currency.CRC, 10_000_000, "2027-12-31", 1, 3_000_000)
            store.execute(F07Command.SaveGoal("goal", goal))
            store.execute(F07Command.MoveSaving("contribute", SavingEvent("contribute", SavingAction.CONTRIBUTE, goal.id, "cash", "2027-02-01", 3_000_000)))
            store.execute(F07Command.MoveSaving("external", SavingEvent("external", SavingAction.EXTERNAL, goal.id, "cash", "2027-02-02", 300_000, recipient = "Outside recipient")))
            store.execute(F07Command.SaveProject("project", Project("project", "Education", "Projects", Currency.CRC, 10_000_000, goal.id)))
            store.execute(F07Command.SaveProjectItem("item", ProjectItem("item", "project", "Deposit", 5_000_000)))
            val household = RecurringTemplate("home", 1, "Household", "Fixed", PlanNature.FIXED, 10_000_000, Currency.CRC,
                "2027-02", householdTotalMinor = 10_000_000, ownPercent = "50")
            finance.planning.execute(F06Command.SaveTemplate("home", household))
            finance.planning.execute(F06Command.OpenPeriod("open", "2027-02"))
            val payment = F07Command.RecordProjectPayment("deposit", "item", "cash", "2027-02-10", 5_000_000)
            store.execute(payment)
            store.execute(payment)
            val project = store.snapshot("2027-02").projects.single()
            assertEquals(5_000_000L, project.items.single().actualMinor)
            assertEquals(0L, project.fundedMinor)
            assertEquals(5_300_000L, db.ledger().transactions().sumOf { it.expenseMinor })
            val plan = finance.planning.snapshot("2027-02")
            assertEquals(5_000_000L, plan.occurrences.single().pendingMinor)
            assertEquals(3_000_000L, plan.comparisons.single { it.nature == PlanNature.SAVING }.consumptionMinor)
            assertEquals(300_000L, plan.comparisons.single { it.group == "Fixed" && it.nature == PlanNature.FIXED }.actualMinor)
            assertEquals(5_000_000L, plan.comparisons.single { it.group == "Projects" }.actualMinor)
            val op = project.items.single().payments.single().operationId
            rejects { finance.planning.execute(F06Command.LinkPayment("double-use", plan.occurrences.single().id, op)) }
        }
    }

    @Test fun cardStatementsLinkTheirOwnPurchasesPaymentsAndEvidence() = runBlocking {
        inDatabase { db ->
            val finance = FinanceRepository(db)
            val store = finance.commitments
            finance.cash("cash", 200_000)
            finance.workspace.execute(F05Command.CreateAccount("card", "card", "card", "Card", Currency.CRC, "LIABILITY", -20_000, "2026-01-01"))
            finance.workspace.execute(F05Command.Record("purchase", "card", "CREDIT_PURCHASE", 50_000, "2027-02-03", "Merchant", "Category"))
            finance.workspace.execute(F05Command.CreateHold("hold", "card", 1_000, "Hold", "2027-02-25"))
            store.execute(F07Command.SaveStatement("statement", CreditStatement("statement", "card", "2027-02-20", "2027-03-03", 70_000, listOf("purchase"))))
            finance.workspace.execute(F05Command.Transfer("payment", "cash", "card", 55_000, 55_000, "2027-02-22",
                creditAllocations = listOf(CreditPaymentAllocation("opening:card", 20_000), CreditPaymentAllocation("purchase", 35_000))))
            store.execute(F07Command.LinkStatementPayment("link", "statement", "payment"))
            store.execute(F07Command.LinkCreditEvidence("evidence", CreditEvidence("mail-ref", "card", "purchase", CreditEvidenceKind.PURCHASE, "Synthetic reference")))
            rejects { store.execute(F07Command.LinkCreditEvidence("wrong", CreditEvidence("wrong", "card", "payment", CreditEvidenceKind.PURCHASE, "Wrong kind"))) }
            val snapshot = store.snapshot("2027-02")
            assertEquals(15_000L, snapshot.statements.single().pendingMinor)
            assertEquals(listOf("hold"), snapshot.statements.single().pendingHoldIds)
            assertEquals("purchase", snapshot.evidence.single().operationId)
            assertEquals(50_000L, db.ledger().transactions().sumOf { it.expenseMinor })
        }
    }
}
