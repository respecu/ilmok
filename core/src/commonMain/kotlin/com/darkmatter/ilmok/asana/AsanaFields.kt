package com.darkmatter.ilmok.asana

import com.darkmatter.ilmok.domain.SavedView

object AsanaFields {
    const val tags = "tags"
    const val taskType = "task_type"
    const val subtask = "subtask"
    fun custom(id: String) = "custom:$id"

    /** Translate saved predicates only when a local comparison has the same meaning. */
    fun restore(view: SavedView): SavedView {
        if (view.providerFilters.isEmpty()) return view
        val selections = view.fieldSelections.toMutableMap()
        val unsupported = view.providerFilters.toMutableMap()
        for ((predicate, value) in view.providerFilters) {
            val parts = predicate.split('.')
            val selection = when {
                predicate in setOf("tags.any", "tags.all") && ',' !in value -> tags to value
                predicate == "resource_subtype" -> taskType to value
                predicate == "is_subtask" -> subtask to value
                parts.size == 3 && parts.first() == "custom_fields" && parts.last() == "value" -> custom(parts[1]) to value
                parts.size == 3 && parts.first() == "custom_fields" && parts.last() == "is_set" && value == "false" -> custom(parts[1]) to null
                else -> continue
            }
            if (selection.first in selections && selections[selection.first] != selection.second) continue
            selections[selection.first] = selection.second
            unsupported.remove(predicate)
        }
        return view.copy(providerFilters = unsupported, fieldSelections = selections)
    }
}
