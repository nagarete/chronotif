// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Looper
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import app.chronotif.ui.CardCallbacks
import app.chronotif.ui.NotifList
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** [v] and every view under it, each before its children. */
internal fun views(v: View): List<View> =
    listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()

/** The text of every view under [v], hidden ones too. */
internal fun texts(v: View): List<String> = views(v).filterIsInstance<TextView>().map { it.text.toString() }

/** Text a user could see: skips views that are gone, and anything under them. */
internal fun shownTexts(v: View): List<String> = when {
    v.visibility != View.VISIBLE -> emptyList()
    v is TextView -> listOf(v.text.toString())
    v is ViewGroup -> (0 until v.childCount).flatMap { shownTexts(v.getChildAt(it)) }
    else -> emptyList()
}

/** Idles the main thread until [done], while work handed to a background thread finishes; gives up after 5 seconds. */
internal fun idleUntil(done: () -> Boolean) {
    repeat(500) {
        shadowOf(Looper.getMainLooper()).idle()
        if (done()) return
        Thread.sleep(10)
    }
}

/** What Android sends the listener when it ranks nothing. */
internal fun noRanking(): RankingMap = ReflectionHelpers.callConstructor(RankingMap::class.java,
    ClassParameter.from(Array<Ranking>::class.java, emptyArray<Ranking>()))

/** A list's host on an unlocked phone: whatever waits for an unlock runs at once. */
internal fun plainHost(activity: Context) = object : NotifList.Host {
    override val context: Context = activity
    override fun launched() {}
    override fun guarded(action: () -> Unit) = action()
}

/** Settings as an install past First run sees them (ADR 0083), with nothing else saved. */
internal fun pastFirstRun(context: Context) {
    context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
    Prefs.init(context)
    Prefs.firstRunDone = true
}

/** Notification access and Display over other apps allowed, so Settings opens on its list or the page it's sent to. */
internal fun allowSetup(context: Context) {
    Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners",
        ComponentName(context, ListenerService::class.java).flattenToString())
    ShadowSettings.setCanDrawOverlays(true)
}

/**
 * Ends the Tutorial. It is one object for the app, and a screen a test destroys without stopping stays
 * marked as shown, which keeps a run going into the next test.
 */
internal fun endTutorial() {
    Tutorial.Surface.entries.forEach { Tutorial.shown(it, false) }
    Tutorial.pause()
}

/** The overlay Panel's window, the newest one if several are up. */
internal fun panelRoot(context: Context): ViewGroup =
    Shadow.extract<ShadowWindowManagerImpl>(context.getSystemService(WindowManager::class.java)).views
        .last { (it.layoutParams as? WindowManager.LayoutParams)?.title == "Chronotif panel" } as ViewGroup

/** Adds an app to the launcher, as LauncherApps lists it. */
internal fun launcherApp(context: Context, label: String, pkg: String = "test.${label.lowercase().replace(' ', '.')}") {
    val user = Process.myUserHandle()
    val info = ActivityInfo().apply {
        packageName = pkg
        name = "$pkg.Main"
        nonLocalizedLabel = label
        applicationInfo = ApplicationInfo().also { it.packageName = pkg }
    }
    val listed = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.R) {
        ReflectionHelpers.callConstructor(LauncherActivityInfo::class.java,
            ClassParameter.from(Context::class.java, context),
            ClassParameter.from(ActivityInfo::class.java, info),
            ClassParameter.from(UserHandle::class.java, user))
    } else {
        val internalInfo = Class.forName("android.content.pm.LauncherActivityInfoInternal")
        val internal = ReflectionHelpers.callConstructor(internalInfo,
            ClassParameter.from(ActivityInfo::class.java, info),
            ClassParameter.from(Class.forName("android.content.pm.IncrementalStatesInfo"), null),
            ClassParameter.from(UserHandle::class.java, user))
        ReflectionHelpers.callConstructor(LauncherActivityInfo::class.java,
            ClassParameter.from(Context::class.java, context),
            ClassParameter.from(internalInfo, internal))
    }
    shadowOf(context.getSystemService(LauncherApps::class.java)).addActivity(user, listed)
}

/** For a card drawn on its own: whatever is done to it does nothing. */
internal open class NoCallbacks : CardCallbacks {
    override fun onTap(e: Entry, c: Content) {}
    override fun onToggleExpand(e: Entry, id: String) {}
    override fun onAction(e: Entry, id: String, index: Int) {}
    override fun onSendReply(e: Entry, id: String, index: Int, text: CharSequence) = true
    override fun onDismiss(e: Entry) {}
    override fun onViewImages(anchor: View, e: Entry, items: List<Viewable>, start: Int) {}
    override fun onPreview(anchor: View, e: Entry, c: Content, at: Long) {}
}
