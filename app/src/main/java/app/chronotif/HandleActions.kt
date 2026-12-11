// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture
import app.chronotif.core.Usage
import app.chronotif.ui.Panel
import app.chronotif.ui.SearchActivity
import app.chronotif.ui.ShortcutPicker
import app.chronotif.ui.SleepActivity

/**
 * Runs the Handle action a Handle gesture is set to (ADR 0022). The handle only shows while the
 * phone is unlocked, so nothing here asks to unlock first, unlike the Lock-screen shortcuts.
 */
object HandleActions {
    private val main = Handler(Looper.getMainLooper())

    /**
     * With the status-bar swipe's accessibility service already on, Sleep locks the phone as the
     * power button does (ADR 0039): the screen goes off at once and the fingerprint sensor stays
     * armed. Waiting out the screen timeout instead leaves some phones, such as TCL's, asleep but
     * not yet locked, and their sensor then ignores a finger until a button press wakes them.
     * Without the service, Sleep blacks out and lets Android time out (ADR 0014).
     */
    private fun sleep(context: Context) {
        val service = StatusBarSwipe.instance
        if (service != null && service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) return
        runCatching { SleepActivity.open(context) }
    }

    /** The accessibility service's global action for each of the system actions. */
    private fun globalAction(action: HandleAction): Int? = when (action) {
        HandleAction.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
        HandleAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
        HandleAction.SCREENSHOT -> AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
        HandleAction.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
        HandleAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
        HandleAction.POWER_MENU -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
        HandleAction.SPLIT_SCREEN -> AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
        else -> null
    }

    /**
     * Android has no intent or API for an app to go Back, open Recents or the power menu, take a
     * screenshot without asking each time, or split the screen; only the accessibility service's
     * global actions do these. So the system actions run while the status-bar swipe's service is
     * on, and say so otherwise (ADR 0050, ADR 0051). Nothing here asks for the service.
     *
     * A screenshot would catch the handle itself, so the handle steps aside first ([aside]).
     */
    private fun system(context: Context, action: HandleAction, aside: (() -> Unit) -> Unit) {
        val global = globalAction(action) ?: return
        val service = StatusBarSwipe.instance
        if (service == null) {
            Toast.makeText(context, context.getString(R.string.handle_needs_swipe, context.getString(ShortcutPicker.label(action))),
                Toast.LENGTH_SHORT).show()
            return
        }
        val perform = {
            if (!service.performGlobalAction(global)) {
                say(context, if (action == HandleAction.SPLIT_SCREEN) R.string.handle_split_refused else R.string.handle_system_refused)
            }
        }
        if (action == HandleAction.SCREENSHOT) aside(perform) else perform()
    }

    private fun home(context: Context) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * A media key, as a headset's button sends: Android hands it to the app playing now, or to
     * the one that played last, which can then resume. Needs no permission, and it reaches players
     * that have no session open right now, unlike the sessions the notification listener sees.
     */
    private fun playPause(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java)
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
    }

    fun run(context: Context, gesture: HandleGesture, aside: (() -> Unit) -> Unit = { it() }) {
        val action = Prefs.handleAction(gesture)
        when (action) {
            HandleAction.NONE -> return
            HandleAction.PANEL -> runCatching { Panel.open(context) }
            HandleAction.SEARCH -> runCatching { SearchActivity.open(context) }
            HandleAction.SLEEP -> sleep(context)
            HandleAction.HOME -> home(context)
            HandleAction.PLAY_PAUSE -> playPause(context)
            HandleAction.RECENTS, HandleAction.BACK, HandleAction.SCREENSHOT, HandleAction.NOTIFICATIONS,
            HandleAction.QUICK_SETTINGS, HandleAction.POWER_MENU, HandleAction.SPLIT_SCREEN -> system(context, action, aside)
            HandleAction.FLASHLIGHT -> flashlight(context.applicationContext)
            HandleAction.CAMERA -> if (!Camera.open(context, locked = false)) say(context, R.string.lock_shortcut_no_camera)
            HandleAction.QR_SCANNER -> if (!GoogleLens.open(context)) say(context, R.string.handle_qr_needs_lens)
            HandleAction.DO_NOT_DISTURB -> when (QuietMode.toggle(context)) {
                QuietMode.Toggle.CHANGED -> Unit
                QuietMode.Toggle.NO_ACCESS -> say(context, R.string.lock_shortcut_no_dnd)
                QuietMode.Toggle.NOT_OURS -> {
                    say(context, R.string.lock_shortcut_dnd_not_ours)
                    QuietMode.openSettings(context)
                }
            }
            HandleAction.APP -> {
                val app = Launchables.find(context, Prefs.handleActionApp(gesture))
                if (app == null || !Launchables.launch(context, app)) say(context, R.string.lock_shortcut_app_gone)
            }
        }
        when (action) {
            HandleAction.SLEEP -> UsageData.count(Usage.Count.HANDLE_SLEEP)
            HandleAction.HOME -> UsageData.count(Usage.Count.HANDLE_HOME)
            HandleAction.PLAY_PAUSE -> UsageData.count(Usage.Count.HANDLE_PLAY_PAUSE)
            HandleAction.RECENTS -> UsageData.count(Usage.Count.HANDLE_RECENTS)
            HandleAction.BACK -> UsageData.count(Usage.Count.HANDLE_BACK)
            HandleAction.SCREENSHOT -> UsageData.count(Usage.Count.HANDLE_SCREENSHOT)
            HandleAction.NOTIFICATIONS -> UsageData.count(Usage.Count.HANDLE_NOTIFICATIONS)
            HandleAction.QUICK_SETTINGS -> UsageData.count(Usage.Count.HANDLE_QUICK_SETTINGS)
            HandleAction.POWER_MENU -> UsageData.count(Usage.Count.HANDLE_POWER_MENU)
            HandleAction.SPLIT_SCREEN -> UsageData.count(Usage.Count.HANDLE_SPLIT_SCREEN)
            HandleAction.PANEL, HandleAction.SEARCH -> Unit
            else -> UsageData.count(Usage.Count.HANDLE_SHORTCUT)
        }
    }

    // --- The flashlight. Android tells an app the torch's state only through a callback, so the
    // first use registers one and flips the torch once it hears; the callback then stays, and
    // costs nothing until the torch changes.

    private var torchId: String? = null
    private var torchOn = false
    private var listening = false
    /** Held before the callback first answered: flip the torch when it does. */
    private var flipWhenKnown = false

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId != torchId) return
            torchOn = enabled
            if (flipWhenKnown) {
                flipWhenKnown = false
                flip(appContext ?: return)
            }
        }
    }
    private var appContext: Context? = null

    private fun flashlight(context: Context) {
        if (listening) {
            if (torchId == null || flipWhenKnown) return
            flip(context)
            return
        }
        listening = true
        flipWhenKnown = true
        appContext = context
        // Listing the cameras asks the camera service, so it happens off the main thread.
        Background.run({ Torch.cameraId(context) }) { id ->
            if (id == null) {
                listening = false
                flipWhenKnown = false
                say(context, R.string.lock_shortcut_no_flashlight)
                return@run
            }
            torchId = id
            runCatching { context.getSystemService(CameraManager::class.java).registerTorchCallback(torchCallback, main) }
                .onFailure {
                    listening = false
                    flipWhenKnown = false
                    say(context, R.string.lock_shortcut_no_flashlight)
                }
        }
    }

    private fun flip(context: Context) {
        val id = torchId ?: return
        if (!Torch.set(context, id, !torchOn)) say(context, R.string.lock_shortcut_no_flashlight)
    }

    private fun say(context: Context, text: Int) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}
