// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import android.view.WindowInsetsController

/** Finishes without the closing animation. */
@Suppress("DEPRECATION")
internal fun Activity.finishQuietly() {
    finish()
    if (Build.VERSION.SDK_INT >= 34) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
    } else {
        overridePendingTransition(0, 0)
    }
}

/** Asks to unlock over the lock screen: [refused] when that's cancelled or couldn't be asked. */
internal fun Activity.askUnlock(refused: () -> Unit, unlocked: () -> Unit) =
    getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
        override fun onDismissSucceeded() = unlocked()
        override fun onDismissCancelled() = refused()
        override fun onDismissError() = refused()
    })

/** Settings' page look: edge to edge on its background, with bar icons that read on it. */
internal fun Activity.settingsPage(c: M3) {
    Ui.edgeToEdge(window)
    window.decorView.setBackgroundColor(c.surface)
    val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
    window.insetsController?.setSystemBarsAppearance(if (c.dark) 0 else light, light)
}
