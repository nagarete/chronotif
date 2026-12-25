// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.chronotif.CustomActions
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.core.CustomAction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The sheet Android's Share menu opens (ADR 0062). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h640dp")
class ShareActivityTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() = Prefs.init(context)

    @After fun cleanup() = save(emptyList())

    private fun save(actions: List<CustomAction>) {
        var saved = false
        CustomActions.save(context, actions) { saved = it }
        repeat(300) { if (!saved) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle() } }
        assertTrue(saved)
    }

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private fun share(intent: Intent): View {
        val a = Robolectric.buildActivity(ShareActivity::class.java, intent.setAction(Intent.ACTION_SEND)).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        return a.window.decorView
    }

    private fun texts(v: View) = all(v).filterIsInstance<TextView>().map { it.text.toString() }

    private fun file(address: String) = Intent().setType("application/pdf")
        .putExtra(Intent.EXTRA_STREAM, Uri.parse(address)).putExtra(Intent.EXTRA_SUBJECT, "Invoice.pdf")

    private fun saveOneOfEach() = save(listOf(
        CustomAction("1", "Upload file", CustomAction.Kind.REQUEST, target = "https://up.example", method = "POST", body = "{file}"),
        CustomAction("2", "Send text", CustomAction.Kind.REQUEST, target = "https://up.example", method = "POST", body = "{text}")))

    @Test fun aFileSharedWithATitleOffersTheActionsThatTakeAFile() {
        saveOneOfEach()
        val shown = texts(share(file("content://example.docs/1")))
        assertTrue("$shown", "Upload file" in shown && "Send text" !in shown)
    }

    // An authority can name a user, which Android drops when it opens the address.
    @Test fun chronotifsOwnProviderIsNeverTakenAsTheFile() {
        saveOneOfEach()
        for (user in listOf("", "0@")) {
            val shown = texts(share(file("content://$user${context.packageName}.share/a.png")))
            assertTrue("$shown", "Upload file" !in shown)
        }
    }

    @Test fun theReplyHasRoomUnderAListTooLongForTheScreen() {
        save((1..20).map {
            CustomAction("$it", "Scene $it", CustomAction.Kind.BROADCAST, target = "example.SCENE", extras = listOf("t" to "{text}"))
        })
        val root = share(Intent().setType("text/plain").putExtra(Intent.EXTRA_TEXT, "movie night"))
        all(root).last { v -> v.hasOnClickListeners() && "Scene 1" in texts(v) }.performClick()
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        val reply = all(root).filterIsInstance<TextView>().single {
            it.text.toString() == context.getString(R.string.action_answer, "Scene 1", context.getString(R.string.action_broadcast_sent))
        }
        val alone = TextView(context).apply {
            text = reply.text
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, reply.textSize)
            setPadding(reply.paddingLeft, reply.paddingTop, reply.paddingRight, reply.paddingBottom)
            measure(View.MeasureSpec.makeMeasureSpec(reply.measuredWidth, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        }
        assertEquals("The whole reply shows", alone.measuredHeight, reply.measuredHeight)
    }
}
