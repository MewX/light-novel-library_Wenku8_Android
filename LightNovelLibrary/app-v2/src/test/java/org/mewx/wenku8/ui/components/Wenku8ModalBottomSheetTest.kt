package org.mewx.wenku8.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression tests for GitHub issue #266 / upstream `b/571867200`:
 *
 * Uses real pointer input (`performTouchInput { click() }` rather than semantics `performClick()`)
 * because the upstream `AnchoredDraggableState.dragTarget` leak intercepts `ACTION_DOWN` during
 * `PointerEventPass.Initial` and is invisible to semantics-only click assertions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
class Wenku8ModalBottomSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun draggingTallSheetUpFromPartiallyExpanded_keepsOptionsAndPrimaryButtonClickable() {
        var selectedOption by mutableIntStateOf(0)
        var startClicks by mutableIntStateOf(0)
        lateinit var sheetState: SheetState

        composeTestRule.setContent {
            Wenku8ExpressiveTheme {
                // Explicitly enable PartiallyExpanded to prove Wenku8ModalBottomSheet stays safe
                // even when a caller opts into the 3-state sheet and the user drags it up across
                // the top status-bar inset boundary.
                sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
                Wenku8ModalBottomSheet(
                    onDismissRequest = {},
                    sheetState = sheetState,
                    topWindowInsets = { WindowInsets(top = 40.dp) },
                    contentWindowInsets = { WindowInsets(bottom = 56.dp) },
                    modifier = Modifier.testTag("sheet"),
                ) {
                    SheetRegressionContent(
                        selectedOption = selectedOption,
                        onSelectOption = { selectedOption = it },
                        onStartClick = { startClicks++ },
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(SheetValue.PartiallyExpanded, sheetState.currentValue)
        assertFalse(sheetState.isAnimationRunning)

        // Tap before dragging up works ("没拉上来能选").
        composeTestRule.onNodeWithTag("opt_1").performTouchInput { click() }
        composeTestRule.waitForIdle()
        assertEquals(1, selectedOption)

        // Drag up from PartiallyExpanded into Expanded (fast upward swipe via LazyColumn).
        composeTestRule.onNodeWithTag("opt_0").performTouchInput {
            swipe(
                start = Offset(centerX, centerY),
                end = Offset(centerX, centerY - 700f),
                durationMillis = 200L,
            )
        }
        composeTestRule.waitForIdle()

        assertEquals(SheetValue.Expanded, sheetState.currentValue)
        assertFalse(
            "sheetState.isAnimationRunning must return to false after drag-up settle (b/571867200)",
            sheetState.isAnimationRunning,
        )

        // Sheet top stays cleanly below the 40dp (80px @ xhdpi) top safe-drawing inset.
        val headerTopPx = composeTestRule.onNodeWithTag("header").fetchSemanticsNode().boundsInRoot.top
        assertTrue(
            "Sheet content must stay below topWindowInsets (expected >= 80px, got $headerTopPx)",
            headerTopPx >= 80f,
        )

        // Both option selection and the primary action button must respond to real touch clicks.
        composeTestRule.onNodeWithTag("opt_2").performTouchInput { click() }
        composeTestRule.waitForIdle()
        assertEquals("Option tap after dragging sheet up must register", 2, selectedOption)

        composeTestRule.onNodeWithTag("start_btn").performTouchInput { click() }
        composeTestRule.waitForIdle()
        assertEquals("Primary button tap after dragging sheet up must register", 1, startClicks)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun defaultFullyExpandedSheet_survivesSlightPullDownRebound_andRemainsClickable() {
        var selectedOption by mutableIntStateOf(0)
        var startClicks by mutableIntStateOf(0)
        lateinit var sheetState: SheetState

        composeTestRule.setContent {
            Wenku8ExpressiveTheme {
                sheetState = rememberFullyExpandedSheetState()
                Wenku8ModalBottomSheet(
                    onDismissRequest = {},
                    sheetState = sheetState,
                    topWindowInsets = { WindowInsets(top = 40.dp) },
                    contentWindowInsets = { WindowInsets(bottom = 56.dp) },
                    modifier = Modifier.testTag("sheet"),
                ) {
                    SheetRegressionContent(
                        selectedOption = selectedOption,
                        onSelectOption = { selectedOption = it },
                        onStartClick = { startClicks++ },
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(SheetValue.Expanded, sheetState.currentValue)
        assertFalse(sheetState.isAnimationRunning)

        // Tug slightly downward (below 56dp = 112px positional threshold) so the sheet rebounds
        // back to Expanded via 2-arg anchoredDrag.
        composeTestRule.onNodeWithTag("opt_0").performTouchInput {
            swipe(
                start = Offset(centerX, centerY),
                end = Offset(centerX, centerY + 60f),
                durationMillis = 300L,
            )
        }
        composeTestRule.waitForIdle()

        assertEquals(SheetValue.Expanded, sheetState.currentValue)
        assertFalse(
            "Rebounding to Expanded after a slight pull-down must not leak isAnimationRunning",
            sheetState.isAnimationRunning,
        )

        composeTestRule.onNodeWithTag("opt_3").performTouchInput { click() }
        composeTestRule.waitForIdle()
        assertEquals(3, selectedOption)

        composeTestRule.onNodeWithTag("start_btn").performTouchInput { click() }
        composeTestRule.waitForIdle()
        assertEquals(1, startClicks)
    }
}

@androidx.compose.runtime.Composable
private fun SheetRegressionContent(
    selectedOption: Int,
    onSelectOption: (Int) -> Unit,
    onStartClick: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth().testTag("list"),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(modifier = Modifier.height(72.dp).testTag("header")) {
                Text("離線快取下載", style = MaterialTheme.typography.titleLarge)
                Text("共 2 卷 · 20 章")
            }
        }
        items((0..3).toList()) { idx ->
            Surface(
                color = if (selectedOption == idx) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(124.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onSelectOption(idx) }
                    .testTag("opt_$idx"),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selectedOption == idx, onClick = null)
                    Spacer(Modifier.width(10.dp))
                    Text("Option $idx")
                }
            }
        }
        item {
            Button(
                onClick = onStartClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("start_btn"),
            ) {
                Text("開始離線快取")
            }
        }
    }
}
