package org.mewx.wenku8.ui.components

import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.CancellationException

/**
 * Safely animates [LazyListState] to ([index], [scrollOffset]), defending against upstream
 * Jetpack Compose Foundation `IllegalStateException` crashes (such as
 * `"entered drag with non-zero pending scroll"`, #268) when a programmatic animated scroll
 * overlaps an active user drag/fling, a concurrent list dataset change, or a Lookahead pass.
 *
 * - Always rethrows [CancellationException] to preserve structured concurrency.
 * - Jumps directly via [LazyListState.scrollToItem] when [preferImmediate] is `true` or when
 *   [LazyListState.isScrollInProgress] is already `true`.
 * - Falls back to [LazyListState.scrollToItem] if [LazyListState.animateScrollToItem] throws
 *   [IllegalStateException].
 */
suspend fun LazyListState.animateScrollToItemSafely(
    index: Int,
    scrollOffset: Int = 0,
    preferImmediate: Boolean = false,
) {
    val safeIndex = index.coerceAtLeast(0)
    runSafeAnimatedListScroll(
        preferImmediate = preferImmediate || isScrollInProgress,
        animate = { animateScrollToItem(safeIndex, scrollOffset) },
        jumpImmediately = { scrollToItem(safeIndex, scrollOffset) },
    )
}

internal suspend inline fun runSafeAnimatedListScroll(
    preferImmediate: Boolean,
    animate: () -> Unit,
    jumpImmediately: () -> Unit,
) {
    if (preferImmediate) {
        jumpImmediately()
        return
    }
    try {
        animate()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IllegalStateException) {
        jumpImmediately()
    }
}
