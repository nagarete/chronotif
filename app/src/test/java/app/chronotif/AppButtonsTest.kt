// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import app.chronotif.AppButtons.Button
import app.chronotif.core.ButtonTitles
import app.chronotif.core.SwipeAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.Locale
import java.util.concurrent.CountDownLatch

/** How an app's own button titles are read, kept and let go of (ADR 0072). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppButtonsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val gmail = "com.google.android.gm"
    private val work = UserHandle.getUserHandleForUid(10 * 100_000 + 1)
    private val english = ButtonTitles(setOf("Mark as read"), setOf("Archive"))

    @Before
    fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        Prefs.swipeActions = true
        Prefs.swipeLeft = SwipeAction.ARCHIVE
    }

    private fun button(title: String, tag: Int = Notification.Action.SEMANTIC_ACTION_NONE) =
        Notification.Action.Builder(null, title, PendingIntent.getBroadcast(context, title.hashCode(), Intent("example.$title"), PendingIntent.FLAG_IMMUTABLE))
            .setSemanticAction(tag).build()

    private fun mail(vararg buttons: Notification.Action, pkg: String = gmail, user: UserHandle = Process.myUserHandle()): Entry {
        val n = Notification.Builder(context, "mail").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Maya Chen").build()
        n.actions = arrayOf(*buttons)
        @Suppress("DEPRECATION")
        return Entry(StatusBarNotification(pkg, pkg, 1, null, 1000, 0, 0, n, user, 1000L), Ranking(), 1000)
    }

    private val archivable get() = mail(button("Archive"), button("Mark as read"))
    private fun archive(e: Entry) = AppButtons.find(e, Button.ARCHIVE)?.title?.toString()

    @Test
    fun onlyTheLanguagesPlayInstalledAreReadWhateverAndroidHas() {
        val android = listOf("af", "de", "de-AT", "en-AU", "en-GB", "fr", "he", "pt-BR", "pt-PT", "zh-TW")
        fun read(vararg splits: String) = AppButtons.appLocales(android, splits.toList()).map { it.toLanguageTag() }.toSet()
        assertEquals(setOf("de", "de-AT", "en", "en-AU", "en-GB"), read("config.de", "config.en", "config.xxhdpi", "config.arm64_v8a"))
        assertEquals("A feature's split names its module first", setOf("pt", "pt-BR", "pt-PT"), read("meet.config.pt", "meet"))
        assertEquals("Old language codes", setOf("he"), read("config.iw"))
        assertEquals("One Android lists under another code is read all the same", setOf("tl"), read("config.tl"))
    }

    @Test
    fun anAppWithoutLanguageSplitsIsReadInEveryLanguage() {
        val all = listOf("af", "de", "en-GB")
        assertEquals(all.map(Locale::forLanguageTag), AppButtons.appLocales(all, emptyList()))
        assertEquals(all.map(Locale::forLanguageTag), AppButtons.appLocales(all, listOf("config.xxhdpi", "config.x86", "config.arm64_v8a")))
    }

    @Test
    fun thePhonesLanguagesCountWhileTheRestAreRead() {
        val rest = CountDownLatch(1)
        val some = ButtonTitles(setOf("Mark as read"), setOf("Archive"), only = setOf("Mark as read", "Archive", "Delete", "Reply"))
        val all = ButtonTitles(setOf("Mark as read", "Als gelesen markieren"), setOf("Archive", "Archivieren"))
        val german = mail(button("Archivieren"), button("Als gelesen markieren"))
        val mixed = mail(button("Archive"), button("Als gelesen markieren"))
        val begun = CountDownLatch(1)
        withButtonReads({ _, _, _, _ ->
            object : AppButtons.Read {
                override fun phoneLanguages() = some
                override fun everyLanguage(): ButtonTitles { begun.countDown(); rest.await(); return all }
            }
        }) {
            AppButtons.warm(context, listOf(archivable))
            assertNull(archive(archivable))
            begun.await()
            shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals("Archive", archive(archivable))
            assertNull(archive(german))
            assertNull("A card in some other language isn't gone by yet", archive(mixed))
            rest.countDown()
            settleButtons()
            assertEquals("Archivieren", archive(german))
        }
    }

    @Test
    fun aFailedReadIsTriedAgainLaterButNotOnEveryDraw() {
        var reads = 0
        var works = false
        withButtonTitles({ reads++; if (works) english else null }) {
            val e = archivable
            AppButtons.warm(context, listOf(e))
            settleButtons()
            val once = reads
            works = true
            repeat(5) { AppButtons.warm(context, listOf(e)); settleButtons() }
            assertEquals(once, reads)
            assertNull(archive(e))
            ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
            AppButtons.warm(context, listOf(e))
            settleButtons()
            assertEquals("Archive", archive(e))
            val twice = reads
            AppButtons.warm(context, listOf(e))
            settleButtons()
            assertEquals("Titles that are in aren't read again", twice, reads)
        }
    }

    @Test
    fun titlesReadBeforeAnUpdateAreNotKeptAfterIt() {
        var titles = ButtonTitles(emptySet(), setOf("Archive"))
        var stale: () -> Boolean = { false }
        withButtonReads({ _, _, _, s ->
            stale = s
            val found = titles
            object : AppButtons.Read {
                override fun phoneLanguages() = found
                override fun everyLanguage() = found
            }
        }) {
            val old = archivable
            AppButtons.warm(context, listOf(old))
            // Read, but not landed: the main thread hasn't run since.
            AppButtons.packageChanged(gmail)
            assertTrue("A read under way stops early", stale())
            settleButtons()
            assertNull(archive(old))
            titles = ButtonTitles(emptySet(), setOf("File away"))
            AppButtons.warm(context, listOf(old))
            settleButtons()
            assertNull(archive(old))
            assertEquals("File away", archive(mail(button("File away"))))
        }
    }

    @Test
    fun aReinstallAndAnUpdateReadTheTitlesAgainAndAComponentSwitchDoesNot() {
        var reads = 0
        withButtonTitles({ reads++; english }) {
            Apps.watchPackages(context)
            fun hear(action: String, extras: Intent.() -> Unit = {}): Boolean {
                AppButtons.warm(context, listOf(archivable))
                settleButtons()
                assertEquals("Archive", archive(archivable))
                val before = reads
                context.sendBroadcast(Intent(action, Uri.parse("package:$gmail")).apply(extras))
                settleButtons()
                AppButtons.warm(context, listOf(archivable))
                settleButtons()
                return reads > before
            }
            assertTrue("Reinstalled", hear(Intent.ACTION_PACKAGE_ADDED))
            assertTrue("Updated", hear(Intent.ACTION_PACKAGE_REPLACED))
            assertTrue("The app itself changed", hear(Intent.ACTION_PACKAGE_CHANGED) {
                putExtra(Intent.EXTRA_CHANGED_COMPONENT_NAME_LIST, arrayOf(gmail))
            })
            assertEquals("A component", false, hear(Intent.ACTION_PACKAGE_CHANGED) {
                putExtra(Intent.EXTRA_CHANGED_COMPONENT_NAME_LIST, arrayOf("$gmail.Widget"))
            })
            assertEquals("An update's first half", false, hear(Intent.ACTION_PACKAGE_ADDED) { putExtra(Intent.EXTRA_REPLACING, true) })
        }
    }

    @Test
    fun aWorkProfilesUpdateReadsTheTitlesAgain() {
        var reads = 0
        withButtonTitles({ reads++; english }) {
            Apps.watchPackages(context)
            AppButtons.warm(context, listOf(archivable))
            settleButtons()
            val before = reads
            // The shadow only tells of the user's own profile.
            ReflectionHelpers.getField<List<android.util.Pair<LauncherApps.Callback, *>>>(
                shadowOf(context.getSystemService(LauncherApps::class.java)), "callbacks").forEach { it.first.onPackageChanged(gmail, work) }
            settleButtons()
            AppButtons.warm(context, listOf(archivable))
            settleButtons()
            assertTrue(reads > before)
        }
    }

    @Test
    fun nothingIsReadUnlessASwipePressesAButton() {
        var reads = 0
        withButtonTitles({ reads++; english }) {
            Prefs.swipeLeft = SwipeAction.CLEAR
            AppButtons.warm(context, listOf(archivable))
            Prefs.swipeLeft = SwipeAction.ARCHIVE
            Prefs.swipeActions = false
            AppButtons.warm(context, listOf(archivable))
            settleButtons()
            assertEquals(0, reads)
        }
    }

    private val names = ButtonTitles.Names(markRead = listOf("swipe_action_mark_read"), archive = listOf("swipe_action_archive"), others = listOf("swipe_action_clear"))

    @Test
    fun titlesComeFromTheAppsOwnResourcesByName() {
        // Robolectric has no other app's resources, so Chronotif's own stand in for Gmail's.
        val reading = AppButtons.Reading(context, mail(pkg = context.packageName), names) { false }
        val some = reading.phoneLanguages()
        assertEquals(setOf("Archive"), some.archive)
        assertEquals(setOf("Archive", "Mark as read", "Clear"), some.only)
        val all = reading.everyLanguage()!!
        assertEquals(setOf("Mark as read"), all.markRead)
        assertNull(all.only)
        assertNull("Stopped early", AppButtons.Reading(context, mail(pkg = context.packageName), names) { true }.everyLanguage())
    }

    @Test
    fun anAppOnlyInAWorkProfileIsReadThroughIt() {
        val launcher = shadowOf(context.getSystemService(LauncherApps::class.java))
        val e = mail(pkg = "example.work", user = work)
        assertTrue("Neither profile has it", runCatching { AppButtons.Reading(context, e, names) { false }.phoneLanguages() }.isFailure)
        launcher.addApplicationInfo(work, "example.work", ApplicationInfo(context.applicationInfo).apply { packageName = "example.work" })
        // Robolectric has no texts for it. That the read gets as far as asking is what shows it went through the profile.
        assertTrue(runCatching { AppButtons.Reading(context, e, names) { false }.phoneLanguages() }.isSuccess)
    }

    @Test
    fun aButtonIsFoundAgainByItsTagOrElseByItsTitle() {
        val tagged = button("Archive", Notification.Action.SEMANTIC_ACTION_ARCHIVE)
        val now = mail(button("Delete"), button("Archive"), button("Archivieren", Notification.Action.SEMANTIC_ACTION_ARCHIVE))
        assertEquals("Archivieren", AppButtons.same(now, tagged)?.title)
        assertEquals("The app may move it", "Archive", AppButtons.same(now, button("Archive"))?.title)
        assertEquals(Notification.Action.SEMANTIC_ACTION_NONE, AppButtons.same(now, button("Archive"))?.semanticAction)
        assertNull("Gone", AppButtons.same(mail(button("Delete"), button("Archive", Notification.Action.SEMANTIC_ACTION_DELETE)), button("Archive")))
        assertNull(AppButtons.same(mail(), tagged))
    }
}
