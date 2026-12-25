// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.KeyguardManager
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.OperationCanceledException
import android.os.SystemClock
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import app.chronotif.ui.SearchActivity
import app.chronotif.ui.SearchOverlay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.Collections

/**
 * Search's Files next to its other results (ADR 0103). The index answers a query only once
 * [Index.open], and the clock moves only when a test moves it, so a slow PC changes nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [ThumbnailTest.AllFilesAllowed::class, ThumbnailTest.Thumbnails::class])
class FileSearchTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var controller: ActivityController<SearchActivity>
    private val decor get() = controller.get().window.decorView
    private val search get() = views(decor).filterIsInstance<SearchOverlay>().first()
    private val scroll get() = views(search).filterIsInstance<ScrollView>().first()

    @Before fun setup() {
        Prefs.init(context)
        Prefs.searchFiles = true
        ThumbnailTest.Media.open = true
        Index.reset()
        Robolectric.setupContentProvider(Index::class.java, "media")
        controller = Robolectric.buildActivity(SearchActivity::class.java, SearchActivity.intent(context)).setup()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After fun release() {
        Index.open = true
        controller.destroy()
        Tutorial.Surface.entries.forEach { Tutorial.shown(it, false) }
        Tutorial.pause()
    }

    private fun views(v: View): Sequence<View> =
        sequenceOf(v) + if (v is ViewGroup) (0 until v.childCount).asSequence().flatMap { views(v.getChildAt(it)) } else emptySequence()

    /** Waits for the background threads; the clock moves [step] ms a look. */
    private fun until(what: String, step: Long = 0, done: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!done()) {
            assertTrue("Timed out: $what", System.nanoTime() < end)
            advance(step)
            Thread.sleep(2)
        }
    }

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun type(text: String) = views(search).filterIsInstance<EditText>().first().setText(text)
    private fun texts() = views(scroll).filterIsInstance<TextView>().map { it.text.toString() }.toList()
    private fun restShown(query: String) = "Search the web for “$query”" in texts()
    private fun shownFiles() = texts().filter { it.endsWith(".pdf") }
    private fun field(name: String): Any? = ReflectionHelpers.getField(search, name)
    private fun held() = field("waiting") != null
    private fun answered() = field("fileSearch")?.let { ReflectionHelpers.getField<Boolean>(it, "ended") } == true
    private fun frames() = repeat(5) { advance(16) }

    @Test fun filesInTimeAppearTogetherWithTheRest() {
        Index.names = listOf("invoice.pdf")
        type("inv")
        until("the rest to be ready") { held() }
        assertFalse(restShown("inv"))
        Index.open = true
        until("the results") { restShown("inv") }
        assertEquals("Not a moment without them", listOf("invoice.pdf"), shownFiles())
    }

    @Test fun slowFilesHoldTheRestUpNoLongerThanTheWaitEvenWhileTypingOn() {
        Index.names = listOf("invoice.pdf")
        type("in")
        until("the rest to be ready") { held() }
        advance(60)
        type("inv")
        until("the next letter's rest") { held() }
        advance(30)
        assertFalse(restShown("inv"))
        advance(10)
        assertTrue("100 ms after the first was ready", restShown("inv"))
        assertEquals(emptyList<String>(), shownFiles())
        Index.open = true
        until("the files to join", 16) { shownFiles() == listOf("invoice.pdf") }
    }

    @Test fun anOutOfDateQueryIsStoppedAndNeverShown() {
        Index.names = listOf("abacus.pdf", "zebra.pdf")
        type("aba")
        until("the first query to run") { "aba" in Index.asked }
        type("zeb")
        until("the next, with the first stopped") { "zeb" in Index.asked }
        assertEquals(listOf("aba"), Index.stopped.toList())
        Index.open = true
        until("the results") { restShown("zeb") }
        frames()
        assertEquals(listOf("zebra.pdf"), shownFiles())
    }

    @Test fun lateFilesLeaveShowMoreScrollAndThumbnailsAlone() {
        // The first answer is cut off at 20, five of which also hold the longer word.
        Index.names = List(5) { "plan b $it.pdf" } + List(15) { "plan c $it.pdf" } + List(3) { "plan b old $it.pdf" }
        Index.open = true
        type("plan")
        until("the first files") { shownFiles().size == Files.SHOWN }
        Index.open = false
        type("plan b")
        until("the rest without the index's answer", 10) { restShown("plan b") }
        assertEquals("The card stays, with what's known", List(3) { "plan b $it.pdf" }, shownFiles())
        val more = context.getString(R.string.search_show_more, 2)
        views(scroll).filterIsInstance<TextView>().first { it.text.toString() == more }.performClick()
        frames()
        assertEquals(5, shownFiles().size)
        // So low that the web row fills the results, with every file above it.
        search.layoutParams = search.layoutParams.apply { height = 130 }
        frames()
        scroll.scrollTo(0, 10_000)
        val web = views(scroll).last { it is TextView }
        assertTrue(scroll.scrollY > 0)
        fun webY() = IntArray(2).also(web::getLocationInWindow)[1]
        val before = webY()
        Index.open = true
        until("all of them", 16) { shownFiles().size == 8 }
        frames()
        assertEquals("In place, with the older ones under them", List(5) { "plan b $it.pdf" } + List(3) { "plan b old $it.pdf" }, shownFiles())
        assertEquals("The row on screen stays put", before, webY())
        assertTrue("The other cards weren't rebuilt", views(scroll).last { it is TextView } === web)
    }

    @Test fun aFingerOnTheResultsHoldsLateFilesBack() {
        Index.names = listOf("invoice.pdf")
        type("inv")
        until("the rest", 10) { restShown("inv") }
        frames()
        val at = IntArray(2).also(scroll::getLocationInWindow)
        fun touch(action: Int) = MotionEvent.obtain(0, SystemClock.uptimeMillis(), action, at[0] + 5f, at[1] + 5f, 0)
            .let { search.dispatchTouchEvent(it); it.recycle() }
        touch(MotionEvent.ACTION_DOWN)
        Index.open = true
        until("the answer") { answered() }
        frames()
        assertEquals(emptyList<String>(), shownFiles())
        touch(MotionEvent.ACTION_CANCEL)
        frames()
        assertEquals(listOf("invoice.pdf"), shownFiles())
    }

    @Test fun leavingStopsTheQueryAndComingBackShowsEverything() {
        Index.names = listOf("invoice.pdf")
        type("inv")
        until("the query to run") { Index.asked.isNotEmpty() }
        // The window hides with Search still in it, as for an unlock.
        search.dispatchWindowVisibilityChanged(View.GONE)
        until("it to stop") { Index.stopped.size == 1 }
        advance(500)
        assertFalse(restShown("inv"))
        Index.open = true
        search.dispatchWindowVisibilityChanged(View.VISIBLE)
        until("the results") { restShown("inv") }
        assertEquals(listOf("invoice.pdf"), shownFiles())
    }

    @Test fun filesStillHeldBackWhenTheWindowHidesShowOnTheReturn() {
        Index.names = listOf("invoice.pdf")
        type("inv")
        until("the rest", 10) { restShown("inv") }
        frames()
        val at = IntArray(2).also(scroll::getLocationInWindow)
        MotionEvent.obtain(0, SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, at[0] + 5f, at[1] + 5f, 0)
            .let { search.dispatchTouchEvent(it); it.recycle() }
        Index.open = true
        until("the answer") { answered() }
        search.dispatchWindowVisibilityChanged(View.GONE)
        assertEquals(emptyList<String>(), shownFiles())
        search.dispatchWindowVisibilityChanged(View.VISIBLE)
        until("the files", 10) { shownFiles() == listOf("invoice.pdf") }
    }

    @Test fun theCardStaysInOtherAlphabetsWhileTheIndexIsAsked() {
        Index.names = listOf("Отчет.pdf", "отчаяние.pdf")
        Index.open = true
        type("отч")
        until("the first files") { shownFiles().size == 1 }
        Index.open = false
        // The index here compares case as SQLite does without ICU, so only one matched.
        Index.names = listOf("отчаяние.pdf", "отчаянный.pdf")
        type("отча")
        until("the rest without the index's answer", 10) { restShown("отча") }
        assertEquals("What's known stays", listOf("отчаяние.pdf"), shownFiles())
        Index.open = true
        until("the index's own answer", 16) { shownFiles() == listOf("отчаяние.pdf", "отчаянный.pdf") }
        assertEquals("It was still asked", "отча", Index.asked.last())
    }

    private fun row(text: String) = generateSequence(views(scroll).filterIsInstance<TextView>().first { it.text.toString() == text } as View) { it.parent as? View }
        .first { it.hasOnClickListeners() }

    /** Lets a file join late after [take] got the row of one that was there already. */
    private fun joinLateAfter(take: (View) -> Unit) {
        Index.names = List(20) { if (it < 2) "plan b $it.pdf" else "plan c $it.pdf" }
        Index.open = true
        type("plan")
        until("the first files") { shownFiles().size == Files.SHOWN }
        Index.open = false
        Index.names += "plan b old.pdf"
        type("plan b")
        until("the rest without the index's answer", 10) { restShown("plan b") }
        frames()
        take(row("plan b 1.pdf"))
        Index.open = true
        until("the late file", 16) { "plan b old.pdf" in shownFiles() }
        frames()
    }

    @Test fun lateFilesLeaveKeyboardFocusOnItsRow() {
        joinLateAfter {
            it.requestFocus()
            assertTrue(it.isFocused)
        }
        assertTrue(row("plan b 1.pdf").isFocused)
    }

    @Test fun lateFilesLeaveTalkBackOnItsRow() {
        val accessibility = shadowOf(context.getSystemService(AccessibilityManager::class.java))
        accessibility.setEnabled(true)
        accessibility.setTouchExplorationEnabled(true)
        joinLateAfter {
            it.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
            assertTrue(it.isAccessibilityFocused)
        }
        // Android takes the focus itself off a window that isn't visible, as Robolectric's isn't, so
        // the events tell: once on the row, and again on the one that replaced it.
        val focused = accessibility.sentAccessibilityEvents.filter { it.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED }
        assertEquals(List(2) { true }, focused.map { "plan b 1.pdf" in it.text.map(CharSequence::toString) })
    }

    @Test fun hiddenContentAsksTheIndexNothing() {
        Prefs.lockHideContent = true
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        Index.names = listOf("invoice.pdf")
        Index.open = true
        type("inv")
        until("the results") { restShown("inv") }
        frames()
        assertEquals(emptyList<String>(), Index.asked.toList())
        assertEquals(emptyList<String>(), shownFiles())
    }

    private fun find(query: String, vararg known: Files.Answer) = Files.search(context, query, CancellationSignal(), known.toList())
    private fun Files.Answer?.names() = this!!.files.map { it.name }

    @Test fun aKnownAnswerSavesAQueryOnlyWhenItHoldsTheSameFiles() {
        Index.open = true
        Index.names = listOf("Report Maya.pdf", "Kapı report.pdf", "reporting.pdf")
        val report = find("report")!!
        Index.asked.clear()
        assertEquals(listOf("Report Maya.pdf"), find("REPORT ma", report).names())
        assertEquals("A dotless i isn't an i to Android's index", emptyList<String>(), find("report kapi", report).names())
        assertEquals("Both came from the known answer", emptyList<String>(), Index.asked.toList())

        find("repo", report)
        find("report ж", report)
        assertEquals("A shorter word can find more, and Android decides what matches outside ASCII", listOf("repo", "report"), Index.asked.toList())

        Index.names += "report maybe.pdf"
        Index.generation++
        assertEquals("A file that's new since is found", listOf("Report Maya.pdf", "report maybe.pdf"), find("report ma", report).names())

        Index.names = List(30) { "report $it.pdf" }
        val cut = find("report")!!
        Index.asked.clear()
        find("report 2", cut)
        assertEquals("One cut off at 20 can miss older files", 1, Index.asked.size)
    }

    @Test fun aFailedOrStoppedQueryIsNotAnAnswer() {
        Index.open = true
        assertNull(Files.search(context, "inv", CancellationSignal().apply { cancel() }))
        Index.fails = true
        assertNull(find("inv"))
        Index.fails = false
        assertEquals(emptyList<String>(), find("inv").names())
    }

    /** Android's file index, in the order [names] are in. A query waits for [open] or a stop. */
    class Index : ContentProvider() {
        override fun onCreate() = true

        override fun query(uri: Uri, columns: Array<String>?, args: Bundle?, signal: CancellationSignal?): Cursor {
            val words = args!!.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS)!!.map { it.trim('%') }.distinct()
            asked += words.first()
            while (!open) {
                if (signal?.isCanceled == true) {
                    stopped += words.first()
                    throw OperationCanceledException()
                }
                Thread.sleep(1)
            }
            check(!fails)
            return MatrixCursor(columns).apply {
                names.withIndex().filter { (_, name) -> words.all { w -> w in name.replace('R', 'r').replace('M', 'm') } }
                    .take(args.getInt(ContentResolver.QUERY_ARG_LIMIT)).forEach { (i, name) ->
                        addRow(arrayOf<Any?>(i, name, "application/pdf", 0, 0L, "Download/", null, null, null))
                    }
            }
        }

        // How MediaStore.getGeneration asks.
        override fun call(method: String, arg: String?, extras: Bundle?) = Bundle().apply { putLong(Intent.EXTRA_INDEX, generation) }
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor? = null
        override fun getType(uri: Uri) = "application/pdf"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0

        companion object {
            @Volatile var open = false
            @Volatile var fails = false
            @Volatile var generation = 1L
            @Volatile var names = emptyList<String>()
            val asked: MutableList<String> = Collections.synchronizedList(ArrayList())
            val stopped: MutableList<String> = Collections.synchronizedList(ArrayList())

            fun reset() {
                open = false
                fails = false
                generation = 1
                names = emptyList()
                asked.clear()
                stopped.clear()
            }
        }
    }
}
