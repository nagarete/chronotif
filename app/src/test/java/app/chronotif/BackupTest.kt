// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.Notification
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import org.xmlpull.v1.XmlPullParser

/** Android's backup carries the settings file and nothing from notifications or this phone (ADR 0030). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BackupTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun file(name: String): SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val settings get() = file(Prefs.SETTINGS_FILE)
    private val state get() = file(Prefs.STATE_FILE)

    @Before
    fun clear() {
        settings.edit().clear().commit()
        state.edit().clear().commit()
    }

    /** One value under each key that stays on the phone, as a version with a single file saved it. */
    private val onPhone: Map<String, Any> = mapOf(
        "last_check" to 5_000L, "snoozed" to setOf("9\tk"), "pins" to setOf("${Long.MAX_VALUE}\tk"), "opened" to setOf("7\tk"),
        "last_notified" to "example.chat|0=6", "clearing" to setOf("6\tk"), "running_in_new_since" to 8L,
        "exchange_rates" to "e", "exchange_rates_at" to 1L, "wider_rates" to "w", "wider_rates_at" to 2L, "live_rates" to "l", "live_rates_at" to 3L,
        "qr_tile_added" to true, "superpowers_tile_added" to true, "search_tile_added" to true, "tutorial_place" to "PANEL:2",
        "update_failed_version" to "0.1", "update_available" to "0.2", "update_offered" to "0.3", "update_daily_at" to 4L,
        "update_outcome" to "http", "update_outcome_code" to 500, "update_outcome_manual" to true,
        "first_open" to -1L, "usage_id" to "install", "usage_day" to 10L, "usage_counts" to "c=1", "usage_speeds" to "s",
        "usage_crashes" to "x", "usage_batch" to "b", "usage_exits_seen" to 11L, "usage_on_pending" to true,
        "usage_setup_since" to 12L, "usage_steps" to "t", "usage_steps_sent" to setOf("welcome"),
    )

    private fun put(to: SharedPreferences, values: Map<String, Any>) {
        val edit = to.edit()
        for ((k, v) in values) when (v) {
            is Boolean -> edit.putBoolean(k, v)
            is Int -> edit.putInt(k, v)
            is Long -> edit.putLong(k, v)
            is String -> edit.putString(k, v)
            is Set<*> -> edit.putStringSet(k, v.map { it as String }.toSet())
        }
        edit.commit()
    }

    /** An install that has started a version from before the split, with a few settings picked. */
    private fun beforeTheSplit() = put(settings, onPhone + mapOf(
        "defaults_0_2_7" to true, "defaults_0_3_3" to true, "defaults_handle_opacity" to true, "defaults_blue_button" to true, "defaults_hold_none" to true,
        "handle_opacity" to 60, "lock_mode" to Prefs.LOCK_OFF, "app_levels" to setOf("example.chat|0\u001FPRIORITY\u001F3"),
        "usage_data" to false, "support_since" to 13L,
    ))

    @Test
    fun anUpdateMovesEverythingThatStaysOnThePhoneAndLosesNothing() {
        beforeTheSplit()
        val picked = settings.all.filterKeys { it !in onPhone }
        Prefs.init(context)
        assertEquals("Nothing of the phone's is left to back up", emptySet<String>(), settings.all.keys intersect onPhone.keys)
        assertEquals("Every value moved as it was", onPhone, state.all.filterKeys { it in onPhone })
        assertEquals("The settings stay where they were", picked, settings.all)

        assertEquals(5_000L, Prefs.lastCheck)
        assertEquals(Prefs.PIN_FOREVER, Prefs.pinnedUntil("k"))
        assertEquals(7L, Prefs.openedAt("k"))
        assertEquals("install", Prefs.usageId)
        assertEquals("w", Prefs.widerRates)
        assertEquals(60, Prefs.handleOpacity)
        assertFalse(Prefs.usageData)
        Prefs.init(context)
        assertEquals("A second start changes nothing", onPhone, state.all.filterKeys { it in onPhone })
    }

    @Test
    fun aStopHalfwayThroughTheMoveNeverPutsAnOldValueBack() {
        beforeTheSplit()
        Prefs.init(context)
        // Stopped before the removal reached the disk; the last check has moved on since.
        Prefs.markChecked(9_000L)
        put(settings, mapOf("last_check" to 5_000L))
        Prefs.init(context)
        assertEquals(9_000L, Prefs.lastCheck)
        assertFalse(settings.contains("last_check"))
    }

    @Test
    fun aRestoredPhoneHasTheSettingsAndStartsFreshOtherwise() {
        beforeTheSplit()
        Prefs.init(context)
        Prefs.firstRunDone = true
        Prefs.lockMode = Prefs.LOCK_WHEN_NEW
        Prefs.fingerprintTop = 0.8f
        // What a new phone gets: the settings file alone, before the first start.
        state.edit().clear().commit()
        val restored = settings.all.toMap()

        Prefs.init(context)
        assertEquals("No default is written over what was restored", restored, settings.all)
        assertTrue("First run isn't shown again; Settings lists what's missing", Prefs.firstRunDone)
        assertEquals(Prefs.LOCK_WHEN_NEW, Prefs.lockMode)
        assertFalse("Usage data stays off", Prefs.usageData)
        assertNull("Two phones never share an install ID", Prefs.usageId)
        assertEquals(0L, Prefs.lastCheck)
        assertFalse(Prefs.searchTileAdded)
        assertNull(Prefs.updateAvailable)
    }

    @Test
    fun aFingerprintFitCountsOnlyOnTheModelItWasMadeOn() {
        // Fitted before the model was saved with it.
        settings.edit().putFloat("fingerprint_top", 0.8f).commit()
        Prefs.init(context)
        assertEquals(0.8f, Prefs.fingerprintTop)
        settings.edit().putString("fingerprint_model", "Another ${Build.MODEL}").commit()
        Prefs.init(context)
        assertEquals("Restored on another model", 0f, Prefs.fingerprintTop)
        Prefs.fingerprintTop = 0.7f
        assertEquals("Fitted again here", 0.7f, Prefs.fingerprintTop)
    }

    @Test
    fun restoredDefinitionsWaitForWifiButOnesTurnedOnHereDont() {
        val js = context.getSystemService(JobScheduler::class.java)
        @Suppress("DEPRECATION")
        fun network(): Int {
            js.cancelAll()
            Dictionary.ENGLISH.sync(context)
            repeat(300) { if (js.allPendingJobs.isEmpty()) Thread.sleep(10) }
            return js.allPendingJobs.single().networkType
        }
        Prefs.init(context)
        Prefs.definitions = true
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, network())
        Prefs.definitionsAsked = true
        assertEquals(JobInfo.NETWORK_TYPE_ANY, network())
    }

    @Test
    fun nothingANotificationDoesIsSavedWithTheSettings() {
        Prefs.init(context)
        val before = settings.all.toMap()
        val ranking = ReflectionHelpers.callConstructor(RankingMap::class.java, ClassParameter.from(Array<Ranking>::class.java, emptyArray<Ranking>()))
        val n = Notification.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Uploading").setOnlyAlertOnce(true).build()
        @Suppress("DEPRECATION")
        fun posted(time: Long) = StatusBarNotification("example.files", "example.files", 1, null, 1000, 0, 0, n, Process.myUserHandle(), time)
        NotifStore.connect(emptyArray(), ranking)
        // The second is a silent refresh of the first.
        NotifStore.post(posted(1_000L), ranking)
        NotifStore.post(posted(2_000L), ranking)
        val key = posted(1_000L).key
        Prefs.markChecked(2_000L)
        Prefs.pin(key, Prefs.PIN_FOREVER)
        Prefs.markOpened(key)
        Prefs.snoozed(key, 3_000L)
        Prefs.flushNotified()
        NotifStore.disconnect()
        assertEquals(before, settings.all)
        assertTrue(state.contains("last_check") && state.contains("last_notified") && state.contains("pins"))
    }

    @Test
    fun androidBacksUpTheSettingsFileAlone() {
        val info = context.applicationInfo
        assertNotEquals(0, info.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        for ((rules, sections) in mapOf(R.xml.backup_rules to 1, R.xml.data_extraction_rules to 2)) {
            val named = ArrayList<String>()
            context.resources.getXml(rules).use { x ->
                while (x.next() != XmlPullParser.END_DOCUMENT) {
                    if (x.eventType != XmlPullParser.START_TAG || x.attributeCount == 0) continue
                    named += "${x.name} ${x.getAttributeValue(null, "domain")} ${x.getAttributeValue(null, "path")}"
                }
            }
            assertEquals(List(sections) { "include sharedpref ${Prefs.SETTINGS_FILE}.xml" }, named)
        }
    }
}
