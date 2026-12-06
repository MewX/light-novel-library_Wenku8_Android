package org.mewx.wenku8.ui.reader

import android.graphics.Typeface
import android.view.ViewTreeObserver
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.preferences.ReaderAppearanceConfig
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.data.repository.CustomAssetSlot
import org.mewx.wenku8.data.repository.StorageAndCacheRepository
import org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.ui.components.horizontalScrollFadeEdge
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import org.mewx.wenku8.util.launchSafSafely
import kotlin.math.roundToInt

/** Active tab inside [ReaderAppearanceStudioCard] (`#254`, `#122`). */
enum class ReaderAppearanceStudioTab {
    PAPER_AND_BACKGROUND,
    TEXT_COLOR,
}

/**
 * Reusable horizontal paper-preset chip strip with compact circular swatch dots, plus an optional
 * trailing `[自定义图]` chip whenever a custom background image has been imported (`#254`, `#122`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderPaperPresetChipRow(
    config: ReaderAppearanceConfig,
    fadeColor: Color,
    onSelectPaperPreset: (ReaderPaperPreset) -> Unit,
    onSelectCustomBackground: () -> Unit,
    useWrappedFlow: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val isEinkMode = LocalEinkMode.current
    val chipsContent: @Composable () -> Unit = {
        ReaderPaperPreset.entries.forEach { preset ->
            val isSelected = !config.isUsingCustomBackground && config.paperPreset == preset
            FilterChip(
                selected = isSelected,
                onClick = { onSelectPaperPreset(preset) },
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color(preset.backgroundArgb))
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                                shape = CircleShape,
                            ),
                    )
                },
                label = {
                    Text(
                        text = resolveReaderPaperPresetLabel(preset),
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                modifier = Modifier.testTag("${ReaderTestTags.PAPER_PRESET_CHIP_PREFIX}${preset.name}"),
            )
        }
        if (config.hasSavedCustomBackground) {
            FilterChip(
                selected = config.isUsingCustomBackground,
                onClick = onSelectCustomBackground,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                },
                label = {
                    Text(
                        text = stringResource(R.string.reader_paper_preset_custom_image),
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                modifier = Modifier.testTag(ReaderTestTags.PAPER_CUSTOM_BG_CHIP),
            )
        }
    }

    if (useWrappedFlow) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = modifier.fillMaxWidth(),
        ) {
            chipsContent()
        }
    } else {
        val scrollState = rememberScrollState()
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier
                .fillMaxWidth()
                .horizontalScrollFadeEdge(
                    scrollState = scrollState,
                    fadeColor = fadeColor,
                    isEink = isEinkMode,
                    einkIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
                )
                .horizontalScroll(scrollState),
        ) {
            chipsContent()
        }
    }
}

/**
 * Compact bottom-anchored live-preview floating card for reader paper, custom background image
 * (light or dark + 3-level scrim), and per-polarity text color customization (`#254`, `#122`).
 *
 * Visually mirrors [ReaderCaptionCalibrationCard] (`#257`): a translucent `extraLarge` floating
 * card with an inner `SecondaryTabRow` (`纸张与背景` / `文字颜色`) inside a recessed tonal panel,
 * leaving the upper half of the reading viewport unobstructed so every adjustment previews live
 * against real novel prose.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderAppearanceStudioCard(
    config: ReaderAppearanceConfig,
    activeTab: ReaderAppearanceStudioTab,
    onSelectTab: (ReaderAppearanceStudioTab) -> Unit,
    maxHeightDp: Dp,
    canImportCustomAssets: Boolean,
    onConfigChanged: (ReaderAppearanceConfig) -> Unit,
    onPickCustomBackground: () -> Unit,
    onResetDefaults: () -> Unit,
    onDone: () -> Unit,
) {
    val isEinkMode = LocalEinkMode.current
    val cardShape = MaterialTheme.shapes.extraLarge
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
        alpha = if (isEinkMode) 1f else 0.94f,
    )
    val panelShape = MaterialTheme.shapes.large
    val panelColor = if (isEinkMode) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    var showCustomColorDialog by rememberSaveable { mutableStateOf(false) }

    val curatedSwatches = if (config.isDarkCanvas) {
        DARK_CANVAS_INK_SWATCHES
    } else {
        LIGHT_CANVAS_INK_SWATCHES
    }
    val activeInkArgb = config.activeTextColorOverrideArgb
    val isCustomNonSwatchInk = activeInkArgb != 0L && curatedSwatches.none { it.argb == activeInkArgb }

    Surface(
        shape = cardShape,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (isEinkMode) 0.dp else 4.dp,
        shadowElevation = if (isEinkMode) 0.dp else 6.dp,
        modifier = Modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .heightIn(max = maxHeightDp)
            .einkHairlineBorder(cardShape)
            .pointerInput(Unit) {
                detectTapGestures { /* absorb taps on card background without merging descendant semantics */ }
            }
            .testTag(ReaderTestTags.APPEARANCE_STUDIO_CARD),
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
                    text = stringResource(R.string.reader_appearance_studio_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.reader_appearance_studio_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (isEinkMode) {
                Text(
                    text = stringResource(R.string.reader_appearance_eink_override_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            val selectedTabIndex = when (activeTab) {
                ReaderAppearanceStudioTab.PAPER_AND_BACKGROUND -> 0
                ReaderAppearanceStudioTab.TEXT_COLOR -> 1
            }

            Surface(
                shape = panelShape,
                color = panelColor,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .einkHairlineBorder(panelShape),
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
                            .testTag(ReaderTestTags.APPEARANCE_TAB_ROW),
                    ) {
                        ReaderAppearanceTab(
                            selected = activeTab == ReaderAppearanceStudioTab.PAPER_AND_BACKGROUND,
                            icon = Icons.Outlined.PhotoLibrary,
                            label = stringResource(R.string.reader_appearance_tab_paper),
                            hasModifiedDot = config.isUsingCustomBackground,
                            dotTestTag = ReaderTestTags.APPEARANCE_TAB_PAPER_MODIFIED_DOT,
                            onClick = { onSelectTab(ReaderAppearanceStudioTab.PAPER_AND_BACKGROUND) },
                            modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_TAB_PAPER),
                        )
                        ReaderAppearanceTab(
                            selected = activeTab == ReaderAppearanceStudioTab.TEXT_COLOR,
                            icon = Icons.Outlined.TextFields,
                            label = stringResource(R.string.reader_appearance_tab_ink),
                            hasModifiedDot = config.hasActiveTextColorOverride,
                            dotTestTag = ReaderTestTags.APPEARANCE_TAB_INK_MODIFIED_DOT,
                            onClick = { onSelectTab(ReaderAppearanceStudioTab.TEXT_COLOR) },
                            modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_TAB_INK),
                        )
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        when (activeTab) {
                            ReaderAppearanceStudioTab.PAPER_AND_BACKGROUND -> {
                                ReaderPaperPresetChipRow(
                                    config = config,
                                    fadeColor = panelColor,
                                    useWrappedFlow = true,
                                    onSelectPaperPreset = { preset ->
                                        onConfigChanged(
                                            config.copy(
                                                paperPreset = preset,
                                                customBackgroundEnabled = false,
                                            ),
                                        )
                                    },
                                    onSelectCustomBackground = {
                                        onConfigChanged(config.copy(customBackgroundEnabled = true))
                                    },
                                )

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    OutlinedButton(
                                        enabled = canImportCustomAssets,
                                        onClick = onPickCustomBackground,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag(ReaderTestTags.APPEARANCE_PICK_BG_BUTTON),
                                    ) {
                                        Text(
                                            text = stringResource(
                                                if (config.hasSavedCustomBackground) {
                                                    R.string.reader_appearance_bg_replace
                                                } else {
                                                    R.string.reader_appearance_bg_pick
                                                },
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (config.hasSavedCustomBackground) {
                                        TextButton(
                                            onClick = {
                                                onConfigChanged(
                                                    config.copy(
                                                        customBackgroundPath = "",
                                                        customBackgroundEnabled = false,
                                                    ),
                                                )
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_CLEAR_BG_BUTTON),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.reader_appearance_bg_clear),
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }

                                if (config.isUsingCustomBackground) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = stringResource(R.string.reader_appearance_bg_polarity_title),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            FilterChip(
                                                selected = !config.customBackgroundIsDark,
                                                onClick = {
                                                    onConfigChanged(config.copy(customBackgroundIsDark = false))
                                                },
                                                label = {
                                                    Text(
                                                        text = stringResource(R.string.reader_appearance_bg_polarity_light),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                },
                                                modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_BG_POLARITY_LIGHT),
                                            )
                                            FilterChip(
                                                selected = config.customBackgroundIsDark,
                                                onClick = {
                                                    onConfigChanged(config.copy(customBackgroundIsDark = true))
                                                },
                                                label = {
                                                    Text(
                                                        text = stringResource(R.string.reader_appearance_bg_polarity_dark),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                },
                                                modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_BG_POLARITY_DARK),
                                            )
                                        }
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = stringResource(R.string.reader_appearance_scrim_title),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            ReaderBackgroundScrimLevel.entries.forEach { level ->
                                                FilterChip(
                                                    selected = config.customBackgroundScrimLevel == level,
                                                    onClick = {
                                                        onConfigChanged(
                                                            config.copy(customBackgroundScrimLevel = level),
                                                        )
                                                    },
                                                    label = {
                                                        Text(
                                                            text = resolveReaderScrimLabel(level),
                                                            maxLines = 1,
                                                            softWrap = false,
                                                        )
                                                    },
                                                    modifier = Modifier.testTag(
                                                        "${ReaderTestTags.APPEARANCE_SCRIM_CHIP_PREFIX}${level.name}",
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                } else if (!config.hasSavedCustomBackground) {
                                    Text(
                                        text = stringResource(R.string.reader_appearance_bg_empty_tip),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            ReaderAppearanceStudioTab.TEXT_COLOR -> {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    FilterChip(
                                        selected = !config.hasActiveTextColorOverride,
                                        onClick = {
                                            onConfigChanged(config.withActiveTextColorOverride(0L))
                                        },
                                        label = {
                                            Text(
                                                text = stringResource(R.string.reader_appearance_ink_follow_preset),
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        },
                                        modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_INK_FOLLOW_PRESET),
                                    )
                                    FilterChip(
                                        selected = isCustomNonSwatchInk,
                                        onClick = { showCustomColorDialog = true },
                                        leadingIcon = if (isCustomNonSwatchInk) {
                                            {
                                                Box(
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(activeInkArgb))
                                                        .border(
                                                            width = 1.dp,
                                                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                                                            shape = CircleShape,
                                                        ),
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        label = {
                                            Text(
                                                text = if (isCustomNonSwatchInk) {
                                                    formatHexRgb(activeInkArgb)
                                                } else {
                                                    stringResource(R.string.reader_appearance_ink_custom_action)
                                                },
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        },
                                        modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_INK_CUSTOM_BUTTON),
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    curatedSwatches.forEach { swatch ->
                                        val isSwatchSelected = activeInkArgb == swatch.argb
                                        val swatchLabel = stringResource(swatch.labelResId)
                                        ReaderInkSwatchButton(
                                            color = Color(swatch.argb),
                                            label = swatchLabel,
                                            selected = isSwatchSelected,
                                            onClick = {
                                                onConfigChanged(config.withActiveTextColorOverride(swatch.argb))
                                            },
                                            modifier = Modifier.testTag(
                                                "${ReaderTestTags.APPEARANCE_INK_SWATCH_PREFIX}${swatch.id}",
                                            ),
                                        )
                                    }
                                }

                                Text(
                                    text = stringResource(
                                        if (config.isDarkCanvas) {
                                            R.string.reader_appearance_ink_scope_dark
                                        } else {
                                            R.string.reader_appearance_ink_scope_light
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                if (!config.isUsingCustomBackground && config.hasActiveTextColorOverride) {
                                    val contrastRatio = computeWcagContrastRatio(
                                        foreground = Color(activeInkArgb),
                                        background = Color(config.paperPreset.backgroundArgb),
                                    )
                                    if (contrastRatio < LOW_CONTRAST_WARNING_THRESHOLD) {
                                        Text(
                                            text = stringResource(R.string.reader_appearance_low_contrast_warning),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_LOW_CONTRAST_WARNING),
                                        )
                                    }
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
                    enabled = config.isCustomizedForCurrentCanvas,
                    onClick = onResetDefaults,
                    modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_STUDIO_RESET_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.reader_appearance_studio_reset),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                FilledTonalButton(
                    onClick = onDone,
                    modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_STUDIO_DONE_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.reader_appearance_studio_done),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }

    if (showCustomColorDialog) {
        val seedColorArgb = if (activeInkArgb != 0L) {
            activeInkArgb
        } else if (config.isUsingCustomBackground) {
            if (config.customBackgroundIsDark) 0xFFECECE9L else 0xFF1F1C18L
        } else {
            config.paperPreset.primaryTextArgb
        }
        val previewBackdropColor = if (config.isUsingCustomBackground) {
            if (config.customBackgroundIsDark) {
                CUSTOM_DARK_BACKGROUND_BASE_COLOR
            } else {
                CUSTOM_LIGHT_BACKGROUND_BASE_COLOR
            }
        } else {
            Color(config.paperPreset.backgroundArgb)
        }
        ReaderCustomInkColorDialog(
            initialColorArgb = seedColorArgb,
            previewBackdropColor = previewBackdropColor,
            showSolidContrastWarning = !config.isUsingCustomBackground,
            onDismiss = { showCustomColorDialog = false },
            onConfirm = { pickedArgb ->
                showCustomColorDialog = false
                onConfigChanged(config.withActiveTextColorOverride(pickedArgb))
            },
        )
    }
}

@Composable
private fun ReaderAppearanceTab(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    hasModifiedDot: Boolean,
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
                if (hasModifiedDot) {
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

@Composable
private fun ReaderInkSwatchButton(
    color: Color,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val swatchLuma = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
    val checkTint = if (swatchLuma > 0.55f) Color(0xFF141615) else Color(0xFFFFFFFF)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            }
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(color)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                    },
                    shape = CircleShape,
                ),
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = checkTint,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Suppress("DEPRECATION")
@Composable
private fun ReaderCustomInkColorDialog(
    initialColorArgb: Long,
    previewBackdropColor: Color,
    showSolidContrastWarning: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val initialHsl = remember(initialColorArgb) { colorArgbToHsl(initialColorArgb) }
    var hue by remember(initialColorArgb) { mutableFloatStateOf(initialHsl.first) }
    var saturation by remember(initialColorArgb) { mutableFloatStateOf(initialHsl.second) }
    var lightness by remember(initialColorArgb) { mutableFloatStateOf(initialHsl.third) }
    var hexInput by remember(initialColorArgb) { mutableStateOf(formatHexRgb(initialColorArgb)) }
    var hexError by remember(initialColorArgb) { mutableStateOf(false) }

    val resolvedArgb = hslToColorArgb(hue, saturation, lightness)
    val resolvedColor = Color(resolvedArgb)
    val contrastRatio = computeWcagContrastRatio(resolvedColor, previewBackdropColor)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_appearance_custom_color_dialog_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Surface(
                    color = previewBackdropColor,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.reader_appearance_custom_color_preview_sample),
                        color = resolvedColor,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }

                if (showSolidContrastWarning && contrastRatio < LOW_CONTRAST_WARNING_THRESHOLD) {
                    Text(
                        text = stringResource(R.string.reader_appearance_low_contrast_warning),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        hexInput = raw.take(7)
                        val parsed = parseHexRgbOrNull(raw)
                        if (parsed != null) {
                            hexError = false
                            val (h, s, l) = colorArgbToHsl(parsed)
                            hue = h
                            saturation = s
                            lightness = l
                        } else {
                            hexError = true
                        }
                    },
                    singleLine = true,
                    isError = hexError,
                    label = { Text(stringResource(R.string.reader_appearance_custom_color_hex_label)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ReaderTestTags.APPEARANCE_CUSTOM_COLOR_HEX_INPUT),
                )

                Column {
                    Text(
                        text = stringResource(
                            R.string.reader_appearance_custom_color_hue_format,
                            hue.roundToInt(),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = hue,
                        onValueChange = {
                            hue = it
                            hexError = false
                            hexInput = formatHexRgb(hslToColorArgb(it, saturation, lightness))
                        },
                        valueRange = 0f..360f,
                    )
                }

                Column {
                    Text(
                        text = stringResource(
                            R.string.reader_appearance_custom_color_sat_format,
                            (saturation * 100f).roundToInt(),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = saturation,
                        onValueChange = {
                            saturation = it
                            hexError = false
                            hexInput = formatHexRgb(hslToColorArgb(hue, it, lightness))
                        },
                        valueRange = 0f..1f,
                    )
                }

                Column {
                    Text(
                        text = stringResource(
                            R.string.reader_appearance_custom_color_light_format,
                            (lightness * 100f).roundToInt(),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = lightness,
                        onValueChange = {
                            lightness = it
                            hexError = false
                            hexInput = formatHexRgb(hslToColorArgb(hue, saturation, it))
                        },
                        valueRange = 0f..1f,
                    )
                }
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = { onConfirm(resolvedArgb) },
                modifier = Modifier.testTag(ReaderTestTags.APPEARANCE_CUSTOM_COLOR_CONFIRM_BUTTON),
            ) {
                Text(stringResource(R.string.reader_appearance_custom_color_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * Fullscreen WYSIWYG reader appearance studio launched from Profile Reader Settings (`#254`, `#122`).
 *
 * Mirrors [ReaderCaptionFullscreenCalibrationOverlay] (`#257`): renders full-screen sample novel
 * prose with the user's real typography, paper/parchment/custom-background/scrim, and running
 * captions, overlaid with the exact same [ReaderAppearanceStudioCard] used inside the reader.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReaderAppearanceFullscreenStudioOverlay(
    preferences: Wenku8UserPreferences,
    storageAndCacheRepository: StorageAndCacheRepository?,
    onAppearanceChanged: (ReaderAppearanceConfig) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val isEinkMode = LocalEinkMode.current
    val currentOrientation = LocalConfiguration.current.orientation

    var liveConfig by remember(preferences.readerAppearanceConfig) {
        mutableStateOf(preferences.readerAppearanceConfig)
    }
    var activeTab by rememberSaveable { mutableStateOf(ReaderAppearanceStudioTab.PAPER_AND_BACKGROUND) }
    val snackbarHostState = remember { SnackbarHostState() }

    val updateAndCommit: (ReaderAppearanceConfig) -> Unit = { updated ->
        val sanitized = updated.sanitized()
        liveConfig = sanitized
        onAppearanceChanged(sanitized)
    }
    val dismissAndCommit: () -> Unit = {
        onAppearanceChanged(liveConfig.sanitized())
        onDismiss()
    }
    val latestDismissAndCommit by rememberUpdatedState(dismissAndCommit)
    BackHandler(onBack = dismissAndCommit)

    val bgUpdatedDarkMsg = stringResource(R.string.reader_appearance_bg_imported_dark)
    val bgUpdatedLightMsg = stringResource(R.string.reader_appearance_bg_imported_light)
    val bgImportFailedMsg = stringResource(R.string.reader_appearance_bg_import_failed)
    val noFilePickerMessage = stringResource(R.string.saf_file_picker_unavailable)

    val customBackgroundPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null && storageAndCacheRepository != null) {
            coroutineScope.launch {
                storageAndCacheRepository.importCustomAsset(
                    contentResolver = context.contentResolver,
                    sourceUri = uri,
                    slot = CustomAssetSlot.READER_BACKGROUND,
                ).onSuccess { savedFile ->
                    val detectedDark = withContext(Dispatchers.IO) {
                        analyzeCustomBackgroundIsDark(savedFile)
                    }
                    updateAndCommit(
                        liveConfig.copy(
                            customBackgroundPath = savedFile.absolutePath,
                            customBackgroundEnabled = true,
                            customBackgroundIsDark = detectedDark,
                        ),
                    )
                    snackbarHostState.showSnackbar(
                        if (detectedDark) bgUpdatedDarkMsg else bgUpdatedLightMsg,
                    )
                }.onFailure {
                    snackbarHostState.showSnackbar(bgImportFailedMsg)
                }
            }
        }
    }

    val palette = remember(
        liveConfig,
        isEinkMode,
        preferences.readerCustomFontPath,
    ) {
        resolveReaderVisualPalette(
            appearance = liveConfig,
            isEinkMode = isEinkMode,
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

    val isGlobalThemeDark = !isEinkMode && preferences.themeMode.isDarkEffective(isSystemInDarkTheme())
    val readerChromeColorScheme = resolveReaderChromeColorScheme(
        globalColorScheme = MaterialTheme.colorScheme,
        isGlobalThemeDark = isGlobalThemeDark,
        isEinkMode = isEinkMode,
        isCanvasDark = palette.isDarkPalette,
        usePureAmoledChrome = !liveConfig.isUsingCustomBackground &&
            liveConfig.paperPreset == ReaderPaperPreset.PURE_AMOLED,
    )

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
                    detectTapGestures { latestDismissAndCommit() }
                }
                .testTag(ReaderTestTags.APPEARANCE_FULLSCREEN_PREVIEW),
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
                preferences.readerCaptionLayoutConfig,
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
                    captionLayout = preferences.readerCaptionLayoutConfig,
                    layoutDirection = layoutDirection,
                )
            }

            val captionStyle = resolveReaderCaptionTextStyle(LocalTextStyle.current)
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
                            color = palette.primaryInkColor,
                            style = bodyStyle,
                            textAlign = TextAlign.Justify,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = -captionGeometry.headerLiftIntoCutoutDp)
                        .fillMaxWidth()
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
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(
                            start = captionGeometry.footerStartPaddingDp,
                            end = captionGeometry.footerEndPaddingDp,
                            top = captionGeometry.footerTopPaddingDp,
                            bottom = captionGeometry.footerBottomPaddingDp,
                        ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "1 / 12 (8%)",
                            color = palette.secondaryInkColor,
                            style = captionStyle,
                        )
                        Text(
                            text = clockLabel,
                            color = palette.secondaryInkColor,
                            style = captionStyle,
                        )
                    }
                }
            }

            // Bottom-anchored floating studio card keeps upper prose unobstructed for live inspection.
            val studioMaxHeightDp = (paneMaxHeightDp * 0.58f)
                .coerceIn(220.dp, 460.dp)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(readerSafeInsets)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                SnackbarHost(hostState = snackbarHostState)
                ReaderAppearanceStudioCard(
                    config = liveConfig,
                    activeTab = activeTab,
                    onSelectTab = { activeTab = it },
                    maxHeightDp = studioMaxHeightDp,
                    canImportCustomAssets = storageAndCacheRepository != null,
                    onConfigChanged = updateAndCommit,
                    onPickCustomBackground = {
                        customBackgroundPicker.launchSafSafely(arrayOf("image/*")) {
                            coroutineScope.launch { snackbarHostState.showSnackbar(noFilePickerMessage) }
                        }
                    },
                    onResetDefaults = {
                        updateAndCommit(
                            liveConfig
                                .withActiveTextColorOverride(0L)
                                .copy(customBackgroundScrimLevel = ReaderBackgroundScrimLevel.SOFT),
                        )
                    },
                    onDone = dismissAndCommit,
                )
            }
        }
    }
}
