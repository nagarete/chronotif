// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import android.util.Size
import app.chronotif.core.AppMatch
import java.text.Normalizer

data class FoundFile(
    val uri: Uri,
    val name: String,
    val mime: String?,
    val kind: FoundFile.Kind,
    /** Seconds since the epoch, as Android's file index keeps it. */
    val modified: Long,
    /** The folder it's in, such as "Download" or "Music/Album". */
    val folder: String?,
    val title: String?,
    val artist: String?,
    val album: String?,
    /** The name, title, artist and album as the index has them, each on its own line, for [Files.Answer.narrowedTo]. */
    val searched: String = "",
) {
    enum class Kind { IMAGE, VIDEO, AUDIO, DOCUMENT }
}

/**
 * Search's Files (ADR 0023): looked up by name in Android's own file index when a query is typed,
 * never copied; Search keeps its last answers while it's on screen (ADR 0103). A build that
 * declares All files access finds documents too and asks for that; one that doesn't (the Play
 * build) finds what Android's media permissions allow.
 */
object Files {
    private val lane = Lane("chronotif-files")
    /** By file and when it changed, so an edited picture shows as it is now. */
    private val thumbnails = LruCache<Pair<Uri, Long>, Drawable>(32)
    /** Thumbnails still wanted by a row, kept the same way. Only touched on the main thread. */
    private val loads = HashMap<Pair<Uri, Long>, Load>()

    /** The most files one query finds; three show before Show more. */
    const val MAX = 20
    const val SHOWN = 3

    @Volatile private var declared: Set<String>? = null

    /** The permissions this build declares, read once: the Play build leaves All files access out. */
    private fun declared(ctx: Context): Set<String> = declared ?: runCatching {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        }
        info.requestedPermissions.orEmpty().toSet()
    }.getOrDefault(emptySet()).also { declared = it }

    /** Whether this build finds documents, through All files access. */
    fun allFilesBuild(ctx: Context) = Manifest.permission.MANAGE_EXTERNAL_STORAGE in declared(ctx)

    /** The media permissions this build can ask for, on this Android version. */
    fun mediaPermissions(ctx: Context): Array<String> {
        val wanted = if (Build.VERSION.SDK_INT >= 33) {
            listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        val have = declared(ctx)
        return wanted.filter { it in have }.toTypedArray()
    }

    /** Whether Android lets Search read files: all of them, or at least some media. */
    fun allowed(ctx: Context): Boolean {
        if (allFilesBuild(ctx)) return runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        // Android 14's "Select photos" grants only this, and the index then shows just those.
        val partial = if (Build.VERSION.SDK_INT >= 34) listOf(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) else emptyList()
        return (mediaPermissions(ctx).toList() + partial).any {
            ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun on(ctx: Context) = Prefs.searchFiles && allowed(ctx)

    /** Android's page for All files access, where the user allows it for Chronotif. */
    fun allFilesPage(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))

    /** The words of [query], each in every spelling the index may hold it in. */
    private fun words(query: String) = query.split(Regex("\\s+")).filter { it.isNotEmpty() }.map(::spellings)

    /**
     * What the index answered to one query, newest first. [whole] is false when [MAX] cut it off.
     * [generation] is the index's own change count from before it was asked: while that stands, so
     * does the answer.
     */
    class Answer internal constructor(
        /** Each word typed, in its [spellings]. */
        private val words: List<Set<String>>,
        val files: List<FoundFile>,
        private val whole: Boolean,
        internal val generation: Long?,
        /** False when Chronotif matched letters outside A to Z itself: good to show until the index answers. */
        private val certain: Boolean = true,
    ) {
        /** These are all the files the index would give, up to [MAX]. */
        internal val exact get() = certain && (whole || files.size >= MAX)

        /**
         * The files here that [query] finds too, or null when it could find others among newer
         * ones. Only older files can be missing, so nothing the index adds later goes above them.
         */
        fun narrowedTo(query: String): Answer? {
            val asked = words(query)
            if (asked.isEmpty() || !words.all { old -> asked.any { within(old, it) } }) return null
            val new = asked - words.toSet()
            // How SQLite's LIKE treats case outside ASCII depends on how the phone's was built.
            val (other, ascii) = new.partition { w -> w.any { s -> s.any { it.code > 127 } } }
            val left = files.filter { f ->
                ascii.all { w -> w.any { it in f.searched } } &&
                    (other.isEmpty() || f.searched.lowercase().let { s -> other.all { w -> w.any { it.lowercase() in s } } })
            }
            return Answer(asked, left, whole, generation, certain && other.isEmpty())
        }

        /** Every name holding [new] in some spelling holds [old] in one too: "cafe" gives nothing away about "café", "caf" does. */
        private fun within(old: Set<String>, new: Set<String>) = new.all { n -> old.any { it in n } }
    }

    /** The best of [known] for [query]: an exact answer, else the one with the most files. */
    fun narrow(known: List<Answer>, query: String): Answer? =
        known.mapNotNull { it.narrowedTo(query) }.maxWithOrNull(compareBy({ it.exact }, { it.files.size }))

    /**
     * Files whose name, or a song's title, artist or album, holds every word of [query], newest
     * first; null when [signal] stopped it or it failed, which isn't the same as finding none.
     * Blocking: Search calls it off the main thread. An answer in [known] that already holds them
     * saves the query, unless a file changed since. A word typed with accents finds the name without
     * them too, but "cafe" misses "Café" here, unlike apps and contacts.
     */
    fun search(ctx: Context, query: String, signal: CancellationSignal, known: List<Answer> = emptyList()): Answer? {
        val words = words(query)
        if (words.isEmpty()) return null
        val generation = runCatching { MediaStore.getGeneration(ctx, MediaStore.VOLUME_EXTERNAL) }.getOrNull()
        if (signal.isCanceled) return null
        if (generation != null) narrow(known.filter { it.generation == generation }, query)?.takeIf { it.exact }?.let { return it }
        val oneWord = "(${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\' OR ${MediaStore.MediaColumns.TITLE} LIKE ? ESCAPE '\\'" +
            " OR ${MediaStore.MediaColumns.ARTIST} LIKE ? ESCAPE '\\' OR ${MediaStore.MediaColumns.ALBUM} LIKE ? ESCAPE '\\')"
        // Folders have no MIME type; hidden files and folders (".thumbnails") aren't what anyone looks for.
        val selection = (words.map { w -> w.joinToString(" OR ", "(", ")") { oneWord } } + listOf(
            "${MediaStore.MediaColumns.MIME_TYPE} IS NOT NULL",
            "${MediaStore.MediaColumns.DISPLAY_NAME} NOT LIKE '.%'",
            "${MediaStore.MediaColumns.RELATIVE_PATH} NOT LIKE '.%'",
            "${MediaStore.MediaColumns.RELATIVE_PATH} NOT LIKE '%/.%'",
        )).joinToString(" AND ")
        val args = words.flatten().flatMap { w -> List(4) { "%" + like(w) + "%" } }.toTypedArray()
        val extras = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")
            putInt(ContentResolver.QUERY_ARG_LIMIT, MAX)
        }
        return runCatching {
            ctx.contentResolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), PROJECTION, extras, signal)?.use { c ->
                val out = ArrayList<FoundFile>()
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val name = c.getString(1) ?: continue
                    val kind = when (c.getInt(3)) {
                        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> FoundFile.Kind.IMAGE
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> FoundFile.Kind.VIDEO
                        MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> FoundFile.Kind.AUDIO
                        else -> FoundFile.Kind.DOCUMENT
                    }
                    out += FoundFile(
                        uri = ContentUris.withAppendedId(collection(kind), id),
                        name = name,
                        mime = c.getString(2),
                        kind = kind,
                        modified = c.getLong(4),
                        folder = c.getString(5)?.trimEnd('/')?.takeIf { it.isNotEmpty() },
                        title = c.getString(6)?.takeIf { it.isNotBlank() },
                        artist = c.getString(7)?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING },
                        album = c.getString(8)?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING },
                        searched = listOf(1, 6, 7, 8).mapNotNull(c::getString).joinToString("\n") { lower(it) },
                    )
                }
                Answer(words, out, whole = c.count < MAX, generation)
            }
        }.getOrNull()?.takeIf { !signal.isCanceled }
    }

    /** Lower case for A to Z alone, as LIKE compares; [String.lowercase] would also match a Turkish "ı" to "I". */
    private fun lower(s: String) = String(CharArray(s.length) { i -> s[i].let { if (it in 'A'..'Z') it + 32 else it } })

    /** Media opens through its own collection, which more apps take than the general file one. */
    private fun collection(kind: FoundFile.Kind): Uri = when (kind) {
        FoundFile.Kind.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        FoundFile.Kind.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        FoundFile.Kind.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        FoundFile.Kind.DOCUMENT -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
    }

    /**
     * [word] with its accents (or Korean syllables) as single characters, as most apps save a name,
     * and split up, as a Mac does: they look the same, but the index only compares characters. And
     * without them, as names are often typed: "résumé" finds "resume.pdf". In lower case, as [lower].
     */
    private fun spellings(word: String): Set<String> =
        setOf(Normalizer.normalize(word, Normalizer.Form.NFC), Normalizer.normalize(word, Normalizer.Form.NFD),
            // A lone accent folds to nothing, which every name would match.
            AppMatch.fold(word).ifEmpty { word }).mapTo(LinkedHashSet(), ::lower)

    private fun like(w: String) = w.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    /** A thumbnail on its way, and every row waiting for it. */
    private class Load {
        val signal = CancellationSignal()
        val waiting = ArrayList<(Drawable) -> Unit>()
    }

    /**
     * A photo's or video's thumbnail, or a song's cover, delivered on the main thread; nothing for a
     * document or on failure. Returns what to call once the row is gone, which says whether that
     * stopped a load, or null when nothing is loading. Rows showing the same file share one load,
     * which stops when the last of them is gone. Main thread only.
     */
    fun thumbnail(context: Context, f: FoundFile, px: Int, done: (Drawable) -> Unit): (() -> Boolean)? {
        if (f.kind == FoundFile.Kind.DOCUMENT) return null
        val k = f.uri to f.modified
        thumbnails.get(k)?.let {
            done(it)
            return null
        }
        val load = loads.getOrPut(k) { Load().also { start(context.applicationContext, k, px, it) } }
        load.waiting += done
        return {
            load.waiting -= done
            // A finished load has left [loads], so a late call can't stop a newer one for the same file.
            (load.waiting.isEmpty() && loads.remove(k, load)).also { if (it) load.signal.cancel() }
        }
    }

    private fun start(app: Context, k: Pair<Uri, Long>, px: Int, load: Load) = lane.run({
        if (load.signal.isCanceled) null
        // A load stopped too late to matter may have left the picture here already.
        else thumbnails.get(k)
            ?: runCatching { app.contentResolver.loadThumbnail(k.first, Size(px, px), load.signal) }.getOrNull()
                ?.let { BitmapDrawable(app.resources, it) }?.also { thumbnails.put(k, it) }
    }) { d ->
        // Without a picture nothing is remembered, so the next row for this file asks again.
        if (loads.remove(k, load) && d != null) load.waiting.forEach { it(d) }
    }

    /** Opens [f] in the app that handles its type, which gets to read just this file. */
    fun open(context: Context, f: FoundFile): Boolean = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(f.uri, f.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess

    private val PROJECTION = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.MIME_TYPE,
        MediaStore.Files.FileColumns.MEDIA_TYPE,
        MediaStore.MediaColumns.DATE_MODIFIED,
        MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.TITLE,
        MediaStore.MediaColumns.ARTIST,
        MediaStore.MediaColumns.ALBUM,
    )
}
