package com.darkmatter.ilmok

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.darkmatter.ilmok.asana.AsanaFields
import com.darkmatter.ilmok.design.*
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun InboxFilterBar(spaces: List<Workspace>, selected: WorkspaceKey, filtered: Boolean,
    switch: (WorkspaceKey) -> Unit, edit: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = Space.regular, vertical = Space.small),
        horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        if (spaces.isNotEmpty()) {
            val all = stringResource(Res.string.all_workspaces)
            val choices = listOf(Workspace(WorkspaceKey.allAsana, all)) + spaces
            Choice(choices.find { it.key == selected }?.name ?: all, choices, { it.name }) { switch(it.key) }
        }
        Action(stringResource(if (filtered) Res.string.filters_active else Res.string.inbox_filters), Symbol.Settings, edit)
    }
}

@Composable
private fun <T> Choice(label: String, choices: List<T>, title: @Composable (T) -> String, select: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Action(label, Symbol.Menu, { open = true })
        DropdownMenu(open, { open = false }) {
            choices.forEach { value ->
                DropdownMenuItem(text = { Text(title(value)) }, onClick = { open = false; select(value) })
            }
        }
    }
}

@Composable
internal fun fieldName(key: String, name: String): String = when (key) {
    AsanaFields.tags -> stringResource(Res.string.predicate_tags)
    AsanaFields.taskType -> stringResource(Res.string.asana_task_type)
    AsanaFields.subtask -> stringResource(Res.string.asana_subtask)
    else -> name.ifBlank { key }
}

@Composable
internal fun fieldValue(key: String, value: String): String = when (key) {
    AsanaFields.subtask -> stringResource(if (value == "true") Res.string.predicate_true else Res.string.predicate_false)
    AsanaFields.taskType -> when (value) {
        "approval" -> stringResource(Res.string.predicate_approval)
        "milestone" -> stringResource(Res.string.predicate_milestone)
        "default_task" -> stringResource(Res.string.predicate_default_task)
        "custom" -> stringResource(Res.string.predicate_custom)
        else -> value
    }
    else -> value
}

@Composable
internal fun LocalFieldFilters(inbox: List<Issue>, selected: Map<String, String?>, update: (Map<String, String?>) -> Unit) {
    val catalog = remember(inbox) {
        val names = mutableMapOf<String, String>()
        val values = mutableMapOf<String, MutableMap<String, String>>()
        for (issue in inbox) for ((key, field) in issue.fields) {
            names[key] = field.name
            values.getOrPut(key) { mutableMapOf() }.putAll(field.values)
        }
        names.mapValues { (key, name) -> IssueField(name, values.getValue(key)) }
    }
    val labels = catalog.mapValues { (key, field) -> fieldName(key, field.name) }
    val duplicates = labels.values.groupingBy { it }.eachCount()
    val choices = labels.map { (key, label) ->
        Ref(key, if (duplicates.getValue(label) > 1) "$label (${key.substringAfter(':')})" else label)
    }.sortedBy { it.name }
    var adding by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<String?>(null) }
    Caption(stringResource(Res.string.synced_fields))
    for ((key, value) in selected) {
        val name = choices.find { it.id == key }?.name ?: fieldName(key, "")
        val label = value?.let { fieldValue(key, catalog[key]?.values?.get(it) ?: it) } ?: stringResource(Res.string.field_unset)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.field_and_value, name, label), Modifier.weight(1f))
            IconAction(stringResource(Res.string.remove_filter, name), Symbol.Close) { update(selected - key) }
        }
    }
    if (choices.isEmpty()) Caption(stringResource(Res.string.no_synced_fields))
    else Action(stringResource(Res.string.add_filter), Symbol.Plus, { picked = null; adding = true })
    if (adding) {
        val key = picked
        if (key == null || key !in catalog) {
            FieldPicker(stringResource(Res.string.pick_field), choices, { adding = false }) { picked = it.id }
        } else {
            val values = catalog.getValue(key).values.map { (id, name) -> Ref(id, fieldValue(key, name)) }.sortedBy { it.name }
            FieldPicker(choices.first { it.id == key }.name, values, { adding = false }, unset = {
                update(selected + (key to null)); adding = false
            }) { update(selected + (key to it.id)); adding = false }
        }
    }
}

@Composable
private fun FieldPicker(title: String, choices: List<Ref>, close: () -> Unit, unset: (() -> Unit)? = null, pick: (Ref) -> Unit) {
    var query by remember(title) { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SearchBox(query, { query = it }, stringResource(Res.string.search_list, title), Modifier.fillMaxWidth())
            val matches = choices.filter { it.name.contains(query, ignoreCase = true) }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                if (unset != null && query.isBlank()) item {
                    DropdownMenuItem(text = { Text(stringResource(Res.string.field_unset)) }, onClick = unset)
                }
                items(matches, key = { it.id }) { value ->
                    DropdownMenuItem(text = { Text(value.name) }, onClick = { pick(value) })
                }
                if (query.isNotBlank() && matches.isEmpty()) item { Caption(stringResource(Res.string.no_choices)) }
            }
        }
    }, confirmButton = { TextButton(close) { Text(stringResource(Res.string.close)) } })
}
