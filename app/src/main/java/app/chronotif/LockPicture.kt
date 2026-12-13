// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import java.io.File
import kotlin.math.max

/**
 * A Lock setup's own picture, drawn by the lock-screen view behind everything (ADR 0064).
 *
 * Picking one keeps a copy already cropped to the screen's shape and size, so a wake only decodes
 * it, never scales it. The picture of the setup in use stays decoded between wakes (one
 * screen-sized bitmap, in graphics memory rather than the app's heap), so the view shows it in its
 * first frame and a wake is no slower than with the phone's wallpaper. It goes when memory runs
 * short and is decoded again on the next wake, fading in. All file work runs on [lane].
 */
object LockPicture {
    private val lane = Lane("chronotif-lock-picture")
    private val main = Handler(Looper.getMainLooper())

    /** The decoded picture and the setup it belongs to, touched on the main thread only. */
    private var kept: Bitmap? = null
    private var keptId = 0
    /** Bumped whenever a picture changes or goes, so a decode started before can't put back a stale one. */
    private var version = 0

    /** Kept out of backups: it's a copy of someone's own photo, sized for this phone's screen. */
    fun file(ctx: Context, id: Int) = File(ctx.noBackupFilesDir, "lock-setup-$id.jpg")

    /** The picture of setup [id] if it's decoded already, for the view's first frame. Main thread. */
    fun ready(id: Int): Bitmap? = kept.takeIf { keptId == id }

    /** Hands [done] setup [id]'s picture, decoding it off the main thread unless it's [ready]. */
    fun load(ctx: Context, id: Int, done: (Bitmap?) -> Unit) {
        ready(id)?.let { return done(it) }
        val app = ctx.applicationContext
        val v = version
        lane.run({ decode(file(app, id)) }) { b ->
            if (b != null && v == version) {
                kept = b
                keptId = id
            }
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

    /** Decodes the picture of the setup in use ahead of the next wake, if it has one. */
    fun warm(ctx: Context) {
        if (Prefs.lockPicture && ready(Prefs.lockSetup) == null) load(ctx, Prefs.lockSetup) {}
    }

    /** Lets go of the decoded picture; the next wake decodes it again. */
    fun drop() {
        kept = null
        version++
    }

    /**
     * Keeps a copy of the image at [uri] as setup [id]'s picture: scaled to cover the screen and
     * cropped to it, as Android fits a wallpaper.
     */
    fun save(ctx: Context, id: Int, uri: Uri, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val (w, h) = screen(app)
        drop()
        lane.run({
            runCatching {
                val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { d, info, _ ->
                    val scale = max(w / info.size.width.toFloat(), h / info.size.height.toFloat()).coerceAtMost(1f)
                    if (scale < 1f) d.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(w.coerceAtMost(info.size.width)),
                        (info.size.height * scale).toInt().coerceAtLeast(h.coerceAtMost(info.size.height)),
                    )
                    // Cropping and compressing need the pixels in memory, not on the GPU.
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val cut = crop(src, w, h)
                val tmp = File(app.noBackupFilesDir, "lock-setup-$id.tmp")
                tmp.outputStream().use { cut.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                if (cut !== src) cut.recycle()
                src.recycle()
                tmp.renameTo(file(app, id))
            }.onFailure { android.util.Log.w("Chronotif", "Couldn't keep the lock picture", it) }.getOrDefault(false)
        }) { ok ->
            drop()
            done(ok)
        }
    }

    /** Gives setup [to] a copy of setup [from]'s picture, for a setup added as a copy. */
    fun copy(ctx: Context, from: Int, to: Int, done: () -> Unit = {}) {
        val app = ctx.applicationContext
        lane.run({ runCatching { file(app, from).copyTo(file(app, to), overwrite = true) } }) { done() }
    }

    fun delete(ctx: Context, id: Int, done: () -> Unit = {}) {
        val app = ctx.applicationContext
        if (keptId == id) drop()
        lane.run({ file(app, id).delete() }) { done() }
    }

    /** The screen's size held upright: the lock-screen view is always portrait. */
    private fun screen(ctx: Context): Pair<Int, Int> {
        val b = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return minOf(b.width(), b.height()) to max(b.width(), b.height())
    }

    /** The middle of [b] in the shape [w] × [h], at most that size. */
    private fun crop(b: Bitmap, w: Int, h: Int): Bitmap {
        val target = w / h.toFloat()
        val cw: Int
        val ch: Int
        if (b.width / b.height.toFloat() > target) {
            ch = b.height
            cw = (ch * target).toInt().coerceAtMost(b.width)
        } else {
            cw = b.width
            ch = (cw / target).toInt().coerceAtMost(b.height)
        }
        val cut = Bitmap.createBitmap(b, (b.width - cw) / 2, (b.height - ch) / 2, cw, ch)
        if (cw <= w) return cut
        return Bitmap.createScaledBitmap(cut, w, h, true).also { if (it !== cut && cut !== b) cut.recycle() }
    }

    /** Already the screen's size, so it's decoded as it is, into graphics memory where Android allows. */
    private fun decode(f: File): Bitmap? =
        if (!f.exists()) null else runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) }.getOrNull()
}
