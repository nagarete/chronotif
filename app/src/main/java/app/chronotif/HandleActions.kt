// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture
import app.chronotif.core.Usage
import app.chronotif.ui.HopActivity
import app.chronotif.ui.Panel
import app.chronotif.ui.SearchActivity
import app.chronotif.ui.ShortcutPicker
import app.chronotif.ui.SleepActivity

/**
 * Runs the Handle action a Handle gesture is set to (ADR 0022). The handle only shows while the
 * phone is unlocked, so nothing here asks to unlock first, unlike the Lock-screen shortcuts.
 * When an action can't run or does nothing, a Handle note beside the handle says why (ADR 0056).
 */
object HandleActions {
    private val main = Handler(Looper.getMainLooper())

    /** Shows a Handle note: [icon], [text], and what a tap on it does, if anything (ADR 0056). */
    fun interface Note {
        fun show(icon: Int, text: CharSequence, onTap: (() -> Unit)?)
    }

    /** Says [text] in a Handle note with [action]'s icon. */
    private fun say(context: Context, note: Note, action: HandleAction, text: Int, onTap: (() -> Unit)? = null) =
        note.show(ShortcutPicker.icon(action) ?: R.drawable.ic_none, context.getString(text), onTap)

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
        HandleAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
        HandleAction.LOCK_SCREEN -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
        HandleAction.POWER_MENU -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
        HandleAction.SPLIT_SCREEN -> AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
        else -> null
    }

    /**
     * Android has no intent or API for an app to go Back, open Recents or the power menu, take a
     * screenshot without asking each time, split the screen, or lock at once; only the accessibility service's
     * global actions do these. So the system actions run while the status-bar swipe's service is
     * on, and say so otherwise (ADR 0050, ADR 0051). Nothing here asks for the service.
     *
     * Lock screen uses the same lock as [sleep] does, but never blacks out instead: someone who
     * picks it wants the phone locked, and the screen timeout may not lock it (ADR 0073).
     *
     * A screenshot would catch the handle itself, so the handle steps aside first ([aside]).
     */
    private fun system(context: Context, note: Note, action: HandleAction, aside: (() -> Unit) -> Unit) {
        val global = globalAction(action) ?: return
        val service = StatusBarSwipe.instance
        if (service == null) {
            note.show(ShortcutPicker.icon(action) ?: R.drawable.ic_none,
                context.getString(R.string.handle_needs_swipe, context.getString(ShortcutPicker.label(action))), null)
            return
        }
        val perform = {
            when {
                service.performGlobalAction(global) -> Unit
                // Android 12 took split screen out of the global actions: stock Android answers it
                // with "Invalid action id" and only some phones still do it. Split screen starts from
                // Recents there, so Recents opens and the note says where to go on (ADR 0056).
                action == HandleAction.SPLIT_SCREEN && service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) ->
                    say(context, note, action, R.string.handle_split_in_recents)
                else -> say(context, note, action, R.string.handle_system_refused)
            }
        }
        if (action == HandleAction.SCREENSHOT) aside(perform) else perform()
    }

    /**
     * Cut, Copy, Paste and Select all act on the text field being typed in, through the service's
     * input method, which Android has only from 13 on (ADR 0077). The handle never takes focus, so
     * the field keeps it while the gesture runs.
     */
    private fun edit(context: Context, note: Note, action: HandleAction) {
        val service = StatusBarSwipe.instance
        if (service == null) {
            note.show(ShortcutPicker.icon(action) ?: R.drawable.ic_none,
                context.getString(R.string.handle_needs_swipe, context.getString(ShortcutPicker.label(action))), null)
            return
        }
        when (service.edit(action)) {
            StatusBarSwipe.Edit.DONE -> Unit
            StatusBarSwipe.Edit.NEEDS_ANDROID_13 -> note.show(ShortcutPicker.icon(action) ?: R.drawable.ic_none,
                context.getString(R.string.handle_edit_needs_13, context.getString(ShortcutPicker.label(action))), null)
            StatusBarSwipe.Edit.NO_FIELD -> say(context, note, action, R.string.handle_edit_no_field)
            StatusBarSwipe.Edit.NO_SELECTION -> say(context, note, action, R.string.handle_edit_no_selection)
        }
    }

    /**
     * With Superpowers on, Home is the service's global action, as Lock screen is: the system
     * presses Home itself, so no app of Chronotif's has to start the launcher (ADR 0085).
     * Otherwise, or if the service refuses, the Launch hop opens the launcher.
     */
    private fun home(context: Context, note: Note) {
        if (StatusBarSwipe.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) == true) return
        hop(context, note, HandleAction.HOME, null)
    }

    /**
     * Opens the home screen ([app] null) or [app] through the Launch hop (ADR 0085). Android
     * doesn't tell an app that it blocked one of its starts, so if the hop itself hasn't answered
     * within [HOP_WAIT], Android blocked or held up the hop, and a Handle note says the phone
     * didn't let Chronotif open it (ADR 0056). Whether Android then opened the target is something
     * it doesn't say either; the hop reports only that it asked. A hop held up past
     * [HopActivity.MAX_AGE] opens nothing, and one in time says so before it asks, so the note
     * never comes before the app opens.
     */
    private fun hop(context: Context, note: Note, action: HandleAction, app: Launchable?) {
        settleHop()
        val press = ++hopPress
        hopWait = HopWait(press, context, note, action)
        // The reply holds only the press: Android keeps it until the hop runs, which for a hop
        // queued behind the keyguard can be hours later.
        val started = runCatching { HopActivity.open(context, app?.component, app?.user) { answer(press, it) } }.isSuccess
        if (started) {
            main.postDelayed(hopSilent, HOP_WAIT)
        } else {
            settleHop()
            say(context, note, action, R.string.handle_open_refused)
        }
    }

    /** What the hop of gesture [press] said; a gesture already settled hears nothing more. */
    private fun answer(press: Int, result: Int) {
        val wait = hopWait?.takeIf { it.press == press } ?: return
        main.removeCallbacks(hopSilent)
        // Launching: the hop is about to ask, so only a failure it reports next can still say so.
        if (result == HopActivity.LAUNCHING) return
        hopWait = null
        when (result) {
            HopActivity.OPENED -> Unit
            HopActivity.GONE -> say(wait.context, wait.note, wait.action, R.string.handle_app_gone)
            else -> say(wait.context, wait.note, wait.action, R.string.handle_open_refused)
        }
    }

    /** Ends the latest hop's wait: nothing it says or doesn't say is heard after this. */
    private fun settleHop() {
        main.removeCallbacks(hopSilent)
        hopWait = null
    }

    /** The hop the handle is waiting to hear from, and where its note would show. */
    private class HopWait(val press: Int, val context: Context, val note: Note, val action: HandleAction)

    private var hopWait: HopWait? = null
    private var hopPress = 0
    private val hopSilent = Runnable {
        val wait = hopWait ?: return@Runnable
        hopWait = null
        say(wait.context, wait.note, wait.action, R.string.handle_open_refused)
    }

    /**
     * How long the Launch hop gets to answer, in ms: half a second past [HopActivity.MAX_AGE],
     * after which the hop opens nothing. Both run on the main thread, so a hop young enough to
     * open the app posts its Launching answer before this runs out.
     */
    private const val HOP_WAIT = HopActivity.MAX_AGE + 500L

    /**
     * A media key, as a headset's button sends: Android hands it to the app playing now, or to
     * the one that played last, which can then resume. Needs no permission, and it reaches players
     * that have no session open right now, unlike the sessions the notification listener sees.
     *
     * Android doesn't say whether anything took the key. So when nothing was playing, Chronotif
     * looks again a moment later, and if still nothing plays, a note says so (ADR 0056); a pause
     * needs no note. The checks ask the audio and media-session services, so they run on [Background].
     */
    private fun playPause(context: Context, note: Note) {
        val audio = context.getSystemService(AudioManager::class.java)
        // A second press (play, then pause) supersedes the first one's look-again.
        val press = ++playPress
        main.removeCallbacks(playRecheck)
        Background.run({
            val was = playing(context, audio)
            val now = SystemClock.uptimeMillis()
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
            was
        }) { was ->
            if (was || press != playPress) return@run
            playRecheck = Runnable {
                Background.run({ playing(context, audio) }) { started ->
                    if (!started && press == playPress) say(context, note, HandleAction.PLAY_PAUSE, R.string.handle_nothing_to_play)
                }
            }
            main.postDelayed(playRecheck, PLAY_WAIT)
        }
    }

    /** Counts Play/pause presses, so only the latest one's look-again can show a note. */
    private var playPress = 0
    private var playRecheck = Runnable {}

    /**
     * The handle went away: no note from an earlier gesture may show after it, and nothing here
     * keeps hold of its window.
     */
    fun handleHidden() {
        playPress++
        main.removeCallbacks(playRecheck)
        playRecheck = Runnable {}
        settleHop()
        torchNote = null
        flipWhenKnown = false
    }

    /**
     * How long a player gets to start after the media key before the note says nothing plays, in
     * ms: a resumed stream can take a moment to buffer, and it counts once it's buffering.
     */
    private const val PLAY_WAIT = 1200L

    /** Sound is playing, or a player is playing or buffering; the sessions need notification access. */
    private fun playing(context: Context, audio: AudioManager): Boolean {
        if (audio.isMusicActive) return true
        val busy = setOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING)
        return runCatching {
            context.getSystemService(MediaSessionManager::class.java)
                .getActiveSessions(ComponentName(context, ListenerService::class.java))
                .any { it.playbackState?.state in busy }
        }.getOrDefault(false)
    }

    /**
     * Opens Google Lens (ADR 0017), or says the QR scanner needs it and offers it on a tap. Looking
     * for Lens asks the package manager, so it runs on [Background].
     */
    private fun qrScanner(context: Context, note: Note) {
        Background.run({ GoogleLens.intent(context) }) { lens ->
            when {
                lens == null -> say(context, note, HandleAction.QR_SCANNER, R.string.handle_qr_needs_lens) { GoogleLens.get(context) }
                runCatching { context.startActivity(lens) }.isFailure ->
                    say(context, note, HandleAction.QR_SCANNER, R.string.handle_lens_didnt_open)
            }
        }
    }

    fun run(context: Context, gesture: HandleGesture, note: Note, aside: (() -> Unit) -> Unit = { it() }) {
        val action = Prefs.handleAction(gesture)
        when (action) {
            HandleAction.NONE -> return
            HandleAction.PANEL -> runCatching { Panel.open(context, from = Usage.PanelFrom.HANDLE) }
            HandleAction.SEARCH -> runCatching { SearchActivity.open(context) }
            HandleAction.SLEEP -> sleep(context)
            HandleAction.HOME -> home(context, note)
            HandleAction.PLAY_PAUSE -> playPause(context, note)
            HandleAction.RECENTS, HandleAction.BACK, HandleAction.SCREENSHOT,
            HandleAction.QUICK_SETTINGS, HandleAction.LOCK_SCREEN, HandleAction.POWER_MENU, HandleAction.SPLIT_SCREEN -> system(context, note, action, aside)
            HandleAction.CUT, HandleAction.COPY, HandleAction.PASTE, HandleAction.SELECT_ALL -> edit(context, note, action)
            HandleAction.FLASHLIGHT -> flashlight(context.applicationContext, note)
            HandleAction.CAMERA -> if (!Camera.open(context, locked = false)) say(context, note, action, R.string.handle_no_camera)
            HandleAction.CAMERA_VIDEO -> when (Camera.openVideo(context)) {
                Camera.Opened.YES -> Unit
                Camera.Opened.PHOTO_INSTEAD -> say(context, note, action, R.string.handle_camera_photo_instead)
                Camera.Opened.NO -> say(context, note, action, R.string.handle_no_camera)
            }
            HandleAction.QR_SCANNER -> qrScanner(context, note)
            HandleAction.DO_NOT_DISTURB -> when (QuietMode.toggle(context)) {
                QuietMode.Toggle.CHANGED -> Unit
                QuietMode.Toggle.NO_ACCESS -> say(context, note, action, R.string.handle_no_dnd)
                QuietMode.Toggle.NOT_OURS -> say(context, note, action, R.string.handle_dnd_not_ours) { QuietMode.openSettings(context) }
            }
            HandleAction.APP -> {
                val app = Launchables.find(context, Prefs.handleActionApp(gesture))
                if (app == null) say(context, note, action, R.string.handle_app_gone) else hop(context, note, action, app)
            }
            HandleAction.ACTION -> CustomActions.startAlone(context, Prefs.handleActionId(gesture)) { icon, text ->
                note.show(icon, text, null)
            }
        }
        when (action) {
            HandleAction.SLEEP -> UsageData.count(Usage.Count.HANDLE_SLEEP)
            HandleAction.HOME -> UsageData.count(Usage.Count.HANDLE_HOME)
            HandleAction.PLAY_PAUSE -> UsageData.count(Usage.Count.HANDLE_PLAY_PAUSE)
            HandleAction.RECENTS -> UsageData.count(Usage.Count.HANDLE_RECENTS)
            HandleAction.BACK -> UsageData.count(Usage.Count.HANDLE_BACK)
            HandleAction.SCREENSHOT -> UsageData.count(Usage.Count.HANDLE_SCREENSHOT)
            HandleAction.QUICK_SETTINGS -> UsageData.count(Usage.Count.HANDLE_QUICK_SETTINGS)
            HandleAction.LOCK_SCREEN -> UsageData.count(Usage.Count.HANDLE_LOCK_SCREEN)
            HandleAction.POWER_MENU -> UsageData.count(Usage.Count.HANDLE_POWER_MENU)
            HandleAction.SPLIT_SCREEN -> UsageData.count(Usage.Count.HANDLE_SPLIT_SCREEN)
            HandleAction.CUT -> UsageData.count(Usage.Count.HANDLE_CUT)
            HandleAction.COPY -> UsageData.count(Usage.Count.HANDLE_COPY)
            HandleAction.PASTE -> UsageData.count(Usage.Count.HANDLE_PASTE)
            HandleAction.SELECT_ALL -> UsageData.count(Usage.Count.HANDLE_SELECT_ALL)
            HandleAction.ACTION -> UsageData.count(Usage.Count.CUSTOM_ACTION_HANDLE)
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

        // Another app has the camera. Waiting on would turn the torch on by itself once it lets go.
        override fun onTorchModeUnavailable(cameraId: String) {
            if (cameraId != torchId || !flipWhenKnown) return
            flipWhenKnown = false
            sayBusy(appContext ?: return)
        }
    }
    private var appContext: Context? = null
    /**
     * Where the latest Flashlight gesture's note shows, for a flip that happens once the callback
     * answers. It holds the handle, so [handleHidden] lets it go; [appContext] is the application's.
     */
    private var torchNote: Note? = null

    private fun flashlight(context: Context, note: Note) {
        torchNote = note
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
                say(context, note, HandleAction.FLASHLIGHT, R.string.handle_no_flashlight)
                return@run
            }
            torchId = id
            runCatching { context.getSystemService(CameraManager::class.java).registerTorchCallback(torchCallback, main) }
                .onFailure {
                    listening = false
                    flipWhenKnown = false
                    say(context, note, HandleAction.FLASHLIGHT, R.string.handle_no_flashlight)
                }
        }
    }

    private fun flip(context: Context) {
        val id = torchId ?: return
        if (!Torch.set(context, id, !torchOn)) sayBusy(context)
    }

    private fun sayBusy(context: Context) {
        torchNote?.let { say(context, it, HandleAction.FLASHLIGHT, R.string.handle_flashlight_busy) }
    }
}
