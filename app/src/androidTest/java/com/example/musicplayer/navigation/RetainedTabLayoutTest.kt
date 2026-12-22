package com.example.musicplayer.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RetainedTabLayoutTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun navigationResizeMeasuresOnlyVisibleTabAndRevealUsesNewConstraints() {
        val height = mutableStateOf(300.dp)
        val visible = mutableStateOf(true)
        val selected = mutableStateOf(0)
        val measurements = IntArray(3)
        val lastHeights = IntArray(3)
        composeRule.setContent {
            Box(Modifier.width(200.dp).height(height.value)) {
                RetainedTabLayout(selected.value, visible.value) {
                    repeat(3) { index ->
                        Box(Modifier.layout { measurable, constraints ->
                            measurements[index]++
                            lastHeights[index] = constraints.maxHeight
                            val child = measurable.measure(constraints)
                            layout(child.width, child.height) { child.place(0, 0) }
                        })
                    }
                }
            }
        }
        composeRule.runOnIdle {
            assertTrue(measurements[0] > 0)
            assertEquals(0, measurements[1])
            assertEquals(0, measurements[2])
            height.value = 400.dp
        }
        composeRule.runOnIdle {
            assertEquals(0, measurements[1])
            assertEquals(0, measurements[2])
            visible.value = false
        }
        var previousMeasures = 0
        composeRule.runOnIdle {
            previousMeasures = measurements.sum()
            height.value = 500.dp
        }
        composeRule.runOnIdle {
            assertEquals(previousMeasures, measurements.sum())
            selected.value = 1
            visible.value = true
        }
        composeRule.runOnIdle {
            assertTrue(measurements[1] > 0)
            assertTrue(lastHeights[1] > lastHeights[0])
            assertEquals(0, measurements[2])
        }
    }
}
