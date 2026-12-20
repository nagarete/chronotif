// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.accessibilityservice.AccessibilityService
import android.app.Application
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture
import android.content.Intent
import app.chronotif.ui.HopActivity
import app.chronotif.ui.SleepActivity
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

/**
 * Lock screen and Sleep share the service's lock, and differ only without it (ADR 0039, ADR 0073).
 * The Edit actions say why they did nothing (ADR 0077). Home is the service's global action, and
 * otherwise opens through the Launch hop, which says so when Android never starts it (ADR 0082).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HandleActionsTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val notes = ArrayList<CharSequence>()
    private var service: ServiceController<StatusBarSwipe>? = null

    @Before
    fun setUp() = Prefs.init(context)

    @After
    fun tearDown() {
        service?.destroy()
    }

    private fun connectService(): StatusBarSwipe {
        val controller = Robolectric.buildService(StatusBarSwipe::class.java).create()
        service = controller
        // The system calls this protected method once it has bound the service.
        StatusBarSwipe::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(controller.get())
        return controller.get()
    }

    private fun run(action: HandleAction) {
        Prefs.setHandleAction(HandleGesture.SWIPE_UP, action, null)
        HandleActions.run(context, HandleGesture.SWIPE_UP, { _, text, _ -> notes += text })
    }

    @Test
    fun lockScreenWithoutTheServiceOnlySaysItNeedsSuperpowers() {
        run(HandleAction.LOCK_SCREEN)
        assertEquals(listOf("Lock screen needs Superpowers"), notes)
        assertNull("No black page", shadowOf(context).nextStartedActivity)
    }

    @Test
    fun lockScreenWithTheServiceLocks() {
        val swipe = connectService()
        run(HandleAction.LOCK_SCREEN)
        assertEquals(listOf(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN), shadowOf(swipe).globalActionsPerformed)
        assertTrue("Nothing to say", notes.isEmpty())
        assertNull(shadowOf(context).nextStartedActivity)
    }

    @Test
    fun sleepLocksWithTheServiceAndBlacksOutWithoutIt() {
        run(HandleAction.SLEEP)
        assertEquals(SleepActivity::class.java.name, shadowOf(context).nextStartedActivity.component?.className)
        val swipe = connectService()
        run(HandleAction.SLEEP)
        assertEquals(listOf(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN), shadowOf(swipe).globalActionsPerformed)
        assertNull(shadowOf(context).nextStartedActivity)
        assertTrue(notes.isEmpty())
    }

    @Test
    fun editActionsWithoutTheServiceSayTheyNeedSuperpowers() {
        run(HandleAction.COPY)
        assertEquals(listOf("Copy needs Superpowers"), notes)
    }

    @Test
    fun editActionsWithNoTextFieldSaySo() {
        val swipe = connectService()
        run(HandleAction.PASTE)
        assertEquals(listOf("Tap a text field first"), notes)
        assertTrue("No global action", shadowOf(swipe).globalActionsPerformed.isEmpty())
    }

    @Test
    @Config(sdk = [30])
    fun editActionsBeforeAndroid13SayTheyNeedIt() {
        connectService()
        run(HandleAction.SELECT_ALL)
        assertEquals(listOf("Select all needs Android 13 or later"), notes)
    }

    @Test
    fun homeWithTheServicePressesHome() {
        val swipe = connectService()
        run(HandleAction.HOME)
        assertEquals(listOf(AccessibilityService.GLOBAL_ACTION_HOME), shadowOf(swipe).globalActionsPerformed)
        assertNull("No activity of Chronotif's starts the launcher", shadowOf(context).nextStartedActivity)
        assertTrue(notes.isEmpty())
    }

    @Test
    fun homeWithoutTheServiceOpensTheLauncherFromTheHop() {
        run(HandleAction.HOME)
        val hop = shadowOf(context).nextStartedActivity
        assertEquals(HopActivity::class.java.name, hop.component?.className)
        val activity = Robolectric.buildActivity(HopActivity::class.java, hop).setup().get()
        val home = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_MAIN, home.action)
        assertTrue(home.hasCategory(Intent.CATEGORY_HOME))
        assertTrue("The hop leaves", activity.isFinishing)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertTrue("It opened, so nothing to say", notes.isEmpty())
    }

    @Test
    fun aHopAndroidNeverStartsSaysSo() {
        run(HandleAction.HOME)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(1400))
        assertTrue(notes.isEmpty())
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertEquals(listOf("The phone didn't let Chronotif open that"), notes)
    }

    @Test
    fun anAppNoLongerInstalledSaysSo() {
        Prefs.setHandleAction(HandleGesture.SWIPE_UP, HandleAction.APP, "com.example.gone/.Main#0")
        HandleActions.run(context, HandleGesture.SWIPE_UP, { _, text, _ -> notes += text })
        assertEquals(listOf("That app isn't installed any more"), notes)
        assertNull("No hop", shadowOf(context).nextStartedActivity)
    }
}
