// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowEnvironment

/** Find files asks Android's file index, stood in for here by a real SQLite table. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [FilesTest.AllFilesAllowed::class])
class FilesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setup() {
        Prefs.init(context)
        Prefs.searchFiles = true
        Robolectric.setupContentProvider(Index::class.java, "media")
    }

    private fun search(query: String) = Files.search(context, query, CancellationSignal())!!
    private fun found(query: String) = search(query).files.map { it.name }

    @Test
    fun aNameTypedAsWrittenIsFoundHoweverItsAccentsWereSaved() {
        assertEquals(listOf("Caf\u00e9.pdf", "Cafe\u0301 menu.pdf"), found("caf\u00e9"))
        assertEquals("Korean", listOf("\uD68C\uC758.pdf"), found("\uD68C\uC758"))
        assertEquals("Every word counts", listOf("Cafe\u0301 menu.pdf"), found("caf\u00e9 MENU"))
        assertEquals("Saved without them", listOf("resume.pdf"), found("r\u00e9sum\u00e9"))
        assertEquals("A lone accent isn't every file", listOf("Cafe\u0301 menu.pdf"), found("\u0301"))
        assertFalse("Accents matter in file names", "Caf\u00e9.pdf" in found("cafe"))
    }

    @Test
    fun anAccentTypedNextKeepsTheFilesAlreadyKnown() {
        fun narrowed(from: String, to: String) = Files.narrow(listOf(search(from)), to)?.files?.map { it.name }
        assertEquals(listOf("Caf\u00e9.pdf", "Cafe\u0301 menu.pdf"), narrowed("caf", "caf\u00e9"))
        assertEquals("Saved without them", listOf("resume.pdf"), narrowed("r", "r\u00e9sum\u00e9"))
        assertEquals("\"cafe\" never found the ones with an accent", null, narrowed("cafe", "caf\u00e9"))
    }

    @Implements(android.os.Environment::class)
    class AllFilesAllowed : ShadowEnvironment() {
        companion object {
            @JvmStatic @Implementation fun isExternalStorageManager() = true
        }
    }

    class Index : ContentProvider() {
        private lateinit var db: SQLiteDatabase

        override fun onCreate(): Boolean {
            db = SQLiteDatabase.create(null)
            db.execSQL("CREATE TABLE files(_id INTEGER, _display_name TEXT, mime_type TEXT, media_type INTEGER, " +
                "date_modified INTEGER, relative_path TEXT, title TEXT, artist TEXT, album TEXT)")
            listOf("Caf\u00e9.pdf", "Cafe\u0301 menu.pdf", "\uD68C\uC758.pdf", "Invoice.pdf", "resume.pdf").forEachIndexed { i, name ->
                db.execSQL("INSERT INTO files VALUES(?, ?, 'application/pdf', 6, ?, 'Download/', NULL, NULL, NULL)",
                    arrayOf<Any>(i, name, 1000 - i))
            }
            return true
        }

        override fun query(uri: Uri, columns: Array<String>?, args: Bundle?, signal: CancellationSignal?): Cursor =
            db.query("files", columns, args!!.getString(ContentResolver.QUERY_ARG_SQL_SELECTION),
                args.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS), null, null,
                args.getString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER))

        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor =
            error("Files asks with a Bundle")
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }
}
