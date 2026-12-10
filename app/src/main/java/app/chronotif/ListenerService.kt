// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Bound by the system while notification access is granted; purely event-driven (no polling, timers, wakelocks or foreground service).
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
    }

    private var handle: EdgeHandle? = null
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> LockWake.screenOn(this@ListenerService)
                Intent.ACTION_SCREEN_OFF -> {
                    LockWake.screenOff()
                    LockSession.reset()
                    UsageData.flush()
                    Prefs.flushNotified()
                }
                Intent.ACTION_USER_PRESENT -> LockWake.unlocked(this@ListenerService)
            }
        }
    }

    override fun onListenerConnected() {
        instance = this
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
        // Ask to be rebound; some ROMs drop listeners after the process is killed.
        requestRebind(ComponentName(this, ListenerService::class.java))
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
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

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        NotifStore.post(sbn, rankingMap)
        // Only what arrived: the rest were warmed as they came, or on connecting.
        NotifStore.get(sbn.key)?.let { Apps.warm(this, listOf(it)) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap) {
        NotifStore.remove(sbn.key, rankingMap)
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        NotifStore.rank(rankingMap)
    }

    /** Applies the current edge-handle settings. Called again from setup when they change. */
    fun refreshHandle() {
        val want = Prefs.enabled && Prefs.handleEnabled && Settings.canDrawOverlays(this)
        if (want) {
            (handle ?: EdgeHandle(this).also { handle = it }).show()
        } else {
            handle?.hide()
            handle = null
        }
    }

    /** The lock-screen view stays up over the unlocked phone, or has gone (ADR 0047). */
    fun lockViewOverUnlocked(up: Boolean) {
        handle?.underLockView = up
    }
}
