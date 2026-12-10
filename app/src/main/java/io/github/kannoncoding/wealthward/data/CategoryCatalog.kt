package io.github.kannoncoding.wealthward.data

import io.github.kannoncoding.wealthward.domain.DomainFailure
import io.github.kannoncoding.wealthward.domain.LedgerCategory
import io.github.kannoncoding.wealthward.domain.PlanNature
import io.github.kannoncoding.wealthward.domain.categoryId
import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator
import java.util.Locale

private fun JSONObject.categoryRows(key: String): List<JSONObject> =
 optJSONArray(key)?.let { list -> List(list.length()) { list.getJSONObject(it) } }.orEmpty()

internal fun JSONObject.categoryCatalog(): List<LedgerCategory> {
 val catalog = linkedMapOf<String, LedgerCategory>()
 fun add(label: String) {
  val name = label.trim()
  if (name.isNotEmpty()) {
   val id = categoryId(name)
   catalog.putIfAbsent(id, LedgerCategory(id, name))
  }
 }
 categoryRows("categories").forEach { add(it.getString("name")) }
 categoryRows("operations").forEach { operation ->
  if (operation.getString("type") in setOf("EXPENSE", "INCOME", "CREDIT_PURCHASE")) {
   add(operation.getString("category"))
   operation.categoryRows("splits").forEach { add(it.getString("category")) }
  }
 }
 optJSONObject("f06")?.let { planning ->
  planning.categoryRows("plans").forEach { plan ->
   plan.categoryRows("rows").filter { it.getString("nature") in setOf(PlanNature.VARIABLE_NEED.name, PlanNature.FREE.name) }
    .forEach { add(it.getString("name")) }
  }
  planning.categoryRows("templates").filter { it.getString("nature") in setOf(PlanNature.FIXED.name, PlanNature.SUBSCRIPTION.name) }
   .forEach { add(if (it.isNull("category")) it.getString("name") else it.getString("category")) }
 }
 return catalog.values.filterNot { it.id in deletedCategoryIds() }
}

internal fun JSONObject.saveCategoryCatalog() {
 val categories = categoryCatalog()
 if (categories.isEmpty() && !has("categories")) return
 put("categories", JSONArray(categories.map { JSONObject().put("id", it.id).put("name", it.name) }))
}

internal fun JSONObject.savedCategoryOrder(): List<String> =
 optJSONArray("categoryOrder")?.let { ids -> List(ids.length()) { ids.getString(it) } }.orEmpty()

internal fun JSONObject.orderedCategories(): List<LedgerCategory> {
 val catalog = categoryCatalog()
 if (!optBoolean("customCategoryOrder")) {
  val collator = Collator.getInstance(Locale.forLanguageTag("es")).apply { strength = Collator.SECONDARY }
  return catalog.sortedWith { first, second -> collator.compare(first.name, second.name) }
 }
 val order = savedCategoryOrder().withIndex().associate { it.value to it.index }
 return catalog.sortedBy { order[it.id] ?: Int.MAX_VALUE }
}

internal fun JSONObject.reorderCategories(ids: List<String>) {
 val current = categoryCatalog().map { it.id }
 if (ids.isEmpty() || ids.distinct().size != ids.size || !current.containsAll(ids))
  throw DomainFailure.Invalid("Las categorías cambiaron. Volvé a abrir el orden.")
 put("categoryOrder", JSONArray(ids + current.filterNot { it in ids }))
 put("customCategoryOrder", true)
}

private fun JSONObject.deletedCategoryIds(): Set<String> {
 if (!has("deletedCategories")) return emptySet()
 val rows = getJSONArray("deletedCategories")
 return List(rows.length()) { rows.getString(it) }.toSet()
}

internal fun JSONObject.deleteCategory(id: String) {
 if (categoryCatalog().none { it.id == id }) throw DomainFailure.Invalid("Categoría no encontrada.")
 put("deletedCategories", JSONArray((deletedCategoryIds() + id).sorted()))
 if (has("categoryOrder")) put("categoryOrder", JSONArray(savedCategoryOrder().filterNot { it == id }))
}

internal fun JSONObject.validateCategoryCatalog() {
 deletedCategoryIds()
 if (has("customCategoryOrder") && get("customCategoryOrder") !is Boolean)
  throw DomainFailure.Invalid("Invalid category order")
 if (has("categoryOrder")) {
  getJSONArray("categoryOrder")
  val order = savedCategoryOrder()
  if (order.any { it.isBlank() } || order.distinct().size != order.size)
   throw DomainFailure.Invalid("Invalid category order")
 }
 if (!has("categories")) return
 val rows = getJSONArray("categories")
 val ids = mutableSetOf<String>()
 for (index in 0 until rows.length()) {
  val row = rows.getJSONObject(index)
  val id = row.getString("id")
  val name = row.get("name") as? String ?: throw DomainFailure.Invalid("Invalid category catalog")
  if (name.isBlank() || name != name.trim() || id != categoryId(name) || !ids.add(id))
   throw DomainFailure.Invalid("Invalid category catalog")
 }
}


internal fun JSONObject.renameCategory(id: String, requestedName: String) {
 val catalog = categoryCatalog()
 val source = catalog.find { it.id == id } ?: throw DomainFailure.Invalid("Categoría no encontrada.")
 val name = requestedName.trim()
 if (name.isBlank()) throw DomainFailure.Invalid("Ingresá un nombre para la categoría.")
 val target = categoryId(name)
 if (catalog.any { it.id == target && it.id != id })
  throw DomainFailure.Invalid("Ya existe una categoría con ese nombre.")

 fun JSONObject.renameField(key: String) {
  val label = optString(key)
  if (categoryId(label) == source.id) put(key, name)
 }

 categoryRows("categories").find { it.getString("id") == id }?.put("id", target)?.put("name", name)
 if (has("categoryOrder")) put("categoryOrder", JSONArray(savedCategoryOrder().map { if (it == id) target else it }.distinct()))
 categoryRows("operations").filter { it.getString("type") in setOf("EXPENSE", "INCOME", "CREDIT_PURCHASE") }
  .forEach { operation ->
   operation.renameField("category")
   operation.categoryRows("splits").forEach { it.renameField("category") }
  }
 optJSONObject("f06")?.let { planning ->
  planning.categoryRows("plans").forEach { plan ->
   val rows = plan.categoryRows("rows").filter {
    it.getString("nature") in setOf(PlanNature.VARIABLE_NEED.name, PlanNature.FREE.name) &&
     categoryId(it.getString("name")) == id
   }
   if (rows.groupBy { it.getString("currency") }.values.any { it.size > 1 })
    throw DomainFailure.Invalid("La categoría pertenece a varios grupos del mismo presupuesto histórico.")
   rows.forEach { it.renameField("name") }
  }
  planning.categoryRows("templates").filter { it.getString("nature") in setOf(PlanNature.FIXED.name, PlanNature.SUBSCRIPTION.name) }
   .forEach { template ->
    if (template.isNull("category")) {
     if (categoryId(template.getString("name")) == id) template.put("category", name)
    } else template.renameField("category")
   }
 }
}
