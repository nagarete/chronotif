// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/** Something laid over a window's content that Back goes to first: the Preview, the image viewer, Search. */
interface Overlay {
    fun close()

    /** What Back does to it; most overlays just close. */
    fun back() = close()

    companion object {
        /** Hands Back to the topmost overlay in [view]'s window; false if there was none. */
        fun dismissTop(view: View): Boolean {
            val root = view.rootView as? ViewGroup ?: return false
            for (i in root.childCount - 1 downTo 0) {
                val o = root.getChildAt(i) as? Overlay ?: continue
                o.back()
                return true
            }
            return false
        }
    }
}

/**
 * An [Overlay] that fills its window: it fades in and out, takes Back ahead of the window, and
 * once closing takes no touches. With [blursBehind] what sits behind in the same window is blurred
 * while it's up, from Android 12.
 */
abstract class OverlayView(context: Context, private val blursBehind: Boolean = false) : FrameLayout(context), Overlay {
    protected var closing = false
        private set
    /** Where the fade in starts: above 0 when it took the place of one still fading out. */
    protected var fadeFrom = 0f
    private val onBack = if (Build.VERSION.SDK_INT >= 33) OnBackInvokedCallback { back() } else null
    private val blurred = ArrayList<View>()

    init {
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
    }

    /** It starts to close; called once. */
    protected open fun onClosing() {}

    /** It has faded out and left the window. */
    protected open fun onClosed() {}

    final override fun close() {
        if (closing) return
        closing = true
        onClosing()
        animate().alpha(0f).setDuration(Motion.ms(150)).withEndAction {
            (parent as? ViewGroup)?.removeView(this)
            onClosed()
        }.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (blursBehind) blurBehind()
        alpha = fadeFrom
        animate().alpha(1f).setDuration(Motion.ms(150)).start()
        requestApplyInsets()
        if (Build.VERSION.SDK_INT >= 33) {
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, onBack!!)
        }
    }

    private fun blurBehind() {
        val parent = parent as? ViewGroup ?: return
        if (Build.VERSION.SDK_INT < 31) return
        val blur = RenderEffect.createBlurEffect(dp(24).toFloat(), dp(24).toFloat(), Shader.TileMode.CLAMP)
        for (i in 0 until parent.childCount) {
            val v = parent.getChildAt(i)
            if (v === this || v is Overlay) continue
            v.setRenderEffect(blur)
            blurred += v
        }
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 31) blurred.forEach { it.setRenderEffect(null) }
        blurred.clear()
        if (Build.VERSION.SDK_INT >= 33) findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(onBack!!)
        super.onDetachedFromWindow()
    }

    /** Once closing, nothing in it reacts: its content may already be one the screen can't show. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = closing || super.dispatchTouchEvent(ev)

    // Up to Android 15, Back arrives as a key: 13 to 15 use the callback only for apps that opt in.
    @SuppressLint("GestureBackNavigation")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) back()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
