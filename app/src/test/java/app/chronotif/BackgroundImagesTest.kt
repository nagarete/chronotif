// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import android.util.LruCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** Pictures, avatars and action icons that need reading load in the background, never while a card binds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BackgroundImagesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val resIcon get() = Icon.createWithResource(context, android.R.drawable.ic_dialog_email)

    private fun entry(id: Int, n: Notification): Entry {
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification(context.packageName, context.packageName, id, null, 1000, 0, 0,
            n, Process.myUserHandle(), 1000L + id)
        return Entry(sbn, Ranking(), 1000)
    }

    private fun builder() = Notification.Builder(context, "test")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Title")

    private fun settle() {
        Apps.loopers.forEach { shadowOf(it).idle() }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun aBigPictureIconLoadsInTheBackground() {
        val e = entry(1, builder().setStyle(Notification.BigPictureStyle().bigPicture(resIcon)).build())
        var heard = false
        assertNull(Apps.picture(context, e) { heard = it != null })
        settle()
        assertEquals(true, heard)
        assertNotNull(Apps.picture(context, e))
    }

    @Test
    fun aBigPictureBitmapIsShownAtOnce() {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val e = entry(2, builder().setStyle(Notification.BigPictureStyle().bigPicture(bitmap)).build())
        assertNotNull(Apps.picture(context, e))
    }

    @Test
    fun noPictureTellsThePreviewAtOnce() {
        val e = entry(3, builder().build())
        var heard = true
        assertNull(Apps.picture(context, e) { heard = it != null })
        assertEquals(false, heard)
    }

    @Test
    fun aResourceAvatarLoadsInTheBackground() {
        val sender = Person.Builder().setName("Sender").setKey("sender").setIcon(resIcon).build()
        val style = Notification.MessagingStyle(Person.Builder().setName("Me").build()).addMessage("hi", 100, sender)
        val e = entry(4, builder().setCategory(Notification.CATEGORY_MESSAGE).setStyle(style).build())
        assertNull(Apps.avatar(context, e))
        settle()
        assertNotNull(Apps.avatar(context, e))
    }

    @Test
    fun actionIconsLoadOnceAndEachCallerGetsItsOwnCopy() {
        val pi = PendingIntent.getBroadcast(context, 0, Intent("test").setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
        val a = Notification.Action.Builder(resIcon, "", pi).build()
        // Another post of the same notification, with an equal icon.
        val b = Notification.Action.Builder(resIcon, "", pi).build()
        assertNull(Apps.actionIcon(context, a))
        settle()
        val first = Apps.actionIcon(context, a)
        val second = Apps.actionIcon(context, b)
        assertNotNull(first)
        assertNotNull(second)
        assertNotSame(first, second)
    }

    @Test
    fun anUpdatedAppsNameIsReadAgain() {
        val pkg = "example.updated"
        @Suppress("DEPRECATION")
        val e = Entry(StatusBarNotification(pkg, pkg, 9, null, 1000, 0, 0, builder().build(), Process.myUserHandle(), 1000), Ranking(), 1000)
        assertEquals("", Apps.label(context, e))
        settle()
        assertEquals(pkg, Apps.label(context, e).toString())
        Apps.packageChanged(pkg)
        assertEquals("", Apps.label(context, e))
        settle()
        assertEquals(pkg, Apps.label(context, e).toString())
    }

    @Test
    fun aWorkProfileOnlyAppHasItsNameAndIcon() {
        val work = android.os.UserHandle.getUserHandleForUid(10 * 100_000)
        val pkg = "example.work"
        val info = ApplicationInfo().apply {
            packageName = pkg
            nonLocalizedLabel = "Work mail"
        }
        shadowOf(context.getSystemService(LauncherApps::class.java)).addApplicationInfo(work, pkg, info)
        @Suppress("DEPRECATION")
        val e = Entry(StatusBarNotification(pkg, pkg, 10, null, 1_000_000, 0, 0, builder().build(), work, 1000), Ranking(), 1000)
        Apps.label(context, e)
        settle()
        assertEquals("Work mail", Apps.label(context, e).toString())
    }

    @Test
    fun aPictureBiggerThanTheCacheIsShownAndLoadedOnce() {
        val cache = ReflectionHelpers.getStaticField<LruCache<String, *>>(Apps::class.java, "large")
        val was = cache.maxSize()
        cache.evictAll()
        cache.resize(1024 * 1024)
        try {
            val png = java.io.ByteArrayOutputStream().also {
                Bitmap.createBitmap(1000, 800, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
            }.toByteArray()
            val e = entry(11, builder().setStyle(Notification.BigPictureStyle().bigPicture(Icon.createWithData(png, 0, png.size))).build())
            assertNull(Apps.picture(context, e))
            settle()
            val loads = Apps.generation
            val shown = Apps.picture(context, e)!!
            assertEquals("Its shape is kept", 1.25f, shown.intrinsicWidth / shown.intrinsicHeight.toFloat(), 0.01f)
            settle()
            assertEquals("Drawn again, it isn't loaded again", loads, Apps.generation)
        } finally {
            cache.resize(was)
        }
    }
}
