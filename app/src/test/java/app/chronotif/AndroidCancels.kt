// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowNotificationListenerService

/**
 * Cancels as Android does: several at once, which Robolectric ignores, and with a group's summary the
 * rest of its group. [asked] is what Chronotif asked for, by notification id.
 */
@Implements(NotificationListenerService::class)
class AndroidCancels : ShadowNotificationListenerService() {
    @RealObject private lateinit var service: NotificationListenerService
    val asked = ArrayList<Int>()

    /** An app posts [sbn], in place of what it had under that id. */
    fun post(sbn: StatusBarNotification) {
        super.cancelNotification(sbn.key)
        addActiveNotification(sbn)
    }

    @Implementation
    protected fun cancelNotifications(keys: Array<String>) = keys.forEach(::cancelNotification)

    @Implementation
    public override fun cancelNotification(key: String) {
        val sbn = service.activeNotifications.firstOrNull { it.key == key } ?: return
        asked += sbn.id
        super.cancelNotification(key)
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0) return
        service.activeNotifications.filter { it.groupKey == sbn.groupKey }.forEach { super.cancelNotification(it.key) }
    }
}
