package org.mewx.wenku8.ui.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.mewx.wenku8.BuildConfig
import org.mewx.wenku8.R
import org.mewx.wenku8.data.donor.DonorBadgeRank
import org.mewx.wenku8.data.donor.DonorEmblemKind
import org.mewx.wenku8.data.donor.DonorEntitlementState
import org.mewx.wenku8.data.donor.DonorEntryMode
import org.mewx.wenku8.data.donor.DonorNoticeEvent
import org.mewx.wenku8.data.donor.DonorVisualTier
import org.mewx.wenku8.data.donor.RenewLeaseOutcome
import org.mewx.wenku8.data.donor.RequestOtpOutcome
import org.mewx.wenku8.data.donor.VerifyOtpOutcome
import org.mewx.wenku8.data.local.preferences.DonorBadgeNotificationMode
import org.mewx.wenku8.ui.components.TooltipIconButton
import org.mewx.wenku8.ui.components.Wenku8ModalBottomSheet
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal const val DONOR_SUPPORT_EMAIL_ADDRESS = "admin@wenku8.app"

/** Semantic UI test tags for supporter verification, collector pass, and rank emblem components. */
object DonorProfileTestTags {
    const val HONOR_CARD = "donor_honor_card"
    const val HONOR_CARD_COLLAPSE_TOGGLE = "donor_honor_card_collapse_toggle"
    const val HONOR_CARD_COLLAPSED_STRIP = "donor_honor_card_collapsed_strip"
    const val PASS_SERIAL_TEXT = "donor_pass_serial_text"
    const val RANK_EMBLEM_ROW = "donor_rank_emblem_row"
    const val SERVER_COUNT_TEXT = "donor_server_count_text"
    const val HIDE_ADS_SWITCH = "donor_hide_ads_switch"
    const val IN_APP_UPDATE_SWITCH = "donor_in_app_update_switch"
    const val BADGE_MODE_DROPDOWN_BUTTON = "donor_badge_mode_dropdown_button"
    const val BADGE_MODE_OPTION_DEFAULT = "donor_badge_mode_option_default"
    const val BADGE_MODE_OPTION_SHOW_ONCE = "donor_badge_mode_option_show_once"
    const val BADGE_MODE_OPTION_OFF = "donor_badge_mode_option_off"
    const val REFRESH_BUTTON = "donor_refresh_button"
    const val REFRESH_FEEDBACK_TEXT = "donor_refresh_feedback_text"
    const val LOGOUT_BUTTON = "donor_logout_button"
    const val LOGOUT_CONFIRM_BUTTON = "donor_logout_confirm_button"

    const val INVITE_CARD = "donor_support_invite_card"
    const val OPEN_VERIFICATION_BUTTON = "donor_open_verification_button"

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
    const val OTP_HELP_TOGGLE = "donor_otp_help_toggle"
    const val OTP_HELP_COPY_EMAIL_BUTTON = "donor_otp_help_copy_email_button"
    const val OTP_HELP_EMAIL_BUTTON = "donor_otp_help_email_button"
}

/**
 * Tier-adaptive collector-pass visual palette keyed by the supporter's highest unlocked emblem.
 */
internal data class DonorPassPalette(
    val gradientStops: List<Color>,
    val borderStops: List<Color>,
    val accentGold: Color,
    val badgeTrayBg: Color,
    val badgeTrayBorder: Color,
    val dockBg: Color,
    val dockBorder: Color,
    val watermarkColor: Color,
    val orbitLineColor: Color,
    val avatarHaloStops: List<Color>,
)

internal fun donorPassPaletteFor(tier: DonorVisualTier): DonorPassPalette = when (tier) {
    DonorVisualTier.STAR -> DonorPassPalette(
        gradientStops = listOf(Color(0xFF0E2448), Color(0xFF1B3B6F), Color(0xFF112A52)),
        borderStops = listOf(Color(0x99FBBF24), Color(0x8893C5FD), Color(0x99FBBF24)),
        accentGold = Color(0xFFFDE68A),
        badgeTrayBg = Color(0x2EFFFFFF),
        badgeTrayBorder = Color(0x4DFDE68A),
        dockBg = Color(0x36081226),
        dockBorder = Color(0x2EFFFFFF),
        watermarkColor = Color(0x18FDE68A),
        orbitLineColor = Color(0x2493C5FD),
        avatarHaloStops = listOf(Color(0xFF60A5FA), Color(0xFFFBBF24), Color(0xFF38BDF8), Color(0xFF60A5FA)),
    )
    DonorVisualTier.MOON -> DonorPassPalette(
        gradientStops = listOf(Color(0xFF1F1246), Color(0xFF3A1E7A), Color(0xFF1A1440)),
        borderStops = listOf(Color(0xAAFCD34D), Color(0x99C4B5FD), Color(0xAAFCD34D)),
        accentGold = Color(0xFFFEF08A),
        badgeTrayBg = Color(0x2EFFFFFF),
        badgeTrayBorder = Color(0x55FCD34D),
        dockBg = Color(0x3D11092B),
        dockBorder = Color(0x2EFFFFFF),
        watermarkColor = Color(0x1AFCD34D),
        orbitLineColor = Color(0x26C4B5FD),
        avatarHaloStops = listOf(Color(0xFFC084FC), Color(0xFFFCD34D), Color(0xFF818CF8), Color(0xFFC084FC)),
    )
    DonorVisualTier.SUN -> DonorPassPalette(
        gradientStops = listOf(Color(0xFF5A1D0C), Color(0xFF9A3412), Color(0xFF451905)),
        borderStops = listOf(Color(0xCCFDE68A), Color(0xBBFB923C), Color(0xCCFBBF24)),
        accentGold = Color(0xFFFDE68A),
        badgeTrayBg = Color(0x2EFFFFFF),
        badgeTrayBorder = Color(0x66FBBF24),
        dockBg = Color(0x42240A02),
        dockBorder = Color(0x33FDE68A),
        watermarkColor = Color(0x1CFDE68A),
        orbitLineColor = Color(0x2AFDBA74),
        avatarHaloStops = listOf(Color(0xFFFB923C), Color(0xFFFDE047), Color(0xFFF97316), Color(0xFFFB923C)),
    )
    DonorVisualTier.CROWN -> DonorPassPalette(
        gradientStops = listOf(Color(0xFF111115), Color(0xFF282012), Color(0xFF14110B)),
        borderStops = listOf(Color(0xFFFDE68A), Color(0xFFD97706), Color(0xFFFBBF24), Color(0xFFFDE68A)),
        accentGold = Color(0xFFFDE68A),
        badgeTrayBg = Color(0x29FBBF24),
        badgeTrayBorder = Color(0x88FDE68A),
        dockBg = Color(0x55090806),
        dockBorder = Color(0x40FBBF24),
        watermarkColor = Color(0x1CFBBF24),
        orbitLineColor = Color(0x2AFDE68A),
        avatarHaloStops = listOf(Color(0xFFFDE68A), Color(0xFFD97706), Color(0xFFE11D48), Color(0xFFFDE68A)),
    )
}

internal fun formatDonorSerialNumber(donorId: Long): String {
    val safeId = donorId.coerceAtLeast(1L)
    return String.format(Locale.US, "NO. %04d", safeId)
}

/**
 * Renders the base-3 star -> moon -> sun -> crown progression using crisp custom vector Canvas
 * emblems (warm luminous gold/amber in standard themes, razor-sharp pure black in E-Ink mode).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DonorRankEmblemRow(
    serverCount: Int,
    modifier: Modifier = Modifier,
    iconSize: Dp = 20.dp,
    spacing: Dp = 4.dp,
    onDarkPassSurface: Boolean = false,
) {
    val rank = remember(serverCount) { DonorBadgeRank.fromServerCount(serverCount) }
    val isEink = LocalEinkMode.current
    val isDarkSurface = onDarkPassSurface || MaterialTheme.colorScheme.surface.luminance() < 0.5f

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
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = "×${rank.crowns}",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.Bold,
                    color = when {
                        isEink -> Color.Black
                        onDarkPassSurface -> Color(0xFFFDE68A)
                        else -> MaterialTheme.colorScheme.onSurface
                    },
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
 * Compact emblem pill rendered beside the Wenku8 account rank inside [AccountProfileCard],
 * harmonized with the supporter's collector-pass tier palette.
 */
@Composable
internal fun DonorCompactEmblemPill(
    serverCount: Int,
    modifier: Modifier = Modifier,
) {
    val isEink = LocalEinkMode.current
    val rank = remember(serverCount) { DonorBadgeRank.fromServerCount(serverCount) }
    val palette = remember(rank.highestTier) { donorPassPaletteFor(rank.highestTier) }
    val pillShape = RoundedCornerShape(999.dp)

    val containerModifier = if (isEink) {
        Modifier
            .background(Color.White, pillShape)
            .border(1.dp, Color.Black, pillShape)
    } else {
        Modifier
            .background(Brush.horizontalGradient(palette.gradientStops), pillShape)
            .border(1.dp, Brush.horizontalGradient(palette.borderStops), pillShape)
    }

    Box(
        modifier = modifier
            .clip(pillShape)
            .then(containerModifier)
            .testTag(DonorProfileTestTags.ACCOUNT_COMPACT_BADGE),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            DonorRankEmblemRow(
                serverCount = serverCount,
                iconSize = 14.dp,
                spacing = 2.dp,
                onDarkPassSurface = !isEink,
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
        isDarkSurface -> Color(0xFFFCD34D)
        else -> Color(0xFFF59E0B)
    }
    val starStroke = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFEF3C7)
        else -> Color(0xFFB45309)
    }
    val moonFill = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFEF08A)
        else -> Color(0xFFEAB308)
    }
    val moonStroke = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFFFBEB)
        else -> Color(0xFFA16207)
    }
    val sunCore = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFB923C)
        else -> Color(0xFFEA580C)
    }
    val sunRay = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFDE047)
        else -> Color(0xFFF59E0B)
    }
    val crownFill = when {
        isEink -> Color.Black
        isDarkSurface -> Color(0xFFFBBF24)
        else -> Color(0xFFD97706)
    }
    val crownGem = when {
        isEink -> Color.White
        else -> Color(0xFFFB7185)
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
 * Draws subtle celestial orbital arcs, sparkle accents, and a large geometric watermark emblem
 * across the top-right corner of the collector pass (zero animation, crisp in screenshots).
 */
private fun DrawScope.drawCollectorPassBackdrop(
    tier: DonorVisualTier,
    palette: DonorPassPalette,
) {
    val w = size.width
    val h = size.height

    // Subtle diagonal metallic sheen band
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.Transparent,
                Color(0x14FFFFFF),
                Color.Transparent,
            ),
            start = Offset(w * 0.15f, 0f),
            end = Offset(w * 0.78f, h * 0.85f),
        ),
    )

    // Delicate orbital rings anchored near top-right corner
    val anchor = Offset(w * 0.86f, h * 0.22f)
    drawCircle(
        color = palette.orbitLineColor,
        radius = w * 0.26f,
        center = anchor,
        style = Stroke(width = 1.dp.toPx()),
    )
    drawCircle(
        color = palette.orbitLineColor.copy(alpha = palette.orbitLineColor.alpha * 0.65f),
        radius = w * 0.40f,
        center = anchor,
        style = Stroke(width = 0.8.dp.toPx()),
    )

    // Crisp 4-point sparkle accents
    val sparkles = listOf(
        Triple(w * 0.66f, h * 0.15f, 4.dp.toPx()),
        Triple(w * 0.92f, h * 0.44f, 3.dp.toPx()),
        Triple(w * 0.74f, h * 0.36f, 2.2.dp.toPx()),
    )
    for ((sx, sy, sr) in sparkles) {
        drawLine(
            color = palette.accentGold.copy(alpha = 0.36f),
            start = Offset(sx - sr, sy),
            end = Offset(sx + sr, sy),
            strokeWidth = 1.1.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = palette.accentGold.copy(alpha = 0.36f),
            start = Offset(sx, sy - sr),
            end = Offset(sx, sy + sr),
            strokeWidth = 1.1.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }

    // Large low-alpha signature emblem watermark in top-right corner
    val wmSize = (w * 0.30f).coerceIn(84.dp.toPx(), 132.dp.toPx())
    val wmLeft = w - wmSize * 0.88f
    val wmTop = -wmSize * 0.08f
    withTransform({
        translate(left = wmLeft, top = wmTop)
        rotate(degrees = 12f, pivot = Offset(wmSize / 2f, wmSize / 2f))
    }) {
        val wmColor = palette.watermarkColor
        val wmOutline = palette.watermarkColor.copy(alpha = (palette.watermarkColor.alpha * 1.4f).coerceAtMost(0.35f))
        val cx = wmSize / 2f
        val cy = wmSize / 2f
        when (tier) {
            DonorVisualTier.STAR -> {
                val outerR = wmSize * 0.44f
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
                drawPath(path, color = wmColor)
                drawPath(path, color = wmOutline, style = Stroke(width = 1.5.dp.toPx()))
            }
            DonorVisualTier.MOON -> {
                val path = Path().apply {
                    moveTo(wmSize * 0.68f, wmSize * 0.14f)
                    cubicTo(wmSize * 0.30f, wmSize * 0.12f, wmSize * 0.10f, wmSize * 0.44f, wmSize * 0.24f, wmSize * 0.72f)
                    cubicTo(wmSize * 0.36f, wmSize * 0.94f, wmSize * 0.68f, wmSize * 0.94f, wmSize * 0.84f, wmSize * 0.72f)
                    cubicTo(wmSize * 0.62f, wmSize * 0.76f, wmSize * 0.44f, wmSize * 0.60f, wmSize * 0.46f, wmSize * 0.38f)
                    cubicTo(wmSize * 0.48f, wmSize * 0.25f, wmSize * 0.56f, wmSize * 0.18f, wmSize * 0.68f, wmSize * 0.14f)
                    close()
                }
                drawPath(path, color = wmColor)
                drawPath(path, color = wmOutline, style = Stroke(width = 1.5.dp.toPx()))
            }
            DonorVisualTier.SUN -> {
                val innerR = wmSize * 0.30f
                val outerR = wmSize * 0.46f
                for (i in 0 until 12) {
                    val angle = (i * 30.0) * PI / 180.0
                    drawLine(
                        color = wmOutline,
                        start = Offset(cx + (innerR * cos(angle)).toFloat(), cy + (innerR * sin(angle)).toFloat()),
                        end = Offset(cx + (outerR * cos(angle)).toFloat(), cy + (outerR * sin(angle)).toFloat()),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                drawCircle(color = wmColor, radius = wmSize * 0.24f, center = Offset(cx, cy))
            }
            DonorVisualTier.CROWN -> {
                val path = Path().apply {
                    moveTo(wmSize * 0.12f, wmSize * 0.78f)
                    lineTo(wmSize * 0.08f, wmSize * 0.30f)
                    lineTo(wmSize * 0.33f, wmSize * 0.52f)
                    lineTo(wmSize * 0.50f, wmSize * 0.18f)
                    lineTo(wmSize * 0.67f, wmSize * 0.52f)
                    lineTo(wmSize * 0.92f, wmSize * 0.30f)
                    lineTo(wmSize * 0.88f, wmSize * 0.78f)
                    close()
                }
                drawPath(path, color = wmColor)
                drawPath(path, color = wmOutline, style = Stroke(width = 1.5.dp.toPx()))
            }
        }
    }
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
 * Signature collector-pass card displayed at the top of `Tab 4 · 我的` for verified installations
 * (independent of Wenku8 account login).
 *
 * Adapts its metallic palette and background constellation artwork to the supporter's highest
 * unlocked base-3 emblem (`Star` -> `Moon` -> `Sun` -> `Crown`), displays their unique pass serial
 * (`NO. 0034`), cumulative `Server` count, vector emblem showcase tray, and a neat frosted control
 * dock for the ad-hiding switch, manual refresh, and sign-out. In E-Ink mode it renders as a crisp
 * double-bordered Ex Libris bookplate with zero gradients or animations.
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
    isCollapsed: Boolean = false,
    onCollapsedChanged: (Boolean) -> Unit = {},
    showInAppUpdateOption: Boolean = false,
    inAppUpdateEnabled: Boolean = true,
    onInAppUpdateChanged: (Boolean) -> Unit = {},
    badgeNotificationMode: DonorBadgeNotificationMode = DonorBadgeNotificationMode.DEFAULT,
    onBadgeNotificationModeChanged: (DonorBadgeNotificationMode) -> Unit = {},
) {
    val isEink = LocalEinkMode.current
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    var refreshFeedbackResId by rememberSaveable { mutableStateOf<Int?>(null) }
    var showLogoutConfirmDialog by rememberSaveable { mutableStateOf(false) }

    val rank = remember(state.serverCount) { DonorBadgeRank.fromServerCount(state.serverCount) }
    val palette = remember(rank.highestTier) { donorPassPaletteFor(rank.highestTier) }
    val passSerial = remember(state.donorId) { formatDonorSerialNumber(state.donorId) }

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

    val cardShape = if (isCollapsed) RoundedCornerShape(16.dp) else RoundedCornerShape(22.dp)
    val innerBookplateShape = RoundedCornerShape(18.dp)

    val outerModifier = if (isEink) {
        Modifier
            .background(Color.White, cardShape)
            .border(1.5.dp, Color.Black, cardShape)
    } else {
        Modifier
            .background(
                brush = Brush.linearGradient(colors = palette.gradientStops),
                shape = cardShape,
            )
            .border(
                width = 1.5.dp,
                brush = Brush.linearGradient(colors = palette.borderStops),
                shape = cardShape,
            )
    }

    val primaryTextColor = if (isEink) Color.Black else Color.White
    val secondaryTextColor = if (isEink) Color.Black else Color(0xD6F1F5F9)
    val accentTextColor = if (isEink) Color.Black else palette.accentGold

    if (isCollapsed) {
        val expandDesc = stringResource(R.string.donor_card_expand_desc)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .fillMaxWidth()
                .clip(cardShape)
                .then(outerModifier)
                .clickable(
                    role = Role.Button,
                    onClickLabel = expandDesc,
                    onClick = { onCollapsedChanged(false) },
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag(DonorProfileTestTags.HONOR_CARD),
        ) {
            DonorRankEmblemRow(
                serverCount = state.serverCount,
                iconSize = 18.dp,
                spacing = 3.dp,
                onDarkPassSurface = !isEink,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .testTag(DonorProfileTestTags.HONOR_CARD_COLLAPSED_STRIP),
            ) {
                Text(
                    text = headlineText,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.Bold,
                    color = primaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(DonorProfileTestTags.SERVER_COUNT_TEXT),
                )
                Text(
                    text = passSerial,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                        letterSpacing = 0.9.sp,
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = accentTextColor,
                    maxLines = 1,
                    modifier = Modifier.testTag(DonorProfileTestTags.PASS_SERIAL_TEXT),
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (isEink) Color.White else palette.badgeTrayBg)
                    .border(
                        width = 0.8.dp,
                        color = if (isEink) Color.Black else palette.badgeTrayBorder,
                        shape = CircleShape,
                    )
                    .testTag(DonorProfileTestTags.HONOR_CARD_COLLAPSE_TOGGLE),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = expandDesc,
                    tint = accentTextColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .then(outerModifier)
            .testTag(DonorProfileTestTags.HONOR_CARD),
    ) {
        if (!isEink) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCollectorPassBackdrop(tier = rank.highestTier, palette = palette)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isEink) {
                        Modifier
                            .padding(5.dp)
                            .border(0.75.dp, Color.Black, innerBookplateShape)
                            .padding(12.dp)
                    } else {
                        Modifier.padding(16.dp)
                    },
                ),
        ) {
            // 1. Collector Pass Header Strip: Brand Seal + Unique Supporter Serial + Collapse Toggle
            val collapseDesc = stringResource(R.string.donor_card_collapse_desc)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isEink) Color.Black else palette.badgeTrayBg)
                        .border(
                            width = 0.8.dp,
                            color = if (isEink) Color.Black else palette.badgeTrayBorder,
                            shape = RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = if (entryMode.isNeutralCopyOnly) {
                            Icons.Outlined.Verified
                        } else {
                            Icons.Outlined.AutoAwesome
                        },
                        contentDescription = null,
                        tint = if (isEink) Color.White else palette.accentGold,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(
                            if (entryMode.isNeutralCopyOnly) {
                                R.string.donor_hidden_pass_brand_label
                            } else {
                                R.string.donor_pass_brand_label
                            },
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 0.8.sp,
                        ),
                        fontWeight = FontWeight.Bold,
                        color = if (isEink) Color.White else palette.accentGold,
                        maxLines = 1,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = passSerial,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = "tnum",
                            letterSpacing = 1.1.sp,
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = accentTextColor,
                        modifier = Modifier.testTag(DonorProfileTestTags.PASS_SERIAL_TEXT),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (isEink) Color.White else palette.badgeTrayBg)
                            .border(
                                width = 0.8.dp,
                                color = if (isEink) Color.Black else palette.badgeTrayBorder,
                                shape = CircleShape,
                            )
                            .clickable(
                                role = Role.Button,
                                onClickLabel = collapseDesc,
                                onClick = { onCollapsedChanged(true) },
                            )
                            .testTag(DonorProfileTestTags.HONOR_CARD_COLLAPSE_TOGGLE),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ExpandLess,
                            contentDescription = collapseDesc,
                            tint = accentTextColor,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 2. Hero Server Count + Luminous QQ Vector Emblem Showcase Tray
            Text(
                text = headlineText,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.ExtraBold,
                color = primaryTextColor,
                modifier = Modifier.testTag(DonorProfileTestTags.SERVER_COUNT_TEXT),
            )

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isEink) Color.White else palette.badgeTrayBg)
                    .border(
                        width = 1.dp,
                        color = if (isEink) Color.Black else palette.badgeTrayBorder,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                DonorRankEmblemRow(
                    serverCount = state.serverCount,
                    iconSize = 25.dp,
                    spacing = 6.dp,
                    onDarkPassSurface = !isEink,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 3. Verified Identity & Device Quota Line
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

            Spacer(modifier = Modifier.height(10.dp))

            // 4. Frosted Control Dock (Compact Optional Supporter Perk Switches)
            val showDirectUpdateToggle = showInAppUpdateOption && !entryMode.isNeutralCopyOnly
            val dockShape = RoundedCornerShape(14.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(dockShape)
                    .background(if (isEink) Color.White else palette.dockBg)
                    .border(
                        width = 1.dp,
                        color = if (isEink) Color.Black else palette.dockBorder,
                        shape = dockShape,
                    )
                    .padding(
                        horizontal = 14.dp,
                        vertical = 4.dp,
                    ),
            ) {
                DonorControlDockToggleRow(
                    title = stringResource(
                        if (entryMode.isNeutralCopyOnly) {
                            R.string.donor_hidden_hide_banners_switch_title
                        } else {
                            R.string.donor_hide_ads_switch_title
                        },
                    ),
                    description = stringResource(
                        when {
                            entryMode.isNeutralCopyOnly && hideAdsEnabled ->
                                R.string.donor_hidden_hide_banners_on_desc
                            entryMode.isNeutralCopyOnly ->
                                R.string.donor_hidden_hide_banners_off_desc
                            hideAdsEnabled -> R.string.donor_hide_ads_on_desc
                            else -> R.string.donor_hide_ads_off_desc
                        },
                    ),
                    checked = hideAdsEnabled,
                    onCheckedChange = onHideAdsChanged,
                    switchTestTag = DonorProfileTestTags.HIDE_ADS_SWITCH,
                    primaryTextColor = primaryTextColor,
                    secondaryTextColor = secondaryTextColor,
                    accentGold = palette.accentGold,
                    isEink = isEink,
                    rowVerticalPadding = 6.dp,
                )

                if (showDirectUpdateToggle) {
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = if (isEink) Color.Black.copy(alpha = 0.35f) else palette.dockBorder,
                    )
                    DonorControlDockToggleRow(
                        title = stringResource(R.string.donor_in_app_update_switch_title),
                        description = stringResource(
                            if (inAppUpdateEnabled) {
                                R.string.donor_in_app_update_on_desc
                            } else {
                                R.string.donor_in_app_update_off_desc
                            },
                        ),
                        checked = inAppUpdateEnabled,
                        onCheckedChange = onInAppUpdateChanged,
                        switchTestTag = DonorProfileTestTags.IN_APP_UPDATE_SWITCH,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor,
                        accentGold = palette.accentGold,
                        isEink = isEink,
                        rowVerticalPadding = 6.dp,
                    )
                }

                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = if (isEink) Color.Black.copy(alpha = 0.35f) else palette.dockBorder,
                )
                DonorControlDockBadgeModeRow(
                    selectedMode = badgeNotificationMode,
                    onModeSelected = onBadgeNotificationModeChanged,
                    primaryTextColor = primaryTextColor,
                    secondaryTextColor = secondaryTextColor,
                    palette = palette,
                    isEink = isEink,
                    rowVerticalPadding = 6.dp,
                )
            }

            refreshFeedbackResId?.let { resId ->
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag(DonorProfileTestTags.REFRESH_FEEDBACK_TEXT),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = accentTextColor,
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

            Spacer(modifier = Modifier.height(10.dp))

            // 5. Compact Footer Actions
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledTonalButton(
                    enabled = !isRefreshing,
                    colors = if (isEink) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color.Black,
                            contentColor = Color.White,
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = palette.badgeTrayBg,
                            contentColor = Color.White,
                        )
                    },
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
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = secondaryTextColor,
                    ),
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

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(
                    if (entryMode.isNeutralCopyOnly) {
                        R.string.donor_hidden_future_perks_note
                    } else {
                        R.string.donor_future_perks_note
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = if (isEink) Color.Black else secondaryTextColor.copy(alpha = 0.82f),
            )
        }
    }

    if (showLogoutConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirmDialog = false },
            title = {
                Text(
                    text = stringResource(
                        if (entryMode.isNeutralCopyOnly) {
                            R.string.donor_hidden_logout_confirm_title
                        } else {
                            R.string.donor_logout_confirm_title
                        },
                    ),
                )
            },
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

@Composable
private fun DonorControlDockToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTestTag: String,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    accentGold: Color,
    isEink: Boolean,
    rowVerticalPadding: Dp,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = rowVerticalPadding),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = primaryTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                color = secondaryTextColor,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = if (isEink) {
                SwitchDefaults.colors()
            } else {
                SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF1F1600),
                    checkedTrackColor = accentGold,
                    checkedBorderColor = accentGold,
                    uncheckedThumbColor = Color(0xFFE2E8F0),
                    uncheckedTrackColor = Color(0x44FFFFFF),
                    uncheckedBorderColor = Color(0x66FFFFFF),
                )
            },
            modifier = Modifier.testTag(switchTestTag),
        )
    }
}

@Composable
private fun DonorControlDockBadgeModeRow(
    selectedMode: DonorBadgeNotificationMode,
    onModeSelected: (DonorBadgeNotificationMode) -> Unit,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    palette: DonorPassPalette,
    isEink: Boolean,
    rowVerticalPadding: Dp,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val selectedLabel = stringResource(
        when (selectedMode) {
            DonorBadgeNotificationMode.DEFAULT -> R.string.donor_badge_mode_option_default
            DonorBadgeNotificationMode.SHOW_ONCE -> R.string.donor_badge_mode_option_show_once
            DonorBadgeNotificationMode.OFF -> R.string.donor_badge_mode_option_off
        },
    )
    val description = stringResource(
        when (selectedMode) {
            DonorBadgeNotificationMode.DEFAULT -> R.string.donor_badge_mode_desc_default
            DonorBadgeNotificationMode.SHOW_ONCE -> R.string.donor_badge_mode_desc_show_once
            DonorBadgeNotificationMode.OFF -> R.string.donor_badge_mode_desc_off
        },
    )
    val pillShape = RoundedCornerShape(10.dp)
    val pillAccent = if (isEink) Color.Black else palette.accentGold

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = rowVerticalPadding),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.donor_badge_mode_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = primaryTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                color = secondaryTextColor,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(pillShape)
                    .background(if (isEink) Color.White else palette.badgeTrayBg)
                    .border(
                        width = 1.dp,
                        color = if (isEink) Color.Black else palette.badgeTrayBorder,
                        shape = pillShape,
                    )
                    .clickable(
                        role = Role.DropdownList,
                        onClick = { menuExpanded = true },
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag(DonorProfileTestTags.BADGE_MODE_DROPDOWN_BUTTON),
            ) {
                Text(
                    text = selectedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = pillAccent,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = pillAccent,
                    modifier = Modifier.size(16.dp),
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                listOf(
                    Triple(
                        DonorBadgeNotificationMode.DEFAULT,
                        R.string.donor_badge_mode_option_default,
                        DonorProfileTestTags.BADGE_MODE_OPTION_DEFAULT,
                    ),
                    Triple(
                        DonorBadgeNotificationMode.SHOW_ONCE,
                        R.string.donor_badge_mode_option_show_once,
                        DonorProfileTestTags.BADGE_MODE_OPTION_SHOW_ONCE,
                    ),
                    Triple(
                        DonorBadgeNotificationMode.OFF,
                        R.string.donor_badge_mode_option_off,
                        DonorProfileTestTags.BADGE_MODE_OPTION_OFF,
                    ),
                ).forEach { (optionMode, labelRes, optionTag) ->
                    DropdownMenuItem(
                        text = { Text(text = stringResource(labelRes)) },
                        trailingIcon = if (selectedMode == optionMode) {
                            {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            menuExpanded = false
                            onModeSelected(optionMode)
                        },
                        modifier = Modifier.testTag(optionTag),
                    )
                }
            }
        }
    }
}

/**
 * Unverified supporter verification row placed at the top of the "App & Support" segmented list
 * ONLY when [DonorEntryMode.isDirectVisibleEntry] is true. Contains solely the email verification
 * action (no external sponsorship links) and never renders in `HIDDEN_GESTURE` or `DISABLED` modes.
 */
@Composable
internal fun DonorSupportSegmentedRow(
    index: Int,
    count: Int,
    entryMode: DonorEntryMode,
    onOpenVerificationSheet: () -> Unit,
    modifier: Modifier = Modifier,
    listWidthDp: Dp = 400.dp,
) {
    if (!entryMode.isDirectVisibleEntry) return
    val stackActionBelow = listWidthDp < 360.dp || LocalDensity.current.fontScale > 1.15f

    val verifyActionButton: @Composable () -> Unit = {
        FilledTonalButton(
            onClick = onOpenVerificationSheet,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.testTag(DonorProfileTestTags.OPEN_VERIFICATION_BUTTON),
        ) {
            Icon(
                imageVector = Icons.Outlined.Verified,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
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
                maxLines = 1,
                softWrap = false,
            )
        }
    }

    ProfileSegmentedSettingRow(
        index = index,
        count = count,
        icon = Icons.Outlined.VolunteerActivism,
        title = stringResource(
            if (entryMode.isNeutralCopyOnly) {
                R.string.donor_hidden_sheet_title
            } else {
                R.string.donor_invite_card_title
            },
        ),
        subtitle = stringResource(
            if (entryMode.isNeutralCopyOnly) {
                R.string.donor_hidden_sheet_subtitle
            } else {
                R.string.donor_invite_card_subtitle
            },
        ),
        onClick = onOpenVerificationSheet,
        modifier = modifier.testTag(DonorProfileTestTags.INVITE_CARD),
        trailingContent = if (!stackActionBelow) verifyActionButton else null,
        bottomContent = if (stackActionBelow) {
            {
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    verifyActionButton()
                }
            }
        } else {
            null
        },
    )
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

    var emailInput by rememberSaveable { mutableStateOf("") }
    var otpInput by rememberSaveable { mutableStateOf("") }
    var isCodeStep by rememberSaveable { mutableStateOf(false) }
    var isHelpExpanded by rememberSaveable { mutableStateOf(false) }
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
        if (entryMode.isNeutralCopyOnly) {
            R.string.donor_hidden_help_email_body_format
        } else {
            R.string.donor_help_email_body_format
        },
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
                            isHelpExpanded = false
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
                            isHelpExpanded = true
                        }
                        RequestOtpOutcome.RateLimited -> {
                            errorMessage = context.getString(R.string.donor_error_rate_limited)
                        }
                        RequestOtpOutcome.EmailDeliveryFailed -> {
                            errorMessage = context.getString(R.string.donor_error_email_send_failed)
                            isHelpExpanded = true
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
                            isHelpExpanded = true
                        }
                        VerifyOtpOutcome.VelocityLimited -> {
                            errorMessage = context.getString(R.string.donor_error_velocity_limited)
                            isHelpExpanded = true
                        }
                        VerifyOtpOutcome.DeviceProofRejected -> {
                            errorMessage = context.getString(R.string.donor_error_device_proof)
                            isHelpExpanded = true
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

    Wenku8ModalBottomSheet(
        onDismissRequest = onDismiss,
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

            Spacer(modifier = Modifier.height(12.dp))

            // Progressive-disclosure troubleshooting section: collapsed by default on both steps
            // so casual/curious visitors never mistake the support email launcher for a primary CTA,
            // and auto-expanded only when an actionable delivery or quota error occurs.
            val helpToggleTitle = stringResource(
                when {
                    isCodeStep -> R.string.donor_help_card_title
                    entryMode.isNeutralCopyOnly -> R.string.donor_hidden_help_step1_toggle
                    else -> R.string.donor_help_step1_toggle
                },
            )
            val canLaunchHelpEmail = isCodeStep || emailInput.trim().isNotEmpty()

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        role = Role.Button,
                        onClick = { isHelpExpanded = !isHelpExpanded },
                    )
                    .padding(horizontal = 4.dp, vertical = 10.dp)
                    .testTag(DonorProfileTestTags.OTP_HELP_TOGGLE),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = helpToggleTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (isHelpExpanded) {
                        Icons.Outlined.ExpandLess
                    } else {
                        Icons.Outlined.ExpandMore
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            if (isHelpExpanded) {
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .einkHairlineBorder(RoundedCornerShape(14.dp)),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = stringResource(
                                when {
                                    isCodeStep && entryMode.isNeutralCopyOnly ->
                                        R.string.donor_hidden_help_card_body
                                    isCodeStep -> R.string.donor_help_card_body
                                    entryMode.isNeutralCopyOnly ->
                                        R.string.donor_hidden_help_step1_body
                                    else -> R.string.donor_help_step1_body
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        if (canLaunchHelpEmail) {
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
                        } else {
                            TextButton(
                                onClick = {
                                    val clipboard = context.getSystemService(
                                        android.content.Context.CLIPBOARD_SERVICE,
                                    ) as? ClipboardManager
                                    clipboard?.setPrimaryClip(
                                        ClipData.newPlainText("email", DONOR_SUPPORT_EMAIL_ADDRESS),
                                    )
                                    Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.donor_help_email_copied_toast,
                                            DONOR_SUPPORT_EMAIL_ADDRESS,
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(DonorProfileTestTags.OTP_HELP_COPY_EMAIL_BUTTON),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = stringResource(R.string.donor_help_copy_email_button))
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
