package org.mewx.wenku8.ui.reader

import android.graphics.Typeface
import android.os.Build
import android.view.ViewTreeObserver
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.preferences.ReaderCaptionLayoutConfig
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import kotlin.math.roundToInt

/** Which running caption edge is currently targeted by the two sliders inside [ReaderCaptionCalibrationCard]. */
enum class ReaderCaptionCalibrationTarget {
    FOOTER,
    HEADER,
}

/**
 * Compact centered floating calibration card for running header/footer corner avoidance and
 * independent header/footer manual insets (`Issue #257`). Positioned at screen center with HUD
 * bars hidden so all four physical display corners stay 100% visible while dragging sliders.
 *
 * Defaults to [ReaderCaptionCalibrationTarget.FOOTER] because punch-hole phones already clear top
 * rounded corners via `displayCutout.top`, keeping the card compact at 2 sliders while allowing
 * full independent control over both top header and bottom footer via the 2-tab switcher.
 */
@Composable
internal fun ReaderCaptionCalibrationCard(
    config: ReaderCaptionLayoutConfig,
    activeTarget: ReaderCaptionCalibrationTarget,
    onSelectTarget: (ReaderCaptionCalibrationTarget) -> Unit,
    hasDetectedRoundedCorners: Boolean,
    isCornerApiSupported: Boolean,
    maxHeaderCutoutLiftDp: Int = 0,
    maxHeightDp: Dp,
    onConfigChanged: (ReaderCaptionLayoutConfig) -> Unit,
    onCommitChanges: () -> Unit,
    onResetDefaults: () -> Unit,
    onDone: () -> Unit,
) {
    val isEinkMode = LocalEinkMode.current
    val cardShape = MaterialTheme.shapes.extraLarge
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
        alpha = if (isEinkMode) 1f else 0.94f,
    )
    val autoAvoidSubtitle = when {
        !isCornerApiSupported -> stringResource(R.string.reader_caption_auto_avoid_desc_unsupported)
        hasDetectedRoundedCorners -> stringResource(R.string.reader_caption_auto_avoid_desc_detected)
        else -> stringResource(R.string.reader_caption_auto_avoid_desc_none)
    }
    val activeHorizontalDp = when (activeTarget) {
        ReaderCaptionCalibrationTarget.FOOTER -> config.footerHorizontalInsetDp
        ReaderCaptionCalibrationTarget.HEADER -> config.headerHorizontalInsetDp
    }
    val activeVerticalDp = when (activeTarget) {
        ReaderCaptionCalibrationTarget.FOOTER -> config.footerVerticalInsetDp
        ReaderCaptionCalibrationTarget.HEADER -> config.headerVerticalInsetDp
    }
    val safeCutoutLiftCapDp = maxHeaderCutoutLiftDp.coerceIn(
        0,
        -Wenku8UserPreferences.MIN_READER_CAPTION_HEADER_VERTICAL_INSET_DP,
    )
    val headerVerticalMinDp = if (safeCutoutLiftCapDp > 0) {
        minOf(-safeCutoutLiftCapDp, config.headerVerticalInsetDp)
            .coerceAtLeast(Wenku8UserPreferences.MIN_READER_CAPTION_HEADER_VERTICAL_INSET_DP)
    } else {
        Wenku8UserPreferences.MIN_READER_CAPTION_HEADER_VERTICAL_INSET_DP
    }
    val verticalSliderRange = when (activeTarget) {
        ReaderCaptionCalibrationTarget.FOOTER ->
            Wenku8UserPreferences.MIN_READER_CAPTION_VERTICAL_INSET_DP..Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP
        ReaderCaptionCalibrationTarget.HEADER ->
            headerVerticalMinDp..Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP
    }
    val verticalSliderLabel = when (activeTarget) {
        ReaderCaptionCalibrationTarget.FOOTER ->
            stringResource(R.string.reader_caption_footer_vertical_inset_format, activeVerticalDp)
        ReaderCaptionCalibrationTarget.HEADER ->
            stringResource(
                R.string.reader_caption_header_vertical_inset_format,
                formatSignedCaptionDp(activeVerticalDp),
            )
    }

    Surface(
        shape = cardShape,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (isEinkMode) 0.dp else 4.dp,
        shadowElevation = if (isEinkMode) 0.dp else 6.dp,
        modifier = Modifier
            .widthIn(max = 360.dp)
            .fillMaxWidth()
            .heightIn(max = maxHeightDp)
            .einkHairlineBorder(cardShape)
            .pointerInput(Unit) {
                detectTapGestures { /* absorb taps on card background without merging descendant semantics */ }
            }
            .testTag(ReaderTestTags.CAPTION_CALIBRATION_CARD),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.reader_caption_calibration_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.reader_caption_calibration_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ReaderToggleSettingRow(
                title = stringResource(R.string.reader_caption_auto_avoid_title),
                subtitle = autoAvoidSubtitle,
                checked = config.autoAvoidCorners,
                switchTag = ReaderTestTags.CAPTION_AUTO_AVOID_CORNERS_SWITCH,
                onCheckedChange = { enabled ->
                    onConfigChanged(config.copy(autoAvoidCorners = enabled))
                    onCommitChanges()
                },
            )

            // Tabbed adjustment panel (`SecondaryTabRow` + recessed tonal container) so switching
            // between `底部页脚` and `顶部页眉` unmistakably scopes the two sliders underneath.
            val sliderPanelShape = MaterialTheme.shapes.large
            val sliderPanelColor = if (isEinkMode) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
            val selectedTabIndex = when (activeTarget) {
                ReaderCaptionCalibrationTarget.FOOTER -> 0
                ReaderCaptionCalibrationTarget.HEADER -> 1
            }
            Surface(
                shape = sliderPanelShape,
                color = sliderPanelColor,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .einkHairlineBorder(sliderPanelShape),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SecondaryTabRow(
                        selectedTabIndex = selectedTabIndex,
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.primary,
                        divider = {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(
                                    alpha = if (isEinkMode) 1f else 0.7f,
                                ),
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(ReaderTestTags.CAPTION_TARGET_TAB_ROW),
                    ) {
                        ReaderCaptionTargetTab(
                            selected = activeTarget == ReaderCaptionCalibrationTarget.FOOTER,
                            icon = Icons.Rounded.VerticalAlignBottom,
                            label = stringResource(R.string.reader_caption_target_footer),
                            hasModifiedOffsets = config.hasFooterOffsets,
                            dotTestTag = ReaderTestTags.CAPTION_TARGET_FOOTER_MODIFIED_DOT,
                            onClick = { onSelectTarget(ReaderCaptionCalibrationTarget.FOOTER) },
                            modifier = Modifier.testTag(ReaderTestTags.CAPTION_TARGET_FOOTER_CHIP),
                        )
                        ReaderCaptionTargetTab(
                            selected = activeTarget == ReaderCaptionCalibrationTarget.HEADER,
                            icon = Icons.Rounded.VerticalAlignTop,
                            label = stringResource(R.string.reader_caption_target_header),
                            hasModifiedOffsets = config.hasHeaderOffsets,
                            dotTestTag = ReaderTestTags.CAPTION_TARGET_HEADER_MODIFIED_DOT,
                            onClick = { onSelectTarget(ReaderCaptionCalibrationTarget.HEADER) },
                            modifier = Modifier.testTag(ReaderTestTags.CAPTION_TARGET_HEADER_CHIP),
                        )
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        TypographySliderRow(
                            label = stringResource(R.string.reader_caption_horizontal_inset_format, activeHorizontalDp),
                            value = activeHorizontalDp,
                            baseRange = Wenku8UserPreferences.MIN_READER_CAPTION_HORIZONTAL_INSET_DP..Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
                            absoluteMax = Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
                            sliderTag = ReaderTestTags.SLIDER_CAPTION_HORIZONTAL_INSET,
                            isCapsuleMode = false,
                            onValueChange = { newValue ->
                                val updated = when (activeTarget) {
                                    ReaderCaptionCalibrationTarget.FOOTER -> config.copy(footerHorizontalInsetDp = newValue)
                                    ReaderCaptionCalibrationTarget.HEADER -> config.copy(headerHorizontalInsetDp = newValue)
                                }
                                onConfigChanged(updated)
                            },
                            onValueChangeFinished = onCommitChanges,
                        )

                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TypographySliderRow(
                                label = verticalSliderLabel,
                                value = activeVerticalDp,
                                baseRange = verticalSliderRange,
                                absoluteMax = Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP,
                                sliderTag = ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET,
                                isCapsuleMode = false,
                                onValueChange = { newValue ->
                                    val updated = when (activeTarget) {
                                        ReaderCaptionCalibrationTarget.FOOTER -> config.copy(footerVerticalInsetDp = newValue)
                                        ReaderCaptionCalibrationTarget.HEADER -> config.copy(headerVerticalInsetDp = newValue)
                                    }
                                    onConfigChanged(updated)
                                },
                                onValueChangeFinished = onCommitChanges,
                            )

                            if (activeTarget == ReaderCaptionCalibrationTarget.HEADER) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag(ReaderTestTags.CAPTION_HEADER_NEGATIVE_HINT),
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.reader_caption_header_negative_bound_format,
                                                headerVerticalMinDp,
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = "0 dp",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "+${Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP} dp",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = if (safeCutoutLiftCapDp > 0) {
                                            stringResource(
                                                R.string.reader_caption_header_negative_hint_active,
                                                safeCutoutLiftCapDp,
                                            )
                                        } else {
                                            stringResource(R.string.reader_caption_header_negative_hint_inactive)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(
                    enabled = config.isCustomized,
                    onClick = onResetDefaults,
                    modifier = Modifier.testTag(ReaderTestTags.CAPTION_CALIBRATION_RESET_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.reader_caption_calibration_reset),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                FilledTonalButton(
                    onClick = onDone,
                    modifier = Modifier.testTag(ReaderTestTags.CAPTION_CALIBRATION_DONE_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.reader_caption_calibration_done),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderCaptionTargetTab(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    hasModifiedOffsets: Boolean,
    dotTestTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Tab(
        selected = selected,
        onClick = onClick,
        selectedContentColor = MaterialTheme.colorScheme.primary,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
        text = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                if (hasModifiedOffsets) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .testTag(dotTestTag),
                    )
                }
            }
        },
    )
}

/**
 * Fullscreen WYSIWYG reader simulation overlay launched from Profile Reader Settings so users can
 * calibrate running header/footer insets directly against their device's real physical rounded
 * corners and display cutouts without first opening a novel chapter (`Issue #257`).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReaderCaptionFullscreenCalibrationOverlay(
    preferences: Wenku8UserPreferences,
    onCaptionLayoutChanged: (ReaderCaptionLayoutConfig) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isEinkMode = LocalEinkMode.current
    val currentOrientation = LocalConfiguration.current.orientation

    var liveConfig by remember(preferences.readerCaptionLayoutConfig) {
        mutableStateOf(preferences.readerCaptionLayoutConfig)
    }
    var activeTarget by rememberSaveable { mutableStateOf(ReaderCaptionCalibrationTarget.FOOTER) }

    val commitCurrent: () -> Unit = {
        onCaptionLayoutChanged(liveConfig)
    }
    val commitAndDismiss: () -> Unit = {
        onCaptionLayoutChanged(liveConfig)
        onDismiss()
    }
    val latestCommitAndDismiss by rememberUpdatedState(commitAndDismiss)
    BackHandler(onBack = commitAndDismiss)

    val appearanceConfig = preferences.readerAppearanceConfig
    val palette = remember(
        appearanceConfig,
        isEinkMode,
        preferences.readerCustomFontPath,
    ) {
        resolveReaderVisualPalette(
            appearance = appearanceConfig,
            isEinkMode = isEinkMode,
            customFontPath = preferences.readerCustomFontPath,
        )
    }
    val isGlobalThemeDark = !isEinkMode && preferences.themeMode.isDarkEffective(isSystemInDarkTheme())
    val readerChromeColorScheme = resolveReaderChromeColorScheme(
        globalColorScheme = MaterialTheme.colorScheme,
        isGlobalThemeDark = isGlobalThemeDark,
        isEinkMode = isEinkMode,
        isCanvasDark = palette.isDarkPalette,
        usePureAmoledChrome = !appearanceConfig.isUsingCustomBackground &&
            appearanceConfig.paperPreset == ReaderPaperPreset.PURE_AMOLED,
    )
    val parchmentAssets = rememberReaderParchmentAssets(
        enabled = palette.useSimulatedParchmentTexture,
    )
    val previewFontFamily = remember(palette.customTypeface) {
        when {
            palette.customTypeface === Typeface.SERIF -> FontFamily.Serif
            palette.customTypeface != null -> FontFamily(palette.customTypeface)
            else -> FontFamily.SansSerif
        }
    }

    // Match UnifiedReaderScreen's fullscreen system bar takeover & clean restoration on exit.
    val isInMultiWindowMode = rememberIsInMultiWindowMode(context.findHostActivity())
    val readerSystemBars = remember(context, view) {
        ReaderSystemBars(context.findHostActivity()?.window, view)
    }
    val shouldUseLightBars = !palette.isDarkPalette
    val latestShouldUseLightBars by rememberUpdatedState(shouldUseLightBars)

    DisposableEffect(readerSystemBars, lifecycleOwner) {
        readerSystemBars.apply(
            isInMultiWindowMode = isInMultiWindowMode.value,
            shouldUseLightBars = shouldUseLightBars,
            shouldShowStatusBar = false,
        )
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) {
                readerSystemBars.apply(
                    isInMultiWindowMode = isInMultiWindowMode.value,
                    shouldUseLightBars = latestShouldUseLightBars,
                    shouldShowStatusBar = false,
                )
            }
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                readerSystemBars.apply(
                    isInMultiWindowMode = isInMultiWindowMode.value,
                    shouldUseLightBars = latestShouldUseLightBars,
                    shouldShowStatusBar = false,
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            runCatching { view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener) }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            readerSystemBars.restore()
        }
    }

    LaunchedEffect(shouldUseLightBars, currentOrientation, isInMultiWindowMode.value) {
        readerSystemBars.apply(
            isInMultiWindowMode = isInMultiWindowMode.value,
            shouldUseLightBars = shouldUseLightBars,
            shouldShowStatusBar = false,
        )
    }

    val readerSafeInsets = if (isInMultiWindowMode.value) {
        WindowInsets.systemBars.union(WindowInsets.displayCutout)
    } else {
        WindowInsets.displayCutout.union(WindowInsets.captionBar)
    }
    val safeLeftPx = readerSafeInsets.getLeft(density, LayoutDirection.Ltr)
    val safeRightPx = readerSafeInsets.getRight(density, LayoutDirection.Ltr)
    val safeTopPx = readerSafeInsets.getTop(density)
    val safeBottomPx = readerSafeInsets.getBottom(density)
    val maxHeaderTopCutoutLiftPx = if (isInMultiWindowMode.value) {
        0f
    } else {
        WindowInsets.displayCutout.getTop(density).toFloat()
    }
    val displayCornerRadiiPx = rememberReaderDisplayCornerRadiiPx()
    val clockLabel = rememberSystemClockText()

    val previewHeaderTitle = stringResource(R.string.reader_caption_preview_header)
    val previewSampleText = stringResource(R.string.reader_fullscreen_preview_sample)
    val previewParagraphs = remember(previewSampleText) {
        previewSampleText.lines().filter { it.isNotBlank() }
    }

    MaterialExpressiveTheme(
        colorScheme = readerChromeColorScheme,
        motionScheme = MaterialTheme.motionScheme,
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
    ) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                if (palette.customBackgroundFile != null) {
                    drawRect(color = palette.backgroundColor)
                } else {
                    drawReaderPaperBackground(
                        paperBackground = palette.backgroundColor,
                        parchmentAssets = parchmentAssets,
                    )
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { latestCommitAndDismiss() }
            }
            .testTag(ReaderTestTags.CAPTION_FULLSCREEN_PREVIEW),
    ) {
        val customBgFile = palette.customBackgroundFile
        if (customBgFile != null) {
            val bgRequest = rememberCustomBackgroundImageRequest(
                file = customBgFile,
                cacheKey = palette.customBackgroundCacheKey,
            )
            AsyncImage(
                model = bgRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (palette.customBackgroundScrimAlpha > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            palette.customBackgroundScrimColor.copy(
                                alpha = palette.customBackgroundScrimAlpha,
                            ),
                        ),
                )
            }
        }

        val viewportWidthPx = (constraints.maxWidth - safeLeftPx - safeRightPx).coerceAtLeast(0)
        val viewportHeightPx = (constraints.maxHeight - safeTopPx - safeBottomPx).coerceAtLeast(0)
        val paneMaxHeightDp = with(density) { constraints.maxHeight.toDp() }

        val captionGeometry = remember(
            density.density,
            density.fontScale,
            displayCornerRadiiPx,
            safeLeftPx,
            safeTopPx,
            safeRightPx,
            safeBottomPx,
            maxHeaderTopCutoutLiftPx,
            viewportWidthPx,
            viewportHeightPx,
            liveConfig,
            layoutDirection,
        ) {
            resolveReaderCaptionGeometry(
                density = density,
                cornerRadiiPx = displayCornerRadiiPx,
                outerSafeInsetsPx = ReaderOuterSafeInsetsPx(
                    leftPx = safeLeftPx.toFloat(),
                    topPx = safeTopPx.toFloat(),
                    rightPx = safeRightPx.toFloat(),
                    bottomPx = safeBottomPx.toFloat(),
                ),
                maxHeaderTopCutoutLiftPx = maxHeaderTopCutoutLiftPx,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                captionLayout = liveConfig,
                layoutDirection = layoutDirection,
            )
        }

        val captionStyle = resolveReaderCaptionTextStyle(LocalTextStyle.current)
        val accentColor = MaterialTheme.colorScheme.primary
        val headerGuideModifier = buildCaptionCalibrationGuideModifier(
            enabled = true,
            isPrimaryTarget = activeTarget == ReaderCaptionCalibrationTarget.HEADER,
            accentColor = accentColor,
            palette = palette,
        )
        val footerGuideModifier = buildCaptionCalibrationGuideModifier(
            enabled = true,
            isPrimaryTarget = activeTarget == ReaderCaptionCalibrationTarget.FOOTER,
            accentColor = accentColor,
            palette = palette,
        )
        val bodyStyle = resolveReaderFlowBodyTextStyle(
            baseStyle = LocalTextStyle.current,
            fontSizeSp = preferences.readerFontSizeSp,
            lineDistanceDp = preferences.readerLineDistanceDp,
            density = density,
        ).copy(fontFamily = previewFontFamily)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(readerSafeInsets),
        ) {
            // Sample prose showing exact reserved prose boundaries between header & footer captions.
            val headerReserveDp = with(density) { captionGeometry.headerEdgeReservePx.toDp() }
            val footerReserveDp = with(density) { captionGeometry.footerEdgeReservePx.toDp() }
            val prosePadding = resolveContinuousScrollContentPadding(
                pageEdgeDistanceDp = preferences.readerPageEdgeDistanceDp,
                captionEdgeReserveDp = headerReserveDp,
                fontSizeSp = preferences.readerFontSizeSp,
                maxContainerWidthDp = with(density) { viewportWidthPx.toDp() },
                footerCaptionEdgeReserveDp = footerReserveDp,
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(preferences.readerParagraphDistanceDp.coerceAtLeast(0).dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(prosePadding)
                    .clipToBounds(),
            ) {
                previewParagraphs.forEach { paragraph ->
                    Text(
                        text = paragraph,
                        color = palette.primaryInkColor.copy(alpha = 0.72f),
                        style = bodyStyle,
                        textAlign = TextAlign.Justify,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Live running header caption
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = -captionGeometry.headerLiftIntoCutoutDp)
                    .fillMaxWidth()
                    .testTag(ReaderTestTags.READER_HEADER_CAPTION)
                    .padding(
                        start = captionGeometry.headerStartPaddingDp,
                        end = captionGeometry.headerEndPaddingDp,
                        top = captionGeometry.headerTopPaddingDp,
                        bottom = captionGeometry.headerBottomPaddingDp,
                    ),
            ) {
                Text(
                    text = previewHeaderTitle,
                    color = palette.secondaryInkColor,
                    style = captionStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(headerGuideModifier)
                        .testTag(ReaderTestTags.READER_HEADER_TITLE_LABEL),
                )
            }

            // Live running footer caption
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .testTag(ReaderTestTags.READER_FOOTER_CAPTION)
                    .padding(
                        start = captionGeometry.footerStartPaddingDp,
                        end = captionGeometry.footerEndPaddingDp,
                        top = captionGeometry.footerTopPaddingDp,
                        bottom = captionGeometry.footerBottomPaddingDp,
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(footerGuideModifier),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "1 / 12 (8%)",
                        color = palette.secondaryInkColor,
                        style = captionStyle,
                        modifier = Modifier.testTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL),
                    )
                    Text(
                        text = clockLabel,
                        color = palette.secondaryInkColor,
                        style = captionStyle,
                        modifier = Modifier.testTag(ReaderTestTags.READER_CLOCK_LABEL),
                    )
                }
            }
        }

        // Centered calibration card leaves all four physical corners & captions 100% unobstructed.
        val captionReserveTotalDp = with(density) {
            (captionGeometry.headerEdgeReservePx + captionGeometry.footerEdgeReservePx).toDp()
        }
        val calibrationMaxHeightDp = (paneMaxHeightDp - captionReserveTotalDp - 32.dp)
            .coerceAtLeast(180.dp)
            .coerceAtMost(560.dp)
        val maxHeaderCutoutLiftDp = with(density) { maxHeaderTopCutoutLiftPx.toDp().value.roundToInt() }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
        ) {
            ReaderCaptionCalibrationCard(
                config = liveConfig,
                activeTarget = activeTarget,
                onSelectTarget = { activeTarget = it },
                hasDetectedRoundedCorners = displayCornerRadiiPx.hasAnyRoundedCorner,
                isCornerApiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                maxHeaderCutoutLiftDp = maxHeaderCutoutLiftDp,
                maxHeightDp = calibrationMaxHeightDp,
                onConfigChanged = { liveConfig = it },
                onCommitChanges = commitCurrent,
                onResetDefaults = {
                    liveConfig = ReaderCaptionLayoutConfig.Default
                    onCaptionLayoutChanged(ReaderCaptionLayoutConfig.Default)
                },
                onDone = commitAndDismiss,
            )
        }
    }
    }
}
