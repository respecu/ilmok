package com.darkmatter.ilmok.design

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import ilmok.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(Space.line, MaterialTheme.colorScheme.outlineVariant)) {
        Column(content = content)
    }
}

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

internal enum class Tone { Neutral, Accent, Success }

@Composable
internal fun Tag(text: String, tone: Tone = Tone.Neutral, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val (background, foreground) = when (tone) {
        Tone.Neutral -> c.surfaceVariant to c.onSurfaceVariant
        Tone.Accent -> c.primaryContainer to c.onPrimaryContainer
        Tone.Success -> c.tertiaryContainer to c.onTertiaryContainer
    }
    Text(text, modifier.background(background, MaterialTheme.shapes.extraSmall).padding(horizontal = Space.small, vertical = Space.tiny),
        color = foreground, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun Action(label: String, icon: Symbol, onClick: () -> Unit, primary: Boolean = false, enabled: Boolean = true) {
    val content: @Composable RowScope.() -> Unit = {
        Glyph(icon, Modifier.size(Layout.smallIcon))
        Spacer(Modifier.width(Space.small))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
    val padding = PaddingValues(horizontal = Space.medium, vertical = Space.small)
    if (primary) Button(onClick, enabled = enabled, shape = MaterialTheme.shapes.small, contentPadding = padding, content = content)
    else OutlinedButton(onClick, enabled = enabled, shape = MaterialTheme.shapes.small, contentPadding = padding,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface), content = content)
}

@Composable
internal fun IconAction(label: String, symbol: Symbol, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(Layout.control).semantics { contentDescription = label }) { Glyph(symbol) }
}

@Composable
internal fun NavItem(label: String, symbol: Symbol, selected: Boolean, onClick: () -> Unit, count: Int = 0) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val focus by source.collectIsFocusedAsState()
    val shape = MaterialTheme.shapes.small
    val background = when { selected -> c.primaryContainer; hover || focus -> c.surfaceVariant; else -> c.surface }
    Row(Modifier.fillMaxWidth().clip(shape).background(background)
        .selectable(selected = selected, interactionSource = source, role = Role.Tab, onClick = onClick)
        .then(if (focus) Modifier.border(Space.line, c.primary, shape) else Modifier)
        .heightIn(min = Layout.control).padding(horizontal = Space.medium, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.medium)) {
        val ink = if (selected) c.onPrimaryContainer else c.onSurfaceVariant
        Glyph(symbol, tint = ink)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count > 0) Tag(count.toString(), Tone.Accent)
    }
}

@Composable
internal fun SearchBox(value: String, change: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val focus by source.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    BasicTextField(value, change, modifier.heightIn(min = Layout.control).semantics { contentDescription = label },
        singleLine = true, interactionSource = source, textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
        cursorBrush = SolidColor(c.primary), decorationBox = { field ->
            Row(Modifier.background(c.surfaceVariant, shape).border(Space.line, if (focus) c.primary else c.outlineVariant, shape)
                .padding(start = Space.medium, end = Space.tiny), verticalAlignment = Alignment.CenterVertically) {
                Glyph(Symbol.Search, tint = c.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(horizontal = Space.small)) {
                    if (value.isEmpty()) Caption(label, maxLines = 1)
                    field()
                }
                if (value.isNotEmpty()) IconAction(stringResource(Res.string.clear_search), Symbol.Close) { change("") }
            }
        })
}

@Composable
internal fun PageHeader(title: String, subtitle: String?, art: Boolean) {
    val a = LocalAccents.current
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
        .background(Brush.horizontalGradient(listOf(a.heroStart, a.heroEnd))).heightIn(min = Layout.headerHeight)
        .padding(start = Space.large, end = Space.regular), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = Space.regular), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
            if (!subtitle.isNullOrEmpty()) Caption(subtitle)
        }
        if (art) PaperStack(Modifier.width(Layout.headerArt).height(Layout.headerHeight))
    }
}

@Composable
internal fun IconTile(symbol: Symbol, tone: Tone = Tone.Accent) {
    val c = MaterialTheme.colorScheme
    val background = if (tone == Tone.Accent) c.primaryContainer else c.surfaceVariant
    val foreground = if (tone == Tone.Accent) c.onPrimaryContainer else c.onSurfaceVariant
    Box(Modifier.size(Layout.mark).background(background, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        Glyph(symbol, tint = foreground)
    }
}

@Composable
internal fun Notice(message: String) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(c.errorContainer, MaterialTheme.shapes.small).padding(Space.medium),
        horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
        Glyph(Symbol.Alert, tint = c.onErrorContainer)
        Text(message, color = c.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun Identity(name: String) {
    Row(Modifier.fillMaxWidth().padding(Space.medium), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.medium)) {
        Box(Modifier.size(Layout.mark).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Text(name.take(1), color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.titleSmall)
        }
        Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
