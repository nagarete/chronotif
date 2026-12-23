// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import app.chronotif.core.Kind
import app.chronotif.ui.LockActivity
import app.chronotif.ui.Panel

/**
 * Bound by the system while notification access is granted and Chronotif is on; purely event-driven
 * (no polling, timers, wakelocks or foreground service). Off asks Android to unbind it, which keeps
 * the access (ADR 0075).
 */
class ListenerService : NotificationListenerService() {

    companion object {
        var instance: ListenerService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            val me = ComponentName(context, ListenerService::class.java)
            return flat?.split(':')?.any { ComponentName.unflattenFromString(it) == me } == true
        }

        /** Connects or disconnects the listener after *Chronotif is on* changed. */
        fun follow(context: Context) {
            if (!Prefs.enabled) {
                instance?.disconnect()
            } else if (isEnabled(context)) {
                val me = ComponentName(context, ListenerService::class.java)
                runCatching {
                    // Where HyperOS blocked the connection, after an install or a restart, Android
                    // still counts the listener as bound and ignores a rebind. An unbind clears that.
                    if (instance == null && Build.VERSION.SDK_INT >= 34) requestUnbind(me)
                    requestRebind(me)
                }.onFailure { Log.w("ListenerService", "Couldn't ask to reconnect", it) }
            }
        }
    }

    private var handle: EdgeHandle? = null
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> if (LockPolicy.shouldShow(context)) showLockView()
                Intent.ACTION_SCREEN_OFF -> {
                    LockSession.reset()
                    UsageData.flush()
                    Prefs.flushNotified()
                }
                Intent.ACTION_USER_PRESENT -> LockSession.unlocked()
            }
        }
    }

    override fun onListenerConnected() {
        // Android forgets the unbind on a restart or an update, and connects again.
        if (!Prefs.enabled) {
            disconnect()
            return
        }
        instance = this
        // Notification access may just have been granted (ADR 0082).
        UsageData.setupChecked(connected = true)
        val active = try {
            activeNotifications
        } catch (_: SecurityException) {
            null
        }
        NotifStore.connect(active, currentRanking)
        // The first panel after an update or restart would otherwise read every app's icon and name.
        Apps.warm(this, NotifStore.visible())
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            // Exported so USER_PRESENT is delivered; all three are protected system
            // broadcasts, so no other app can send them to us.
            registerReceiver(screenReceiver, filter, if (Build.VERSION.SDK_INT >= 33) RECEIVER_EXPORTED else 0)
            receiverRegistered = true
        }
        refreshHandle()
    }

    /** Reloads every active notification, e.g. after demo mode stops dropping them. */
    fun resync() {
        val active = try {
            activeNotifications
        } catch (_: SecurityException) {
            null
        }
        NotifStore.connect(active, currentRanking)
        Apps.warm(this, NotifStore.visible())
    }

    override fun onListenerDisconnected() {
        teardown()
        NotifStore.disconnect()
        if (!Prefs.enabled) return
        // Ask to be rebound; some ROMs drop listeners after the process is killed.
        requestRebind(ComponentName(this, ListenerService::class.java))
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    /** Lets go of everything at once, then asks Android to unbind; its callbacks come later. */
    private fun disconnect() {
        teardown()
        NotifStore.disconnect()
        runCatching {
            // Android reconnects a listener 10 seconds after its process died, even one unbound
            // meanwhile, and then ignores another unbind, since it already counts it as unbound.
            // Asking for a rebind first clears that; a listener already bound isn't bound again.
            requestRebind(ComponentName(this, ListenerService::class.java))
            requestUnbind()
        }.onFailure { Log.w("ListenerService", "Couldn't ask to disconnect", it) }
    }

    private fun teardown() {
        Prefs.flushNotified()
        if (instance === this) instance = null
        if (receiverRegistered) {
            unregisterReceiver(screenReceiver)
            receiverRegistered = false
        }
        handle?.hide()
        handle = null
    }

    // Callbacks already on their way when Chronotif was turned off still arrive, so each checks.
    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (instance !== this) return
        // Read first: the store takes the new one in its place.
        val opened = NotifStore.get(sbn.key)?.let { callOpened(it, sbn, rankingMap) } == true
        NotifStore.post(sbn, rankingMap)
        if (opened) Panel.appOpened()
        // Only what arrived: the rest were warmed as they came, or on connecting.
        NotifStore.get(sbn.key)?.let { Apps.warm(this, listOf(it)) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (instance !== this) return
        NotifStore.remove(sbn.key, rankingMap)
        // Tapped outside Chronotif, which with the Panel open means in its heads-up banner.
        if (reason == REASON_CLICK && opensActivity(sbn.notification)) Panel.appOpened()
    }

    /** Whether tapping [n] brings up an activity, by the intent the system shade sends. */
    private fun opensActivity(n: Notification): Boolean {
        val tap = n.contentIntent ?: n.fullScreenIntent ?: return false
        return Build.VERSION.SDK_INT < 31 || tap.isActivity
    }

    /**
     * Whether [next] says the call in [last] was opened or answered (ADR 0092). A call stays when
     * its banner is tapped, so there's no click to hear. Instead the phone app moves it off the
     * channel that pops up once its call screen shows, or marks it as an ongoing call.
     */
    private fun callOpened(last: Entry, next: StatusBarNotification, map: RankingMap): Boolean {
        if (last.kind != Kind.CALL || Content.kind(next) != Kind.CALL) return false
        val importance = Ranking().also { map.getRanking(next.key, it) }.importance
        val quieted = last.ranking.importance >= NotificationManager.IMPORTANCE_HIGH &&
            importance < NotificationManager.IMPORTANCE_HIGH
        return quieted || (!ongoingCall(last.n) && ongoingCall(next.notification))
    }

    private fun ongoingCall(n: Notification) = Build.VERSION.SDK_INT >= 31 &&
        n.extras.getInt(Notification.EXTRA_CALL_TYPE) == Notification.CallStyle.CALL_TYPE_ONGOING

    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        if (instance !== this) return
        NotifStore.rank(rankingMap)
    }

    /** Applies the current edge-handle settings. Called again from setup when they change and when it resumes, since overlay access can be granted after the listener connects. */
    fun refreshHandle() {
        val want = Prefs.enabled && Prefs.handleEnabled && Settings.canDrawOverlays(this)
        if (want) {
            (handle ?: EdgeHandle(this).also { handle = it }).show()
        } else {
            handle?.hide()
            handle = null
        }
    }

    private fun showLockView() {
        // Allowed from the background because the user granted "display over other apps".
        try {
            startActivity(
                Intent(this, LockActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        } catch (e: RuntimeException) {
            Log.w("ListenerService", "Couldn't show the lock-screen view", e)
        }
    }
}
