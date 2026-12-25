// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.OperationCanceledException
import android.provider.MediaStore
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import app.chronotif.ui.SearchActivity
import app.chronotif.ui.SearchOverlay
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowEnvironment
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong

/** Search's thumbnails load only for rows still on screen. Every load waits until [Media.open]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [ThumbnailTest.AllFilesAllowed::class, ThumbnailTest.Thumbnails::class])
class ThumbnailTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        Prefs.init(context)
        Prefs.searchFiles = true
        Media.open = false
        Media.asked.clear()
        Media.stopped.clear()
        Robolectric.setupContentProvider(Media::class.java, "media")
    }

    /** Files' one loading thread outlives a test, so it's let go of. */
    @After fun release() {
        Media.open = true
        Tutorial.Surface.entries.forEach { Tutorial.shown(it, false) }
        Tutorial.pause()
    }

    private fun until(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!done()) {
            assertTrue("Timed out: $what", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private val ids = AtomicLong(System.nanoTime())
    private fun photo(): FoundFile {
        // The cache lives as long as the process, so every photo is a new one.
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ids.incrementAndGet())
        return FoundFile(uri, "photo.jpg", "image/jpeg", FoundFile.Kind.IMAGE, 0, null, null, null, null)
    }

    private fun load(f: FoundFile, into: MutableList<Drawable>) = Files.thumbnail(context, f, 40) { into += it }

    @Test fun aStoppedLoadGivesWayAndTheSameFileStillLoadsLater() {
        val running = photo()
        val queued = photo()
        val wanted = photo()
        val gone = ArrayList<Drawable>()
        val shown = ArrayList<Drawable>()
        val stopRunning = load(running, gone)!!
        val stopQueued = load(queued, gone)!!
        until("the first load to start") { running.uri in Media.asked }
        load(wanted, shown)

        assertTrue(stopQueued())
        assertTrue(stopRunning())
        until("the wanted load to start") { wanted.uri in Media.asked }
        assertEquals("The running load was told to stop", listOf(running.uri), Media.stopped.toList())
        assertEquals("The queued one never ran", listOf(running.uri, wanted.uri), Media.asked.toList())

        load(running, shown)
        load(queued, shown)
        Media.open = true
        until("all three pictures") { shown.size == 3 }
        assertEquals("A row that's gone gets nothing", 0, gone.size)
    }

    @Test fun aFileStillShownKeepsItsLoadWhenItsRowIsRedrawn() {
        val f = photo()
        val old = ArrayList<Drawable>()
        val new = ArrayList<Drawable>()
        val stopOld = load(f, old)!!
        until("the load to start") { f.uri in Media.asked }
        load(f, new)
        assertEquals("The new row still waits for it", false, stopOld())
        Media.open = true
        until("the new row's picture") { new.size == 1 }
        assertEquals(listOf(f.uri), Media.asked.toList())
        assertEquals(0, old.size)
    }

    @Test fun typingOnOrClosingSearchStopsTheThumbnailsOfRowsThatAreGone() {
        val base = ids.addAndGet(100)
        Media.names = mapOf(base to "ab-1.jpg", base + 1 to "a-2.jpg", base + 2 to "a-3.jpg")
        val controller = Robolectric.buildActivity(SearchActivity::class.java, SearchActivity.intent(context)).setup()
        try {
            shadowOf(Looper.getMainLooper()).idle()
            val field = find<EditText>(controller.get().window.decorView)!!
            fun asked() = Media.asked.map { ContentUris.parseId(it) - base }
            fun stopped() = Media.stopped.map { ContentUris.parseId(it) - base }

            field.setText("a-")
            until("the first row's load") { asked() == listOf(1L) }
            field.setText("ab")
            until("only the row that's left") { asked() == listOf(1L, 0L) }
            assertEquals(listOf(1L), stopped())
            find<SearchOverlay>(controller.get().window.decorView)!!.close()
            until("closing to stop the last load") { stopped() == listOf(1L, 0L) }
            assertEquals(listOf(1L, 0L), asked())
        } finally {
            controller.destroy()
        }
    }

    @Test fun aSearchWhoseWindowIsGoneLoadsNothingUntilItIsBack() {
        val base = ids.addAndGet(100)
        Media.names = mapOf(base to "ab-1.jpg", base + 1 to "a-2.jpg")
        val controller = Robolectric.buildActivity(SearchActivity::class.java, SearchActivity.intent(context)).setup()
        try {
            shadowOf(Looper.getMainLooper()).idle()
            val search = find<SearchOverlay>(controller.get().window.decorView)!!
            val field = find<EditText>(search)!!
            val window = search.parent as ViewGroup
            fun asked() = Media.asked.map { ContentUris.parseId(it) - base }

            field.setText("a-")
            until("the row's load") { asked() == listOf(1L) }
            window.removeView(search)
            until("leaving to stop it") { Media.stopped.size == 1 }

            // Results that arrive while it's away wait too.
            Media.searched.clear()
            field.setText("ab")
            until("the new query") { "ab" in Media.searched }
            repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
            assertEquals(listOf(1L), asked())
            window.addView(search)
            until("the return to load what's shown") { asked() == listOf(1L, 0L) }
        } finally {
            controller.destroy()
        }
    }

    private inline fun <reified T : View> find(root: View): T? = views(root).filterIsInstance<T>().firstOrNull()
    private fun views(v: View): Sequence<View> =
        sequenceOf(v) + if (v is ViewGroup) (0 until v.childCount).asSequence().flatMap { views(v.getChildAt(it)) } else emptySequence()


    @Implements(android.os.Environment::class)
    class AllFilesAllowed : ShadowEnvironment() {
        companion object {
            @JvmStatic @Implementation fun isExternalStorageManager() = true
        }
    }

    /** Android's file index. Its thumbnails wait for [open] or a stop. */
    class Media : ContentProvider() {
        override fun onCreate() = true

        override fun query(uri: Uri, columns: Array<String>?, args: Bundle?, signal: CancellationSignal?): Cursor {
            val word = args!!.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS)!!.first().trim('%')
            searched += word
            return MatrixCursor(columns).apply {
                for ((id, name) in names) if (word in name) {
                    addRow(arrayOf<Any?>(id, name, "image/jpeg", MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE, 0L, "Pictures/", null, null, null))
                }
            }
        }

        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor? = null
        override fun getType(uri: Uri) = "image/jpeg"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0

        companion object {
            @Volatile var open = false
            @Volatile var names = emptyMap<Long, String>()
            val searched: MutableList<String> = Collections.synchronizedList(ArrayList())
            val asked: MutableList<Uri> = Collections.synchronizedList(ArrayList())
            val stopped: MutableList<Uri> = Collections.synchronizedList(ArrayList())
        }
    }

    /** Robolectric can't decode a real thumbnail, so this stands in for the call that asks for one. */
    @Implements(ContentResolver::class)
    class Thumbnails : ShadowContentResolver() {
        @Implementation fun loadThumbnail(uri: Uri, size: Size, signal: CancellationSignal?): Bitmap {
            Media.asked += uri
            while (!Media.open) {
                if (signal?.isCanceled == true) {
                    Media.stopped += uri
                    throw OperationCanceledException()
                }
                Thread.sleep(2)
            }
            return Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        }
    }
}
