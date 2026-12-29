// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.chronotif.core.Chinese
import app.chronotif.core.Definitions
import app.chronotif.core.Japanese
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread

/**
 * The dictionaries behind Definitions (ADR 0026, ADR 0112): Open English WordNet, JMdict and
 * CC-CEDICT, built into SQLite by `tools/definitions/` and published as release assets. None is
 * downloaded until its switch in *Settings → Search → Finds* is turned on, and the request carries
 * nothing typed: it's the same file for everyone, checked against its [sha256] before it's used.
 *
 * Turned on, the download starts at once on any network, since the user just asked for it; a
 * failure retries in a job. A newer [version] shipped in an app update waits for Wi-Fi with the
 * battery not low, and the older file keeps answering until the new one is in place. A backup restored
 * with it on has no file, and waits the same way.
 */
enum class Dictionary(
    val language: Definitions.Language,
    val version: String,
    private val sha256: String,
    /** The compressed size, for progress when the server sends no length. */
    val downloadBytes: Long,
    /** What the file takes once in place, for Settings to say. */
    val installedBytes: Long,
    /** The schema its build script writes; a file with another is refused. */
    private val schema: String,
    private val jobId: Int,
    private val folder: String,
) {
    ENGLISH(Definitions.Language.ENGLISH, "oewn-2025", "569b17ce9862885351fc1a30e073d434466014081e979151a5ce6ba408082c9d",
        6_090_602L, 14_770_176L, schema = "1", jobId = 3, folder = "definitions"),
    JAPANESE(Definitions.Language.JAPANESE, "jmdict-2026-12-28", "0f5a559cc2821c2b56ceaf55f0dd42570188d692e9114e95f2372ce8e8b14518",
        14_051_373L, 31_395_840L, schema = "2", jobId = 4, folder = "definitions-ja"),
    CHINESE(Definitions.Language.CHINESE, "cedict-2026-12-28", "bbcf40b73e18f4df1d064b373644bc65f408a81b7021c5eccbd7a64c30009d86",
        8_147_025L, 16_908_288L, schema = "2", jobId = 5, folder = "definitions-zh");

    private val file = "definitions-$version.db"
    /** Where the file comes from; tests point it elsewhere so they never reach the network. */
    internal var source = "https://github.com/nagarete/chronotif/releases/download/definitions-$version/$file.gz"

    /** Its switch. */
    var on: Boolean
        get() = when (this) {
            ENGLISH -> Prefs.definitions
            JAPANESE -> Prefs.definitionsJapanese
            CHINESE -> Prefs.definitionsChinese
        }
        set(v) = when (this) {
            ENGLISH -> Prefs.definitions = v
            JAPANESE -> Prefs.definitionsJapanese = v
            CHINESE -> Prefs.definitionsChinese = v
        }

    /** The switch was turned on on this phone, not by a restored backup, which waits for Wi-Fi to download (ADR 0030). */
    var asked: Boolean
        get() = when (this) {
            ENGLISH -> Prefs.definitionsAsked
            JAPANESE -> Prefs.definitionsJapaneseAsked
            CHINESE -> Prefs.definitionsChineseAsked
        }
        set(v) = when (this) {
            ENGLISH -> Prefs.definitionsAsked = v
            JAPANESE -> Prefs.definitionsJapaneseAsked = v
            CHINESE -> Prefs.definitionsChineseAsked = v
        }

    enum class State { OFF, DOWNLOADING, FAILED, READY }

    @Volatile private var downloading = false
    @Volatile private var cancelled = false
    /** 0 to 100 while [downloading]. */
    @Volatile var progress = 0
        private set
    private val waiting = ArrayList<(Boolean) -> Unit>()

    /** Guards [db], which [lookup] reads on Search's lane and [turnOff] closes on the main thread. */
    private val lock = Any()
    private var db: SQLiteDatabase? = null
    private var dbFile: File? = null

    private fun dir(context: Context) = File(context.noBackupFilesDir, folder)
    private fun current(context: Context) = File(dir(context), file)

    /** The newest dictionary file on the phone, which may be an older version while a new one waits for Wi-Fi. Disk reads: not on the main thread. */
    private fun installed(context: Context): File? {
        val now = current(context)
        val found = if (now.isFile) now else dir(context).listFiles { f -> f.isFile && f.name.startsWith("definitions-") && f.name.endsWith(".db") }
            ?.maxByOrNull { it.lastModified() }
        have = found != null
        scanned = true
        return found
    }

    /** What [installed] last found, so [state] needn't touch the disk on the main thread. */
    @Volatile private var have = false
    @Volatile private var scanned = false

    /**
     * Main thread: off, getting the file, waiting to try again with nothing to answer from, or
     * answering. Before the first look at the disk it says ready; a lookup then finds out.
     */
    fun state(): State = when {
        !on -> State.OFF
        have || !scanned -> State.READY
        downloading -> State.DOWNLOADING
        else -> State.FAILED
    }

    companion object {
        private const val TAG = "Dictionary"
        private val main = Handler(Looper.getMainLooper())
        private val watchers = LinkedHashSet<() -> Unit>()

        fun of(language: Definitions.Language): Dictionary = entries.first { it.language == language }

        fun ofJob(id: Int): Dictionary? = entries.firstOrNull { it.jobId == id }

        /** Called on the main thread when any dictionary's [state] or [progress] changes. */
        fun watch(w: () -> Unit) {
            watchers += w
        }

        fun unwatch(w: () -> Unit) {
            watchers -= w
        }

        private fun changed() = main.post { watchers.toList().forEach { it() } }
    }

    /**
     * Turns it on and starts the download now, on any network. A job on any network backs
     * it up: it joins the download under way, finishes it if Chronotif is closed first, and tries
     * again after a failure.
     */
    fun turnOn(context: Context) {
        on = true
        asked = true
        cancelled = false
        val app = context.applicationContext
        download(app) {}
        schedule(app, waits = false)
        changed()
    }

    /** Turns it off and deletes the dictionary; the caller has asked the user first. */
    fun turnOff(context: Context) {
        on = false
        asked = false
        cancelled = true
        val app = context.applicationContext
        app.getSystemService(JobScheduler::class.java).cancel(jobId)
        close()
        have = false
        Background.run { dir(app).deleteRecursively() }
        changed()
    }

    /**
     * On every app start: with it on but this version's file missing, gets it in a job;
     * with it off, clears anything left behind. Cheap; runs off the main thread.
     */
    fun sync(context: Context) {
        val app = context.applicationContext
        Background.run {
            if (!on) {
                if (dir(app).exists()) dir(app).deleteRecursively()
                return@run
            }
            if (installed(app) == current(app)) return@run
            // An older version still answers, and after a restored backup nobody just asked (ADR 0030),
            // so both can wait for Wi-Fi.
            schedule(app, waits = installed(app) != null || !asked)
        }
    }

    private fun schedule(context: Context, waits: Boolean) {
        val job = JobInfo.Builder(jobId, ComponentName(context, DictionaryJob::class.java))
            .setRequiredNetworkType(if (waits) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setRequiresBatteryNotLow(waits)
            .setPersisted(false)
            .build()
        runCatching { context.getSystemService(JobScheduler::class.java).schedule(job) }
    }

    /**
     * Downloads this version's file unless one is under way, then tells [done] on the main thread
     * whether it's in place. Every caller waiting on the same download is told.
     */
    fun download(context: Context, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        synchronized(waiting) {
            waiting += done
            if (downloading) return
            downloading = true
        }
        cancelled = false
        progress = 0
        // Checked on the background lane, after any deletion asked for just before (turned off, then on again).
        Background.run {
            val target = current(app)
            if (target.isFile && readable(target)) {
                have = true
                finish(true)
            } else {
                // The disk has been looked at: with no older file to answer from, [state] says it's downloading.
                have = installed(app)?.let(::readable) == true
                changed()
                thread(name = folder) {
                    finish(runCatching { fetch(app) }.onFailure { Log.w(TAG, "Couldn't download $version", it) }.getOrDefault(false))
                }
            }
        }
    }

    private fun finish(ok: Boolean) {
        val tell = synchronized(waiting) {
            downloading = false
            waiting.toList().also { waiting.clear() }
        }
        main.post { tell.forEach { it(ok) } }
        changed()
    }

    /** Ends a download under way; JobScheduler calls for it when the job's network goes. */
    fun stop() {
        cancelled = true
    }

    /** Streams the gzipped file to disk, checking its hash on the way, then swaps it in. */
    private fun fetch(context: Context): Boolean {
        val dir = dir(context).apply { mkdirs() }
        val part = File(dir, "$file.part")
        val c = URL(source).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "Chronotif/${AppVersion.name}")
        try {
            if (c.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: downloadBytes
            val sha = MessageDigest.getInstance("SHA-256")
            var read = 0L
            val counted = object : java.io.FilterInputStream(c.inputStream) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (cancelled) throw IOException("cancelled")
                    val n = super.read(b, off, len)
                    if (n > 0) {
                        read += n
                        val p = (read * 100 / total).toInt().coerceIn(0, 99)
                        if (p != progress) {
                            progress = p
                            changed()
                        }
                    }
                    return n
                }
            }
            DigestInputStream(counted.buffered(64 * 1024), sha).use { digest ->
                GZIPInputStream(digest, 64 * 1024).use { gz -> part.outputStream().use { gz.copyTo(it, 64 * 1024) } }
            }
            val got = sha.digest().joinToString("") { "%02x".format(it) }
            if (got != sha256) throw IOException("SHA-256 mismatch: $got")
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            c.disconnect()
        }
        if (!readable(part) || cancelled || !on) {
            part.delete()
            return false
        }
        val target = current(context)
        synchronized(lock) {
            close()
            if (!part.renameTo(target)) return false
        }
        // Older versions go once this one is in place.
        dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
        progress = 100
        have = true
        return true
    }

    /** The file opens and has the schema this version reads. */
    private fun readable(f: File): Boolean = runCatching {
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { d ->
            d.rawQuery("SELECT value FROM meta WHERE name = 'schema'", null).use { it.moveToFirst() && it.getString(0) == schema }
        }
    }.getOrDefault(false)

    private fun close() = synchronized(lock) {
        db?.close()
        db = null
        dbFile = null
    }

    /** The open dictionary, opened on first use and again when a newer file replaces it. Call under [lock]. */
    private fun open(context: Context): SQLiteDatabase? {
        val file = installed(context) ?: return null
        if (db != null && dbFile == file) return db
        db?.close()
        db = runCatching {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        }.onFailure { Log.w(TAG, "Couldn't open $version", it) }.getOrNull()
        dbFile = file
        return db
    }

    /**
     * [word]'s meanings, or of the word it's a form of (geese → goose, ran → run, 食べました → 食べる).
     * English has one word for it at most; Japanese and Chinese several, the likeliest first. Reads
     * the database, so never on the main thread: Search calls it on its lane.
     */
    fun lookup(context: Context, word: String): List<Definitions.Found> {
        if (!on) return emptyList()
        synchronized(lock) {
            val d = open(context) ?: return emptyList()
            return runCatching {
                if (this == ENGLISH) listOfNotNull(find(d, word)) else glosses(d, word)
            }.onFailure { Log.w(TAG, "Lookup failed", it) }.getOrDefault(emptyList())
        }
    }

    // --- Japanese and Chinese (ADR 0112)

    /** A row of `entry`: a word with one reading. */
    private class Gloss(val id: Long, val word: String, val other: String?, val reading: String?, val kinds: List<String>, val senses: String)

    private fun glosses(d: SQLiteDatabase, typed: String): List<Definitions.Found> {
        val spelledOut = Definitions.spelledOut(typed)
        val keys = when {
            !spelledOut -> listOf(Definitions.glossKey(typed))
            this == JAPANESE -> Japanese.kana(typed)
            else -> listOf(Chinese.pinyinKey(typed)).filter { it.isNotEmpty() }
        }
        val direct = keys.flatMap { filed(d, it, Definitions.WORDS) }.distinctBy { it.id }
        val out = direct.mapTo(ArrayList()) { found(typed, it, inflected = false) }
        // A tone typed picks its word out of all that sound alike without one.
        if (this == CHINESE && spelledOut) out.sortByDescending { it.reading != null && Chinese.sameTones(typed, it.reading) }
        // した is 舌 and a form of する, so kana gets both; romaji found as it is stays at that, or an English word would bring up more.
        if (this == JAPANESE && (direct.isEmpty() || !spelledOut)) {
            val seen = direct.mapTo(HashSet()) { it.id }
            for (base in keys.flatMap(Japanese::bases)) {
                if (out.size >= Definitions.WORDS) break
                filed(d, base.form, Definitions.WORDS).filter { base.kind.code in it.kinds && seen.add(it.id) }
                    .mapTo(out) { found(typed, it, inflected = true) }
            }
        }
        return out.take(Definitions.WORDS)
    }

    private fun filed(d: SQLiteDatabase, form: String, most: Int): List<Gloss> =
        d.rawQuery("SELECT id, word, other, reading, kinds, senses FROM form JOIN entry USING (id) WHERE form = ? ORDER BY rank, id LIMIT $most",
            arrayOf(form)).use { c ->
            buildList {
                while (c.moveToNext()) add(Gloss(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4).split(' '), c.getString(5)))
            }
        }

    private fun found(typed: String, g: Gloss, inflected: Boolean): Definitions.Found {
        val senses = g.senses.split('\n').map { line ->
            Definitions.Pos.of(line.substringBefore('\t')) to Definitions.Sense(line.substringAfter('\t'), null)
        }
        // Someone who typed the traditional spelling reads that one.
        val traditional = this == CHINESE && g.other != null && Definitions.glossKey(typed) == Definitions.glossKey(g.other)
        val word = if (traditional) g.other!! else g.word
        return Definitions.Found(typed, word,
            // The dictionary's own order, which puts the common meanings first whatever part of speech they are.
            senses.groupBy({ it.first }, { it.second }).map { (pos, of) -> Definitions.Entry(word, pos, null, of) },
            language, g.reading, if (traditional) g.word else g.other, inflected)
    }

    // --- English

    private fun find(d: SQLiteDatabase, word: String): Definitions.Found? {
        val key = Definitions.key(word)
        entries(d, key)?.let { return Definitions.Found(word, it.first().word, it) }
        val listed = d.rawQuery("SELECT key FROM form WHERE form = ?", arrayOf(key)).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        // WordNet spells abbreviations with a final dot (etc., p.m.), which the asked word has lost.
        for (base in listed + "$key." + Definitions.bases(key)) {
            entries(d, base)?.let { return Definitions.Found(word, it.first().word, it) }
        }
        return null
    }

    /** Every part of speech filed under [key], in the card's order, or null when there's none. */
    private fun entries(d: SQLiteDatabase, key: String): List<Definitions.Entry>? {
        class Row(val word: String, val pos: Definitions.Pos, val ipa: String?, val synsets: List<Long>)
        val rows = d.rawQuery("SELECT word, pos, ipa, senses FROM word WHERE key = ?", arrayOf(key)).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val pos = Definitions.Pos.of(c.getString(1)) ?: continue
                    add(Row(c.getString(0), pos, c.getString(2), c.getString(3).split(',').mapNotNull { it.toLongOrNull() }))
                }
            }
        }
        if (rows.isEmpty()) return null
        val ids = rows.flatMap { it.synsets }.distinct()
        val senses = HashMap<Long, Definitions.Sense>(ids.size)
        // SQLite allows 999 parameters; a word has a few dozen senses at most.
        ids.chunked(500).forEach { chunk ->
            d.rawQuery("SELECT id, definition, example FROM synset WHERE id IN (${chunk.joinToString(",") { "?" }})",
                chunk.map { it.toString() }.toTypedArray()).use { c ->
                while (c.moveToNext()) senses[c.getLong(0)] = Definitions.Sense(c.getString(1), c.getString(2))
            }
        }
        // The same spelling as a noun and a verb are one row each; "a" and "s" adjectives were merged by the build.
        val merged = rows.groupBy { it.pos }.map { (pos, same) ->
            Definitions.Entry(same.first().word, pos, same.firstNotNullOfOrNull { it.ipa },
                same.flatMap { it.synsets }.distinct().mapNotNull { senses[it] })
        }.filter { it.senses.isNotEmpty() }
        return Definitions.order(merged).ifEmpty { null }
    }
}

/** Gets a dictionary in the background: after a failed download, or a new version on Wi-Fi. */
class DictionaryJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val dictionary = Dictionary.ofJob(params.jobId)?.takeIf { it.on } ?: return false
        dictionary.download(this) { ok -> jobFinished(params, !ok && dictionary.on) }
        return true
    }

    // True: cut short by losing Wi-Fi or the network, it tries again when the constraints hold.
    override fun onStopJob(params: JobParameters): Boolean {
        val dictionary = Dictionary.ofJob(params.jobId) ?: return false
        dictionary.stop()
        return dictionary.on
    }
}
