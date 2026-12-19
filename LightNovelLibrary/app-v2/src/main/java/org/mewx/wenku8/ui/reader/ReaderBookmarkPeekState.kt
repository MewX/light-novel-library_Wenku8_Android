package org.mewx.wenku8.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.db.entity.ReadingProgressEntity
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import kotlin.math.roundToInt

/**
 * Entry origin of an active Bookmark Peek session (`Issue #283`).
 *
 * Distinguishes launches from the external Cross-Book Bookmarks Hub (`ReadingFootprintScreen`)
 * from in-reader jumps out of `BOOKMARKS_SHEET`, so system Back can seamlessly return the user
 * to their prior reading page for in-reader peeks while still closing straight back to the
 * Bookmarks Hub for external peeks.
 */
internal enum class BookmarkPeekEntryOrigin {
    EXTERNAL_BOOKMARKS_HUB,
    IN_READER_SHEET,
}

/**
 * Reflow-invariant snapshot of the novel's real reading progress captured before entering
 * Bookmark Peek Mode.
 */
@Immutable
internal data class ReaderProgressSnapshot(
    val vid: Int,
    val cid: Int,
    val volumeTitle: String = "",
    val chapterTitle: String = "",
    val paragraphIndex: Int = 0,
    val charOffset: Int = 0,
    val progressPermille: Int = 0,
    val pageIndexOneBased: Int = 0,
)

internal fun ReadingProgressEntity.toReaderProgressSnapshot(): ReaderProgressSnapshot =
    ReaderProgressSnapshot(
        vid = vid,
        cid = cid,
        volumeTitle = volumeTitle,
        chapterTitle = chapterTitle,
        paragraphIndex = paragraphIndex.coerceAtLeast(0),
        charOffset = charOffset.coerceAtLeast(0),
        progressPermille = progressPermille.coerceIn(0, 1000),
        pageIndexOneBased = 0,
    )

/**
 * Active Bookmark Peek Mode state (`Issue #283`).
 *
 * While non-null inside `UnifiedReaderScreen`, Room `reading_progress` writes are paused so
 * inspecting a bookmark (and flipping nearby context pages) never overwrites the user's real
 * reading position, history ordering, or home-screen widget.
 */
@Immutable
internal data class ReaderBookmarkPeekState(
    val entryOrigin: BookmarkPeekEntryOrigin,
    val originProgress: ReaderProgressSnapshot?,
    val originProgressLoaded: Boolean,
    val bookmarkCid: Int,
    val bookmarkChapterTitle: String = "",
)

/**
 * Type-safe [Saver] for nullable [ReaderBookmarkPeekState] so Activity recreation (e.g. rotation,
 * system dark-mode toggle, or process death) preserves Bookmark Peek protection and the captured
 * origin reading progress cleanly without risking `ClassCastException` on malformed bundles.
 */
internal val ReaderBookmarkPeekStateNullableSaver: Saver<ReaderBookmarkPeekState?, Any> = Saver(
    save = { state ->
        if (state == null) {
            null
        } else {
            val origin = state.originProgress
            arrayListOf<Any>(
                state.entryOrigin.name,
                state.originProgressLoaded,
                state.bookmarkCid,
                state.bookmarkChapterTitle,
                origin != null,
                origin?.vid ?: 0,
                origin?.cid ?: 0,
                origin?.volumeTitle ?: "",
                origin?.chapterTitle ?: "",
                origin?.paragraphIndex ?: 0,
                origin?.charOffset ?: 0,
                origin?.progressPermille ?: 0,
                origin?.pageIndexOneBased ?: 0,
            )
        }
    },
    restore = { raw ->
        val saved = raw as? List<*> ?: return@Saver null
        if (saved.size < 13) return@Saver null
        val originName = saved[0] as? String ?: return@Saver null
        val entryOrigin = BookmarkPeekEntryOrigin.entries.firstOrNull { it.name == originName }
            ?: return@Saver null
        val originProgressLoaded = saved[1] as? Boolean ?: return@Saver null
        val bookmarkCid = saved[2] as? Int ?: return@Saver null
        val bookmarkChapterTitle = saved[3] as? String ?: return@Saver null
        val hasOrigin = saved[4] as? Boolean ?: return@Saver null
        val originVid = saved[5] as? Int ?: return@Saver null
        val originCid = saved[6] as? Int ?: return@Saver null
        val originVolumeTitle = saved[7] as? String ?: return@Saver null
        val originChapterTitle = saved[8] as? String ?: return@Saver null
        val originParagraphIndex = saved[9] as? Int ?: return@Saver null
        val originCharOffset = saved[10] as? Int ?: return@Saver null
        val originProgressPermille = saved[11] as? Int ?: return@Saver null
        val originPageIndexOneBased = saved[12] as? Int ?: return@Saver null

        val originProgress = if (hasOrigin && originCid > 0) {
            ReaderProgressSnapshot(
                vid = originVid,
                cid = originCid,
                volumeTitle = originVolumeTitle,
                chapterTitle = originChapterTitle,
                paragraphIndex = originParagraphIndex.coerceAtLeast(0),
                charOffset = originCharOffset.coerceAtLeast(0),
                progressPermille = originProgressPermille.coerceIn(0, 1000),
                pageIndexOneBased = originPageIndexOneBased.coerceAtLeast(0),
            )
        } else {
            null
        }
        ReaderBookmarkPeekState(
            entryOrigin = entryOrigin,
            originProgress = originProgress,
            originProgressLoaded = originProgressLoaded,
            bookmarkCid = bookmarkCid,
            bookmarkChapterTitle = bookmarkChapterTitle,
        )
    },
)

/**
 * Formats a concise human-readable label for the preserved reading progress (e.g.
 * `"第三章 迷雾 · 第 100 页"` or `"第三章 迷雾 · 42%"`).
 */
internal fun formatBookmarkPeekOriginSummary(
    origin: ReaderProgressSnapshot,
    formatPage: (Int) -> String,
    formatPercent: (Int) -> String,
): String {
    val labelTitle = origin.chapterTitle.trim().ifBlank { origin.volumeTitle.trim() }
    val positionText = if (origin.pageIndexOneBased > 0) {
        formatPage(origin.pageIndexOneBased)
    } else {
        val percent = (origin.progressPermille.coerceIn(0, 1000) / 10f)
            .roundToInt()
            .coerceIn(0, 100)
        formatPercent(percent)
    }
    return if (labelTitle.isNotBlank()) {
        "$labelTitle · $positionText"
    } else {
        positionText
    }
}

/**
 * Compact single-row floating capsule shown during immersive Bookmark Peek (`isHudVisible == false`)
 * so the user always knows their real reading progress is protected and can return or take over in
 * one tap, or tuck the pill away to read the bottom line unobstructed.
 */
@Composable
internal fun ReaderBookmarkPeekCompactPill(
    peekState: ReaderBookmarkPeekState,
    onReturnToOrigin: () -> Unit,
    onCommitProgressHere: () -> Unit,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dividerColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.24f)
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        tonalElevation = 4.dp,
        modifier = modifier
            .einkHairlineBorder(CircleShape)
            .testTag(ReaderTestTags.BOOKMARK_PEEK_PILL),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .heightIn(min = 38.dp)
                .padding(start = 10.dp, end = 6.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Bookmark,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            if (peekState.originProgress != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onReturnToOrigin)
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                        .testTag(ReaderTestTags.BOOKMARK_PEEK_RETURN_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.reader_bookmark_peek_return_origin),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.reader_bookmark_peek_badge_short),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }

            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .width(1.dp)
                    .height(16.dp)
                    .background(dividerColor),
            )

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onCommitProgressHere)
                    .padding(horizontal = 6.dp, vertical = 8.dp)
                    .testTag(ReaderTestTags.BOOKMARK_PEEK_COMMIT_BUTTON),
            ) {
                Text(
                    text = stringResource(R.string.reader_bookmark_peek_commit_short),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .padding(start = 4.dp, end = 2.dp)
                    .width(1.dp)
                    .height(16.dp)
                    .background(dividerColor),
            )

            val minimizeDesc = stringResource(R.string.reader_bookmark_peek_minimize_desc)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onMinimize)
                    .testTag(ReaderTestTags.BOOKMARK_PEEK_MINIMIZE_BUTTON),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = minimizeDesc,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Full-context Bookmark Peek banner rendered inside the bottom HUD stack whenever the reader HUD
 * is visible, showing the preserved origin chapter/position and clear action buttons.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderBookmarkPeekHudBanner(
    peekState: ReaderBookmarkPeekState,
    onReturnToOrigin: () -> Unit,
    onCommitProgressHere: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val origin = peekState.originProgress
    val pageFormat = stringResource(R.string.reader_bookmark_peek_page_format)
    val percentFormat = stringResource(R.string.reader_bookmark_peek_percent_format)
    val subtitleText = when {
        origin != null -> {
            val summary = formatBookmarkPeekOriginSummary(
                origin = origin,
                formatPage = { page -> pageFormat.format(page) },
                formatPercent = { pct -> percentFormat.format(pct) },
            )
            stringResource(R.string.reader_bookmark_peek_origin_format, summary)
        }
        peekState.originProgressLoaded -> stringResource(R.string.reader_bookmark_peek_no_origin_subtitle)
        else -> stringResource(R.string.reader_bookmark_peek_loading_origin_subtitle)
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        tonalElevation = 3.dp,
        modifier = modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.large)
            .testTag(ReaderTestTags.BOOKMARK_PEEK_HUD_BANNER),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Bookmark,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.reader_bookmark_peek_banner_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (origin != null) {
                    Button(
                        onClick = onReturnToOrigin,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .testTag(ReaderTestTags.BOOKMARK_PEEK_RETURN_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.reader_bookmark_peek_return_origin),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                OutlinedButton(
                    onClick = onCommitProgressHere,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.4f),
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .testTag(ReaderTestTags.BOOKMARK_PEEK_COMMIT_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.reader_bookmark_peek_commit_long),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
