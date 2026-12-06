package com.darkmatter.ilmok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.darkmatter.ilmok.design.Action
import com.darkmatter.ilmok.design.Caption
import com.darkmatter.ilmok.design.Glyph
import com.darkmatter.ilmok.design.Space
import com.darkmatter.ilmok.design.Symbol
import com.darkmatter.ilmok.domain.ReviewAgent
import ilmok.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ReviewAgent.label() = stringResource(when (this) {
    ReviewAgent.CLAUDE -> Res.string.review_agent_claude
    ReviewAgent.CODEX -> Res.string.review_agent_codex
    ReviewAgent.ANTIGRAVITY -> Res.string.review_agent_antigravity
})

@Composable
internal fun ReviewValue(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
        Caption(label)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun <T> ReviewChoice(
    label: String,
    selected: T,
    choices: List<T>,
    name: @Composable (T) -> String,
    select: (T) -> Unit,
    enabled: Boolean = true,
    description: ((T) -> String)? = null,
) {
    if (choices.size == 1) {
        ReviewValue(label, name(selected))
        description?.invoke(selected)?.takeIf { it.isNotBlank() }?.let { Caption(it) }
        return
    }
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
        Caption(label)
        Box {
            Action(name(selected), Symbol.Menu, { open = true }, enabled = enabled)
            DropdownMenu(open && enabled, { open = false }) {
                for (choice in choices) {
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(name(choice))
                                description?.invoke(choice)?.takeIf { it.isNotBlank() }?.let { Caption(it) }
                            }
                        },
                        trailingIcon = { if (choice == selected) Glyph(Symbol.Check) },
                        onClick = { open = false; select(choice) },
                    )
                }
            }
        }
        description?.invoke(selected)?.takeIf { it.isNotBlank() }?.let { Caption(it) }
    }
}
