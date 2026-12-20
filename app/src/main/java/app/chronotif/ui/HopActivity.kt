// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.os.UserHandle
import android.util.Log

/**
 * The Launch hop (ADR 0082): a blank, see-through page of Chronotif's that opens for a moment
 * and opens another app from there. Chronotif is then the app in use when it asks, which stock
 * Android allows. The expectation, unproven on the phone that showed the bug, is that phones with
 * their own rules for apps opening others from the background allow it too.
 * It tells [HandleActions][app.chronotif.HandleActions] what came of it.
 */
class HopActivity : Activity() {
    companion object {
        private const val EXTRA_COMPONENT = "component"
        private const val EXTRA_USER = "user"
        private const val EXTRA_HOME = "home"
        private const val EXTRA_REPLY = "reply"
        internal const val EXTRA_SENT = "sent"

        /** The hop opened what it was asked to. */
        const val OPENED = 0

        /** The hop ran, but the app it was asked to open is gone or no longer opens as an app. */
        const val GONE = 1

        /** The hop ran, but Android refused to open the home screen or the app. */
        const val REFUSED = 2

        /**
         * How old a hop may be when it reaches onResume, in ms, before it gives up without opening
         * anything. On the emulator a hop took 8 to 61 ms at rest, and at most 323 ms while another
         * app cold-started with the CPU busy (35 runs). One older than this was held up, behind
         * the keyguard after a Lock gesture or by a restore after Chronotif's process died, and
         * opening the app then would surprise the user.
         */
        const val MAX_AGE = 2000L

        /** Opens an app as its launcher entry would; tests replace it to see what was asked. */
        internal var startApp: (Context, ComponentName, UserHandle) -> Unit = { context, component, user ->
            context.getSystemService(LauncherApps::class.java).startMainActivity(component, user, null, null)
        }

        /**
         * Starts the hop to open the home screen, or [component] as [user]'s launcher would.
         * [reply] hears [OPENED], [GONE] or [REFUSED]. It hears nothing if Android didn't start
         * the hop, or started it more than [MAX_AGE] after this call.
         */
        fun open(context: Context, component: ComponentName?, user: UserHandle?, reply: (Int) -> Unit) {
            val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) = reply(resultCode)
            }
            context.startActivity(intent(context, component, user, receiver, SystemClock.elapsedRealtime()))
        }

        internal fun intent(context: Context, component: ComponentName?, user: UserHandle?, reply: ResultReceiver?, sent: Long): Intent =
            Intent(context, HopActivity::class.java)
                .putExtra(EXTRA_HOME, component == null)
                .putExtra(EXTRA_COMPONENT, component)
                .putExtra(EXTRA_USER, user)
                .putExtra(EXTRA_REPLY, reply)
                .putExtra(EXTRA_SENT, sent)
                // MULTIPLE_TASK gives each hop a task of its own: a second gesture while one
                // hop is still up must not land in it and be lost.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }

    /** A hop restored from saved state was held up by definition, so it opens nothing. */
    private var restored = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restored = savedInstanceState != null
    }

    // The start waits for onResume: from then on Android counts this page as visible, which is
    // what its background-start rules ask of the app that opens another.
    @Suppress("DEPRECATION")
    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        // A missing time counts as too old; a negative age means the phone restarted since.
        val age = SystemClock.elapsedRealtime() - intent.getLongExtra(EXTRA_SENT, Long.MIN_VALUE / 2)
        if (restored || age !in 0..MAX_AGE) {
            Log.i("Chronotif", "Launch hop $age ms old; opening nothing")
        } else {
            intent.getParcelableExtra<ResultReceiver>(EXTRA_REPLY)?.send(launch(), null)
        }
        finishAndRemoveTask()
        overridePendingTransition(0, 0)
    }

    @Suppress("DEPRECATION")
    private fun launch(): Int {
        if (intent.getBooleanExtra(EXTRA_HOME, false)) {
            return try {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                OPENED
            } catch (_: RuntimeException) {
                REFUSED
            }
        }
        val component = intent.getParcelableExtra<ComponentName>(EXTRA_COMPONENT) ?: return REFUSED
        val user = intent.getParcelableExtra<UserHandle>(EXTRA_USER) ?: return REFUSED
        // LauncherApps answers an activity that's gone, or no longer a launcher entry, with a
        // SecurityException, which the handle has always read as the app being gone. Not found
        // reads the same; anything else is a refusal.
        return try {
            startApp(this, component, user)
            OPENED
        } catch (_: SecurityException) {
            GONE
        } catch (_: ActivityNotFoundException) {
            GONE
        } catch (_: RuntimeException) {
            REFUSED
        }
    }
}
