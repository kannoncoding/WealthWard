package io.github.kannoncoding.wealthward.data

import io.github.kannoncoding.wealthward.domain.*
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

internal fun projectFundId(projectId: String) = "project-fund:$projectId"
internal fun Project.fundPurpose() = goalId?.let(::savingPurpose) ?: projectFundId(id)

private fun JSONObject.fundProfile(id: String) = optJSONObject("reserveFundProfiles")?.optJSONObject(id)

internal fun JSONObject.editedGoal(goal: SavingGoal): SavingGoal {
    val profile = fundProfile(savingPurpose(goal.id)) ?: return goal
    return goal.copy(
        name = profile.optString("name", goal.name),
        group = profile.optString("group", goal.group),
        targetMinor = profile.optLong("targetMinor", goal.targetMinor),
        targetDate = if (profile.has("targetDate")) profile.f07Text("targetDate") else goal.targetDate,
        priority = profile.optInt("priority", goal.priority),
        monthlyMinor = if (profile.has("monthlyMinor")) profile.f07OptionalLong("monthlyMinor") else goal.monthlyMinor,
        extraIncomeId = if (profile.has("extraIncomeId")) profile.f07Text("extraIncomeId") else goal.extraIncomeId,
    )
}

internal fun JSONObject.validateScheduledIncomeLink(incomeId: String, currency: Currency, fundId: String) {
    val source = optJSONObject("f06")?.savingsIncomeSources().orEmpty().find { it.id == incomeId }
    if (source == null || source.currency != currency || source.paused ||
        commitments().f07Rows("goals").map { editedGoal(it.savingGoal()) }.any {
            val id = savingPurpose(it.id)
            id != fundId && !fundIsArchived(id) && it.extraIncomeId == incomeId
        })
        f07Invalid("Select an active same-currency income that has no linked savings goal.")
}

internal fun JSONObject.editedProject(project: Project): Project {
    val profile = fundProfile(projectFundId(project.id)) ?: return project
    return project.copy(
        name = profile.optString("name", project.name),
        group = profile.optString("group", project.group),
        targetMinor = profile.optLong("targetMinor", project.targetMinor),
    )
}

internal fun JSONObject.reserveBalances(): List<ReserveBalance> = f07Rows("reserves").map { row ->
    val purpose = row.getString("purposeId")
    ReserveBalance(row.getString("accountId"), purpose,
        fundProfile(purpose)?.optString("name", row.getString("name")) ?: row.getString("name"),
        row.f07Long("minor"))
}

/** The ledger owns every balance. Goal and project records only supply identity and planning details. */
internal fun JSONObject.reserveFunds(balances: List<ReserveBalance> = reserveBalances()): List<ReserveFund> {
    val commitments = commitments()
    val byPurpose = balances.groupBy { it.purposeId }
    fun fund(id: String, purpose: String, name: String, kind: ReserveFundKind): ReserveFund {
        val profile = fundProfile(id)
        val accounts = byPurpose[purpose].orEmpty()
        val preferred = if (profile?.has("preferredAccountId") == true) profile.f07Text("preferredAccountId")
            else accounts.filter { it.minor > 0 }.singleOrNull()?.accountId ?: accounts.singleOrNull()?.accountId
        return ReserveFund(id, purpose, profile?.optString("name", name) ?: name, kind, accounts,
            preferred, profile?.optBoolean("archived") == true && accounts.all { it.minor == 0L })
    }
    val savings = commitments.f07Rows("goals").map { editedGoal(it.savingGoal()) }.map {
        fund(savingPurpose(it.id), savingPurpose(it.id), it.name, ReserveFundKind.SAVING)
            .copy(currency = it.currency, group = it.group, targetMinor = it.targetMinor, targetDate = it.targetDate,
                priority = it.priority, monthlyMinor = it.monthlyMinor)
    }
    val projects = commitments.f07Rows("projects").map { editedProject(it.project()) }.map {
        fund(projectFundId(it.id), it.fundPurpose(), it.name, ReserveFundKind.PROJECT)
            .copy(currency = it.currency, group = it.group, targetMinor = it.targetMinor,
                archived = fundIsArchived(projectFundId(it.id)))
    }
    val known = (savings + projects).map { it.id }.toSet()
    val purposes = byPurpose.filterKeys { it !in known }.map { (id, rows) ->
        fund(id, id, rows.first().name, ReserveFundKind.PURPOSE)
    }
    return purposes + savings + projects
}

internal fun JSONObject.fundIsArchived(purposeId: String): Boolean =
    fundProfile(purposeId)?.optBoolean("archived") == true &&
        reserveBalances().none { it.purposeId == purposeId && it.minor != 0L }

internal fun JSONObject.editReserveFund(id: String, details: ReserveFundDetails, accounts: List<AccountDetail>) {
    val fund = reserveFunds().find { it.id == id && !it.archived } ?: f07Invalid("Unknown active fund")
    if (details.name.isBlank()) f07Invalid("Enter a fund name")
    details.preferredAccountId?.let { accountId ->
        if (accounts.none { it.id == accountId && it.kind == "CASH" && !it.archived &&
            (fund.currency == null || it.currency == fund.currency) }) f07Invalid("Choose an eligible fund account")
    }
    if (fund.kind != ReserveFundKind.PURPOSE &&
        (details.group.isNullOrBlank() || (details.targetMinor ?: 0L) <= 0L)) f07Invalid("Enter a group and a positive target")
    if (fund.kind == ReserveFundKind.SAVING) {
        if ((details.priority ?: 0) <= 0 || (details.monthlyMinor ?: 0L) < 0L)
            f07Invalid("Enter valid savings planning details")
        details.targetDate?.let(LocalDate::parse)
        details.extraIncomeId?.takeIf { it.isNotBlank() }?.let { incomeId ->
            validateScheduledIncomeLink(incomeId, checkNotNull(fund.currency), id)
        }
    }
    val profile = ensureFundProfile(id).put("name", details.name.trim())
        .put("preferredAccountId", details.preferredAccountId ?: JSONObject.NULL)
    if (fund.kind != ReserveFundKind.PURPOSE) {
        profile.put("group", details.group).put("targetMinor", details.targetMinor)
    }
    if (fund.kind == ReserveFundKind.SAVING) {
        profile.put("targetDate", details.targetDate ?: JSONObject.NULL).put("priority", details.priority).put("monthlyMinor", details.monthlyMinor ?: JSONObject.NULL)
        details.extraIncomeId?.let { profile.put("extraIncomeId", it.takeIf(String::isNotBlank) ?: JSONObject.NULL) }
    }
}

internal fun JSONObject.archiveReserveFund(id: String) {
    val fund = reserveFunds().find { it.id == id && !it.archived } ?: f07Invalid("Unknown active fund")
    if (fund.balances.any { it.minor != 0L }) f07Invalid("Release the reserved funds before deleting")
    ensureFundProfile(id).put("archived", true)
}

private fun JSONObject.ensureFundProfile(id: String): JSONObject {
    val profiles = optJSONObject("reserveFundProfiles") ?: JSONObject().also { put("reserveFundProfiles", it) }
    return profiles.optJSONObject(id) ?: JSONObject().also { profiles.put(id, it) }
}
