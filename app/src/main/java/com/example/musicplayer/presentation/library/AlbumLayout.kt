package com.example.musicplayer.presentation.library

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class AlbumLayout(
    val label: String,
    val icon: ImageVector,
    val columns: GridCells,
    val spacing: Dp,
) {
    Large("Large cards", Icons.Rounded.ViewAgenda, AlbumColumns(-1), 12.dp),
    Grid("Grid", Icons.Rounded.GridView, AlbumColumns(0), 12.dp),
    Compact("Compact grid", Icons.Rounded.ViewModule, AlbumColumns(1), 8.dp),
    Covers("Covers only", Icons.Rounded.GridOn, AlbumColumns(2), 4.dp),
    List("List", Icons.AutoMirrored.Rounded.ViewList, GridCells.Fixed(1), 8.dp);

    fun resized(spread: Boolean): AlbumLayout {
        if (this == List) return if (spread) Compact else Large
        return entries[(ordinal + if (spread) 1 else -1).coerceIn(0, Covers.ordinal)]
    }
}

// Use the same baseline for all modes so a step adds exactly one column.
private class AlbumColumns(val offset: Int) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val baseline = ((availableSize + 12.dp.roundToPx()) / 160.dp.roundToPx())
            .coerceAtLeast(if (availableSize >= 264.dp.roundToPx()) 2 else 1)
        val limit = ((availableSize + spacing) / (64.dp.roundToPx() + spacing)).coerceAtLeast(1)
        val count = (baseline + offset).coerceIn(1, limit)
        val width = availableSize - spacing * (count - 1)
        return List(count) { width / count + if (it < width % count) 1 else 0 }
    }
}

@Composable
internal fun AlbumLayoutMenu(layout: AlbumLayout, onChange: (AlbumLayout) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(layout.icon, contentDescription = "Album view: ${layout.label}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            AlbumLayout.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    leadingIcon = { Icon(option.icon, contentDescription = null) },
                    trailingIcon = {
                        if (option == layout) Icon(Icons.Rounded.Check, contentDescription = "Selected")
                    },
                    onClick = {
                        expanded = false
                        onChange(option)
                    },
                )
            }
        }
    }
}

@Composable
internal fun Modifier.albumPinch(layout: AlbumLayout, onChange: (AlbumLayout) -> Unit): Modifier {
    val currentLayout by rememberUpdatedState(layout)
    val currentChange by rememberUpdatedState(onChange)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var initialSpan: Float? = null
            var finished = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val fingers = event.changes.filter { it.pressed }
                if (fingers.size == 2 && !finished) {
                    val span = (fingers[0].position - fingers[1].position).getDistance()
                    val start = initialSpan ?: span.also { initialSpan = it }
                    val threshold = maxOf(viewConfiguration.touchSlop * 2, start * 0.15f)
                    if (kotlin.math.abs(span - start) >= threshold) {
                        finished = true
                        currentChange(currentLayout.resized(spread = span > start))
                    }
                } else if (initialSpan != null) {
                    finished = true
                }
                // Leave one-finger scrolling alone until a second finger joins.
                if (initialSpan != null) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
}
