package org.mewx.wenku8.util

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher

internal enum class SafPickerLaunchResult {
    LAUNCHED,
    NO_PICKER_ACTIVITY,
    FAILED,
}

/**
 * Safely invokes a Storage Access Framework (SAF) picker launcher (`OpenDocument`,
 * `OpenDocumentTree`, `CreateDocument`), preventing [ActivityNotFoundException] crashes on
 * stripped Android / e-ink ROMs that omit `DocumentsUI` (`Issue #251`).
 */
internal fun <I> launchSafPickerSafely(
    input: I,
    launcher: (I) -> Unit,
): SafPickerLaunchResult = try {
    launcher(input)
    SafPickerLaunchResult.LAUNCHED
} catch (_: ActivityNotFoundException) {
    SafPickerLaunchResult.NO_PICKER_ACTIVITY
} catch (_: Exception) {
    SafPickerLaunchResult.FAILED
}

internal inline fun <I> ActivityResultLauncher<I>.launchSafSafely(
    input: I,
    onUnavailable: (SafPickerLaunchResult) -> Unit,
): Boolean {
    val result = launchSafPickerSafely(input) { launch(it) }
    if (result != SafPickerLaunchResult.LAUNCHED) {
        onUnavailable(result)
        return false
    }
    return true
}
