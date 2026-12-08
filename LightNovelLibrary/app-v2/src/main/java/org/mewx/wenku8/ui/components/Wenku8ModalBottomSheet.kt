package org.mewx.wenku8.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Sheet state that skips [SheetValue.PartiallyExpanded] so sheets always open fully expanded.
 *
 * On short split-screen panes or devices with large font/display scaling, the partially-expanded
 * stop reveals little more than the sheet header and hides primary actions (such as "开始离线缓存")
 * below the fold until dragged up. Omitting `PartiallyExpanded` from `enabledValues` matches the
 * exact mapping of the deprecated `rememberModalBottomSheetState(skipPartiallyExpanded = true)`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberFullyExpandedSheetState(
    confirmValueChange: (SheetValue) -> Boolean = { true },
): SheetState = rememberBottomSheetState(
    initialValue = SheetValue.Hidden,
    enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    confirmValueChange = confirmValueChange,
)

/**
 * App-wide [ModalBottomSheet] wrapper that prevents an upstream Compose Foundation + Material 3
 * touch-deadlock bug (Google Issue Tracker `b/571867200`, present in `foundation:1.13.x` /
 * `material3:1.5.0`):
 *
 * 1. Upstream `ModalBottomSheet` defaults `contentWindowInsets` to `safeDrawing.only(Bottom + Top)`
 *    and consumes `SheetWindowInsets(sheetState)` based on live sheet `offset`.
 * 2. When a tall sheet (natural height in `(fullHeight - topInset, fullHeight)`, e.g. under large
 *    font/display scaling) is dragged across `topInset`, its inner top inset grows mid-drag,
 *    growing `sheetHeight` and calling `AnchoredDraggableState.updateAnchors()` while `dragMutex`
 *    is held by the 2-arg `anchoredDrag` overload.
 * 3. `updateAnchors()` sets `dragTarget = newTarget`, which the 2-arg `anchoredDrag` never resets
 *    to `null` on completion — leaving `isAnimationRunning` and `startDragImmediately()` stuck at
 *    `true` forever, causing `DragGestureNode` to consume every subsequent `ACTION_DOWN` in
 *    `PointerEventPass.Initial` and silently swallow all child clicks inside the sheet.
 *
 * Moving the top safe-drawing inset outside `BottomSheet` (via [Modifier.windowInsetsPadding]
 * applied before `ModalBottomSheet`'s internal `consumeWindowInsets(SheetWindowInsets)`) and
 * keeping [contentWindowInsets] bottom-only ([BottomSheetDefaults.standardWindowInsets]) keeps the
 * full-screen scrim behind the status bar, prevents the sheet from overlapping status bars or
 * camera cutouts, and guarantees `sheetHeight` and anchors never mutate during a drag.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Wenku8ModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberFullyExpandedSheetState(),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    sheetGesturesEnabled: Boolean = true,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    topWindowInsets: @Composable () -> WindowInsets = {
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
    },
    contentWindowInsets: @Composable () -> WindowInsets = {
        BottomSheetDefaults.standardWindowInsets
    },
    properties: ModalBottomSheetProperties = ModalBottomSheetProperties(),
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier
            .windowInsetsPadding(topWindowInsets())
            .then(modifier),
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidth,
        sheetGesturesEnabled = sheetGesturesEnabled,
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        tonalElevation = tonalElevation,
        scrimColor = scrimColor,
        dragHandle = dragHandle,
        contentWindowInsets = contentWindowInsets,
        properties = properties,
        content = content,
    )
}
