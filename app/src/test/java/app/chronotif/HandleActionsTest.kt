// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowCameraManager
import org.robolectric.util.ReflectionHelpers

/**
 * Lock screen and Sleep share the service's lock, and differ only without it (ADR 0039, ADR 0073).
 * The Edit actions say why they did nothing (ADR 0077). Home is the service's global action, and
 * otherwise opens through the Launch hop, which says so when Android never starts it (ADR 0085).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HandleActionsTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private val notes = ArrayList<CharSequence>()
    private var service: ServiceController<StatusBarSwipe>? = null

    @Before
    fun setUp() = Prefs.init(context)

    private val defaultStartApp = HopActivity.startApp

    @After
    fun tearDown() {
        service?.destroy()
        HopActivity.startApp = defaultStartApp
        HandleActions.handleHidden()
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

    /** Holds the callback for the test to answer, as Android's camera service would. */
    @Implements(CameraManager::class)
    class HeldTorch : ShadowCameraManager() {
        @Implementation
        override fun registerTorchCallback(callback: CameraManager.TorchCallback, handler: Handler?) {
            answer = callback
        }

        @Implementation
        override fun setTorchMode(id: String, on: Boolean) {
            set += on
        }

        companion object {
            var answer: CameraManager.TorchCallback? = null
            val set = ArrayList<Boolean>()
        }
    }

    /** Runs the first Flashlight gesture of the process, up to where it waits to hear the torch's state. */
    private fun firstFlashlight(): CameraManager.TorchCallback {
        for (f in listOf("listening", "flipWhenKnown", "torchOn")) ReflectionHelpers.setStaticField(HandleActions::class.java, f, false)
        ReflectionHelpers.setStaticField(HandleActions::class.java, "torchId", null)
        HeldTorch.answer = null
        HeldTorch.set.clear()
        val camera = ShadowCameraCharacteristics.newCameraCharacteristics()
        shadowOf(camera).set(CameraCharacteristics.FLASH_INFO_AVAILABLE, true)
        shadowOf(camera).set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK)
        shadowOf(context.getSystemService(CameraManager::class.java)).addCamera("0", camera)
        run(HandleAction.FLASHLIGHT)
        repeat(300) {
            idle(0)
            HeldTorch.answer?.let { return it }
            Thread.sleep(10)
        }
        error("The torch was never asked about")
    }

    @Test
    @Config(shadows = [HeldTorch::class])
    fun theFirstFlashlightGestureWhileTheCameraIsBusySaysSoAndNeverTurnsItOnLater() {
        val torch = firstFlashlight()
        torch.onTorchModeUnavailable("0")
        assertEquals(listOf("The camera is using the flashlight"), notes)
        torch.onTorchModeChanged("0", false)
        assertTrue("Not when the other app lets go of the camera", HeldTorch.set.isEmpty())
        run(HandleAction.FLASHLIGHT)
        assertEquals("The next gesture works", listOf(true), HeldTorch.set)
    }

    @Test
    @Config(shadows = [HeldTorch::class])
    fun aFlashlightGestureStillWaitingEndsWhenTheHandleGoes() {
        val torch = firstFlashlight()
        HandleActions.handleHidden()
        torch.onTorchModeChanged("0", false)
        assertTrue(HeldTorch.set.isEmpty())
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Runs the hop Android would start for [intent], as it would on resume. */
    private fun runHop(intent: Intent) = Robolectric.buildActivity(HopActivity::class.java, intent).setup().get()

    private val clock = ComponentName("test.clock", "test.clock.Main")

    /** Sets Swipe up to a Clock app that LauncherApps lists, and runs it. */
    private fun runClock() {
        val user = Process.myUserHandle()
        val info = android.content.pm.ActivityInfo().apply {
            packageName = clock.packageName
            name = clock.className
            nonLocalizedLabel = "Clock"
            applicationInfo = android.content.pm.ApplicationInfo().also { it.packageName = clock.packageName }
        }
        val internal = org.robolectric.util.ReflectionHelpers.callConstructor(
            Class.forName("android.content.pm.LauncherActivityInfoInternal"),
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(android.content.pm.ActivityInfo::class.java, info),
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Class.forName("android.content.pm.IncrementalStatesInfo"), null),
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(UserHandle::class.java, user),
        )
        val launcherInfo = org.robolectric.util.ReflectionHelpers.callConstructor(
            android.content.pm.LauncherActivityInfo::class.java,
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Context::class.java, context),
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Class.forName("android.content.pm.LauncherActivityInfoInternal"), internal),
        )
        shadowOf(context.getSystemService(android.content.pm.LauncherApps::class.java)).addActivity(user, launcherInfo)
        val serial = context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(user)
        Prefs.setHandleAction(HandleGesture.SWIPE_UP, HandleAction.APP, "${clock.flattenToString()}#$serial")
        HandleActions.run(context, HandleGesture.SWIPE_UP, { _, text, _ -> notes += text })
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
        idle(3000)
        assertTrue("It opened, so nothing to say", notes.isEmpty())
    }

    @Test
    fun aHopAndroidNeverStartsSaysSo() {
        run(HandleAction.HOME)
        idle(HopActivity.MAX_AGE + 400)
        assertTrue(notes.isEmpty())
        idle(200)
        assertEquals(listOf("The phone didn't let Chronotif open that"), notes)
        idle(5000)
        assertEquals("Said once", 1, notes.size)
    }

    @Test
    fun anAppOpensFromTheHopWithItsComponentAndUser() {
        val asked = ArrayList<Pair<ComponentName, UserHandle>>()
        HopActivity.startApp = { _, component, user -> asked += component to user }
        runClock()
        val hop = shadowOf(context).nextStartedActivity
        assertEquals(HopActivity::class.java.name, hop.component?.className)
        assertTrue("Asked nothing before the hop runs", asked.isEmpty())
        assertTrue(runHop(hop).isFinishing)
        assertEquals(listOf(clock to Process.myUserHandle()), asked)
        idle(5000)
        assertTrue("It opened, so nothing to say", notes.isEmpty())
    }

    @Test
    fun anAppAndroidRefusesAsGoneSaysSo() {
        HopActivity.startApp = { _, _, _ -> throw SecurityException("not a launcher activity") }
        runClock()
        runHop(shadowOf(context).nextStartedActivity)
        idle(0)
        assertEquals(listOf("That app isn't installed any more"), notes)
        idle(5000)
        assertEquals("No second note from the timer", 1, notes.size)
    }

    @Test
    fun aHopHeldUpPastItsAgeOpensNothing() {
        val asked = ArrayList<ComponentName>()
        HopActivity.startApp = { _, component, _ -> asked += component }
        val late = HopActivity.intent(context, clock, Process.myUserHandle(), null, SystemClock.elapsedRealtime() - HopActivity.MAX_AGE - 1)
        assertTrue(runHop(late).isFinishing)
        val home = HopActivity.intent(context, null, null, null, SystemClock.elapsedRealtime() - HopActivity.MAX_AGE - 1)
        val hop = runHop(home)
        assertTrue(asked.isEmpty())
        assertNull("No launcher either", shadowOf(hop).nextStartedActivity)
        assertTrue(hop.isFinishing)
    }

    @Test
    fun aHopWithoutItsTimeOpensNothing() {
        val asked = ArrayList<ComponentName>()
        HopActivity.startApp = { _, component, _ -> asked += component }
        val intent = HopActivity.intent(context, clock, Process.myUserHandle(), null, 0).apply { removeExtra(HopActivity.EXTRA_SENT) }
        runHop(intent)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun aSecondGestureEndsTheFirstOnesWait() {
        HopActivity.startApp = { _, _, _ -> throw IllegalStateException("blocked") }
        runClock()
        val first = shadowOf(context).nextStartedActivity
        idle(HopActivity.MAX_AGE)
        runClock()
        idle(1000)
        assertTrue("The first gesture's timer is gone", notes.isEmpty())
        // The first hop answering now, refused, is too late to say anything.
        runHop(first.putExtra(HopActivity.EXTRA_SENT, SystemClock.elapsedRealtime()))
        idle(0)
        assertTrue(notes.isEmpty())
        idle(2000)
        assertEquals("Only the second gesture's silence", listOf("The phone didn't let Chronotif open that"), notes)
    }

    @Test
    fun aLateAnswerAfterTheNoteIsIgnored() {
        HopActivity.startApp = { _, _, _ -> throw IllegalStateException("blocked") }
        runClock()
        val hop = shadowOf(context).nextStartedActivity
        idle(HopActivity.MAX_AGE + 600)
        assertEquals(1, notes.size)
        // A real hop this late opens nothing and answers nothing; one made to look young still
        // finds the gesture settled.
        runHop(hop.putExtra(HopActivity.EXTRA_SENT, SystemClock.elapsedRealtime()))
        idle(0)
        assertEquals("No second note", 1, notes.size)
    }

    /** A reply that records what a hop says. */
    private fun recorder(heard: MutableList<Int>) = object : android.os.ResultReceiver(null) {
        override fun onReceiveResult(resultCode: Int, resultData: android.os.Bundle?) {
            heard += resultCode
        }
    }

    @Test
    fun aHeldUpHopSaysNothing() {
        val heard = ArrayList<Int>()
        val late = HopActivity.intent(context, clock, Process.myUserHandle(), recorder(heard), SystemClock.elapsedRealtime() - HopActivity.MAX_AGE - 1)
        runHop(late)
        idle(0)
        assertTrue(heard.isEmpty())
    }

    @Test
    fun aHopFromBeforeARestartOpensNothing() {
        val asked = ArrayList<ComponentName>()
        val heard = ArrayList<Int>()
        HopActivity.startApp = { _, component, _ -> asked += component }
        runHop(HopActivity.intent(context, clock, Process.myUserHandle(), recorder(heard), SystemClock.elapsedRealtime() + 60_000))
        idle(0)
        assertTrue(asked.isEmpty())
        assertTrue(heard.isEmpty())
    }

    @Test
    fun aRestoredHopOpensNothing() {
        val asked = ArrayList<ComponentName>()
        val heard = ArrayList<Int>()
        HopActivity.startApp = { _, component, _ -> asked += component }
        val intent = HopActivity.intent(context, clock, Process.myUserHandle(), recorder(heard), SystemClock.elapsedRealtime())
        val hop = Robolectric.buildActivity(HopActivity::class.java, intent).setup(android.os.Bundle()).get()
        idle(0)
        assertTrue(asked.isEmpty())
        assertTrue(heard.isEmpty())
        assertTrue(hop.isFinishing)
    }

    @Test
    fun aHopInTimeSaysLaunchingBeforeItAsks() {
        val heard = ArrayList<Int>()
        HopActivity.startApp = { _, _, _ -> heard += -1 }
        runHop(HopActivity.intent(context, clock, Process.myUserHandle(), recorder(heard), SystemClock.elapsedRealtime()))
        idle(0)
        assertEquals(listOf(HopActivity.LAUNCHING, -1, HopActivity.OPENED), heard)
    }

    @Test
    fun aSlowStartDoesNotLetTheTimerSpeakFirst() {
        runClock()
        val hop = shadowOf(context).nextStartedActivity
        idle(HopActivity.MAX_AGE - 100)
        // The start holds the main thread past the timer, as a busy system can, then fails.
        HopActivity.startApp = { _, _, _ ->
            idle(1000)
            assertTrue("No note from the timer while the hop asks", notes.isEmpty())
            throw IllegalStateException("blocked")
        }
        runHop(hop)
        idle(0)
        assertEquals("The failure still says so, once", listOf("The phone didn't let Chronotif open that"), notes)
        idle(5000)
        assertEquals(1, notes.size)
    }

    @Test
    fun theHandleHidingEndsTheWait() {
        run(HandleAction.HOME)
        HandleActions.handleHidden()
        idle(5000)
        assertTrue(notes.isEmpty())
    }

    @Test
    fun anAppNoLongerInstalledSaysSo() {
        Prefs.setHandleAction(HandleGesture.SWIPE_UP, HandleAction.APP, "com.example.gone/.Main#0")
        HandleActions.run(context, HandleGesture.SWIPE_UP, { _, text, _ -> notes += text })
        assertEquals(listOf("That app isn't installed any more"), notes)
        assertNull("No hop", shadowOf(context).nextStartedActivity)
    }
}
