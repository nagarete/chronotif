// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

/**
 * Performs notification interactions on behalf of the user. Opening, clearing and snoozing skip a
 * made-up notification ([Entry.isSample]); [CardSource.Real] guards its buttons and replies.
 */
object Act {

    /** What a tap sends, as in the system shade: a call or an alarm may have only its full-screen page. */
    fun tapIntent(n: Notification): PendingIntent? = n.contentIntent ?: n.fullScreenIntent

    /** Opens the notification. Returns true if there was something to open. */
    fun open(context: Context, e: Entry): Boolean {
        if (e.isSample) return false
        val pi = tapIntent(e.n) ?: return false
        val sent = send(context, pi)
        if (sent && e.n.flags and Notification.FLAG_AUTO_CANCEL != 0) dismiss(e)
        return sent
    }

    fun dismiss(e: Entry) {
        if (cancels(e, setOf(e.key))) ListenerService.instance?.cancelNotification(e.key)
    }

    fun dismissAll(entries: List<Entry>) {
        val going = entries.mapTo(HashSet()) { it.key }
        val keys = entries.filter { cancels(it, going) }.map { it.key }
        if (keys.isNotEmpty()) ListenerService.instance?.cancelNotifications(keys.toTypedArray())
    }

    /** Whether [e] may be cancelled along with the rest of [going]. */
    private fun cancels(e: Entry, going: Set<String>) =
        e.clearable && !e.isSample && !NotifStore.takesOthers(e, going)

    /** Hides [e] until [until], when Android posts it again and it counts as New (ADR 0010). */
    fun snooze(e: Entry, until: Long) {
        val service = ListenerService.instance ?: return
        if (!e.clearable || e.isSample) return
        Prefs.snoozed(e.key, until)
        service.snoozeNotification(e.key, (until - System.currentTimeMillis()).coerceAtLeast(60_000L))
    }

    /** What running a button did. */
    enum class Sent {
        /** Nothing: no intent, or the app had cancelled it. */
        FAILED,
        /** Delivered to the app, which does its work in the background. */
        SENT,
        /** Delivered, and expected to bring up an activity (the panel should close). */
        OPENS,
    }

    fun action(context: Context, a: Notification.Action): Sent {
        val pi = a.actionIntent ?: return Sent.FAILED
        if (!send(context, pi)) return Sent.FAILED
        return if (launchesActivity(pi)) Sent.OPENS else Sent.SENT
    }

    fun reply(context: Context, a: Notification.Action, text: CharSequence): Boolean {
        val inputs = a.remoteInputs ?: return false
        val pi = a.actionIntent ?: return false
        val results = Bundle()
        for (input in inputs) if (input.allowFreeFormInput) results.putCharSequence(input.resultKey, text)
        val fill = Intent()
        RemoteInput.addResultsToIntent(inputs, fill, results)
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return send(context, pi, fill)
    }

    /**
     * Whether [a] has to wait for an unlock on the lock screen: when the app asks for that, or
     * when it brings up an activity, which Android can't show over the keyguard. A reply or a
     * button that works in the background runs right away (ADR 0013).
     */
    fun needsUnlock(a: Notification.Action): Boolean {
        if (Build.VERSION.SDK_INT < 31) return replyInput(a) == null
        if (a.isAuthenticationRequired) return true
        val pi = a.actionIntent ?: return false
        return replyInput(a) == null && pi.isActivity
    }

    fun replyInput(a: Notification.Action): RemoteInput? =
        a.remoteInputs?.firstOrNull { it.allowFreeFormInput }

    /** Whether sending [pi] brings up an activity; taken as yes before Android 12, which can't say. */
    fun launchesActivity(pi: PendingIntent) =
        if (Build.VERSION.SDK_INT >= 31) pi.isActivity else true

    /** We send while visible to the user, so lend the target our right to start activities. */
    @Suppress("DEPRECATION")
    private fun send(context: Context, pi: PendingIntent, fill: Intent? = null): Boolean {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 34) {
            options.setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
            )
        }
        return try {
            pi.send(context, 0, fill, null, null, null, options.toBundle())
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        }
    }
}
