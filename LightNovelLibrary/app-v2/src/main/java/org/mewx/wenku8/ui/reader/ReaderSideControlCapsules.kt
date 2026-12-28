package org.mewx.wenku8.ui.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import org.mewx.wenku8.R
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import kotlin.math.roundToInt

/**
 * Responsive display tier for HUD side vertical capsules (Brightness on Start, TTS Volume on End)
 * so capsules never collide with Top/Bottom HUD bars on landscape phones, narrow split-screen
 * panes, or large tablets (`Issue #285`).
 */
internal enum class ReaderSideCapsuleTier {
    HIDDEN,
    COMPACT,
    STANDARD,
}

@Immutable
internal data class ReaderSideCapsuleLayoutSpec(
    val tier: ReaderSideCapsuleTier,
    val capsuleWidthDp: Dp,
    val trackHeightDp: Dp,
    val showValueText: Boolean,
    val showQuickToggleButton: Boolean,
    val edgeMarginDp: Dp,
) {
    val isVisible: Boolean
        get() = tier != ReaderSideCapsuleTier.HIDDEN
}

internal fun resolveReaderSideCapsuleLayoutSpec(
    availableHeightDp: Dp,
    paneWidthDp: Dp,
    hasDualCapsules: Boolean,
): ReaderSideCapsuleLayoutSpec {
    val minWidthDp = if (hasDualCapsules) 260.dp else 220.dp
    if (availableHeightDp < 112.dp || paneWidthDp < minWidthDp) {
        return ReaderSideCapsuleLayoutSpec(
            tier = ReaderSideCapsuleTier.HIDDEN,
            capsuleWidthDp = 0.dp,
            trackHeightDp = 0.dp,
            showValueText = false,
            showQuickToggleButton = false,
            edgeMarginDp = 0.dp,
        )
    }

    val edgeMargin = if (paneWidthDp >= 600.dp) 16.dp else 8.dp

    if (availableHeightDp < 212.dp) {
        val showToggle = availableHeightDp >= 158.dp
        val chromeOverhead = if (showToggle) 96.dp else 56.dp
        val trackHeight = (availableHeightDp - chromeOverhead).coerceIn(52.dp, 108.dp)
        return ReaderSideCapsuleLayoutSpec(
            tier = ReaderSideCapsuleTier.COMPACT,
            capsuleWidthDp = if (paneWidthDp < 360.dp) 48.dp else 52.dp,
            trackHeightDp = trackHeight,
            showValueText = false,
            showQuickToggleButton = showToggle,
            edgeMarginDp = edgeMargin,
        )
    }

    val trackHeight = (availableHeightDp - 132.dp).coerceIn(88.dp, 156.dp)
    return ReaderSideCapsuleLayoutSpec(
        tier = ReaderSideCapsuleTier.STANDARD,
        capsuleWidthDp = if (paneWidthDp < 360.dp) 50.dp else 56.dp,
        trackHeightDp = trackHeight,
        showValueText = true,
        showQuickToggleButton = true,
        edgeMarginDp = if (paneWidthDp >= 600.dp) 16.dp else 10.dp,
    )
}

/**
 * Injectable abstraction over Android's `AudioManager.STREAM_MUSIC` (used by both system TTS and
 * remote ExoPlayer TTS) so UI and Robolectric tests control media volume deterministically (#285).
 */
interface ReaderMediaVolumeBridge {
    fun getCurrentVolumeFraction(): Float
    fun setVolumeFraction(fraction: Float): Float
}

internal class AndroidReaderMediaVolumeBridge(
    context: Context,
) : ReaderMediaVolumeBridge {
    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    override fun getCurrentVolumeFraction(): Float {
        val am = audioManager ?: return 0.5f
        val maxVol = runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
        if (maxVol <= 0) return 0.5f
        val curVol = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
        return (curVol.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }

    override fun setVolumeFraction(fraction: Float): Float {
        val am = audioManager ?: return fraction.coerceIn(0f, 1f)
        val clamped = fraction.coerceIn(0f, 1f)
        val maxVol = runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
        if (maxVol <= 0) return clamped
        val targetIndex = (clamped * maxVol).roundToInt().coerceIn(0, maxVol)
        runCatching {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0)
        }
        return (targetIndex.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }
}

/** Test seam allowing Robolectric UI tests to substitute [AndroidReaderMediaVolumeBridge]. */
val LocalReaderMediaVolumeBridgeOverride = staticCompositionLocalOf<ReaderMediaVolumeBridge?> { null }

/**
 * Reads the current Android system screen brightness normalized to `[0.04f, 1f]`, falling back to
 * `0.55f` if unavailable or unset (e.g. headless Robolectric tests).
 */
internal fun readSystemBrightnessFraction(context: Context): Float {
    val raw = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
    }.getOrDefault(-1)
    return if (raw in 1..255) {
        (raw / 255f).coerceIn(0.04f, 1f)
    } else {
        0.55f
    }
}

/**
 * Observes Android's media volume change broadcast (`android.media.VOLUME_CHANGED_ACTION`) while
 * [active] is true so physical volume buttons keep the HUD TTS volume capsule synchronized.
 */
@Composable
internal fun ObserveMediaVolumeChanges(
    context: Context,
    active: Boolean,
    onVolumeExternallyChanged: () -> Unit,
) {
    val latestCallback by rememberUpdatedState(onVolumeExternallyChanged)
    DisposableEffect(context, active) {
        if (!active) return@DisposableEffect onDispose { }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val streamType = intent?.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) ?: -1
                if (streamType == -1 || streamType == AudioManager.STREAM_MUSIC) {
                    latestCallback()
                }
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        val registered = runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            true
        }.getOrDefault(false)
        onDispose {
            if (registered) {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }
}

/**
 * HUD-scoped side vertical control capsules (`Issue #285`):
 * - **Start (Left)**: Screen Brightness capsule with Sun/Auto icon, `"亮度"` label, vertical
 *   capsule slider, and 1-tap Follow-System toggle.
 * - **End (Right, only while TTS session is open)**: Reading Volume capsule with Speaker icon,
 *   `"音量"` label, distinct tertiary color accent, vertical capsule slider, and 1-tap Mute/Unmute.
 *
 * Strictly positioned inside the vertical gap between Top HUD and Bottom HUD and inset away from
 * landscape cutouts and 3-button navigation bars so it adapts gracefully to every screen size.
 */
@Composable
internal fun ReaderSideControlCapsulesOverlay(
    visible: Boolean,
    paneWidthDp: Dp,
    paneHeightDp: Dp,
    topHudReserveDp: Dp,
    bottomHudReserveDp: Dp,
    brightnessFraction: Float,
    isFollowingSystemBrightness: Boolean,
    onBrightnessFractionSelected: (Float) -> Unit,
    onToggleFollowSystemBrightness: () -> Unit,
    showVolumeCapsule: Boolean,
    volumeFraction: Float,
    onVolumeFractionSelected: (Float) -> Unit,
    onToggleMuteVolume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isEinkMode = LocalEinkMode.current
    val availableHeightDp = (paneHeightDp - topHudReserveDp - bottomHudReserveDp - 16.dp)
        .coerceAtLeast(0.dp)
    val layoutSpec = resolveReaderSideCapsuleLayoutSpec(
        availableHeightDp = availableHeightDp,
        paneWidthDp = paneWidthDp,
        hasDualCapsules = showVolumeCapsule,
    )
    val shouldShow = visible && layoutSpec.isVisible

    AnimatedVisibility(
        visible = shouldShow,
        enter = if (isEinkMode) EnterTransition.None else fadeIn(),
        exit = if (isEinkMode) ExitTransition.None else fadeOut(),
        modifier = modifier
            .fillMaxSize()
            .padding(
                top = topHudReserveDp + 8.dp,
                bottom = bottomHudReserveDp + 8.dp,
            )
            .windowInsetsPadding(
                WindowInsets.displayCutout
                    .union(WindowInsets.navigationBars)
                    .only(WindowInsetsSides.Horizontal),
            ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val brightnessLabel = stringResource(R.string.reader_capsule_brightness_label)
            val brightnessPct = (brightnessFraction.coerceIn(0f, 1f) * 100f).roundToInt()
            val brightnessValueText = if (isFollowingSystemBrightness) {
                stringResource(R.string.reader_capsule_brightness_auto)
            } else {
                "$brightnessPct%"
            }
            val brightnessIcon = if (isFollowingSystemBrightness) {
                Icons.Outlined.BrightnessAuto
            } else {
                Icons.Outlined.LightMode
            }
            val brightnessAutoTooltip = stringResource(R.string.reader_capsule_brightness_auto_tooltip)

            ReaderVerticalControlCapsule(
                label = brightnessLabel,
                valueText = brightnessValueText,
                headerIcon = brightnessIcon,
                fraction = brightnessFraction,
                layoutSpec = layoutSpec,
                badgeContainerColor = if (isEinkMode) {
                    MaterialTheme.colorScheme.surface
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                badgeContentColor = if (isEinkMode) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                activeTrackColor = if (isEinkMode) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                quickToggleIcon = Icons.Outlined.BrightnessAuto,
                quickToggleActive = isFollowingSystemBrightness,
                quickToggleDescription = brightnessAutoTooltip,
                capsuleTag = ReaderTestTags.HUD_BRIGHTNESS_CAPSULE,
                sliderTag = ReaderTestTags.HUD_BRIGHTNESS_SLIDER,
                quickToggleTag = ReaderTestTags.HUD_BRIGHTNESS_AUTO_BUTTON,
                onFractionChanged = onBrightnessFractionSelected,
                onQuickToggleClicked = onToggleFollowSystemBrightness,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = layoutSpec.edgeMarginDp),
            )

            if (showVolumeCapsule) {
                val volumeLabel = stringResource(R.string.reader_capsule_volume_label)
                val volumePct = (volumeFraction.coerceIn(0f, 1f) * 100f).roundToInt()
                val isMuted = volumePct == 0
                val volumeValueText = if (isMuted) {
                    stringResource(R.string.reader_capsule_volume_muted)
                } else {
                    "$volumePct%"
                }
                val volumeIcon = when {
                    isMuted -> Icons.AutoMirrored.Outlined.VolumeOff
                    volumeFraction < 0.5f -> Icons.AutoMirrored.Outlined.VolumeDown
                    else -> Icons.AutoMirrored.Outlined.VolumeUp
                }
                val volumeMuteTooltip = stringResource(R.string.reader_capsule_volume_mute_tooltip)

                ReaderVerticalControlCapsule(
                    label = volumeLabel,
                    valueText = volumeValueText,
                    headerIcon = volumeIcon,
                    fraction = volumeFraction,
                    layoutSpec = layoutSpec,
                    badgeContainerColor = if (isEinkMode) {
                        MaterialTheme.colorScheme.surface
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    },
                    badgeContentColor = if (isEinkMode) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    },
                    activeTrackColor = if (isEinkMode) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    },
                    quickToggleIcon = if (isMuted) {
                        Icons.AutoMirrored.Outlined.VolumeOff
                    } else {
                        Icons.AutoMirrored.Outlined.VolumeUp
                    },
                    quickToggleActive = isMuted,
                    quickToggleDescription = volumeMuteTooltip,
                    capsuleTag = ReaderTestTags.HUD_VOLUME_CAPSULE,
                    sliderTag = ReaderTestTags.HUD_VOLUME_SLIDER,
                    quickToggleTag = ReaderTestTags.HUD_VOLUME_MUTE_BUTTON,
                    onFractionChanged = onVolumeFractionSelected,
                    onQuickToggleClicked = onToggleMuteVolume,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = layoutSpec.edgeMarginDp),
                )
            }
        }
    }
}

@Composable
private fun ReaderVerticalControlCapsule(
    label: String,
    valueText: String,
    headerIcon: ImageVector,
    fraction: Float,
    layoutSpec: ReaderSideCapsuleLayoutSpec,
    badgeContainerColor: Color,
    badgeContentColor: Color,
    activeTrackColor: Color,
    quickToggleIcon: ImageVector,
    quickToggleActive: Boolean,
    quickToggleDescription: String,
    capsuleTag: String,
    sliderTag: String,
    quickToggleTag: String,
    onFractionChanged: (Float) -> Unit,
    onQuickToggleClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isEinkMode = LocalEinkMode.current
    val capsuleShape = RoundedCornerShape(26.dp)
    val trackBgColor = if (isEinkMode) {
        MaterialTheme.colorScheme.surfaceVariant
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val handleColor = if (isEinkMode) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.onPrimary
    }
    val latestOnFractionChanged by rememberUpdatedState(onFractionChanged)
    val clampedFraction = fraction.coerceIn(0f, 1f)

    Surface(
        shape = capsuleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
            alpha = if (isEinkMode) 1f else 0.94f,
        ),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (isEinkMode) 0.dp else 4.dp,
        shadowElevation = if (isEinkMode) 0.dp else 2.dp,
        modifier = modifier
            .width(layoutSpec.capsuleWidthDp)
            .einkHairlineBorder(capsuleShape)
            .testTag(capsuleTag),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
        ) {
            // Distinct identity badge: colored icon circle + crisp 2-char label ("亮度" / "音量")
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(badgeContainerColor)
                    .einkHairlineBorder(CircleShape),
            ) {
                Icon(
                    imageVector = headerIcon,
                    contentDescription = null,
                    tint = badgeContentColor,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                ),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
            if (layoutSpec.showValueText) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }

            // Vertical tap & drag capsule slider track
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(layoutSpec.capsuleWidthDp - 8.dp)
                    .height(layoutSpec.trackHeightDp)
                    .semantics {
                        contentDescription = label
                        stateDescription = valueText
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val heightF = size.height.toFloat().coerceAtLeast(1f)
                            val initial = (1f - down.position.y / heightF).coerceIn(0f, 1f)
                            latestOnFractionChanged(initial)

                            val pointerId = down.id
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                change.consume()
                                if (!change.pressed) break
                                val updated = (1f - change.position.y / heightF).coerceIn(0f, 1f)
                                latestOnFractionChanged(updated)
                            }
                        }
                    }
                    .testTag(sliderTag),
            ) {
                Canvas(
                    modifier = Modifier
                        .width(20.dp)
                        .height(layoutSpec.trackHeightDp - 4.dp),
                ) {
                    val corner = CornerRadius(size.width / 2f, size.width / 2f)
                    drawRoundRect(
                        color = trackBgColor,
                        cornerRadius = corner,
                    )
                    if (clampedFraction > 0.005f) {
                        val minVisibleFill = size.width * 0.72f
                        val fillHeight = (size.height * clampedFraction).coerceIn(minVisibleFill, size.height)
                        val fillTop = size.height - fillHeight
                        drawRoundRect(
                            color = activeTrackColor,
                            topLeft = Offset(0f, fillTop),
                            size = Size(size.width, fillHeight),
                            cornerRadius = corner,
                        )
                        val thumbWidth = size.width * 0.48f
                        val thumbHeight = 2.5.dp.toPx()
                        val thumbTop = (fillTop + 5.dp.toPx())
                            .coerceAtMost(size.height - thumbHeight - 4.dp.toPx())
                        drawRoundRect(
                            color = handleColor.copy(alpha = 0.92f),
                            topLeft = Offset((size.width - thumbWidth) / 2f, thumbTop),
                            size = Size(thumbWidth, thumbHeight),
                            cornerRadius = CornerRadius(thumbHeight / 2f, thumbHeight / 2f),
                        )
                    }
                }
            }

            if (layoutSpec.showQuickToggleButton) {
                val toggleBg = when {
                    quickToggleActive && isEinkMode -> MaterialTheme.colorScheme.onSurface
                    quickToggleActive -> badgeContainerColor
                    else -> Color.Transparent
                }
                val toggleTint = when {
                    quickToggleActive && isEinkMode -> MaterialTheme.colorScheme.surface
                    quickToggleActive -> badgeContentColor
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(toggleBg)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = quickToggleDescription,
                            onClick = onQuickToggleClicked,
                        )
                        .semantics {
                            contentDescription = quickToggleDescription
                        }
                        .testTag(quickToggleTag),
                ) {
                    Icon(
                        imageVector = quickToggleIcon,
                        contentDescription = null,
                        tint = toggleTint,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
