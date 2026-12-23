// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.chronotif.core.Kind
import kotlin.math.abs

/**
 * Tells from the notifications alone that a ringing call was opened or answered, and then runs
 * [opened] (ADR 0092). A call stays when its banner is tapped, so there's no click to hear.
 */
class CallWatch(context: Context, private val opened: () -> Unit) {
    private companion object {
        /** A ringing call going and its answered call coming this close together are one call. */
        const val WINDOW_MS = 1000L
        /** When to look again for the phone being in a call: an app may set that just after it posts. */
        val LOOK_AGAIN_MS = longArrayOf(250L, WINDOW_MS)
    }

    private class Seen(val e: Entry, val duringCall: Boolean = false) {
        val at = SystemClock.uptimeMillis()
    }

    private val audio = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    /** The ringing calls that came while the phone was already in a call, by key. */
    private val duringCall = HashSet<String>()
    /** The last ringing call to go away. */
    private var gone: Seen? = null
    /** The last notification to arrive that may be an answered call. */
    private var arrived: Seen? = null

    /** [next] arrived, in place of [last] when the app updated one it had. */
    fun posted(last: Entry?, next: Entry) {
        if (ringing(next) && (last == null || !ringing(last))) {
            if (inCall()) duringCall += next.key else duringCall -= next.key
            // Taken down and put up again while it rings, which Telegram does.
            if (gone?.e?.key == next.key) gone = null
        } else if (last != null) {
            if (openedInPlace(last, next)) opened()
        } else if (next.kind == Kind.CALL || (next.kind == Kind.RUNNING && foreground(next.n))) {
            arrived = Seen(next)
            match()
        }
    }

    fun removed(e: Entry) {
        if (arrived?.e?.key == e.key) arrived = null
        val wasDuringCall = duringCall.remove(e.key)
        if (!ringing(e)) return
        gone = Seen(e, wasDuringCall)
        match()
    }

    fun stop() {
        gone = null
        arrived = null
        duringCall.clear()
        main.removeCallbacksAndMessages(null)
    }

    /**
     * Google's Phone app moves a call off the channel that pops up once its call screen shows.
     * Other apps may only mark it as an ongoing call when it's answered.
     */
    private fun openedInPlace(last: Entry, next: Entry): Boolean {
        if (last.kind != Kind.CALL || next.kind != Kind.CALL) return false
        val quieted = last.ranking.importance >= NotificationManager.IMPORTANCE_HIGH &&
            next.ranking.importance < NotificationManager.IMPORTANCE_HIGH
        return quieted || (callType(last.n) != ONGOING && callType(next.n) == ONGOING)
    }

    /**
     * Telegram shows the answered call as a second notification, in either order with the ringing
     * one going. That one isn't marked as a call, only as a foreground service's, and an app may
     * post such a one to decline a call too, so then the phone also has to be in a call. If it
     * already was when this one rang, that says nothing about this one.
     *
     * Both stay remembered while it looks again, because Telegram takes the second one down and
     * puts it up again as it answers. One that goes for good leaves nothing to look at.
     */
    private fun match() {
        val ring = gone ?: return
        val call = arrived ?: return
        if (ring.e.appId != call.e.appId || abs(ring.at - call.at) > WINDOW_MS) return
        val marked = callType(call.e.n) == ONGOING
        if (!marked && ring.duringCall) return
        main.removeCallbacksAndMessages(null)
        if (marked || inCall()) {
            gone = null
            arrived = null
            opened()
            return
        }
        for (ms in LOOK_AGAIN_MS) main.postDelayed({ if (inCall()) match() }, ms)
    }

    private fun inCall() = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION

    /** Before Android 12 calls have no type; one that rings asks for the full screen. */
    private fun ringing(e: Entry) = e.kind == Kind.CALL && when (callType(e.n)) {
        INCOMING -> true
        UNKNOWN -> e.n.fullScreenIntent != null
        else -> false
    }

    private fun foreground(n: Notification) = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0

    private fun callType(n: Notification) =
        if (Build.VERSION.SDK_INT >= 31) n.extras.getInt(Notification.EXTRA_CALL_TYPE) else UNKNOWN
}

// Notification.CallStyle's own constants, which are only there from Android 12.
private const val UNKNOWN = 0
private const val INCOMING = 1
private const val ONGOING = 2
