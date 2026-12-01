package org.mewx.wenku8.ui.profile

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.mewx.wenku8.BuildConfig
import org.mewx.wenku8.R
import org.mewx.wenku8.data.donor.DonorBadgeRank
import org.mewx.wenku8.data.donor.DonorEmblemKind
import org.mewx.wenku8.data.donor.DonorEntitlementState
import org.mewx.wenku8.data.donor.DonorEntryMode
import org.mewx.wenku8.data.donor.DonorNoticeEvent
import org.mewx.wenku8.data.donor.RenewLeaseOutcome
import org.mewx.wenku8.data.donor.RequestOtpOutcome
import org.mewx.wenku8.data.donor.VerifyOtpOutcome
import org.mewx.wenku8.ui.components.TooltipIconButton
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal const val DONOR_SUPPORT_EMAIL_ADDRESS = "admin@wenku8.app"
internal const val DONOR_SPONSOR_PAGE_URL = "https://buymeacoffee.com/mewx"

/** Semantic UI test tags for supporter verification, honor card, and rank emblem components. */
object DonorProfileTestTags {
    const val HONOR_CARD = "donor_honor_card"
    const val RANK_EMBLEM_ROW = "donor_rank_emblem_row"
    const val SERVER_COUNT_TEXT = "donor_server_count_text"
    const val HIDE_ADS_SWITCH = "donor_hide_ads_switch"
    const val REFRESH_BUTTON = "donor_refresh_button"
    const val REFRESH_FEEDBACK_TEXT = "donor_refresh_feedback_text"
    const val LOGOUT_BUTTON = "donor_logout_button"
    const val LOGOUT_CONFIRM_BUTTON = "donor_logout_confirm_button"

    const val INVITE_CARD = "donor_support_invite_card"
    const val OPEN_VERIFICATION_BUTTON = "donor_open_verification_button"
    const val OPEN_SPONSOR_LINK_BUTTON = "donor_open_sponsor_link_button"

    const val ACCOUNT_COMPACT_BADGE = "donor_account_compact_badge"
    const val EVICTION_NOTICE_BANNER = "donor_eviction_notice_banner"

    const val OTP_SHEET = "donor_otp_sheet"
    const val OTP_EMAIL_INPUT = "donor_otp_email_input"
    const val OTP_SEND_BUTTON = "donor_otp_send_button"
    const val OTP_CODE_INPUT = "donor_otp_code_input"
    const val OTP_VERIFY_BUTTON = "donor_otp_verify_button"
    const val OTP_RESEND_BUTTON = "donor_otp_resend_button"
    const val OTP_CHANGE_EMAIL_BUTTON = "donor_otp_change_email_button"
    const val OTP_ERROR_TEXT = "donor_otp_error_text"
    const val OTP_HELP_EMAIL_BUTTON = "donor_otp_help_email_button"
}

/**
 * Renders the base-3 star -> moon -> sun -> crown progression using crisp custom vector Canvas
 * emblems (warm gold/amber in standard themes, razor-sharp pure black in E-Ink mode).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DonorRankEmblemRow(
    serverCount: Int,
    modifier: Modifier = Modifier,
    iconSize: Dp = 20.dp,
    spacing: Dp = 4.dp,
) {
    val rank = remember(serverCount) { DonorBadgeRank.fromServerCount(serverCount) }
    val isEink = LocalEinkMode.current
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val accessibilityLabel = buildRankAccessibilityDescription(rank)

    if (rank.isEmpty) {
        Box(
            modifier = modifier
                .testTag(DonorProfileTestTags.RANK_EMBLEM_ROW)
                .semantics { contentDescription = accessibilityLabel },
        ) {
            DonorEmblemIcon(
                kind = DonorEmblemKind.STAR,
                size = iconSize,
                isEink = isEink,
                isDarkSurface = isDarkSurface,
            )
        }
        return
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .testTag(DonorProfileTestTags.RANK_EMBLEM_ROW)
            .semantics(mergeDescendants = true) {
                contentDescription = accessibilityLabel
            },
    ) {
        if (rank.useCompactCrownCounter) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DonorEmblemIcon(
                    kind = DonorEmblemKind.CROWN,
                    size = iconSize,
                    isEink = isEink,
                    isDarkSurface = isDarkSurface,
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = "×${rank.crowns}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.Bold,
                    color = if (isEink) Color.Black else MaterialTheme.colorScheme.onSurface,
                )
            }
            rank.toNonCrownEmblems().forEach { kind ->
                DonorEmblemIcon(
                    kind = kind,
                    size = iconSize,
                    isEink = isEink,
                    isDarkSurface = isDarkSurface,
                )
            }
        } else {
            rank.toOrderedEmblems().forEach { kind ->
                DonorEmblemIcon(
                    kind = kind,
                    size = iconSize,
                    isEink = isEink,
                    isDarkSurface = isDarkSurface,
                )
            }
        }
    }
}

@Composable
private fun buildRankAccessibilityDescription(rank: DonorBadgeRank): String {
    if (rank.isEmpty) return stringResource(R.string.donor_rank_special_desc)
    val parts = buildList {
        if (rank.crowns > 0) add(stringResource(R.string.donor_rank_unit_crown_format, rank.crowns))
        if (rank.suns > 0) add(stringResource(R.string.donor_rank_unit_sun_format, rank.suns))
        if (rank.moons > 0) add(stringResource(R.string.donor_rank_unit_moon_format, rank.moons))
        if (rank.stars > 0) add(stringResource(R.string.donor_rank_unit_star_format, rank.stars))
    }
    return parts.joinToString(" ")
}

/**
 * Compact emblem pill rendered beside the Wenku8 account rank inside [AccountProfileCard].
 */
@Composable
internal fun DonorCompactEmblemPill(
    serverCount: Int,
    modifier: Modifier = Modifier,
) {
    val isEink = LocalEinkMode.current
    Surface(
        color = if (isEink) Color.White else MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = if (isEink) Color.Black else MaterialTheme.colorScheme.onTertiaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = modifier
            .testTag(DonorProfileTestTags.ACCOUNT_COMPACT_BADGE)
            .einkHairlineBorder(MaterialTheme.shapes.small),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            DonorRankEmblemRow(
                serverCount = serverCount,
                iconSize = 14.dp,
                spacing = 2.dp,
            )
        }
    }
}

@Composable
private fun DonorEmblemIcon(
    kind: DonorEmblemKind,
    size: Dp,
    isEink: Boolean,
    isDarkSurface: Boolean,
) {
    val starFill = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFBBF24)
        else -> Color(0xFFF59E0B)
    }
    val starStroke = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFDE68A)
        else -> Color(0xFFB45309)
    }
    val moonFill = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFCD34D)
        else -> Color(0xFFEAB308)
    }
    val moonStroke = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFEF08A)
        else -> Color(0xFFA16207)
    }
    val sunCore = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFB923C)
        else -> Color(0xFFEA580C)
    }
    val sunRay = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFBBF24)
        else -> Color(0xFFF59E0B)
    }
    val crownFill = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFBBF24)
        else -> Color(0xFFD97706)
    }
    val crownGem = when {
        isEink -> Color.White
        else -> Color(0xFFE11D48)
    }

    Canvas(modifier = Modifier.size(size)) {
        when (kind) {
            DonorEmblemKind.STAR -> drawFivePointStar(fill = starFill, outline = starStroke)
            DonorEmblemKind.MOON -> drawCrescentMoon(fill = moonFill, outline = moonStroke)
            DonorEmblemKind.SUN -> drawRadiantSun(core = sunCore, ray = sunRay)
            DonorEmblemKind.CROWN -> drawRoyalCrown(fill = crownFill, accent = crownGem, isEink = isEink)
        }
    }
}

private fun DrawScope.drawFivePointStar(fill: Color, outline: Color) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val outerR = size.minDimension * 0.46f
    val innerR = outerR * 0.42f
    val path = Path()
    for (i in 0 until 10) {
        val angle = (-90.0 + i * 36.0) * PI / 180.0
        val r = if (i % 2 == 0) outerR else innerR
        val x = cx + (r * cos(angle)).toFloat()
        val y = cy + (r * sin(angle)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path = path, color = fill)
    drawPath(path = path, color = outline, style = Stroke(width = size.minDimension * 0.055f))
}

private fun DrawScope.drawCrescentMoon(fill: Color, outline: Color) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.68f, h * 0.14f)
        cubicTo(
            w * 0.30f, h * 0.12f,
            w * 0.10f, h * 0.44f,
            w * 0.24f, h * 0.72f,
        )
        cubicTo(
            w * 0.36f, h * 0.94f,
            w * 0.68f, h * 0.94f,
            w * 0.84f, h * 0.72f,
        )
        cubicTo(
            w * 0.62f, h * 0.76f,
            w * 0.44f, h * 0.60f,
            w * 0.46f, h * 0.38f,
        )
        cubicTo(
            w * 0.48f, h * 0.25f,
            w * 0.56f, h * 0.18f,
            w * 0.68f, h * 0.14f,
        )
        close()
    }
    drawPath(path = path, color = fill)
    drawPath(path = path, color = outline, style = Stroke(width = size.minDimension * 0.05f))
}

private fun DrawScope.drawRadiantSun(core: Color, ray: Color) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val innerR = size.minDimension * 0.31f
    val outerR = size.minDimension * 0.46f
    val strokeW = size.minDimension * 0.09f
    for (i in 0 until 8) {
        val angle = (i * 45.0) * PI / 180.0
        val start = Offset(
            cx + (innerR * 1.08f * cos(angle)).toFloat(),
            cy + (innerR * 1.08f * sin(angle)).toFloat(),
        )
        val end = Offset(
            cx + (outerR * cos(angle)).toFloat(),
            cy + (outerR * sin(angle)).toFloat(),
        )
        drawLine(
            color = ray,
            start = start,
            end = end,
            strokeWidth = strokeW,
            cap = StrokeCap.Round,
        )
    }
    drawCircle(color = core, radius = size.minDimension * 0.26f, center = Offset(cx, cy))
}

private fun DrawScope.drawRoyalCrown(fill: Color, accent: Color, isEink: Boolean) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.12f, h * 0.78f)
        lineTo(w * 0.08f, h * 0.30f)
        lineTo(w * 0.33f, h * 0.52f)
        lineTo(w * 0.50f, h * 0.18f)
        lineTo(w * 0.67f, h * 0.52f)
        lineTo(w * 0.92f, h * 0.30f)
        lineTo(w * 0.88f, h * 0.78f)
        close()
    }
    drawPath(path = path, color = fill)
    drawLine(
        color = if (isEink) Color.White else Color(0xFF92400E),
        start = Offset(w * 0.16f, h * 0.70f),
        end = Offset(w * 0.84f, h * 0.70f),
        strokeWidth = h * 0.07f,
        cap = StrokeCap.Round,
    )
    drawCircle(
        color = accent,
        radius = size.minDimension * 0.075f,
        center = Offset(w * 0.50f, h * 0.52f),
    )
}

/**
 * Dismissible notice banner surfaced when a background renewal reports device eviction or
 * entitlement revocation.
 */
@Composable
fun DonorStatusNoticeBanner(
    event: DonorNoticeEvent,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val messageRes = when (event) {
        DonorNoticeEvent.DEVICE_EVICTED -> R.string.donor_notice_device_evicted
        DonorNoticeEvent.ENTITLEMENT_REVOKED -> R.string.donor_notice_entitlement_revoked
    }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .testTag(DonorProfileTestTags.EVICTION_NOTICE_BANNER)
            .einkHairlineBorder(MaterialTheme.shapes.medium),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(messageRes),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            val dismissLabel = stringResource(R.string.action_close)
            TooltipIconButton(
                tooltipText = dismissLabel,
                onClick = onDismiss,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = dismissLabel,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Verified supporter card displayed in the Upper Hub of `Tab 4 · 我的` (independent of Wenku8
 * login). Showcases the base-3 star/moon/sun/crown badge progression, cumulative Server count,
 * user-controlled ad-hiding switch, refresh action, and device sign-out.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DonorHonorCard(
    state: DonorEntitlementState.Verified,
    hideAdsEnabled: Boolean,
    entryMode: DonorEntryMode,
    onHideAdsChanged: (Boolean) -> Unit,
    onRefreshLease: suspend () -> RenewLeaseOutcome,
    onLogoutConfirmed: suspend () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isEink = LocalEinkMode.current
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    var refreshFeedbackResId by rememberSaveable { mutableStateOf<Int?>(null) }
    var showLogoutConfirmDialog by rememberSaveable { mutableStateOf(false) }

    val cardShape = MaterialTheme.shapes.large
    val cardBackgroundModifier = if (isEink) {
        Modifier
            .background(Color.White, cardShape)
            .einkHairlineBorder(cardShape)
    } else {
        Modifier
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.62f),
                    ),
                ),
                shape = cardShape,
            )
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                shape = cardShape,
            )
    }

    val primaryTextColor = if (isEink) Color.Black else MaterialTheme.colorScheme.onPrimaryContainer
    val secondaryTextColor = if (isEink) {
        Color.Black
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.80f)
    }

    Surface(
        color = Color.Transparent,
        shape = cardShape,
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .then(cardBackgroundModifier)
            .testTag(DonorProfileTestTags.HONOR_CARD),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Verified,
                    contentDescription = null,
                    tint = if (isEink) Color.Black else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    val headlineText = if (entryMode.isNeutralCopyOnly) {
                        if (state.serverCount > 0) {
                            stringResource(R.string.donor_hidden_verified_servers_format, state.serverCount)
                        } else {
                            stringResource(R.string.donor_hidden_verified_title)
                        }
                    } else {
                        if (state.serverCount > 0) {
                            stringResource(R.string.donor_honor_servers_format, state.serverCount)
                        } else {
                            stringResource(R.string.donor_honor_special_title)
                        }
                    }
                    Text(
                        text = headlineText,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.Bold,
                        color = primaryTextColor,
                        modifier = Modifier.testTag(DonorProfileTestTags.SERVER_COUNT_TEXT),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    DonorRankEmblemRow(
                        serverCount = state.serverCount,
                        iconSize = 20.dp,
                        spacing = 4.dp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(
                    R.string.donor_honor_meta_format,
                    state.maskedEmail,
                    state.activeDevices,
                    state.maxDevices,
                ),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = secondaryTextColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(
                color = if (isEink) Color.Black else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            if (entryMode.isNeutralCopyOnly) {
                                R.string.donor_hidden_hide_banners_switch_title
                            } else {
                                R.string.donor_hide_ads_switch_title
                            },
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryTextColor,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(
                            when {
                                entryMode.isNeutralCopyOnly && hideAdsEnabled ->
                                    R.string.donor_hidden_hide_banners_on_desc
                                entryMode.isNeutralCopyOnly ->
                                    R.string.donor_hidden_hide_banners_off_desc
                                hideAdsEnabled -> R.string.donor_hide_ads_on_desc
                                else -> R.string.donor_hide_ads_off_desc
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryTextColor,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = hideAdsEnabled,
                    onCheckedChange = onHideAdsChanged,
                    modifier = Modifier.testTag(DonorProfileTestTags.HIDE_ADS_SWITCH),
                )
            }

            refreshFeedbackResId?.let { resId ->
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag(DonorProfileTestTags.REFRESH_FEEDBACK_TEXT),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = primaryTextColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(resId),
                        style = MaterialTheme.typography.bodySmall,
                        color = primaryTextColor,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledTonalButton(
                    enabled = !isRefreshing,
                    onClick = {
                        scope.launch {
                            isRefreshing = true
                            try {
                                refreshFeedbackResId = when (onRefreshLease()) {
                                    is RenewLeaseOutcome.Refreshed -> R.string.donor_refresh_success
                                    RenewLeaseOutcome.UnavailableStub -> R.string.donor_error_unavailable_stub
                                    RenewLeaseOutcome.DeviceEvicted -> R.string.donor_notice_device_evicted
                                    RenewLeaseOutcome.EntitlementRevoked,
                                    RenewLeaseOutcome.DeviceRevoked,
                                    -> R.string.donor_notice_entitlement_revoked
                                    RenewLeaseOutcome.NetworkError,
                                    RenewLeaseOutcome.SkippedNotDue,
                                    RenewLeaseOutcome.NotVerified,
                                    -> R.string.donor_refresh_offline_fallback
                                }
                            } finally {
                                isRefreshing = false
                            }
                        }
                    },
                    modifier = Modifier.testTag(DonorProfileTestTags.REFRESH_BUTTON),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (entryMode.isNeutralCopyOnly) {
                                R.string.donor_hidden_refresh_action
                            } else {
                                R.string.donor_refresh_action
                            },
                        ),
                    )
                }

                TextButton(
                    enabled = !isRefreshing,
                    onClick = { showLogoutConfirmDialog = true },
                    modifier = Modifier.testTag(DonorProfileTestTags.LOGOUT_BUTTON),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = stringResource(R.string.donor_logout_action))
                }
            }
        }
    }

    if (showLogoutConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirmDialog = false },
            title = { Text(text = stringResource(R.string.donor_logout_confirm_title)) },
            text = { Text(text = stringResource(R.string.donor_logout_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutConfirmDialog = false
                        scope.launch { onLogoutConfirmed() }
                    },
                    modifier = Modifier.testTag(DonorProfileTestTags.LOGOUT_CONFIRM_BUTTON),
                ) {
                    Text(text = stringResource(R.string.donor_logout_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirmDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

/**
 * Unverified supporter card displayed ONLY when [DonorEntryMode.isDirectVisibleEntry] is true.
 * Never shown in `HIDDEN_GESTURE` or `DISABLED` modes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DonorSupportInviteCard(
    entryMode: DonorEntryMode,
    onOpenVerificationSheet: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenExternalUrl: ((String) -> Unit)? = null,
) {
    if (!entryMode.isDirectVisibleEntry) return
    val context = LocalContext.current

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag(DonorProfileTestTags.INVITE_CARD)
            .einkHairlineBorder(MaterialTheme.shapes.large),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.VolunteerActivism,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(
                        if (entryMode.isNeutralCopyOnly) {
                            R.string.donor_hidden_sheet_title
                        } else {
                            R.string.donor_invite_card_title
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(
                    if (entryMode.isNeutralCopyOnly) {
                        R.string.donor_hidden_sheet_subtitle
                    } else {
                        R.string.donor_invite_card_subtitle
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(14.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onOpenVerificationSheet,
                    modifier = Modifier.testTag(DonorProfileTestTags.OPEN_VERIFICATION_BUTTON),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Verified,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (entryMode.isNeutralCopyOnly) {
                                R.string.donor_hidden_verify_entry_button
                            } else {
                                R.string.donor_invite_verify_button
                            },
                        ),
                    )
                }

                if (!entryMode.isNeutralCopyOnly) {
                    OutlinedButton(
                        onClick = {
                            if (onOpenExternalUrl != null) {
                                onOpenExternalUrl(DONOR_SPONSOR_PAGE_URL)
                            } else {
                                openSafeBrowserUrl(context, DONOR_SPONSOR_PAGE_URL)
                            }
                        },
                        modifier = Modifier.testTag(DonorProfileTestTags.OPEN_SPONSOR_LINK_BUTTON),
                    ) {
                        Text(text = stringResource(R.string.donor_invite_sponsor_button))
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Two-step M3e `ModalBottomSheet` for email OTP verification, with live 60-second resend timer,
 * sync-delay guidance, and 1-tap `admin@wenku8.app` help email launcher.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DonorOtpVerificationSheet(
    entryMode: DonorEntryMode,
    isPlayStoreChannel: Boolean,
    onRequestOtp: suspend (email: String) -> RequestOtpOutcome,
    onVerifyOtp: suspend (email: String, otp: String, deviceLabel: String) -> VerifyOtpOutcome,
    onDismiss: () -> Unit,
    onActivated: (VerifyOtpOutcome.Activated) -> Unit,
    onSendHelpEmail: ((subject: String, body: String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var emailInput by rememberSaveable { mutableStateOf("") }
    var otpInput by rememberSaveable { mutableStateOf("") }
    var isCodeStep by rememberSaveable { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var cooldownSecRemaining by rememberSaveable { mutableIntStateOf(0) }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(cooldownSecRemaining) {
        if (cooldownSecRemaining > 0) {
            delay(1_000L)
            cooldownSecRemaining = (cooldownSecRemaining - 1).coerceAtLeast(0)
        }
    }

    val channelLabel = distributionChannelLabel(isPlayStoreChannel)
    val deviceModelLabel = remember {
        "${formatDeviceModel()} · Android ${Build.VERSION.RELEASE.orEmpty().ifEmpty { Build.VERSION.SDK_INT.toString() }}"
    }

    val helpEmailSubject = stringResource(
        if (entryMode.isNeutralCopyOnly) {
            R.string.donor_hidden_help_email_subject
        } else {
            R.string.donor_help_email_subject
        },
    )
    val helpEmailBody = stringResource(
        R.string.donor_help_email_body_format,
        emailInput.trim().ifEmpty { "-" },
        BuildConfig.VERSION_NAME,
        BuildConfig.VERSION_CODE,
        channelLabel,
        deviceModelLabel,
    )

    val triggerRequestOtp: () -> Unit = {
        val trimmed = emailInput.trim()
        if (!isBusy) {
            scope.launch {
                isBusy = true
                errorMessage = null
                try {
                    when (val res = onRequestOtp(trimmed)) {
                        is RequestOtpOutcome.Sent -> {
                            isCodeStep = true
                            cooldownSecRemaining = res.cooldownSec.coerceAtLeast(1)
                        }
                        RequestOtpOutcome.InvalidEmail -> {
                            errorMessage = context.getString(R.string.donor_error_invalid_email)
                        }
                        is RequestOtpOutcome.Cooldown -> {
                            isCodeStep = true
                            cooldownSecRemaining = res.retryAfterSec.coerceAtLeast(1)
                            errorMessage = context.getString(
                                R.string.donor_error_cooldown_format,
                                res.retryAfterSec,
                            )
                        }
                        RequestOtpOutcome.DailyLimitReached -> {
                            errorMessage = context.getString(R.string.donor_error_daily_limit)
                        }
                        RequestOtpOutcome.RateLimited -> {
                            errorMessage = context.getString(R.string.donor_error_rate_limited)
                        }
                        RequestOtpOutcome.EmailDeliveryFailed -> {
                            errorMessage = context.getString(R.string.donor_error_email_send_failed)
                        }
                        RequestOtpOutcome.UnavailableStub -> {
                            errorMessage = context.getString(R.string.donor_error_unavailable_stub)
                        }
                        RequestOtpOutcome.UpgradeRequired -> {
                            errorMessage = context.getString(R.string.donor_error_upgrade_required)
                        }
                        RequestOtpOutcome.NetworkError -> {
                            errorMessage = context.getString(R.string.donor_error_network)
                        }
                    }
                } finally {
                    isBusy = false
                }
            }
        }
    }

    val triggerVerifyOtp: () -> Unit = {
        if (!isBusy) {
            scope.launch {
                isBusy = true
                errorMessage = null
                try {
                    when (val res = onVerifyOtp(emailInput.trim(), otpInput.trim(), deviceModelLabel)) {
                        is VerifyOtpOutcome.Activated -> {
                            onActivated(res)
                        }
                        is VerifyOtpOutcome.InvalidOtp -> {
                            errorMessage = if (res.remainingAttempts != null) {
                                context.getString(
                                    R.string.donor_error_invalid_otp_remaining_format,
                                    res.remainingAttempts,
                                )
                            } else {
                                context.getString(R.string.donor_error_invalid_otp)
                            }
                        }
                        VerifyOtpOutcome.OtpExpired -> {
                            errorMessage = context.getString(R.string.donor_error_otp_expired)
                        }
                        VerifyOtpOutcome.AttemptsExceeded -> {
                            errorMessage = context.getString(R.string.donor_error_attempts_exceeded)
                        }
                        VerifyOtpOutcome.VelocityLimited -> {
                            errorMessage = context.getString(R.string.donor_error_velocity_limited)
                        }
                        VerifyOtpOutcome.DeviceProofRejected -> {
                            errorMessage = context.getString(R.string.donor_error_device_proof)
                        }
                        VerifyOtpOutcome.UnavailableStub -> {
                            errorMessage = context.getString(R.string.donor_error_unavailable_stub)
                        }
                        VerifyOtpOutcome.UpgradeRequired -> {
                            errorMessage = context.getString(R.string.donor_error_upgrade_required)
                        }
                        VerifyOtpOutcome.NetworkError -> {
                            errorMessage = context.getString(R.string.donor_error_network)
                        }
                    }
                } finally {
                    isBusy = false
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag(DonorProfileTestTags.OTP_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(
                    if (entryMode.isNeutralCopyOnly) {
                        R.string.donor_hidden_sheet_title
                    } else {
                        R.string.donor_sheet_title
                    },
                ),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(
                    if (entryMode.isNeutralCopyOnly) {
                        R.string.donor_hidden_sheet_subtitle
                    } else {
                        R.string.donor_sheet_subtitle
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (!isCodeStep) {
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = {
                        emailInput = it
                        errorMessage = null
                    },
                    enabled = !isBusy,
                    singleLine = true,
                    label = { Text(text = stringResource(R.string.donor_email_field_label)) },
                    placeholder = { Text(text = "name@example.com") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Send,
                    ),
                    keyboardActions = KeyboardActions(onSend = { triggerRequestOtp() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(DonorProfileTestTags.OTP_EMAIL_INPUT),
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.donor_sent_to_email_format, emailInput.trim()),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = !isBusy,
                        onClick = {
                            isCodeStep = false
                            otpInput = ""
                            errorMessage = null
                        },
                        modifier = Modifier.testTag(DonorProfileTestTags.OTP_CHANGE_EMAIL_BUTTON),
                    ) {
                        Text(text = stringResource(R.string.donor_action_change_email))
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = otpInput,
                    onValueChange = { raw ->
                        otpInput = raw.filter { it.isDigit() }.take(6)
                        errorMessage = null
                    },
                    enabled = !isBusy,
                    singleLine = true,
                    label = { Text(text = stringResource(R.string.donor_otp_field_label)) },
                    placeholder = { Text(text = "000000") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { triggerVerifyOtp() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(DonorProfileTestTags.OTP_CODE_INPUT),
                )
            }

            errorMessage?.let { msg ->
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(DonorProfileTestTags.OTP_ERROR_TEXT),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (!isCodeStep) {
                Button(
                    enabled = !isBusy && emailInput.trim().isNotEmpty(),
                    onClick = triggerRequestOtp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(DonorProfileTestTags.OTP_SEND_BUTTON),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(text = stringResource(R.string.donor_action_send_code))
                }
            } else {
                Button(
                    enabled = !isBusy && otpInput.length == 6,
                    onClick = triggerVerifyOtp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(DonorProfileTestTags.OTP_VERIFY_BUTTON),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(text = stringResource(R.string.donor_action_verify_code))
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    enabled = !isBusy && cooldownSecRemaining == 0,
                    onClick = triggerRequestOtp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(DonorProfileTestTags.OTP_RESEND_BUTTON),
                ) {
                    Text(
                        text = if (cooldownSecRemaining > 0) {
                            stringResource(R.string.donor_action_resend_countdown_format, cooldownSecRemaining)
                        } else {
                            stringResource(R.string.donor_action_resend_code)
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Persistent troubleshooting & 1-tap help email card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .einkHairlineBorder(RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.HelpOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.donor_help_card_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(
                            if (entryMode.isNeutralCopyOnly) {
                                R.string.donor_hidden_help_card_body
                            } else {
                                R.string.donor_help_card_body
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            if (onSendHelpEmail != null) {
                                onSendHelpEmail(helpEmailSubject, helpEmailBody)
                            } else {
                                openFeedbackEmail(
                                    context = context,
                                    subject = helpEmailSubject,
                                    body = helpEmailBody,
                                    address = DONOR_SUPPORT_EMAIL_ADDRESS,
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(DonorProfileTestTags.OTP_HELP_EMAIL_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Email,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.donor_help_email_button))
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
