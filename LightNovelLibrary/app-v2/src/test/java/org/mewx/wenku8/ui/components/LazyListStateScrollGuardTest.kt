package org.mewx.wenku8.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.ui.theme.LocalWenku8SharedTransition
import org.mewx.wenku8.ui.theme.ProvideWenku8SharedTransition
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8OptionalSharedTransitionLayout
import org.mewx.wenku8.ui.theme.Wenku8SharedTransitionContext
import org.mewx.wenku8.ui.theme.shouldEnableSharedTransitionLookahead
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalSharedTransitionApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class LazyListStateScrollGuardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun runSafeAnimatedListScroll_fallsBackToImmediateJumpOnIllegalStateException() = runBlocking {
        var animateCalls = 0
        var immediateCalls = 0

        runSafeAnimatedListScroll(
            preferImmediate = false,
            animate = {
                animateCalls++
                throw IllegalStateException("entered drag with non-zero pending scroll")
            },
            jumpImmediately = {
                immediateCalls++
            },
        )

        assertEquals(1, animateCalls)
        assertEquals(1, immediateCalls)
    }

    @Test
    fun runSafeAnimatedListScroll_rethrowsCancellationExceptionWithoutFallback() = runBlocking {
        var immediateCalls = 0

        try {
            runSafeAnimatedListScroll(
                preferImmediate = false,
                animate = {
                    throw CancellationException("coroutine cancelled")
                },
                jumpImmediately = {
                    immediateCalls++
                },
            )
            fail("Expected CancellationException to be rethrown")
        } catch (_: CancellationException) {
            // Expected structured concurrency behavior.
        }

        assertEquals(0, immediateCalls)
    }

    @Test
    fun runSafeAnimatedListScroll_skipsAnimationWhenPreferImmediateIsTrue() = runBlocking {
        var animateCalls = 0
        var immediateCalls = 0

        runSafeAnimatedListScroll(
            preferImmediate = true,
            animate = { animateCalls++ },
            jumpImmediately = { immediateCalls++ },
        )

        assertEquals(0, animateCalls)
        assertEquals(1, immediateCalls)
    }

    @Test
    fun runSafeAnimatedListScroll_doesNotInvokeFallbackWhenAnimationSucceeds() = runBlocking {
        var animateCalls = 0
        var immediateCalls = 0

        runSafeAnimatedListScroll(
            preferImmediate = false,
            animate = { animateCalls++ },
            jumpImmediately = { immediateCalls++ },
        )

        assertEquals(1, animateCalls)
        assertEquals(0, immediateCalls)
    }

    @Test
    fun shouldEnableSharedTransitionLookahead_disablesOnApi29AndBelowAndEnablesOnApi30Plus() {
        for (sdk in Build.VERSION_CODES.N..Build.VERSION_CODES.Q) {
            assertFalse(
                "SharedTransitionLayout lookahead must be disabled on API $sdk to avoid #268 drag crash",
                shouldEnableSharedTransitionLookahead(sdk),
            )
        }
        for (sdk in Build.VERSION_CODES.R..37) {
            assertTrue(
                "SharedTransitionLayout lookahead must stay enabled on API $sdk",
                shouldEnableSharedTransitionLookahead(sdk),
            )
        }
    }

    @Test
    fun animateScrollToItemSafely_scrollsRealLazyListAndClampsNegativeIndices() {
        lateinit var listState: LazyListState
        var requestNonce by mutableIntStateOf(0)
        var targetIndex by mutableIntStateOf(0)
        var preferImmediate by mutableStateOf(false)

        composeRule.setContent {
            Wenku8ExpressiveTheme {
                listState = rememberLazyListState(initialFirstVisibleItemIndex = 18)
                LaunchedEffect(requestNonce) {
                    if (requestNonce > 0) {
                        listState.animateScrollToItemSafely(
                            index = targetIndex,
                            preferImmediate = preferImmediate,
                        )
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("guarded_lazy_list"),
                ) {
                    items(40) { idx ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp),
                        ) {
                            Text(text = "Item #$idx")
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        assertTrue(listState.firstVisibleItemIndex >= 15)

        // Normal guarded animated scroll back to top
        targetIndex = 0
        preferImmediate = false
        requestNonce++
        composeRule.waitForIdle()
        assertEquals(0, listState.firstVisibleItemIndex)

        // Immediate scroll down then clamp negative index back to 0
        targetIndex = 22
        preferImmediate = true
        requestNonce++
        composeRule.waitForIdle()
        assertEquals(22, listState.firstVisibleItemIndex)

        targetIndex = -5
        preferImmediate = false
        requestNonce++
        composeRule.waitForIdle()
        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun optionalSharedTransitionLayout_bypassModeOmitsSharedScopeWhileKeepingTransitionsAndDrag() {
        var scene by mutableIntStateOf(0)
        var capturedContext: Wenku8SharedTransitionContext? = null

        composeRule.setContent {
            Wenku8ExpressiveTheme {
                Wenku8OptionalSharedTransitionLayout(
                    modifier = Modifier.fillMaxSize(),
                    enableSharedTransition = false,
                ) { sharedScope ->
                    AnimatedContent(
                        targetState = scene,
                        label = "Api29BypassTransitionTest",
                        modifier = Modifier.fillMaxSize(),
                    ) { currentScene ->
                        ProvideWenku8SharedTransition(
                            sharedTransitionScope = sharedScope,
                            animatedVisibilityScope = this@AnimatedContent,
                        ) {
                            capturedContext = LocalWenku8SharedTransition.current
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("bypass_scene_list_$currentScene"),
                            ) {
                                items(30) { idx ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(72.dp),
                                    ) {
                                        Text(text = "Scene $currentScene Row $idx")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        assertNull(
            "When SharedTransitionLayout is bypassed (API <= 29), LocalWenku8SharedTransition must be null",
            capturedContext,
        )
        composeRule.onNodeWithText("Scene 0 Row 0").assertIsDisplayed()

        // Drag list in bypass mode and switch scene cleanly.
        composeRule.onNodeWithTag("bypass_scene_list_0").performTouchInput { swipeUp() }
        composeRule.waitForIdle()

        scene = 1
        composeRule.waitForIdle()
        assertNull(capturedContext)
        composeRule.onNodeWithText("Scene 1 Row 0").assertIsDisplayed()
        composeRule.onNodeWithTag("bypass_scene_list_1").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
    }

    @Test
    fun optionalSharedTransitionLayout_enabledModeProvidesSharedScope() {
        var capturedContext: Wenku8SharedTransitionContext? = null

        composeRule.setContent {
            Wenku8ExpressiveTheme {
                Wenku8OptionalSharedTransitionLayout(
                    modifier = Modifier.fillMaxSize(),
                    enableSharedTransition = true,
                ) { sharedScope ->
                    AnimatedContent(
                        targetState = 0,
                        label = "Api30PlusTransitionTest",
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        ProvideWenku8SharedTransition(
                            sharedTransitionScope = sharedScope,
                            animatedVisibilityScope = this@AnimatedContent,
                        ) {
                            capturedContext = LocalWenku8SharedTransition.current
                            Text(text = "Shared Transition Active")
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        assertNotNull(
            "When SharedTransitionLayout is enabled (API 30+), LocalWenku8SharedTransition must be provided",
            capturedContext,
        )
        composeRule.onNodeWithText("Shared Transition Active").assertIsDisplayed()
    }
}
