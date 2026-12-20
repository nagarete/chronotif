// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.UserHandle

/**
 * The Launch hop (ADR 0082): a blank, see-through page of Chronotif's that opens for a moment
 * and opens another app from there. Chronotif is then the app in use when it asks, so Android, and
 * phones that add their own rules for apps opening others from the background, let it through.
 * It tells [HandleActions][app.chronotif.HandleActions] whether it got to open the app.
 */
class HopActivity : Activity() {
    companion object {
        private const val EXTRA_COMPONENT = "component"
        private const val EXTRA_USER = "user"
        private const val EXTRA_HOME = "home"
        private const val EXTRA_REPLY = "reply"

        /** The hop opened what it was asked to. */
        const val OPENED = 0

        /** The hop ran, but Android refused the app it was asked to open. */
        const val REFUSED = 1

        /**
         * Starts the hop to open the home screen, or [component] as [user]'s launcher would.
         * [reply] hears [OPENED] or [REFUSED]; it hears nothing if Android didn't start the hop.
         */
        fun open(context: Context, component: ComponentName?, user: UserHandle?, reply: (Int) -> Unit) {
            val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) = reply(resultCode)
            }
            context.startActivity(
                Intent(context, HopActivity::class.java)
                    .putExtra(EXTRA_HOME, component == null)
                    .putExtra(EXTRA_COMPONENT, component)
                    .putExtra(EXTRA_USER, user)
                    .putExtra(EXTRA_REPLY, receiver)
                    // MULTIPLE_TASK gives each hop a task of its own: a second gesture while one
                    // hop is still up must not land in it and be lost.
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
        }
    }

    // The start waits for onResume: from then on Android counts this page as visible, which is
    // what its background-start rules ask of the app that opens another.
    @Suppress("DEPRECATION")
    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        val opened = runCatching {
            if (intent.getBooleanExtra(EXTRA_HOME, false)) {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                val component = intent.getParcelableExtra<ComponentName>(EXTRA_COMPONENT)!!
                val user = intent.getParcelableExtra<UserHandle>(EXTRA_USER)!!
                getSystemService(LauncherApps::class.java).startMainActivity(component, user, null, null)
            }
        }.isSuccess
        intent.getParcelableExtra<ResultReceiver>(EXTRA_REPLY)?.send(if (opened) OPENED else REFUSED, null)
        finishAndRemoveTask()
        overridePendingTransition(0, 0)
    }
}
