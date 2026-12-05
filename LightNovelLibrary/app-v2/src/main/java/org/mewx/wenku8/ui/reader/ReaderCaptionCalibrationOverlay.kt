package org.mewx.wenku8.ui.reader

import android.graphics.Typeface
import android.os.Build
import android.view.ViewTreeObserver
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder

/**
 * Compact centered floating calibration card for running header/footer corner avoidance and manual
 * insets (`Issue #257`). Positioned at screen center with HUD bars hidden so all four physical
 * display corners stay 100% visible while dragging sliders or stepping offsets.
 */
@Composable
internal fun ReaderCaptionCalibrationCard(
    autoAvoidCorners: Boolean,
    horizontalInsetDp: Int,
    verticalInsetDp: Int,
    hasDetectedRoundedCorners: Boolean,
    isCornerApiSupported: Boolean,
    maxHeightDp: Dp,
    onAutoAvoidCornersChanged: (Boolean) -> Unit,
    onHorizontalInsetChanged: (Int) -> Unit,
    onVerticalInsetChanged: (Int) -> Unit,
    onCommitChanges: () -> Unit,
    onResetDefaults: () -> Unit,
    onDone: () -> Unit,
) {
    val isEinkMode = LocalEinkMode.current
    val cardShape = MaterialTheme.shapes.extraLarge
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
        alpha = if (isEinkMode) 1f else 0.94f,
    )
    val isCustomized = autoAvoidCorners != Wenku8UserPreferences.DEFAULT_READER_CAPTION_AUTO_AVOID_CORNERS ||
        horizontalInsetDp != Wenku8UserPreferences.DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP ||
        verticalInsetDp != Wenku8UserPreferences.DEFAULT_READER_CAPTION_VERTICAL_INSET_DP
    val autoAvoidSubtitle = when {
        !isCornerApiSupported -> stringResource(R.string.reader_caption_auto_avoid_desc_unsupported)
        hasDetectedRoundedCorners -> stringResource(R.string.reader_caption_auto_avoid_desc_detected)
        else -> stringResource(R.string.reader_caption_auto_avoid_desc_none)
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
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
            .testTag(ReaderTestTags.CAPTION_CALIBRATION_CARD),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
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
                checked = autoAvoidCorners,
                switchTag = ReaderTestTags.CAPTION_AUTO_AVOID_CORNERS_SWITCH,
                onCheckedChange = onAutoAvoidCornersChanged,
            )

            TypographySliderRow(
                label = stringResource(R.string.reader_caption_horizontal_inset_format, horizontalInsetDp),
                value = horizontalInsetDp,
                baseRange = Wenku8UserPreferences.MIN_READER_CAPTION_HORIZONTAL_INSET_DP..Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
                absoluteMax = Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
                sliderTag = ReaderTestTags.SLIDER_CAPTION_HORIZONTAL_INSET,
                isCapsuleMode = false,
                onValueChange = onHorizontalInsetChanged,
                onValueChangeFinished = onCommitChanges,
            )

            TypographySliderRow(
                label = stringResource(R.string.reader_caption_vertical_inset_format, verticalInsetDp),
                value = verticalInsetDp,
                baseRange = Wenku8UserPreferences.MIN_READER_CAPTION_VERTICAL_INSET_DP..Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP,
                absoluteMax = Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP,
                sliderTag = ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET,
                isCapsuleMode = false,
                onValueChange = onVerticalInsetChanged,
                onValueChangeFinished = onCommitChanges,
            )

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(
                    enabled = isCustomized,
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

/**
 * Fullscreen WYSIWYG reader simulation overlay launched from Profile Reader Settings so users can
 * calibrate running header/footer insets directly against their device's real physical rounded
 * corners and display cutouts without first opening a novel chapter (`Issue #257`).
 */
@Composable
internal fun ReaderCaptionFullscreenCalibrationOverlay(
    preferences: Wenku8UserPreferences,
    onCaptionLayoutChanged: (
        autoAvoidCorners: Boolean,
        horizontalInsetDp: Int,
        verticalInsetDp: Int,
    ) -> Unit,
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

    var liveAutoAvoidCorners by remember(preferences.readerCaptionAutoAvoidCorners) {
        mutableStateOf(preferences.readerCaptionAutoAvoidCorners)
    }
    var liveHorizontalInsetDp by remember(preferences.readerCaptionHorizontalInsetDp) {
        mutableIntStateOf(preferences.readerCaptionHorizontalInsetDp)
    }
    var liveVerticalInsetDp by remember(preferences.readerCaptionVerticalInsetDp) {
        mutableIntStateOf(preferences.readerCaptionVerticalInsetDp)
    }

    val commitAndDismiss: () -> Unit = {
        onCaptionLayoutChanged(
            liveAutoAvoidCorners,
            liveHorizontalInsetDp,
            liveVerticalInsetDp,
        )
        onDismiss()
    }
    val latestCommitAndDismiss by rememberUpdatedState(commitAndDismiss)
    BackHandler(onBack = commitAndDismiss)

    val systemDarkTheme = isSystemInDarkTheme()
    val effectivePaperPreset = when {
        preferences.themeMode != Wenku8ThemeMode.SYSTEM -> preferences.readerPaperPreset
        systemDarkTheme && !preferences.readerPaperPreset.isDark -> ReaderPaperPreset.CARBON_NIGHT
        !systemDarkTheme && preferences.readerPaperPreset.isDark -> {
            preferences.lastDayPaperPreset.takeIf { !it.isDark } ?: ReaderPaperPreset.PARCHMENT
        }
        else -> preferences.readerPaperPreset
    }
    val palette = remember(
        effectivePaperPreset,
        isEinkMode,
        preferences.readerCustomBackgroundPath,
        preferences.readerCustomFontPath,
    ) {
        resolveReaderVisualPalette(
            paperPreset = effectivePaperPreset,
            isEinkMode = isEinkMode,
            customBackgroundPath = preferences.readerCustomBackgroundPath,
            customFontPath = preferences.readerCustomFontPath,
        )
    }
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
    val displayCornerRadiiPx = rememberReaderDisplayCornerRadiiPx()
    val clockLabel = rememberSystemClockText()

    val previewHeaderTitle = stringResource(R.string.reader_caption_preview_header)
    val previewSampleText = stringResource(R.string.profile_reader_preview_sample)
    val previewParagraphs = remember(previewSampleText) {
        previewSampleText.lines().filter { it.isNotBlank() }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                if (palette.customDayBackgroundFile != null) {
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
        if (palette.customDayBackgroundFile != null) {
            AsyncImage(
                model = palette.customDayBackgroundFile,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.backgroundColor.copy(alpha = 0.72f)),
            )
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
            viewportWidthPx,
            viewportHeightPx,
            liveAutoAvoidCorners,
            liveHorizontalInsetDp,
            liveVerticalInsetDp,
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
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                autoAvoidCorners = liveAutoAvoidCorners,
                manualHorizontalInsetDp = liveHorizontalInsetDp,
                manualVerticalInsetDp = liveVerticalInsetDp,
                layoutDirection = layoutDirection,
            )
        }

        val captionStyle = resolveReaderCaptionTextStyle(LocalTextStyle.current)
        val guideModifier = buildCaptionCalibrationGuideModifier(
            enabled = true,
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
                    .padding(prosePadding),
            ) {
                previewParagraphs.forEach { paragraph ->
                    Text(
                        text = paragraph,
                        color = palette.primaryInkColor.copy(alpha = 0.72f),
                        style = bodyStyle,
                    )
                }
            }

            // Live running header caption
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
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
                        .then(guideModifier)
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
                        .then(guideModifier),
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
            .coerceAtMost(420.dp)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
        ) {
            ReaderCaptionCalibrationCard(
                autoAvoidCorners = liveAutoAvoidCorners,
                horizontalInsetDp = liveHorizontalInsetDp,
                verticalInsetDp = liveVerticalInsetDp,
                hasDetectedRoundedCorners = displayCornerRadiiPx.hasAnyRoundedCorner,
                isCornerApiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                maxHeightDp = calibrationMaxHeightDp,
                onAutoAvoidCornersChanged = { enabled ->
                    liveAutoAvoidCorners = enabled
                    onCaptionLayoutChanged(
                        enabled,
                        liveHorizontalInsetDp,
                        liveVerticalInsetDp,
                    )
                },
                onHorizontalInsetChanged = { newValue ->
                    liveHorizontalInsetDp = newValue
                },
                onVerticalInsetChanged = { newValue ->
                    liveVerticalInsetDp = newValue
                },
                onCommitChanges = {
                    onCaptionLayoutChanged(
                        liveAutoAvoidCorners,
                        liveHorizontalInsetDp,
                        liveVerticalInsetDp,
                    )
                },
                onResetDefaults = {
                    liveAutoAvoidCorners = Wenku8UserPreferences.DEFAULT_READER_CAPTION_AUTO_AVOID_CORNERS
                    liveHorizontalInsetDp = Wenku8UserPreferences.DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP
                    liveVerticalInsetDp = Wenku8UserPreferences.DEFAULT_READER_CAPTION_VERTICAL_INSET_DP
                    onCaptionLayoutChanged(
                        liveAutoAvoidCorners,
                        liveHorizontalInsetDp,
                        liveVerticalInsetDp,
                    )
                },
                onDone = commitAndDismiss,
            )
        }
    }
}
