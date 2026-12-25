// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import kotlin.math.roundToInt

/**
 * An adaptive app icon with its layers already drawn, looking exactly as the system draws it. The
 * system's own drawable draws them in software on the main thread again each time a view showing
 * it is hidden and shown, which is every Panel open. Make it off the main thread.
 */
class DrawnIcon(icon: AdaptiveIconDrawable, metrics: DisplayMetrics, maxPx: Int) : Drawable() {
    private val layers: Bitmap
    /** The system's icon shape. Cut as it's drawn, so its edge is sharp at every size. */
    private val mask: Path
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        // An ImageView draws an adaptive icon at its own size and scales the result, so this is as sharp.
        val w = icon.intrinsicWidth.takeIf { it > 0 } ?: maxPx
        val h = icon.intrinsicHeight.takeIf { it > 0 } ?: maxPx
        val scale = minOf(1f, maxPx / maxOf(w, h).toFloat())
        // Not a hardware bitmap: those can't be drawn on a software canvas, and each one holds a file descriptor.
        layers = Bitmap.createBitmap(
            metrics, (w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
        )
        icon.setBounds(0, 0, layers.width, layers.height)
        mask = Path(icon.iconMask)
        val canvas = Canvas(layers)
        canvas.drawColor(Color.BLACK)
        icon.background?.draw(canvas)
        icon.foreground?.draw(canvas)
        paint.shader = BitmapShader(layers, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / layers.width.toFloat(), bounds.height() / layers.height.toFloat())
        canvas.drawPath(mask, paint)
        canvas.restoreToCount(save)
    }

    override fun getIntrinsicWidth() = layers.width
    override fun getIntrinsicHeight() = layers.height
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
