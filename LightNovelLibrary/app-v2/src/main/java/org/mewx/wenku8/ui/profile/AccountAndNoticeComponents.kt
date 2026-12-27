package org.mewx.wenku8.ui.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.launch
import org.mewx.wenku8.BuildConfig
import org.mewx.wenku8.R
import org.mewx.wenku8.data.repository.AccountSessionState
import org.mewx.wenku8.data.repository.AppVersionCheckResult
import org.mewx.wenku8.data.repository.DailySignOutcome
import org.mewx.wenku8.data.repository.LoginOutcome
import org.mewx.wenku8.data.repository.ParsedServerNotice
import org.mewx.wenku8.data.repository.UserSessionRepository
import org.mewx.wenku8.data.update.AppUpdateCoordinator
import org.mewx.wenku8.data.update.AppUpdateUiState
import org.mewx.wenku8.data.update.DirectUpdateFailureReason
import java.util.Locale
import org.mewx.wenku8.ui.components.Wenku8ModalBottomSheet
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import java.io.File

/** Semantic test tags for `P3.1` Account, `NoticeString`, and App Version Check UI. */
object ProfileAccountTestTags {
    const val SERVER_NOTICE_BANNER = "profile_server_notice_banner"
    const val SERVER_NOTICE_BADGE = "profile_server_notice_badge"
    const val SERVER_NOTICE_EXPAND_TOGGLE = "profile_server_notice_expand_toggle"
    const val SERVER_NOTICE_LINK_PREFIX = "profile_server_notice_link_"
    const val ACCOUNT_PROFILE_CARD = "profile_account_card"
    const val OPEN_LOGIN_SHEET_BUTTON = "profile_open_login_sheet"
    const val OPEN_REGISTER_DIALOG_BUTTON = "profile_open_register_dialog"
    const val DAILY_SIGN_BUTTON = "profile_daily_sign_button"
    const val DAILY_SIGN_FEEDBACK_TEXT = "profile_daily_sign_feedback"
    const val REFRESH_PROFILE_BUTTON = "profile_refresh_button"
    const val LOGOUT_BUTTON = "profile_logout_button"
    const val LOGOUT_CONFIRM_BUTTON = "profile_logout_confirm_button"

    const val LOGIN_BOTTOM_SHEET = "profile_login_bottom_sheet"
    const val LOGIN_LOGO_IMAGE = "profile_login_logo_image"
    const val LOGIN_IDENTIFIER_INPUT = "profile_login_identifier_input"
    const val LOGIN_PASSWORD_INPUT = "profile_login_password_input"
    const val LOGIN_SUBMIT_BUTTON = "profile_login_submit_button"
    const val LOGIN_FORGOT_PASSWORD_BUTTON = "profile_login_forgot_password_button"
    const val LOGIN_ERROR_TEXT = "profile_login_error_text"

    const val CHECK_UPDATE_BUTTON = "profile_check_update_button"
    const val UPDATE_ENTRY_BADGE = "profile_update_entry_badge"
    const val UPDATE_NOTES_TOGGLE = "profile_update_notes_toggle"
    const val UPDATE_NOTES_BODY = "profile_update_notes_body"
    const val UPDATE_AVAILABLE_DIALOG = "profile_update_available_dialog"
    const val UPDATE_REQUIRED_DIALOG = "profile_update_required_dialog"
    const val UPDATE_RESTART_INSTALL_BUTTON = "profile_update_restart_install"
    const val UPDATE_PLAY_FALLBACK_BUTTON = "profile_update_play_fallback"
    const val UPDATE_DIRECT_FALLBACK_BUTTON = "profile_update_direct_fallback"
    const val UPDATE_CANCEL_DOWNLOAD_BUTTON = "profile_update_cancel_download"
    const val UPDATE_DOWNLOAD_PROGRESS = "profile_update_download_progress"
    const val UPDATE_INSTALL_PERMISSION_DIALOG = "profile_update_install_permission_dialog"
    const val UPDATE_INSTALL_PERMISSION_CONFIRM_BUTTON = "profile_update_install_permission_confirm"
}

private const val SERVER_NOTICE_COLLAPSED_MAX_LINES = 4

/**
 * Persistent M3e tonal announcement card rendering `Wenku8API.NoticeString` (`notice_sc` /
 * `notice_tc` + `saves/notice.wk8`), including compact clickable `<a href>` action chips and
 * progressive disclosure when the body exceeds 4 lines.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerNoticeBannerCard(
    notice: ParsedServerNotice,
    modifier: Modifier = Modifier,
    showUnreadBadge: Boolean = false,
    initiallyExpanded: Boolean = false,
    onExternalUrlClicked: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val isEink = LocalEinkMode.current
    val noticeBadgeDescription = stringResource(R.string.notice_badge_content_desc)
    var isBodyExpanded by key(notice.contentHash, initiallyExpanded) {
        rememberSaveable(notice.contentHash, initiallyExpanded) {
            mutableStateOf(initiallyExpanded)
        }
    }
    var hasBodyOverflow by remember(notice.contentHash) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag(ProfileAccountTestTags.SERVER_NOTICE_BANNER)
            .einkHairlineBorder(MaterialTheme.shapes.large),
    ) {
        Column(
            modifier = Modifier
                .then(if (isEink) Modifier else Modifier.animateContentSize())
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val campaignIcon: @Composable () -> Unit = {
                    Icon(
                        imageVector = Icons.Outlined.Campaign,
                        contentDescription = null,
                    )
                }
                if (showUnreadBadge) {
                    BadgedBox(
                        badge = {
                            Badge(
                                modifier = Modifier
                                    .testTag(ProfileAccountTestTags.SERVER_NOTICE_BADGE)
                                    .semantics {
                                        contentDescription = noticeBadgeDescription
                                    },
                            )
                        },
                    ) {
                        campaignIcon()
                    }
                } else {
                    campaignIcon()
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.notice_card_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }

            if (notice.plainDisplayText.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = notice.plainDisplayText,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (isBodyExpanded) Int.MAX_VALUE else SERVER_NOTICE_COLLAPSED_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { layoutResult ->
                        hasBodyOverflow =
                            layoutResult.lineCount > SERVER_NOTICE_COLLAPSED_MAX_LINES ||
                            layoutResult.hasVisualOverflow
                    },
                )
                if (hasBodyOverflow) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable { isBodyExpanded = !isBodyExpanded }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                            .testTag(ProfileAccountTestTags.SERVER_NOTICE_EXPAND_TOGGLE),
                    ) {
                        Text(
                            text = stringResource(
                                if (isBodyExpanded) {
                                    R.string.notice_action_collapse
                                } else {
                                    R.string.notice_action_expand
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = if (isBodyExpanded) {
                                Icons.Outlined.ExpandLess
                            } else {
                                Icons.Outlined.ExpandMore
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (notice.links.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                // Opt out of AssistChip's 48dp invisible vertical touch-padding expansion inside FlowRow
                // so wrapped multi-row announcement links stay visually compact (6dp gap instead of ~24dp).
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        notice.links.forEachIndexed { index, link ->
                            AssistChip(
                                onClick = {
                                    if (onExternalUrlClicked != null) {
                                        onExternalUrlClicked(link.url)
                                    } else {
                                        openSafeBrowserUrl(context, link.url)
                                    }
                                },
                                label = {
                                    Text(
                                        text = link.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                    )
                                },
                                modifier = Modifier.testTag(
                                    ProfileAccountTestTags.SERVER_NOTICE_LINK_PREFIX + index,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * M3e Account Profile & Daily Sign-In card for `Tab 4 · 我的`.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AccountProfileCard(
    sessionState: AccountSessionState,
    registerPageUrl: String,
    onOpenLoginSheet: () -> Unit,
    onPerformDailySignIn: suspend () -> DailySignOutcome,
    onRefreshProfile: suspend () -> Unit,
    onLogoutConfirmed: suspend () -> Unit,
    modifier: Modifier = Modifier,
    donorBadgeServerCount: Int? = null,
    onOpenExternalUrl: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEink = LocalEinkMode.current

    var isBusy by remember { mutableStateOf(false) }
    var signFeedbackMessageResId by rememberSaveable { mutableStateOf<Int?>(null) }
    var showLogoutDialog by rememberSaveable { mutableStateOf(false) }
    var showRegisterDialog by rememberSaveable { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag(ProfileAccountTestTags.ACCOUNT_PROFILE_CARD)
            .einkHairlineBorder(MaterialTheme.shapes.large),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            when (sessionState) {
                AccountSessionState.UnavailableStub -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AccountAvatarCircle(avatarFile = null, cacheBusterMs = 0L)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.auth_card_title_signed_out),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.auth_card_unavailable_stub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                AccountSessionState.SignedOut -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AccountAvatarCircle(avatarFile = null, cacheBusterMs = 0L)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.auth_card_title_signed_out),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.auth_card_subtitle_signed_out),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onOpenLoginSheet,
                            modifier = Modifier.testTag(ProfileAccountTestTags.OPEN_LOGIN_SHEET_BUTTON),
                        ) {
                            Text(text = stringResource(R.string.auth_action_open_login))
                        }
                        if (registerPageUrl.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showRegisterDialog = true },
                                modifier = Modifier.testTag(ProfileAccountTestTags.OPEN_REGISTER_DIALOG_BUTTON),
                            ) {
                                Text(text = stringResource(R.string.auth_action_register_web))
                            }
                        }
                    }
                }

                is AccountSessionState.RestoringSession -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AccountAvatarCircle(
                            avatarFile = sessionState.cachedAvatarFile,
                            cacheBusterMs = 0L,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = stringResource(
                                R.string.auth_restoring_format,
                                sessionState.identifierHint,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    if (isEink) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                is AccountSessionState.OfflineWithSavedAccount -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AccountAvatarCircle(
                            avatarFile = sessionState.cachedAvatarFile,
                            cacheBusterMs = 0L,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.CloudOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        R.string.auth_offline_saved_title_format,
                                        sessionState.identifierHint,
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.auth_offline_saved_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            enabled = !isBusy,
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    try {
                                        onRefreshProfile()
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            },
                            modifier = Modifier.testTag(ProfileAccountTestTags.REFRESH_PROFILE_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.action_refresh))
                        }
                        TextButton(
                            enabled = !isBusy,
                            onClick = { showLogoutDialog = true },
                            modifier = Modifier.testTag(ProfileAccountTestTags.LOGOUT_BUTTON),
                        ) {
                            Text(text = stringResource(R.string.auth_action_logout))
                        }
                    }
                }

                is AccountSessionState.SignedIn -> {
                    val profile = sessionState.profile
                    val donorTier = donorBadgeServerCount?.let {
                        org.mewx.wenku8.data.donor.DonorBadgeRank.fromServerCount(it).highestTier
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AccountAvatarCircle(
                            avatarFile = sessionState.cachedAvatarFile,
                            cacheBusterMs = sessionState.avatarCacheBusterMs,
                            accentTier = donorTier,
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = profile.nickname.ifEmpty { profile.username },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (profile.rank.isNotEmpty()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.einkHairlineBorder(MaterialTheme.shapes.small),
                                    ) {
                                        Text(
                                            text = profile.rank,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                if (donorBadgeServerCount != null) {
                                    DonorCompactEmblemPill(serverCount = donorBadgeServerCount)
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.auth_username_format, profile.username),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val metricHorizontalPadding = if (maxWidth < 308.dp) 6.dp else 8.dp
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ProfileMetricPill(
                                label = stringResource(R.string.auth_stat_uid),
                                value = profile.uid.takeIf { it > 0 }?.toString() ?: "—",
                                horizontalPadding = metricHorizontalPadding,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            ProfileMetricPill(
                                label = stringResource(R.string.auth_stat_score),
                                value = profile.score.toString(),
                                horizontalPadding = metricHorizontalPadding,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            ProfileMetricPill(
                                label = stringResource(R.string.auth_stat_experience),
                                value = profile.experience.toString(),
                                horizontalPadding = metricHorizontalPadding,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }

                    signFeedbackMessageResId?.let { resId ->
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(ProfileAccountTestTags.DAILY_SIGN_FEEDBACK_TEXT)
                                .einkHairlineBorder(MaterialTheme.shapes.medium),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(resId),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            enabled = !isBusy,
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    try {
                                        signFeedbackMessageResId = when (onPerformDailySignIn()) {
                                            is DailySignOutcome.SignedAndRefreshed -> R.string.auth_daily_sign_success
                                            DailySignOutcome.AlreadySignedOrRefused -> R.string.auth_daily_sign_already
                                            DailySignOutcome.NotSignedIn,
                                            is DailySignOutcome.NetworkOrServerError,
                                            -> R.string.auth_daily_sign_failed
                                        }
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            },
                            modifier = Modifier.testTag(ProfileAccountTestTags.DAILY_SIGN_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.EventAvailable,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.auth_action_daily_sign))
                        }

                        FilledTonalButton(
                            enabled = !isBusy,
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    try {
                                        onRefreshProfile()
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            },
                            modifier = Modifier.testTag(ProfileAccountTestTags.REFRESH_PROFILE_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.action_refresh))
                        }

                        TextButton(
                            enabled = !isBusy,
                            onClick = { showLogoutDialog = true },
                            modifier = Modifier.testTag(ProfileAccountTestTags.LOGOUT_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(text = stringResource(R.string.auth_action_logout))
                        }
                    }
                }
            }
        }
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text(text = stringResource(R.string.auth_logout_confirm_title)) },
            text = { Text(text = stringResource(R.string.auth_logout_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutDialog = false
                        signFeedbackMessageResId = null
                        scope.launch {
                            isBusy = true
                            try {
                                onLogoutConfirmed()
                            } finally {
                                isBusy = false
                            }
                        }
                    },
                    modifier = Modifier.testTag(ProfileAccountTestTags.LOGOUT_CONFIRM_BUTTON),
                ) {
                    Text(text = stringResource(R.string.auth_logout_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showRegisterDialog && registerPageUrl.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showRegisterDialog = false },
            title = { Text(text = stringResource(R.string.auth_register_dialog_title)) },
            text = { Text(text = stringResource(R.string.auth_register_dialog_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showRegisterDialog = false
                        if (onOpenExternalUrl != null) {
                            onOpenExternalUrl(registerPageUrl)
                        } else {
                            openSafeBrowserUrl(context, registerPageUrl)
                        }
                    },
                ) {
                    Text(text = stringResource(R.string.auth_register_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRegisterDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun AccountAvatarCircle(
    avatarFile: File?,
    cacheBusterMs: Long,
    accentTier: org.mewx.wenku8.data.donor.DonorVisualTier? = null,
) {
    val context = LocalContext.current
    val isEink = LocalEinkMode.current
    val validFile = avatarFile?.takeIf { it.isFile && it.length() > 0L }

    val ringModifier = when {
        accentTier == null -> Modifier
        isEink -> Modifier
            .border(width = 2.dp, color = Color.Black, shape = CircleShape)
            .padding(3.dp)
        else -> {
            val haloStops = donorPassPaletteFor(accentTier).avatarHaloStops
            Modifier
                .border(
                    width = 2.5.dp,
                    brush = Brush.sweepGradient(colors = haloStops),
                    shape = CircleShape,
                )
                .padding(3.dp)
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = ringModifier,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .einkHairlineBorder(CircleShape),
        ) {
            Icon(
                imageVector = Icons.Outlined.AccountCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp),
            )
            if (validFile != null) {
                val request = remember(validFile.absolutePath, cacheBusterMs, isEink) {
                    ImageRequest.Builder(context)
                        .data(validFile)
                        .memoryCacheKey("${validFile.absolutePath}:$cacheBusterMs")
                        .crossfade(!isEink)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape),
                )
            }
        }
    }
}

@Composable
private fun ProfileMetricPill(
    label: String,
    value: String,
    horizontalPadding: Dp = 8.dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.einkHairlineBorder(MaterialTheme.shapes.medium),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 10.dp),
        ) {
            Text(
                text = value,
                style = if (value.length >= 6) {
                    MaterialTheme.typography.titleSmall
                } else {
                    MaterialTheme.typography.titleMedium
                },
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * M3e `ModalBottomSheet` for username/email + password login (`<= 30` chars validation, inline
 * server status mapping, show/hide password toggle, classic Wenku8 logo banner, web registration,
 * and forgot-password shortcut).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountLoginBottomSheet(
    registerPageUrl: String,
    onSubmitLogin: suspend (identifier: String, password: String) -> LoginOutcome,
    onDismiss: () -> Unit,
    onLoginSuccess: () -> Unit,
    forgotPasswordUrl: String = UserSessionRepository.FORGOT_PASSWORD_URL,
    onOpenExternalUrl: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var identifier by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var isPasswordVisible by rememberSaveable { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorResId by rememberSaveable { mutableStateOf<Int?>(null) }

    val triggerLogin = {
        if (!isSubmitting) {
            if (!UserSessionRepository.isValidCredentialLength(identifier, password)) {
                errorResId = R.string.auth_error_length
            } else {
                scope.launch {
                    isSubmitting = true
                    errorResId = null
                    try {
                        when (onSubmitLogin(identifier, password)) {
                            is LoginOutcome.Success -> onLoginSuccess()
                            LoginOutcome.InvalidCredentialLength -> errorResId = R.string.auth_error_length
                            LoginOutcome.UsernameNotFound -> errorResId = R.string.auth_error_username
                            LoginOutcome.IncorrectPassword -> errorResId = R.string.auth_error_password
                            LoginOutcome.ApiNotConfigured -> errorResId = R.string.auth_card_unavailable_stub
                            is LoginOutcome.NetworkOrServerError -> errorResId = R.string.auth_error_network
                        }
                    } finally {
                        isSubmitting = false
                    }
                }
            }
        }
    }

    Wenku8ModalBottomSheet(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        modifier = Modifier.testTag(ProfileAccountTestTags.LOGIN_BOTTOM_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 24.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_wenku8_logo_transparent),
                contentDescription = stringResource(R.string.app_name),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = 256.dp)
                    .heightIn(max = 96.dp)
                    .fillMaxWidth(0.75f)
                    .testTag(ProfileAccountTestTags.LOGIN_LOGO_IMAGE),
            )
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.auth_sheet_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = identifier,
                onValueChange = { next ->
                    identifier = next
                    if (errorResId != null) errorResId = null
                },
                label = { Text(text = stringResource(R.string.auth_field_identifier_label)) },
                supportingText = {
                    Text(text = "${identifier.trim().length}/${UserSessionRepository.MAX_CREDENTIAL_LENGTH}")
                },
                singleLine = true,
                enabled = !isSubmitting,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ProfileAccountTestTags.LOGIN_IDENTIFIER_INPUT),
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { next ->
                    password = next
                    if (errorResId != null) errorResId = null
                },
                label = { Text(text = stringResource(R.string.auth_field_password_label)) },
                supportingText = {
                    Text(text = "${password.length}/${UserSessionRepository.MAX_CREDENTIAL_LENGTH}")
                },
                singleLine = true,
                enabled = !isSubmitting,
                visualTransformation = if (isPasswordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                        Icon(
                            imageVector = if (isPasswordVisible) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = stringResource(R.string.auth_toggle_show_password),
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { triggerLogin() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ProfileAccountTestTags.LOGIN_PASSWORD_INPUT),
            )

            errorResId?.let { resId ->
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(resId),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag(ProfileAccountTestTags.LOGIN_ERROR_TEXT),
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Button(
                onClick = { triggerLogin() },
                enabled = !isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ProfileAccountTestTags.LOGIN_SUBMIT_BUTTON),
            ) {
                Text(
                    text = if (isSubmitting) {
                        stringResource(R.string.auth_action_logging_in)
                    } else {
                        stringResource(R.string.auth_action_submit_login)
                    },
                )
            }

            if (registerPageUrl.isNotEmpty() || forgotPasswordUrl.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (registerPageUrl.isNotEmpty()) {
                        TextButton(
                            enabled = !isSubmitting,
                            onClick = {
                                if (onOpenExternalUrl != null) {
                                    onOpenExternalUrl(registerPageUrl)
                                } else {
                                    openSafeBrowserUrl(context, registerPageUrl)
                                }
                            },
                        ) {
                            Text(text = stringResource(R.string.auth_action_register_web))
                        }
                    }
                    if (forgotPasswordUrl.isNotEmpty()) {
                        TextButton(
                            enabled = !isSubmitting,
                            onClick = {
                                if (onOpenExternalUrl != null) {
                                    onOpenExternalUrl(forgotPasswordUrl)
                                } else {
                                    openSafeBrowserUrl(context, forgotPasswordUrl)
                                }
                            },
                            modifier = Modifier.testTag(ProfileAccountTestTags.LOGIN_FORGOT_PASSWORD_BUTTON),
                        ) {
                            Text(text = stringResource(R.string.auth_action_forgot_password))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Manual `CheckAppNewVersion` row/card + update confirmation dialog for `Tab 4 · 我的`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppUpdateCheckCard(
    onCheckForUpdate: suspend () -> AppVersionCheckResult,
    modifier: Modifier = Modifier,
    onOpenDownloadUrl: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fontScale = LocalDensity.current.fontScale

    var isChecking by remember { mutableStateOf(false) }
    var statusLine by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingUpdate by remember { mutableStateOf<AppVersionCheckResult.UpdateAvailable?>(null) }

    val checkingLabel = stringResource(R.string.update_checking)
    val failedLabel = stringResource(R.string.update_check_failed)

    val triggerCheck: () -> Unit = {
        scope.launch {
            isChecking = true
            statusLine = checkingLabel
            try {
                when (val res = onCheckForUpdate()) {
                    is AppVersionCheckResult.UpToDate -> {
                        statusLine = context.getString(
                            R.string.update_up_to_date_format,
                            res.currentVersionCode,
                        )
                    }
                    is AppVersionCheckResult.UpdateAvailable -> {
                        statusLine = null
                        pendingUpdate = res
                    }
                    AppVersionCheckResult.NetworkOrParseFailure -> {
                        statusLine = failedLabel
                    }
                }
            } finally {
                isChecking = false
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.large),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useStackedLayout = maxWidth < 348.dp || fontScale > 1.1f
            if (useStackedLayout) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdateAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.update_action_check),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            statusLine?.let { line ->
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            enabled = !isChecking,
                            onClick = triggerCheck,
                            modifier = Modifier.testTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON),
                        ) {
                            Text(
                                text = stringResource(R.string.update_action_check),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdateAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.update_action_check),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        statusLine?.let { line ->
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        enabled = !isChecking,
                        onClick = triggerCheck,
                        modifier = Modifier.testTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON),
                    ) {
                        Text(
                            text = stringResource(R.string.update_action_check),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }

    pendingUpdate?.let { update ->
        DirectUpdateAvailableDialog(
            currentVersionCode = update.currentVersionCode,
            latestVersionCode = update.latestVersionCode,
            downloadPageUrl = update.downloadPageUrl,
            onDismiss = { pendingUpdate = null },
            onOpenDownloadUrl = { url ->
                pendingUpdate = null
                if (onOpenDownloadUrl != null) {
                    onOpenDownloadUrl(url)
                } else {
                    openSafeBrowserUrl(context, url)
                }
            },
        )
    }
}

@Composable
internal fun distributionChannelLabel(
    isPlayStoreChannel: Boolean = BuildConfig.DISTRIBUTION_CHANNEL == "playstore",
): String = stringResource(
    if (isPlayStoreChannel) {
        R.string.distribution_channel_playstore
    } else {
        R.string.distribution_channel_direct
    },
)

internal fun formatUpdateSizeMb(bytes: Long): String {
    val mb = (bytes.coerceAtLeast(0L).toDouble() / (1024.0 * 1024.0)).coerceAtLeast(0.1)
    return String.format(Locale.ROOT, "%.1f MB", mb)
}

internal fun directFailureMessageRes(reason: DirectUpdateFailureReason): Int = when (reason) {
    DirectUpdateFailureReason.CHECK_FAILED -> R.string.update_check_failed
    DirectUpdateFailureReason.DOWNLOAD_FAILED -> R.string.update_download_failed
    DirectUpdateFailureReason.BINARY_UNAVAILABLE -> R.string.update_binary_unavailable_failed
    DirectUpdateFailureReason.INSUFFICIENT_STORAGE -> R.string.update_insufficient_storage_failed
    DirectUpdateFailureReason.SIGNATURE_MISMATCH -> R.string.update_signature_mismatch_failed
    DirectUpdateFailureReason.INSTALL_LAUNCH_FAILED -> R.string.update_install_launch_failed
}

/**
 * Channel-aware update card driven by [AppUpdateUiState] (`playstore` Flexible In-App Updates
 * vs `default` Cloudflare-accelerated in-app APK updates with release-page fallback).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppUpdateCheckCard(
    uiState: AppUpdateUiState,
    onCheckForUpdate: () -> Unit,
    onCompleteUpdate: () -> Unit,
    modifier: Modifier = Modifier,
    isPlayStoreChannel: Boolean = BuildConfig.DISTRIBUTION_CHANNEL == "playstore",
    onStartDirectUpdateDownload: (() -> Unit)? = null,
    onCancelUpdateDownload: (() -> Unit)? = null,
    onOpenDownloadUrl: ((String) -> Unit)? = null,
    onOpenPlayStoreFallback: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val isEink = LocalEinkMode.current
    val fontScale = LocalDensity.current.fontScale
    val isHighlighted = uiState is AppUpdateUiState.UpdateAvailable ||
        uiState is AppUpdateUiState.ReadyToInstall
    val channelLabel = distributionChannelLabel(isPlayStoreChannel)

    val statusLine: String = when (uiState) {
        AppUpdateUiState.Idle -> stringResource(
            R.string.update_idle_channel_format,
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE,
            channelLabel,
        )
        AppUpdateUiState.Checking -> stringResource(R.string.update_checking)
        is AppUpdateUiState.UpToDate -> stringResource(
            R.string.update_up_to_date_format,
            uiState.currentVersionCode,
        )
        is AppUpdateUiState.UpdateAvailable -> {
            val verName = uiState.versionName?.takeIf { it.isNotBlank() }
            if (verName != null) {
                stringResource(
                    R.string.update_available_card_version_format,
                    verName,
                    uiState.targetVersionCode,
                )
            } else {
                stringResource(
                    R.string.update_available_card_format,
                    uiState.targetVersionCode,
                )
            }
        }
        is AppUpdateUiState.Downloading -> {
            val fraction = uiState.progressFraction
            if (fraction != null && uiState.totalBytes >= 100L * 1024L) {
                stringResource(
                    R.string.update_downloading_percent_mb_format,
                    (fraction * 100f).toInt(),
                    formatUpdateSizeMb(uiState.bytesDownloaded),
                    formatUpdateSizeMb(uiState.totalBytes),
                )
            } else if (fraction != null) {
                stringResource(R.string.update_downloading_percent_format, (fraction * 100f).toInt())
            } else {
                stringResource(R.string.update_downloading)
            }
        }
        AppUpdateUiState.ReadyToInstall -> stringResource(
            if (isPlayStoreChannel) {
                R.string.update_ready_to_install
            } else {
                R.string.update_ready_to_install_direct
            },
        )
        is AppUpdateUiState.Failed -> if (uiState.canOpenPlayStoreFallback) {
            stringResource(R.string.update_play_check_failed)
        } else {
            stringResource(directFailureMessageRes(uiState.failureReason))
        }
    }

    val renderActionButton: @Composable () -> Unit = {
        when (uiState) {
            AppUpdateUiState.ReadyToInstall -> {
                Button(
                    onClick = onCompleteUpdate,
                    modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_RESTART_INSTALL_BUTTON),
                ) {
                    Text(
                        text = stringResource(
                            if (isPlayStoreChannel) {
                                R.string.update_action_restart_install
                            } else {
                                R.string.update_action_install_now
                            },
                        ),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            is AppUpdateUiState.UpdateAvailable -> {
                val canDownloadInApp = !uiState.isPlayStoreManaged &&
                    uiState.supportsInAppDownload &&
                    onStartDirectUpdateDownload != null
                Button(
                    onClick = {
                        when {
                            uiState.isPlayStoreManaged -> onCheckForUpdate()
                            canDownloadInApp -> onStartDirectUpdateDownload.invoke()
                            else -> {
                                val url = uiState.downloadPageUrl.orEmpty()
                                if (url.isNotBlank()) {
                                    if (onOpenDownloadUrl != null) {
                                        onOpenDownloadUrl(url)
                                    } else {
                                        openSafeBrowserUrl(context, url)
                                    }
                                } else {
                                    onCheckForUpdate()
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON),
                ) {
                    Text(
                        text = stringResource(
                            if (uiState.isPlayStoreManaged || canDownloadInApp) {
                                R.string.update_action_update_now
                            } else {
                                R.string.update_action_download
                            },
                        ),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            is AppUpdateUiState.Downloading -> {
                if (!isPlayStoreChannel && onCancelUpdateDownload != null) {
                    OutlinedButton(
                        onClick = onCancelUpdateDownload,
                        modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_CANCEL_DOWNLOAD_BUTTON),
                    ) {
                        Text(
                            text = stringResource(R.string.update_action_cancel_download),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                } else {
                    OutlinedButton(
                        enabled = false,
                        onClick = {},
                        modifier = Modifier.testTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON),
                    ) {
                        Text(
                            text = stringResource(R.string.update_action_check),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            else -> {
                OutlinedButton(
                    enabled = uiState !is AppUpdateUiState.Checking,
                    onClick = onCheckForUpdate,
                    modifier = Modifier.testTag(ProfileAccountTestTags.CHECK_UPDATE_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.update_action_check),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isHighlighted && !isEink) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.large),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useStackedLayout = maxWidth < 348.dp || fontScale > 1.1f
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (useStackedLayout) 16.dp else 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (useStackedLayout) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdateAlt,
                            contentDescription = null,
                            tint = if (isHighlighted && !isEink) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.update_action_check),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isHighlighted && !isEink) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = statusLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isHighlighted && !isEink) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        renderActionButton()
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdateAlt,
                            contentDescription = null,
                            tint = if (isHighlighted && !isEink) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.update_action_check),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isHighlighted && !isEink) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = statusLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isHighlighted && !isEink) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        renderActionButton()
                    }
                }

            if (uiState is AppUpdateUiState.Downloading) {
                val fraction = uiState.progressFraction
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(ProfileAccountTestTags.UPDATE_DOWNLOAD_PROGRESS),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(ProfileAccountTestTags.UPDATE_DOWNLOAD_PROGRESS),
                    )
                }
            }

            if (uiState is AppUpdateUiState.Failed && uiState.canOpenPlayStoreFallback) {
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(
                        onClick = {
                            if (onOpenPlayStoreFallback != null) {
                                onOpenPlayStoreFallback()
                            } else {
                                openPlayStoreListing(context)
                            }
                        },
                        modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_PLAY_FALLBACK_BUTTON),
                    ) {
                        Text(text = stringResource(R.string.update_action_open_play_store))
                    }
                }
            } else if (uiState is AppUpdateUiState.Failed &&
                !uiState.canOpenPlayStoreFallback &&
                !uiState.fallbackDownloadPageUrl.isNullOrBlank()
            ) {
                val fallbackUrl = uiState.fallbackDownloadPageUrl
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(
                        onClick = {
                            if (onOpenDownloadUrl != null) {
                                onOpenDownloadUrl(fallbackUrl)
                            } else {
                                openSafeBrowserUrl(context, fallbackUrl)
                            }
                        },
                        modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_DIRECT_FALLBACK_BUTTON),
                    ) {
                        Text(text = stringResource(R.string.update_action_download))
                    }
                }
            }
            }
        }
    }
}

/**
 * Shared direct-channel update dialog: starts in-app background APK downloads when
 * [supportsInAppDownload] is `true`, or opens the external release page (`https://wenku8.app/`)
 * when falling back to browser distribution.
 */
@Composable
fun DirectUpdateAvailableDialog(
    currentVersionCode: Int,
    latestVersionCode: Int,
    downloadPageUrl: String,
    onDismiss: () -> Unit,
    onOpenDownloadUrl: (String) -> Unit,
    dismissLabel: String = stringResource(R.string.update_action_later),
    versionName: String? = null,
    sizeBytes: Long? = null,
    releaseNotes: String? = null,
    supportsInAppDownload: Boolean = false,
    onStartInAppDownload: (() -> Unit)? = null,
) {
    val canStartInApp = supportsInAppDownload && onStartInAppDownload != null
    val versionLabel = versionName?.takeIf { it.isNotBlank() }?.let { "v$it (Build $latestVersionCode)" }
        ?: "Build $latestVersionCode"

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_AVAILABLE_DIALOG),
        title = { Text(text = stringResource(R.string.update_available_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (canStartInApp) {
                        stringResource(R.string.update_available_in_app_body_format, versionLabel)
                    } else {
                        stringResource(
                            R.string.update_available_body_format,
                            currentVersionCode,
                            latestVersionCode,
                        )
                    },
                )
                if (canStartInApp && sizeBytes != null && sizeBytes > 0L) {
                    Text(
                        text = stringResource(
                            R.string.update_available_size_format,
                            formatUpdateSizeMb(sizeBytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!releaseNotes.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .heightIn(max = 160.dp)
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (canStartInApp) {
                        onStartInAppDownload.invoke()
                    } else {
                        onOpenDownloadUrl(downloadPageUrl)
                    }
                },
            ) {
                Text(
                    text = stringResource(
                        if (canStartInApp) {
                            R.string.update_action_update_now
                        } else {
                            R.string.update_action_download
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = dismissLabel)
            }
        },
    )
}

/**
 * Android 8.0+ (`default` flavor) guidance dialog shown when the user taps install for a verified
 * APK before granting `REQUEST_INSTALL_PACKAGES`, or when device policy / Family Link blocks it.
 */
@Composable
fun InstallPermissionRequiredDialog(
    restrictedByDevicePolicy: Boolean,
    fallbackDownloadPageUrl: String?,
    onDismiss: () -> Unit,
    onOpenInstallSettings: () -> Unit,
    onOpenFallbackUrl: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_INSTALL_PERMISSION_DIALOG),
        title = { Text(text = stringResource(R.string.update_install_permission_title)) },
        text = {
            Text(
                text = stringResource(
                    if (restrictedByDevicePolicy) {
                        R.string.update_install_permission_policy_body
                    } else {
                        R.string.update_install_permission_body
                    },
                ),
            )
        },
        confirmButton = {
            if (restrictedByDevicePolicy) {
                val url = fallbackDownloadPageUrl?.takeIf { it.isNotBlank() }
                if (url != null) {
                    Button(
                        onClick = { onOpenFallbackUrl(url) },
                        modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_INSTALL_PERMISSION_CONFIRM_BUTTON),
                    ) {
                        Text(text = stringResource(R.string.update_action_download))
                    }
                } else {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_INSTALL_PERMISSION_CONFIRM_BUTTON),
                    ) {
                        Text(text = stringResource(R.string.action_cancel))
                    }
                }
            } else {
                Button(
                    onClick = onOpenInstallSettings,
                    modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_INSTALL_PERMISSION_CONFIRM_BUTTON),
                ) {
                    Text(text = stringResource(R.string.update_install_permission_open_settings))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * Channel-aware dialog surfaced when `/v2/api` returns HTTP `426 Upgrade Required`
 * (`SCHEME_RETIRED` or `VERSION_TOO_OLD`). Preserves offline reading via the dismiss button.
 */
@Composable
fun ServerUpgradeRequiredDialog(
    minVersionName: String?,
    targetVersionCode: Int,
    isPlayStoreChannel: Boolean,
    downloadPageUrl: String?,
    onDismiss: () -> Unit,
    onUpgradeAction: () -> Unit,
    supportsInAppDownload: Boolean = false,
) {
    val versionLabel = minVersionName?.takeIf { it.isNotBlank() }
        ?: if (targetVersionCode > 0) "Build $targetVersionCode" else null
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(ProfileAccountTestTags.UPDATE_REQUIRED_DIALOG),
        title = { Text(text = stringResource(R.string.update_required_title)) },
        text = {
            Text(
                text = if (versionLabel != null) {
                    stringResource(R.string.update_required_body_with_version_format, versionLabel)
                } else {
                    stringResource(R.string.update_required_body_generic)
                },
            )
        },
        confirmButton = {
            Button(onClick = onUpgradeAction) {
                Text(
                    text = when {
                        isPlayStoreChannel -> stringResource(R.string.update_action_open_play_store)
                        supportsInAppDownload -> stringResource(R.string.update_action_update_now)
                        else -> stringResource(R.string.update_action_download)
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.update_required_continue_offline))
            }
        },
    )
}

internal fun openSafeBrowserUrl(context: Context, rawUrl: String) {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("https://", ignoreCase = true) &&
        !trimmed.startsWith("http://", ignoreCase = true)
    ) {
        return
    }
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

internal const val GITHUB_ISSUES_URL =
    "https://github.com/MewX/light-novel-library_Wenku8_Android/issues"
internal const val PRIVACY_POLICY_URL = "https://wenku8.app/privacy/"
internal const val FEEDBACK_EMAIL_ADDRESS = "wenku8@mewx.org"

internal fun formatDeviceModel(): String = formatDeviceModel(
    manufacturer = Build.MANUFACTURER.orEmpty(),
    model = Build.MODEL.orEmpty(),
    device = Build.DEVICE.orEmpty(),
)

internal fun formatDeviceModel(
    manufacturer: String,
    model: String,
    device: String = "",
): String {
    val cleanManufacturer = manufacturer.trim()
    val cleanModel = model.trim()
    val cleanDevice = device.trim().takeUnless {
        it.isEmpty() ||
            it.equals("unknown", ignoreCase = true) ||
            it.equals("generic", ignoreCase = true)
    }
    return when {
        cleanManufacturer.isEmpty() -> cleanModel.ifEmpty { cleanDevice ?: "Unknown" }
        cleanModel.isEmpty() || cleanModel.equals(cleanManufacturer, ignoreCase = true) -> {
            if (cleanDevice != null && !cleanDevice.equals(cleanManufacturer, ignoreCase = true)) {
                "$cleanManufacturer ($cleanDevice)"
            } else {
                cleanManufacturer
            }
        }
        cleanModel.startsWith(cleanManufacturer, ignoreCase = true) -> cleanModel
        else -> "$cleanManufacturer $cleanModel"
    }
}

internal fun buildFeedbackEmailIntent(
    address: String = FEEDBACK_EMAIL_ADDRESS,
    subject: String,
    body: String,
): Intent {
    val cleanAddress = address.trim()
    val sanitizedSubject = subject
        .replace("\r\n", " ")
        .replace('\r', ' ')
        .replace('\n', ' ')
        .trim()
    val normalizedBodyLf = body
        .replace("\r\n", "\n")
        .replace('\r', '\n')
    // RFC 6068 §2 requires CRLF (%0D%0A) line breaks in mailto: body query parameters;
    // bare LF (%0A) is collapsed into spaces by several Android mail clients (e.g. Xiaomi/QQ Mail).
    val mailtoBodyCrlf = normalizedBodyLf.replace("\n", "\r\n")
    val mailtoUri = Uri.parse(
        "mailto:$cleanAddress?subject=${Uri.encode(sanitizedSubject)}&body=${Uri.encode(mailtoBodyCrlf)}",
    )
    return Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
        putExtra(Intent.EXTRA_SUBJECT, sanitizedSubject)
        putExtra(Intent.EXTRA_TEXT, normalizedBodyLf)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

internal fun openFeedbackEmail(
    context: Context,
    subject: String,
    body: String,
    address: String = FEEDBACK_EMAIL_ADDRESS,
): Boolean {
    val intent = buildFeedbackEmailIntent(
        address = address,
        subject = subject,
        body = body,
    )
    val launched = runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!launched) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("email", address))
        Toast.makeText(
            context,
            context.getString(R.string.profile_feedback_email_fallback_toast, address),
            Toast.LENGTH_SHORT,
        ).show()
    }
    return launched
}

internal fun openPlayStoreListing(context: Context) {
    val packageName = context.packageName
    val marketOpened = runCatching {
        val marketIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("${AppUpdateCoordinator.PLAY_STORE_MARKET_URI_PREFIX}$packageName"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(marketIntent)
        true
    }.getOrDefault(false)

    if (!marketOpened) {
        openSafeBrowserUrl(
            context,
            "${AppUpdateCoordinator.PLAY_STORE_WEB_URL_PREFIX}$packageName",
        )
    }
}
