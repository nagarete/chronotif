// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.Manifest
import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * The picture behind the lock-clock preview in *Settings → Lock screen* (ADR 0054): a picture the
 * user picked, else the phone's own lock wallpaper when Chronotif may read it, else none and the
 * preview keeps its stand-in. Everything here decodes off the main thread, scaled to the preview.
 */
object PreviewWallpaper {
    /** The picked copy's longest side: sharp in the preview, small on disk. */
    private const val SAVED_PX = 1280

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Kept out of backups: it's a copy of someone's own photo, and only this phone's preview needs it. */
    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "lock-preview-wallpaper.jpg")

    fun picked(ctx: Context) = file(ctx).exists()

    /**
     * Whether Android lets Chronotif read the wallpaper. Since Android 13 that takes All files
     * access, which only the build with Search's Find files declares (ADR 0023).
     */
    fun readable(ctx: Context): Boolean = if (Build.VERSION.SDK_INT >= 33) {
        Files.allFilesBuild(ctx) && runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    } else {
        ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED ||
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    }

    /** Hands [done] the picture to show, no longer than [maxPx] on its longest side, or null for the stand-in. */
    fun load(ctx: Context, maxPx: Int, done: (Bitmap?) -> Unit) {
        val app = ctx.applicationContext
        io.execute {
            val f = file(app)
            val b = (if (f.exists()) decode(ImageDecoder.createSource(f), maxPx) else null)
                ?: if (readable(app)) lockWallpaper(app, maxPx) else null
            main.post { done(b) }
        }
    }

    /** Keeps a scaled-down copy of the picture at [uri], so the preview needn't hold on to the photo. */
    fun save(ctx: Context, uri: Uri, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        io.execute {
            val ok = runCatching {
                val b = decode(ImageDecoder.createSource(app.contentResolver, uri), SAVED_PX, software = true)!!
                val tmp = File(app.noBackupFilesDir, "lock-preview-wallpaper.tmp")
                tmp.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                tmp.renameTo(file(app))
            }.getOrDefault(false)
            main.post { done(ok) }
        }
    }

    fun clear(ctx: Context, done: () -> Unit) {
        val app = ctx.applicationContext
        io.execute {
            file(app).delete()
            main.post(done)
        }
    }

    /**
     * Android's photo picker, which needs no permission. It's in Android 13, and comes to 11 and 12
     * through a system update; without it, any app that can pick an image.
     */
    @SuppressLint("InlinedApi")
    fun pickIntent(): Intent =
        if (Build.VERSION.SDK_INT >= 33 || SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2) {
            Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
        } else {
            Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        }

    /**
     * The lock screen's own wallpaper, or the home one when the lock screen shares it (Android
     * then has no separate lock file). A live wallpaper gives null.
     */
    @SuppressLint("MissingPermission")
    private fun lockWallpaper(ctx: Context, maxPx: Int): Bitmap? = runCatching {
        val wm = WallpaperManager.getInstance(ctx)
        val live = if (Build.VERSION.SDK_INT >= 34) wm.getWallpaperInfo(WallpaperManager.FLAG_LOCK) else wm.wallpaperInfo
        if (live != null) return null
        val pfd = wm.getWallpaperFile(WallpaperManager.FLAG_LOCK) ?: wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)
        if (pfd != null) return decode(ImageDecoder.createSource { AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH) }, maxPx)
        // The phone's built-in wallpaper has no file; Android hands it over only whole, as a drawable.
        val d = (if (Build.VERSION.SDK_INT >= 34) wm.getDrawable(WallpaperManager.FLAG_LOCK) else null)
            ?: wm.drawable ?: wm.builtInDrawable ?: return null
        val scale = min(1f, maxPx / max(d.intrinsicWidth, d.intrinsicHeight).toFloat())
        val w = (d.intrinsicWidth * scale).toInt()
        val h = (d.intrinsicHeight * scale).toInt()
        if (w <= 0 || h <= 0) return null
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            d.setBounds(0, 0, w, h)
            d.draw(android.graphics.Canvas(it))
        }
    }.onFailure { android.util.Log.w("Chronotif", "Couldn't read the wallpaper", it) }.getOrNull()

    private fun decode(source: ImageDecoder.Source, maxPx: Int, software: Boolean = false): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val scale = min(1f, maxPx / max(info.size.width, info.size.height).toFloat())
            if (scale < 1f) {
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
            // Only a software bitmap can be compressed to a file; one just for showing stays on the GPU.
            if (software) decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()
}
