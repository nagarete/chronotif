// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.window.OnBackInvokedDispatcher
import app.chronotif.CardSource
import app.chronotif.Tutorial

/**
 * The panel as an activity: the fallback when it can't be an overlay window (no overlay
 * permission, or opened from the lock screen or the Quick Settings tile). Unlike the window, it
 * pauses the app underneath. See [Panel].
 */
class PanelActivity : Activity(), NotifList.Host {

    companion object {
        const val EXTRA_FOCUS_KEY = "focus_key"
        const val EXTRA_REPLY_INDEX = "reply_index"
        /** First run's See it (ADR 0083): the Tutorial's samples, with no part running. */
        const val EXTRA_SEE_IT = "see_it"
    }

    override val context: Context get() = this

    private lateinit var panel: PanelView
    private var blur = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(window)
        blur = Backdrop.blurBehind(window)
        showPanel()

        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { panel.close() }
        }
    }

    private fun showPanel() {
        val seeIt = intent.getBooleanExtra(EXTRA_SEE_IT, false)
        val source = if (seeIt) Tutorial.sampleSource(this) else Tutorial.source ?: CardSource.Real
        lateinit var view: PanelView
        view = PanelView(this, this, blur, source = source, seeIt = seeIt) {
            // One replaced while it was closing has nothing left to close.
            if (view === panel) finishQuietly()
        }
        panel = view
        setContentView(panel)
        handleFocus(intent)
        panel.animateIn()
    }

    // Back arrives as a key before Android 13, and wherever Android doesn't send it to callbacks.
    @SuppressLint("GestureBackNavigation")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled && !Overlay.dismissTop(panel)) panel.close()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Opened again. The panel on screen stays, a reply being typed included; one still closing gives
     * way to a fresh one, and one that has just finished can't come back, so the opening is asked
     * for again. Android has paused this activity by now, and [onResume] shows the new panel.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (isFinishing) return startActivity(intent)
        if (!panel.isClosing) return handleFocus(intent)
        setIntent(intent)
        showPanel()
    }

    private fun handleFocus(intent: Intent?) {
        val key = intent?.getStringExtra(EXTRA_FOCUS_KEY) ?: return
        panel.focus(key, intent.getIntExtra(EXTRA_REPLY_INDEX, -1))
    }

    override fun onResume() {
        super.onResume()
        panel.shown()
    }

    override fun onPause() {
        super.onPause()
        panel.dismissed()
    }

    override fun onStop() {
        super.onStop()
        // The panel is transient: once it's not on screen, it's gone. Android has finished it already
        // (noHistory), except when the screen goes off.
        if (!isFinishing) finish()
    }

    // --- Host ---

    override fun launched() = finishQuietly()

    override fun guarded(action: () -> Unit) = action()
}
