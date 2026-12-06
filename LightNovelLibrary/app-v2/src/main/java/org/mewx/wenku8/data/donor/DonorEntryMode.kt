package org.mewx.wenku8.data.donor

import org.mewx.wenku8.BuildConfig

/**
 * Compile-time entry visibility mode for supporter email verification, controlled via
 * `BuildConfig.DONOR_ENTRY_MODE` per distribution flavor.
 */
enum class DonorEntryMode {
    /** Direct-distribution builds: displays supporter card and email verification entry. */
    VISIBLE,

    /** Gesture-activated verification entry using neutral UI labels and no external links. */
    HIDDEN_GESTURE,

    /** Visible verification entry using neutral UI labels and no external links. */
    NEUTRAL_VISIBLE,

    /** Verification entry completely disabled. */
    DISABLED,
    ;

    val isDirectVisibleEntry: Boolean
        get() = this == VISIBLE || this == NEUTRAL_VISIBLE

    val isNeutralCopyOnly: Boolean
        get() = this == HIDDEN_GESTURE || this == NEUTRAL_VISIBLE

    val isHiddenGestureEnabled: Boolean
        get() = this == HIDDEN_GESTURE

    val isEnabled: Boolean
        get() = this != DISABLED

    companion object {
        fun fromConfigValue(raw: String? = BuildConfig.DONOR_ENTRY_MODE): DonorEntryMode {
            return when (raw?.trim()?.lowercase()) {
                "visible" -> VISIBLE
                "hidden" -> HIDDEN_GESTURE
                "neutral_visible" -> NEUTRAL_VISIBLE
                "disabled" -> DISABLED
                else -> DISABLED
            }
        }
    }
}
