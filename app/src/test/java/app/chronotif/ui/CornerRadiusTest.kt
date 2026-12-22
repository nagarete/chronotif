// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.session.MediaSession
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import app.chronotif.Content
import app.chronotif.Entry
import app.chronotif.Prefs
import app.chronotif.Viewable
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.math.roundToInt

/**
 * Corner radius (ADR 0088) reaches every rounded surface a card has, keeps each shape's share of
 * the card's 22 dp, and leaves today's look pixel-identical at 22.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CornerRadiusTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private object NoCallbacks : CardCallbacks {
        override fun onTap(e: Entry, c: Content) {}
        override fun onToggleExpand(e: Entry, id: String) {}
        override fun onAction(e: Entry, id: String, index: Int) {}
        override fun onSendReply(e: Entry, id: String, index: Int, text: CharSequence) {}
        override fun onDismiss(e: Entry) {}
        override fun onViewImages(anchor: View, e: Entry, items: List<Viewable>, start: Int) {}
        override fun onPreview(anchor: View, e: Entry, c: Content, at: Long) {}
    }

    @Before fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
    }

    /** [baseDp]'s share at Corner radius [cornerDp], in whole px as the Palette rounds it, on [ctx]. */
    private fun expected(baseDp: Int, cornerDp: Int, ctx: Context = context) =
        (baseDp * cornerDp / 22f * ctx.resources.displayMetrics.density).roundToInt().toFloat()

    /** At 22 the corner is exactly what the card had before Corner radius: [baseDp] through dp(). */
    private fun today(baseDp: Int, ctx: Context = context) = ctx.dp(baseDp).toFloat()

    private fun flat(d: Drawable): GradientDrawable = (if (d is RippleDrawable) d.getDrawable(0) else d) as GradientDrawable
    private fun radiusOf(v: View) = flat(v.background).cornerRadius
    private fun bottomRadiusOf(v: View) = flat(v.background).cornerRadii!![4]

    private fun views(view: View): List<View> =
        if (view is ViewGroup) listOf(view) + (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
        else listOf(view)

    private fun entry(n: Notification): Entry {
        @Suppress("DEPRECATION")
        val sbn = StatusBarNotification(context.packageName, context.packageName, 1, null, 1000, 0, 0,
            n, Process.myUserHandle(), 1000L)
        return Entry(sbn, Ranking(), 1000)
    }

    private fun plain() = entry(Notification.Builder(context, "updates")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Maya Chen")
        .setContentText("Running late, see you at 1")
        .build())

    private fun eachCorner(check: (cornerDp: Int) -> Unit) {
        for (c in listOf(22, 0, 32)) {
            Prefs.cardCorner = c
            check(c)
        }
    }

    @Test
    fun aCompactCardKeepsItsShareOfTheCorner() {
        val e = plain()
        eachCorner { c ->
            val card = CardView(context, NoCallbacks)
            card.bind(e, Content.of(context, e, false), CardView.Style.COMPACT, false, -1, Ui.Today())
            assertEquals("Compact card at $c dp", expected(18, c), radiusOf(card), 0f)
        }
        Prefs.cardCorner = 22
        val card = CardView(context, NoCallbacks)
        card.bind(e, Content.of(context, e, false), CardView.Style.COMPACT, false, -1, Ui.Today())
        assertEquals(today(18), radiusOf(card), 0f)
    }

    @Test
    fun aStacksSliversKeepTheirShareOfTheCorner() {
        eachCorner { c ->
            val stack = StackView(context, NoCallbacks)
            val (sliver2, sliver1) = (0 until 2).map { stack.getChildAt(it) }
            assertEquals("Sliver 1 at $c dp", expected(14, c), bottomRadiusOf(sliver1), 0f)
            assertEquals("Sliver 2 at $c dp", expected(12, c), bottomRadiusOf(sliver2), 0f)
            if (c == 22) {
                assertEquals(today(14), bottomRadiusOf(sliver1), 0f)
                assertEquals(today(12), bottomRadiusOf(sliver2), 0f)
            }
            // Only the bottom corners show under the card.
            assertEquals(0f, flat(sliver1.background).cornerRadii!![0], 0f)
        }
    }

    @Test
    fun theSwipeBandFollowsTheCornerAtTheCardsOwnDensity() {
        eachCorner { c ->
            assertEquals("Band at $c dp", expected(20, c), CardView(context, NoCallbacks).swipe.bandRadius, 0f)
            if (c == 22) assertEquals(today(20), CardView(context, NoCallbacks).swipe.bandRadius, 0f)
        }
        // Card size scales the Panel's density, so the band grows with the card it sits behind.
        Prefs.cardCorner = 32
        val big = CardScale.context(context, 150)
        val card = CardView(big, NoCallbacks)
        card.bind(plain(), Content.of(big, plain(), false), CardView.Style.FULL, false, -1, Ui.Today())
        assertEquals(expected(20, 32, big), card.swipe.bandRadius, 0f)
        assertEquals(expected(20, 32) * 1.5f, card.swipe.bandRadius, 1f)
        assertEquals(radiusOf(card) * 20 / 22f, card.swipe.bandRadius, 1f)
    }

    @Test
    fun theMediaPlayerAndItsArtworkFollowTheCorner() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val session = MediaSession(activity, "test")
        try {
            val e = entry(Notification.Builder(activity, "media")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Garden")
                .setContentText("Leo Martin")
                .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
                .build())
            eachCorner { c ->
                val player = MediaPlayerView(activity, NoCallbacks)
                player.bind(e, Content.of(activity, e, false))
                assertEquals("Player at $c dp", expected(22, c), radiusOf(player), 0f)
                val art = player.thumb
                art.layout(0, 0, 100, 100)
                val outline = Outline()
                art.outlineProvider.getOutline(art, outline)
                assertEquals("Artwork at $c dp", expected(MediaPlayerView.ART_RADIUS_DP, c), outline.radius, 0f)
                if (c == 22) {
                    assertEquals(today(22), radiusOf(player), 0f)
                    assertEquals(today(MediaPlayerView.ART_RADIUS_DP), outline.radius, 0f)
                }
            }
        } finally {
            session.release()
        }
    }

    @Test
    fun searchsFieldAndAnswerFollowTheCorner() {
        eachCorner { c ->
            val controller = Robolectric.buildActivity(SearchActivity::class.java, SearchActivity.intent(context, "12*3")).setup()
            try {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
                val root = controller.get().window.decorView
                val all = views(root)
                val fieldBox = all.filterIsInstance<EditText>().single().parent as View
                assertEquals("Search field at $c dp", expected(14, c), radiusOf(fieldBox), 0f)
                val answer = all.first { v ->
                    v.background is RippleDrawable && v.isShown &&
                        views(v).any { it is TextView && it.text.toString() == "= 36" }
                }
                assertEquals("Answer card at $c dp", expected(22, c), radiusOf(answer), 0f)
                if (c == 22) {
                    assertEquals(today(14), radiusOf(fieldBox), 0f)
                    assertEquals(today(22), radiusOf(answer), 0f)
                }
            } finally {
                controller.destroy()
            }
        }
    }
}
