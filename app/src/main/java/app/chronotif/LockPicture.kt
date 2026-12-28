// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.view.WindowManager
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A Lock setup's own picture, drawn by the lock-screen view behind everything (ADR 0064).
 *
 * Picking one keeps a copy already cropped to the screen's shape and no bigger than the screen, so
 * a wake only decodes it, never scales it. The picture of the setup in use stays decoded between
 * wakes (one screen-sized bitmap, in graphics memory rather than the app's heap), so the view shows
 * it in its first frame and a wake is no slower than with the phone's wallpaper. It goes when
 * another setup is put in use, when the screen changes size, and when memory runs short, and is
 * decoded again on the next wake, fading in. All file work runs on [lane].
 */
object LockPicture {
    private val lane = Lane("chronotif-lock-picture")

    /** The decoded picture and the setup it belongs to, touched on the main thread only. */
    private var kept: Bitmap? = null
    private var keptId = 0
    /** Bumped whenever the kept picture goes, so a decode started before can't put back a stale one. */
    private var version = 0

    /** Kept out of backups: it's a copy of someone's own photo, sized for this phone's screen. */
    fun file(ctx: Context, id: Int) = File(ctx.noBackupFilesDir, "lock-setup-$id.jpg")

    private fun tmp(ctx: Context, id: Int) = File(ctx.noBackupFilesDir, "lock-setup-$id.tmp")

    /** The picture of setup [id] if it's decoded already, for the view's first frame. Main thread. */
    fun ready(id: Int): Bitmap? = kept.takeIf { keptId == id }

    /**
     * Hands [done] setup [id]'s picture, decoding it off the main thread unless it's [ready]. It's
     * kept only if nothing dropped the kept picture meanwhile, and only while [id] is still in use
     * with its picture on, so a slow decode for one setup never lands over another's.
     */
    fun load(ctx: Context, id: Int, done: (Bitmap?) -> Unit) {
        ready(id)?.let { return done(it) }
        val app = ctx.applicationContext
        val v = version
        lane.run({ decode(file(app, id)) }) { b ->
            if (b != null && v == version && id == Prefs.lockSetup && Prefs.lockPicture) keep(app, id, b)
            done(b)
        }
    }

    /**
     * Setup [id]'s picture no wider than [maxW], for a preview: the switcher's pages and the
     * preview in Settings. It isn't kept; the one in use comes from [ready] when it's decoded.
     */
    fun small(ctx: Context, id: Int, maxW: Int, done: (Bitmap?) -> Unit) {
        ready(id)?.let { return done(it) }
        val app = ctx.applicationContext
        lane.run({
            val f = file(app, id)
            if (!f.exists()) null else runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, info, _ ->
                    if (info.size.width > maxW) d.setTargetSize(maxW, (info.size.height * maxW / info.size.width.toFloat()).toInt().coerceAtLeast(1))
                }
            }.getOrNull()
        }, done)
    }

    /** Keeps [b] as setup [id]'s decoded picture. Internal for tests, whose ImageDecoder can't read files. */
    internal fun keep(ctx: Context, id: Int, b: Bitmap) {
        kept = b
        keptId = id
        keptScreen = screen(ctx.applicationContext)
    }

    /** Decodes the picture of the setup in use ahead of the next wake, if it has one. */
    fun warm(ctx: Context) {
        if (Prefs.lockPicture && ready(Prefs.lockSetup) == null) load(ctx, Prefs.lockSetup) {}
    }

    /** The upright screen size the kept picture was decoded on. */
    private var keptScreen: Pair<Int, Int>? = null

    /**
     * After a configuration change: a new display size or an unfolded screen lets go of the kept
     * picture, decoded for the old screen, so the next wake decodes it afresh. Turning the phone
     * keeps it, since the upright size is the same.
     */
    fun screenChanged(ctx: Context) {
        val now = screen(ctx.applicationContext)
        if (keptScreen != null && keptScreen != now) drop()
        keptScreen = now
    }

    /** Lets go of the decoded picture; the next wake decodes it again. */
    fun drop() {
        kept = null
        version++
    }

    /**
     * Keeps a copy of the image at [uri] as setup [id]'s picture: scaled to cover the screen and
     * cropped to it, as Android fits a wallpaper, never decoded bigger than that. A transparent
     * image is laid on black, as Android shows one as a wallpaper. Hands [done] false, and keeps
     * nothing, when it can't be read or the setup was removed meanwhile.
     */
    fun save(ctx: Context, id: Int, uri: Uri, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val (w, h) = screen(app)
        if (keptId == id) drop()
        lane.run({ write(app, id, w, h) { ImageDecoder.createSource(app.contentResolver, uri) } }) { ok ->
            // Removed while it was being written: nothing may keep its file.
            if (ok && LockSetups.all().none { it.id == id }) {
                delete(app, id)
                done(false)
                return@run
            }
            if (keptId == id) drop()
            done(ok)
        }
    }

    /** Decodes, crops and writes; on the lane. Internal for tests, which pass a file source. */
    internal fun write(app: Context, id: Int, w: Int, h: Int, source: () -> ImageDecoder.Source): Boolean {
        val tmp = tmp(app, id)
        return runCatching {
            val out = ImageDecoder.decodeBitmap(source()) { d, info, _ ->
                val fit = fit(info.size.width, info.size.height, w, h)
                d.setTargetSize(fit.first, fit.second)
                // Only the part that shows is decoded into memory, so a long panorama costs no more than the screen.
                d.crop = fit.third
                // Compressing needs the pixels in memory, not on the GPU.
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val opaque = if (out.hasAlpha()) onBlack(out) else out
            // With storage full, compress returns false rather than throwing.
            tmp.outputStream().use { check(opaque.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            if (opaque !== out) opaque.recycle()
            out.recycle()
            check(tmp.renameTo(file(app, id)))
            true
        }.onFailure {
            android.util.Log.w("Chronotif", "Couldn't keep the lock picture", it)
            tmp.delete()
        }.getOrDefault(false)
    }

    /** Gives setup [to] a copy of setup [from]'s picture, for a setup added as a copy. [done] gets whether it worked. */
    fun copy(ctx: Context, from: Int, to: Int, done: (Boolean) -> Unit = {}) {
        val app = ctx.applicationContext
        lane.run({ runCatching { file(app, from).copyTo(file(app, to), overwrite = true) }.isSuccess }, done)
    }

    /** Deletes setup [id]'s picture, after any write for it already on the lane. */
    fun delete(ctx: Context, id: Int, done: () -> Unit = {}) {
        val app = ctx.applicationContext
        if (keptId == id) drop()
        lane.run({
            file(app, id).delete()
            tmp(app, id).delete()
        }) { done() }
    }

    /** The ids of the setups with a picture on this phone. Reads the disk. */
    fun kept(ctx: Context): Set<Int> = ctx.noBackupFilesDir.list().orEmpty().mapNotNullTo(HashSet()) { FILE.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }

    private val FILE = Regex("""lock-setup-(\d+)\.jpg""")

    /** Deletes the pictures of setups that an import left out: nothing would ever show or remove them. */
    fun keepOnly(ctx: Context, ids: Set<Int>) {
        val app = ctx.applicationContext
        lane.run { for (id in kept(app)) if (id !in ids) file(app, id).delete() }
    }

    /** The screen's size held upright: the lock-screen view is always portrait. */
    private fun screen(ctx: Context): Pair<Int, Int> {
        val b = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return minOf(b.width(), b.height()) to max(b.width(), b.height())
    }

    /**
     * For an image [iw] × [ih] and a screen [w] × [h]: the size to decode it at (covering the
     * screen, never larger than the image) and the middle part of that size to keep, in the
     * screen's shape.
     */
    internal fun fit(iw: Int, ih: Int, w: Int, h: Int): Triple<Int, Int, Rect> {
        val scale = max(w / iw.toFloat(), h / ih.toFloat()).coerceAtMost(1f)
        val tw = (iw * scale).roundToInt().coerceAtLeast(1)
        val th = (ih * scale).roundToInt().coerceAtLeast(1)
        val shape = w / h.toFloat()
        val cw: Int
        val ch: Int
        if (tw / th.toFloat() > shape) {
            ch = th
            cw = (th * shape).roundToInt().coerceIn(1, tw)
        } else {
            cw = tw
            ch = (tw / shape).roundToInt().coerceIn(1, th)
        }
        val left = (tw - cw) / 2
        val top = (th - ch) / 2
        return Triple(tw, th, Rect(left, top, left + cw, top + ch))
    }

    private fun onBlack(b: Bitmap): Bitmap = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        c.drawColor(Color.BLACK)
        c.drawBitmap(b, 0f, 0f, null)
    }

    /** Already no bigger than the screen, so it's decoded as it is, into graphics memory where Android allows. */
    private fun decode(f: File): Bitmap? =
        if (!f.exists()) null else runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) }.getOrNull()
}
