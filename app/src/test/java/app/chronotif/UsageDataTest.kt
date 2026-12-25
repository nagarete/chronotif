// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import app.chronotif.core.Usage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import java.time.LocalDate
import java.util.concurrent.Executor

/** Usage data keeps a batch until PostHog has it, and counts in memory until they're written (ADR 0016). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UsageDataTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val saved get() = context.getSharedPreferences(Prefs.STATE_FILE, Context.MODE_PRIVATE)
    private val sent = ArrayList<String>()
    private var answer = 200

    @Before
    fun setUp() {
        saved.edit().clear().commit()
        Prefs.init(context)
        UsageData.key = "test"
        UsageData.worker = Executor { it.run() }
        UsageData.transport = { sent += it; answer }
        UsageData.failedAt = 0L
        // A new install sends "usage_data_on" at once.
        UsageData.init(context)
        assertEquals(1, sent.size)
        assertTrue(sent[0].contains("\"usage_data_on\""))
        assertNull(Prefs.usageBatch)
    }

    @After
    fun tearDown() {
        UsageData.key = BuildConfig.USAGE_DATA_KEY
    }

    private fun dayEnds() {
        saved.edit().putLong("usage_day", LocalDate.now().toEpochDay() - 1).commit()
    }

    private fun count(n: Int) = repeat(n) { UsageData.count(Usage.Count.PANEL_OPENED) }

    /** An hour on, when a failed send may be tried again. */
    private fun later() {
        UsageData.failedAt = 0L
    }

    @Test
    fun aRetrySendsTheSameBatchAndCountsMadeSinceWaitForTheNext() {
        count(3)
        dayEnds()
        answer = 503
        UsageData.sendIfDue()
        assertEquals(2, sent.size)
        assertTrue(sent[1].contains("\"n_panel_opened\":3"))

        count(2)
        later()
        answer = 200
        UsageData.sendIfDue()
        assertEquals(3, sent.size)
        // The same body, so the same event IDs: a batch whose answer was lost is recorded once.
        assertEquals(sent[1], sent[2])
        assertNull(Prefs.usageBatch)

        UsageData.flush()
        assertEquals("panel_opened=2", Prefs.usageCounts)
        assertEquals(LocalDate.now().toEpochDay(), Prefs.usageDay)
    }

    @Test
    fun aBatchIsKeptOnDiskBeforeItIsSent() {
        count(1)
        dayEnds()
        UsageData.transport = { body ->
            assertEquals(body, saved.getString("usage_batch", null))
            // What went into the batch is no longer waiting.
            assertEquals("", saved.getString("usage_counts", null))
            sent += body
            200
        }
        UsageData.sendIfDue()
        assertEquals(2, sent.size)
        assertNull(Prefs.usageBatch)
    }

    @Test
    fun countsWaitInMemoryUntilWritten() {
        count(2)
        assertEquals(emptyMap<String, Int>(), Usage.decodeCounts(Prefs.usageCounts))
        UsageData.flush()
        assertEquals("panel_opened=2", Prefs.usageCounts)
    }

    @Test
    fun aBatchPostHogRefusesIsDropped() {
        dayEnds()
        answer = 400
        UsageData.sendIfDue()
        assertEquals(2, sent.size)
        assertNull(Prefs.usageBatch)
    }

    @Test
    fun turningOffForgetsAWaitingBatchAndSendsOnlyTheLastEvent() {
        count(1)
        dayEnds()
        answer = 503
        UsageData.sendIfDue()
        assertTrue(Prefs.usageBatch != null)

        answer = 200
        UsageData.set(false)
        assertEquals(3, sent.size)
        assertTrue(sent[2].contains("\"usage_data_off\""))
        assertNull(Prefs.usageBatch)
        assertNull(Prefs.usageCounts)

        later()
        UsageData.sendIfDue()
        UsageData.count(Usage.Count.PANEL_OPENED)
        UsageData.flush()
        assertEquals(3, sent.size)
        assertNull(Prefs.usageCounts)
    }

    @Test
    fun theDailyBatchSaysHowTheLastUpdateEnded() {
        saved.edit().putLong("update_daily_at", System.currentTimeMillis() - 3 * 86_400_000L).commit()
        Updater.outcome(Updater.Outcome.HTTP, 404, manual = false)
        dayEnds()
        UsageData.sendIfDue()
        assertEquals(2, sent.size)
        assertTrue(sent[1].contains("\"update_daily_days\":3"))
        assertTrue(sent[1].contains("\"update_outcome\":\"http\""))
        assertTrue(sent[1].contains("\"update_outcome_code\":404"))
        assertTrue(sent[1].contains("\"update_outcome_manual\":false"))
        assertTrue(sent[1].contains("\"perm_notifications\":"))
        assertTrue(sent[1].contains("\"perm_install\":"))
    }

    // --- Setup steps (ADR 0082) ---

    private fun steps() = sent.count { it.contains("\"setup_step\"") }

    @Test
    fun aSetupStepIsSentAtOnceAndOnlyOnce() {
        UsageData.setupStep(Usage.SetupStep.HANDLE_SHOWN)
        assertEquals(2, sent.size)
        assertTrue(sent[1].contains("\"step\":\"handle_shown\""))
        assertTrue(sent[1].contains("\"secs\":"))
        assertTrue(sent[1].contains("\"install_source\":"))
        assertTrue(sent[1].contains("\"\$device_model\":"))
        assertTrue(sent[1].contains("\"emulator\":false"))

        UsageData.setupStep(Usage.SetupStep.HANDLE_SHOWN)
        assertEquals(2, sent.size)
    }

    @Test
    fun everyEventSaysWhetherItIsAnEmulator() {
        UsageData.set(false)
        assertTrue(sent.last().contains("\"usage_data_off\""))
        assertTrue(sent.last().contains("\"emulator\":false"))
    }

    @Test
    fun eachTutorialPartAndTheFirstPanelOpenAreSteps() {
        UsageData.setupStep(Usage.SetupStep.TUTORIAL_DONE, mapOf("part" to "handle"), once = "tutorial_done_handle")
        UsageData.setupStep(Usage.SetupStep.TUTORIAL_DONE, mapOf("part" to "search"), once = "tutorial_done_search")
        UsageData.panelOpened(Usage.PanelFrom.TILE)
        UsageData.panelOpened(Usage.PanelFrom.HANDLE)
        assertEquals(3, steps())
        assertTrue(sent[1].contains("\"part\":\"handle\""))
        assertTrue(sent[2].contains("\"part\":\"search\""))
        assertTrue(sent[3].contains("\"step\":\"first_panel_open\""))
        assertTrue(sent[3].contains("\"from\":\"tile\""))
    }

    @Test
    fun aFailedStepIsSentAgainBeforeTheNext() {
        answer = 503
        UsageData.setupStep(Usage.SetupStep.HANDLE_SHOWN)
        assertEquals(2, sent.size)

        later()
        answer = 200
        UsageData.setupStep(Usage.SetupStep.FIRST_PANEL_OPEN, mapOf("from" to "tile"))
        assertEquals(4, sent.size)
        assertEquals(sent[1], sent[2])
        assertTrue(sent[3].contains("\"first_panel_open\""))
        assertFalse(sent[3].contains("\"handle_shown\""))
        assertNull(Prefs.usageBatch)
        assertEquals("", Prefs.usageSteps)
    }

    @Test
    fun permissionsGrantedAreStepsAndBothAreAllSet() {
        ShadowSettings.setCanDrawOverlays(true)
        UsageData.setupChecked()
        assertEquals(2, sent.size)
        assertTrue(sent[1].contains("\"overlay_granted\""))

        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners",
            ComponentName(context, ListenerService::class.java).flattenToString())
        UsageData.setupChecked()
        assertEquals(3, sent.size)
        assertTrue(sent[2].contains("\"listener_granted\""))
        assertTrue(sent[2].contains("\"all_set\""))
        assertFalse(sent[2].contains("\"overlay_granted\""))
        ShadowSettings.setCanDrawOverlays(false)
    }

    @Test
    fun aListenerThatJustConnectedCountsAsGrantedBeforeTheSettingSaysSo() {
        // Android can bind the listener before enabled_notification_listeners lists it.
        UsageData.setupChecked(connected = true)
        assertEquals(2, sent.size)
        assertTrue(sent[1].contains("\"listener_granted\""))
    }

    @Test
    fun backFromNotificationAccessWithoutItIsRestrictedBlocked() {
        UsageData.listenerPageClosed()
        assertEquals(2, sent.size)
        assertTrue(sent[1].contains("\"restricted_blocked\""))
        assertTrue(sent[1].contains("\"install_source\":"))
    }

    @Test
    fun turningUsageDataOffAndOnSendsNoSetupSteps() {
        UsageData.set(false)
        UsageData.set(true)
        val before = sent.size
        UsageData.setupStep(Usage.SetupStep.HANDLE_SHOWN)
        assertEquals(before, sent.size)
        assertEquals(0L, Prefs.usageSetupSince)
    }

    @Test
    fun anUpdateFromBeforeSetupStepsSendsNone() {
        // A first start of this version that wasn't a fresh install.
        saved.edit().clear().putLong("first_open", -1L).commit()
        sent.clear()
        UsageData.init(context)
        assertTrue(sent.single().contains("\"usage_data_on\""))
        UsageData.setupStep(Usage.SetupStep.HANDLE_SHOWN)
        assertEquals(1, sent.size)
    }

    @Test
    fun turningOffForgetsWaitingSteps() {
        answer = 503
        UsageData.setupStep(Usage.SetupStep.HANDLE_SHOWN)
        UsageData.set(false)
        assertNull(Prefs.usageSteps)
        assertTrue(Prefs.usageStepsSent.isEmpty())
        assertEquals(0L, Prefs.usageSetupSince)
    }

    @Test
    fun aStepReachedBeforeTheInstallIsMadeIsStillSent() {
        saved.edit().clear().commit()
        sent.clear()
        val waiting = ArrayList<Runnable>()
        UsageData.worker = Executor { waiting += it }
        UsageData.init(context)
        UsageData.setupStep(Usage.SetupStep.WELCOME)
        waiting.toList().forEach { it.run() }
        assertTrue(sent.any { "\"welcome\"" in it })
    }

    @Test
    fun offOnAndOffAgainBehindASlowSendLeavesNoInstallId() {
        val waiting = ArrayList<Runnable>()
        UsageData.worker = Executor { waiting += it }
        UsageData.set(false)
        UsageData.set(true)
        UsageData.set(false)
        waiting.toList().forEach { it.run() }
        assertNull(Prefs.usageId)
    }
}
