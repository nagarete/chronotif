// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.widget.FrameLayout

/**
 * Search on its own, over whatever is on screen (ADR 0008): opened from the edge handle's long
 * press, the Search tile, the widget and the app icon's shortcut. It shows no notifications, so it
 * never counts as a check. Over the lock screen it's a [LockedSearchActivity].
 *
 * Android finishes it when something else covers it (`noHistory`). Finishing it from [onStop] alone
 * can also close an opening that arrived in between, which Android gives to this same activity.
 */
open class SearchActivity : Activity(), NotifList.Host {

    companion object {
        /** Exported, so launchers such as Nova can bind it to their own gestures. */
        const val ACTION = "app.chronotif.action.SEARCH"
        /** Text to start with: what was typed on the lock-screen view before unlocking. */
        private const val EXTRA_QUERY = "query"

        /** For shortcuts and widgets, which keep it: it opens Search locked or not. */
        fun intent(context: Context, query: String = ""): Intent = intent(context, query, SearchActivity::class.java)

        /** For opening Search now: over the lock screen, straight as a [LockedSearchActivity]. */
        fun intentNow(context: Context, query: String = ""): Intent =
            intent(context, query, if (LockedSearchActivity.wanted(context)) LockedSearchActivity::class.java else SearchActivity::class.java)

        private fun intent(context: Context, query: String, search: Class<out SearchActivity>) =
            Intent(context, search)
                .setAction(ACTION)
                .putExtra(EXTRA_QUERY, query)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

        fun open(context: Context, query: String = "") = context.startActivity(intentNow(context, query))
    }

    override val context: Context get() = this
    override val keepsSearchAfterUnlock get() = true

    private var unlocking = false
    /** Opened over the lock screen by a kept intent, so a [LockedSearchActivity] took its place. */
    private var handedOver = false
    private lateinit var root: FrameLayout

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (this !is LockedSearchActivity && LockedSearchActivity.wanted(this)) {
            handedOver = true
            open(this, intent.getStringExtra(EXTRA_QUERY).orEmpty())
            finishQuietly()
            return
        }
        setShowWhenLocked(true)
        Ui.edgeToEdge(window)
        Backdrop.blurBehind(window)
        app.chronotif.AppShortcuts.reportUsed(this, app.chronotif.AppShortcuts.SEARCH)
        root = FrameLayout(this)
        setContentView(root)
        root.post(::showSearch)
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF),
            if (Build.VERSION.SDK_INT >= 33) RECEIVER_EXPORTED else 0)
        app.chronotif.Tutorial.notice(app.chronotif.TutorialSource.Event.SEARCH_ELSEWHERE)
    }

    private fun showSearch() {
        SearchOverlay.show(root, this, intent.getStringExtra(EXTRA_QUERY).orEmpty()) { finishQuietly() }
    }

    /**
     * Opened again. Search on screen keeps what's typed; one still closing gives way to a fresh one,
     * and one that has just finished can't come back, so the opening is asked for again.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (isFinishing) return startActivity(intent)
        if (!SearchOverlay.isClosing(root)) return
        setIntent(intent)
        showSearch()
    }

    // Opened over the tutorial screen (holding the edge handle), Search keeps a Tutorial run going.
    override fun onStart() {
        super.onStart()
        app.chronotif.Tutorial.shown(app.chronotif.Tutorial.Surface.SEARCH, true)
    }

    override fun onStop() {
        app.chronotif.Tutorial.shown(app.chronotif.Tutorial.Surface.SEARCH, false)
        super.onStop()
        // Like the panel: once something else covers it, it's gone. Android has finished it already,
        // except when the screen goes off, and over the lock screen.
        if (!isFinishing && !unlocking) finish()
    }

    override fun onDestroy() {
        if (!handedOver) unregisterReceiver(screenOff)
        super.onDestroy()
    }

    // --- Host ---

    override fun launched() = finishQuietly()

    override fun guarded(action: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) return action()
        unlocking = true
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                unlocking = false
                action()
            }

            override fun onDismissCancelled() {
                unlocking = false
            }

            override fun onDismissError() {
                unlocking = false
            }
        })
    }

    @Suppress("DEPRECATION")
    private fun finishQuietly() {
        finish()
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }
}

/**
 * Search opened over the lock screen. Opening anything asks to unlock first, and on HyperOS the
 * unlock prompt stops the activity that asked: finished then, as `noHistory` does, it would cancel
 * the unlock. So this one finishes itself, and not while unlocking.
 */
class LockedSearchActivity : SearchActivity() {
    companion object {
        // Let go of in onStop, or at the latest in onDestroy.
        @SuppressLint("StaticFieldLeak")
        private var showing: LockedSearchActivity? = null

        /** Locked, or unlocked with this one still up: opening Search again then keeps what's typed. */
        internal fun wanted(context: Context) = showing?.isFinishing == false ||
            context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
    }

    override fun onStart() {
        super.onStart()
        showing = this
    }

    override fun onStop() {
        if (showing === this) showing = null
        super.onStop()
    }

    override fun onDestroy() {
        if (showing === this) showing = null
        super.onDestroy()
    }
}
