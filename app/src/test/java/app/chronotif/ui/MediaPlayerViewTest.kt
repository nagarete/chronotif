// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import app.chronotif.Background
import app.chronotif.Content
import app.chronotif.Entry
import app.chronotif.NoCallbacks
import app.chronotif.Viewable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The Media player's close button (ADR 0101), and what a player stops doing in a kept, hidden Panel (ADR 0009). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaPlayerViewTest {
    @Test
    fun aTapOnAButtonCountsThoughThePlayerUpdatesUnderTheFinger() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val pending = PendingIntent.getBroadcast(activity, 0, Intent("example.next"), PendingIntent.FLAG_IMMUTABLE)
        fun playing(song: String): Entry {
            val n = Notification.Builder(activity, "media")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(song)
                .setStyle(Notification.MediaStyle())
                .addAction(Notification.Action.Builder(null, "Next", pending).build())
                .build()
            @Suppress("DEPRECATION")
            return Entry(StatusBarNotification(activity.packageName, activity.packageName, 1, null, 1000, 0, 0,
                n, Process.myUserHandle(), 1000L), Ranking(), 1000)
        }
        val pressed = ArrayList<Int>()
        val player = MediaPlayerView(activity, object : NoCallbacks() {
            override fun onAction(e: Entry, id: String, index: Int) { pressed += index }
        })
        activity.setContentView(player)
        fun bind(e: Entry) = player.bind(e, Content.of(activity, e, false))
        bind(playing("Garden"))
        shadowOf(Looper.getMainLooper()).idle()
        val next = ArrayList<View>().also { player.findViewsWithText(it, "Next", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.single()
        val at = IntArray(2).also { next.getLocationInWindow(it) }
        val here = IntArray(2).also { player.getLocationInWindow(it) }
        fun touch(action: Int) = player.dispatchTouchEvent(MotionEvent.obtain(0, 50, action,
            at[0] - here[0] + next.width / 2f, at[1] - here[1] + next.height / 2f, 0))
        touch(MotionEvent.ACTION_DOWN)
        bind(playing("Harbour"))
        touch(MotionEvent.ACTION_UP)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(0), pressed)
    }

    @Test
    fun hidingTheKeptPanelStopsThePlayerAndShowingItResumes() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val session = MediaSession(activity, "test")
        try {
            session.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            session.isActive = true
            val n = Notification.Builder(activity, "media")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Song")
                .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
                .build()
            @Suppress("DEPRECATION")
            val sbn = StatusBarNotification(activity.packageName, activity.packageName, 1, null, 1000, 0, 0,
                n, Process.myUserHandle(), 1000L)
            val e = Entry(sbn, Ranking(), 1000)

            val root = FrameLayout(activity)
            activity.setContentView(root)
            val player = MediaPlayerView(activity, NoCallbacks())
            player.bind(e, Content.of(activity, e, false))
            root.addView(player)
            // Robolectric never tells the window it's visible, as the system does once it's on screen.
            ReflectionHelpers.callInstanceMethod<Unit>(root.rootView.parent, "dispatchAppVisibility",
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(player.isListening)

            // What OverlayPanel.remove() does to the kept Panel's root.
            root.visibility = View.INVISIBLE
            assertFalse(player.isListening)

            root.visibility = View.VISIBLE
            assertTrue(player.isListening)

            root.removeView(player)
            assertFalse(player.isListening)
        } finally {
            session.release()
        }
    }

    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val pending by lazy { PendingIntent.getBroadcast(activity, 0, Intent("example.gone"), PendingIntent.FLAG_IMMUTABLE) }

    private fun entry(protected: Boolean = false, build: Notification.Builder.() -> Unit = {}): Entry {
        val n = Notification.Builder(activity, "media")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Harbour Lights")
            .setStyle(Notification.MediaStyle())
            .apply(build).build()
        if (protected) n.flags = n.flags or Notification.FLAG_NO_CLEAR
        @Suppress("DEPRECATION")
        return Entry(StatusBarNotification(activity.packageName, activity.packageName, 1, null, 1000, 0, 0,
            n, Process.myUserHandle(), 1000L), Ranking(), 1000)
    }

    private fun player(cb: CardCallbacks = NoCallbacks()) = MediaPlayerView(activity, cb).also { activity.setContentView(it) }
    private fun MediaPlayerView.show(e: Entry) {
        bind(e, Content.of(activity, e, false))
        shadowOf(Looper.getMainLooper()).idle()
    }
    /** The × if it shows: the search leaves out hidden views. */
    private fun MediaPlayerView.shownClose(): View? =
        ArrayList<View>().also { findViewsWithText(it, "Close player", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.singleOrNull()
    private fun MediaPlayerView.closeButton() = shownClose()!!

    @Test
    fun theCloseButtonComesAndGoesWithWhetherThePlayerCanBeDismissed() {
        val session = MediaSession(activity, "test")
        try {
            val player = player()
            ReflectionHelpers.callInstanceMethod<Unit>(player.rootView.parent, "dispatchAppVisibility",
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
            fun reports(s: Int) {
                // Robolectric keeps a session's state from its controllers, so the controller is told directly.
                val state = PlaybackState.Builder().setState(s, 0, 1f).build()
                val controller = shadowOf(ReflectionHelpers.getField<MediaController>(player, "controller"))
                controller.setPlaybackState(state)
                controller.executeOnPlaybackStateChanged(state)
                shadowOf(Looper.getMainLooper()).idle()
            }
            val style = Notification.MediaStyle().setMediaSession(session.sessionToken)
            player.show(entry(protected = true) { setStyle(style).setDeleteIntent(pending) })
            assertTrue(player.isListening)
            reports(PlaybackState.STATE_PAUSED)
            assertNotNull("Paused, and the app takes it away itself", player.shownClose())
            reports(PlaybackState.STATE_PLAYING)
            assertNull("Playing again", player.shownClose())
            reports(PlaybackState.STATE_PAUSED)
            assertNotNull("Paused again", player.shownClose())
            player.show(entry(protected = true) { setStyle(style) })
            assertNull("Nothing can take it away", player.shownClose())
        } finally {
            session.release()
        }
    }

    @Test
    fun aProtectedPlayerWithoutAStateGetsItsCloseButtonOnceThePlayActionIsRead() {
        val player = player()
        player.show(entry(protected = true) {
            setDeleteIntent(pending)
            addAction(Notification.Action.Builder(null, "Play", pending).build())
        })
        settleBackground()
        assertNotNull(player.shownClose())
    }

    /** Lets what's queued in the background finish, and its answers arrive. */
    private fun settleBackground() {
        val done = CountDownLatch(1)
        Background.run { done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun aRepostKeepsTheCloseButtonAsItWasUntilItsOwnAnswerIsIn() {
        fun withAction(title: String) = entry(protected = true) {
            setDeleteIntent(pending)
            addAction(Notification.Action.Builder(null, title, pending).build())
        }
        val player = player()
        player.show(withAction("Play"))
        settleBackground()
        assertNotNull(player.shownClose())
        val hold = CountDownLatch(1)
        Background.run { hold.await(5, TimeUnit.SECONDS) }
        try {
            player.show(withAction("Pause"))
            assertNotNull("Not known yet, so it doesn't blink", player.shownClose())
        } finally {
            hold.countDown()
        }
        settleBackground()
        assertNull("The repost says it plays", player.shownClose())
    }

    private fun counting(dismissed: ArrayList<Entry>) = object : CardCallbacks by NoCallbacks() {
        override fun onDismiss(e: Entry) { dismissed += e }
    }

    private fun MediaPlayerView.touch(action: Int, x: Float, y: Float) {
        val e = MotionEvent.obtain(0, 50, action, x, y, 0)
        dispatchTouchEvent(e)
        e.recycle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The middle of the ×'s own top edge, a few dp above it: outside the drawing, inside 48 dp. */
    private fun MediaPlayerView.aboveClose(): Pair<Float, Float> {
        val r = android.graphics.Rect(0, 0, closeButton().width, closeButton().height)
        (this as ViewGroup).offsetDescendantRectToMyCoords(closeButton(), r)
        return r.exactCenterX() to r.top - activity.dp(6).toFloat()
    }

    @Test
    fun aTapJustOutsideTheCloseButtonDismisses() {
        val dismissed = ArrayList<Entry>()
        val player = player(counting(dismissed))
        val e = entry()
        player.show(e)
        val (x, y) = player.aboveClose()
        player.touch(MotionEvent.ACTION_DOWN, x, y)
        player.touch(MotionEvent.ACTION_UP, x, y)
        assertEquals(listOf(e), dismissed)
    }

    @Test
    fun aSwipeThatStartsBesideTheCloseButtonLetsGoOfIt() {
        val dismissed = ArrayList<Entry>()
        val player = player(counting(dismissed))
        player.show(entry())
        val (x, y) = player.aboveClose()
        player.touch(MotionEvent.ACTION_DOWN, x, y)
        assertTrue(player.closeButton().isPressed)
        player.touch(MotionEvent.ACTION_MOVE, x - activity.dp(40), y)
        assertFalse(player.closeButton().isPressed)
        player.touch(MotionEvent.ACTION_CANCEL, x - activity.dp(40), y)
        assertTrue(dismissed.isEmpty())
    }
}
