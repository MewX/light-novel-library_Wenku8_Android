package org.mewx.wenku8.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.annotation.StringRes
import org.mewx.wenku8.R

/**
 * Global screen orientation preference applied consistently across the single-Activity `:app-v2`
 * host ([org.mewx.wenku8.MainActivity]) so navigating between Bookshelf, Detail, Reader, Lightbox,
 * and Settings never triggers jarring orientation flips (`Issue #238`).
 *
 * - [AUTO]: Defers to Android's default behavior (`SCREEN_ORIENTATION_UNSPECIFIED`), respecting
 *   the user's system Auto-Rotate Quick Settings toggle.
 * - [PORTRAIT]: Locks upright portrait (`SCREEN_ORIENTATION_PORTRAIT`), preventing accidental
 *   upside-down flips while reading in bed.
 * - [LANDSCAPE]: Locks to landscape (`SCREEN_ORIENTATION_SENSOR_LANDSCAPE`), staying in landscape
 *   while allowing smooth 180° left/right flips for charging cables or comfortable grip.
 */
enum class AppScreenOrientationMode(
    @param:StringRes val labelResId: Int,
) {
    AUTO(R.string.setting_screen_orientation_auto),
    PORTRAIT(R.string.setting_screen_orientation_portrait),
    LANDSCAPE(R.string.setting_screen_orientation_landscape),
    ;

    fun toActivityInfoOrientation(): Int = when (this) {
        AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
}

/**
 * Minimum Android API level (Android 16) at which the platform ignores app-level orientation locks
 * (`Activity.setRequestedOrientation` / `android:screenOrientation`) on large screens.
 */
internal const val ANDROID_LARGE_SCREEN_ORIENTATION_IGNORE_API = 36

/**
 * Smallest-width threshold (`sw600dp`) that Android 16+ defines as a large screen where app
 * orientation restrictions are ignored by the system.
 */
internal const val ANDROID_LARGE_SCREEN_SW_DP_THRESHOLD = 600

/**
 * Applies [mode] to this [Activity]'s [Activity.setRequestedOrientation] idempotently.
 *
 * @return `true` if `requestedOrientation` was updated, or `false` if it already matched or the
 * platform rejected the update.
 */
fun Activity.applyScreenOrientationMode(mode: AppScreenOrientationMode): Boolean {
    val targetOrientation = mode.toActivityInfoOrientation()
    if (requestedOrientation == targetOrientation) {
        return false
    }
    return runCatching {
        requestedOrientation = targetOrientation
        true
    }.getOrDefault(false)
}

/**
 * Reports whether Android currently manages window orientation instead of honoring app-requested
 * orientation locks:
 * - Multi-window / split-screen / freeform windows ignore app orientation locks on all API levels.
 * - Android 16+ (API 36+, enforced without opt-out on `targetSdk >= 37`) ignores app orientation
 *   locks on large screens (`smallestScreenWidthDp >= 600dp`, e.g. tablets & unfolded foldables),
 *   while still honoring them on compact screens (`sw < 600dp`, e.g. phones & folded cover screens).
 */
fun isSystemIgnoringAppOrientationLock(
    sdkInt: Int,
    smallestScreenWidthDp: Int,
    isInMultiWindowMode: Boolean,
): Boolean {
    if (isInMultiWindowMode) return true
    return sdkInt >= ANDROID_LARGE_SCREEN_ORIENTATION_IGNORE_API &&
        smallestScreenWidthDp >= ANDROID_LARGE_SCREEN_SW_DP_THRESHOLD
}

/**
 * Unwraps nested [ContextWrapper] instances to locate the hosting [Activity] for multi-window
 * inspection or orientation application.
 */
internal tailrec fun Context.findOrientationHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findOrientationHostActivity()
    else -> null
}
