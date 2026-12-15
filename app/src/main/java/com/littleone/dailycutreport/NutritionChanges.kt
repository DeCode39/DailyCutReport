package com.littleone.dailycutreport

/** Only changes which can alter the nutrition of historical entries need a second look. */
internal fun ProductWithExtras.nutritionChanges(
    updated: ProductEntity,
    newExtras: List<ProductExtraNutrientEntity>
): List<String> = buildList {
    fun change(label: String, before: Double, after: Double, unit: String) {
        if (before != after) add("$label: ${before.toEntryText()} → ${after.toEntryText()} $unit")
    }
    fun ProductEntity.basis(): String {
        val spec = quantitySpec()
        return spec.measurePerServing?.let { "${it.toEntryText()} ${spec.measureUnit?.shortLabel.orEmpty()}" } ?: "1 serving"
    }
    if (product.basis() != updated.basis()) add("Basis: ${product.basis()} → ${updated.basis()}")
    change("Calories", product.calories, updated.calories, "kcal")
    change("Protein", product.proteinG, updated.proteinG, "g")
    change("Sodium", product.sodiumMg, updated.sodiumMg, "mg")
    change("Carbs", product.carbsG, updated.carbsG, "g")
    change("Fat", product.fatG, updated.fatG, "g")
    change("Sugar", product.sugarG, updated.sugarG, "g")
    change("Fiber", product.fiberG, updated.fiberG, "g")
    change("Saturated fat", product.saturatedFatG, updated.saturatedFatG, "g")
    fun ProductExtraNutrientEntity?.label() = this?.let { "${it.value.toEntryText()} ${it.unit}" } ?: "—"
    val old = extras.associateBy { it.name }
    val new = newExtras.associateBy { it.name }
    for (name in old.keys + new.keys) {
        if (old[name] != new[name]) add("$name: ${old[name].label()} → ${new[name].label()}")
    }
}
