// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import app.chronotif.R
import app.chronotif.core.Appearance
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The colour picker (ADR 0033): a colour wheel for Hue and Vividness (ADR 0071), a Shade bar
 * showing the colours it moves through, and a Hex code field (ADR 0067) beside a round swatch of
 * the colour in use. [readable] is the Accent colour's picker: Shade stays
 * within what reads on light and dark cards ([Appearance.Custom]), a typed code outside it moves
 * to the nearest shade that does, and a sample of a count and a Send button shows the colour on
 * them. Otherwise, for the edge handle's colours, Shade is HSL lightness from black to white and
 * any code is kept as typed.
 */
@SuppressLint("ViewConstructor")
class ColourPicker(
    context: Context,
    start: Appearance.Custom,
    private val readable: Boolean = true,
) : LinearLayout(context) {
    var colour: Appearance.Custom = start
        private set

    /** The colour made, as RGB. */
    val rgb: Int get() = colour.rgb and 0xFFFFFF

    private val swatch = View(context)
    private val badge = Ui.text(context, 13f, 0, bold = true, lines = 1).apply {
        text = "2"
        gravity = Gravity.CENTER
        minWidth = dp(24)
        setPadding(dp(7), dp(3), dp(7), dp(3))
    }
    private val send = Ui.text(context, 14f, 0, bold = true, lines = 1).apply {
        setText(R.string.send)
        gravity = Gravity.CENTER
        setPadding(dp(18), dp(9), dp(18), dp(9))
    }
    private val wheel = Wheel(context) { hue, vividness -> slid(colour.copy(hue = hue, vividness = vividness)) }
    private val shade = Bar(context, R.string.colour_shade, 100) { slid(colour.copy(shade = it)) }
    private val hexField = EditText(context).apply {
        setSingleLine()
        textSize = 16f
        typeface = android.graphics.Typeface.MONOSPACE
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        imeOptions = EditorInfo.IME_ACTION_DONE
        // "#" and six hex digits, nothing else; a pasted code with "#" fits too. The length is
        // counted last, so a space pasted in front doesn't push the last digit out.
        filters = arrayOf(InputFilter { src, start, end, _, _, _ ->
            val kept = src.subSequence(start, end).filter { it in "#0123456789abcdefABCDEF" }
            if (kept.length == end - start) null else kept
        }, InputFilter.LengthFilter(7))
        contentDescription = context.getString(R.string.colour_hex)
    }
    private val moved = Ui.text(context, 13f, 0, lines = 2)
    /** Set while the field is being filled from the wheel or Shade, so it isn't read back as typing. */
    private var filling = false

    /** The Shade the wheel's colours were made for: only Shade changes them, so a drag on the wheel doesn't. */
    private var wheelShade = -1

    /** The dialog theme's own secondary text colour, light or dark. */
    private val labelColour = context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorSecondary)).let {
        val colour = it.getColor(0, 0xFF808080.toInt())
        it.recycle()
        colour
    }

    init {
        setPadding(dp(24), dp(8), dp(24), dp(4))
        // On a phone held sideways the wheel alone fills the dialog, so the rest goes beside it.
        val config = resources.configuration
        val beside = config.screenHeightDp < 480 && config.screenWidthDp >= 480
        orientation = if (beside) HORIZONTAL else VERTICAL
        val controls = LinearLayout(context).apply { orientation = VERTICAL }
        if (readable) (if (beside) controls else this).addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            addView(badge, LayoutParams(-2, -2))
            addView(send, LayoutParams(-2, -2).apply { marginStart = dp(12) })
        }, LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        if (beside) {
            addView(wheel, LayoutParams(dp(208), -2))
            addView(controls, LayoutParams(0, -2, 1f).apply { marginStart = dp(24) })
        } else {
            addView(wheel, LayoutParams(-1, -2))
            addView(controls, LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        controls.addView(label(shade.label), LayoutParams(-2, -2))
        controls.addView(shade, LayoutParams(-1, dp(40)))
        controls.addView(label(R.string.colour_hex), LayoutParams(-2, -2).apply { topMargin = dp(10) })
        // The swatch sits by the code, so it stays in view while the keyboard covers the wheel.
        controls.addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(swatch, LayoutParams(dp(48), dp(48)))
            addView(hexField, LayoutParams(dp(140), -2).apply { marginStart = dp(14) })
        }, LayoutParams(-1, -2).apply { topMargin = dp(6) })
        moved.setTextColor(labelColour)
        moved.visibility = GONE
        controls.addView(moved, LayoutParams(-1, -2).apply { topMargin = dp(6) })
        hexField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) {
                if (!filling) typed(s.toString())
            }
        })
        hexField.setOnEditorActionListener { v, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) {
                fillHex()
                v.clearFocus()
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(v.windowToken, 0)
            }
            false
        }
        // Left half-typed, the field shows the colour in use again.
        hexField.setOnFocusChangeListener { _, focused -> if (!focused) fillHex() }
        showPosition()
        update()
        fillHex()
    }

    private fun label(text: Int) = Ui.text(context, 13f, labelColour, bold = true, lines = 1).apply { setText(text) }

    /** The wheel or Shade moved: the colour follows them again, dropping a typed code. */
    private fun slid(c: Appearance.Custom) {
        colour = if (readable) c.copy(exact = null)
        else c.copy(exact = Appearance.hsl(c.hue.toFloat(), c.vividness / 100f, c.shade / 100f))
        moved.visibility = GONE
        update()
        fillHex()
    }

    /** A code typed or pasted: six digits make the colour, and the wheel and Shade move to it. */
    private fun typed(text: String) {
        val code = Appearance.parseHex(text) ?: return
        colour = if (readable) {
            Appearance.Custom.nearest(code)
        } else {
            val (h, s, l) = Appearance.hslOf(code)
            Appearance.Custom((h.roundToInt()) % 360, (s * 100).roundToInt(), (l * 100).roundToInt(), exact = code)
        }
        // Moved to a readable shade: say what it became, and show it once typing is done.
        val shownAs = rgb != code
        moved.visibility = if (shownAs) VISIBLE else GONE
        if (shownAs) moved.text = context.getString(R.string.colour_hex_moved, Appearance.hex(rgb))
        showPosition()
        update()
    }

    private fun showPosition() {
        wheel.show(colour.hue, colour.vividness)
        shade.value = colour.shade
    }

    private fun fillHex() {
        filling = true
        hexField.setText(Appearance.hex(rgb))
        hexField.setSelection(hexField.text.length)
        filling = false
    }

    private fun update() {
        val rgb = colour.rgb or 0xFF000000.toInt()
        val on = Appearance.onAccent(rgb)
        swatch.background = Ui.rounded(rgb, dp(24).toFloat())
        badge.background = Ui.rounded(rgb, dp(12).toFloat())
        badge.setTextColor(on)
        send.background = Ui.rounded(rgb, dp(20).toFloat())
        send.setTextColor(on)
        // The wheel and the bar each show the colours they move through, the other held where it is.
        if (wheelShade != colour.shade) {
            wheelShade = colour.shade
            wheel.setColours(
                rim = IntArray(25) { along(colour.copy(hue = it * 15 % 360, vividness = 100)) },
                middle = along(colour.copy(vividness = 0)),
            )
        }
        shade.colours = IntArray(6) { along(colour.copy(shade = it * 20)) }
        wheel.thumbColour = rgb
        shade.thumbColour = rgb
    }

    /** What the wheel and Shade at [c] make, ignoring a typed code. */
    private fun along(c: Appearance.Custom): Int =
        if (readable) c.copy(exact = null).rgb else Appearance.hsl(c.hue.toFloat(), c.vividness / 100f, c.shade / 100f)

    /**
     * Hue around the circle from the top, Vividness from grey in the middle to full at the rim.
     * Dragging anywhere from inside the circle sets both. One node for TalkBack: adjusting it
     * changes Hue, and Vividness has its own actions.
     */
    private class Wheel(context: Context, private val onChange: (hue: Int, vividness: Int) -> Unit) : View(context) {
        private var hue = 0
        private var vividness = 0
        private var rim = intArrayOf(0, 0)
        private var middle = 0
        var thumbColour = 0
            set(v) {
                field = v
                invalidate()
            }
        private val around = Paint(Paint.ANTI_ALIAS_FLAG)
        private val outward = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val thumb = context.dp(14).toFloat()
        private val radius get() = height / 2f
        /** How far the thumb's centre goes out, so the whole thumb stays on the wheel. */
        private val reach get() = radius - thumb

        init {
            contentDescription = context.getString(R.string.colour_wheel)
            isFocusable = true
        }

        fun show(hue: Int, vividness: Int) {
            this.hue = hue
            this.vividness = vividness
            stateDescription = context.getString(R.string.colour_wheel_state, hue, vividness)
            invalidate()
        }

        fun setColours(rim: IntArray, middle: Int) {
            this.rim = rim.map { it or 0xFF000000.toInt() }.toIntArray()
            this.middle = middle and 0xFFFFFF
            makeShaders()
            invalidate()
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = MeasureSpec.getSize(widthSpec)
            setMeasuredDimension(width, minOf(width, context.dp(208)))
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = makeShaders()

        private fun makeShaders() {
            if (reach <= 0) return
            around.shader = SweepGradient(width / 2f, radius, rim, null)
            // Grey fading out over the hues: HSL at one lightness is linear in saturation, so for
            // the handle this is exact. The Accent's even brightness makes it a close match, and
            // the thumb and swatch show the exact colour.
            outward.shader = RadialGradient(width / 2f, radius, reach,
                middle or 0xFF000000.toInt(), middle, Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            // A sweep starts at three o'clock; Hue 0 is at the top.
            canvas.save()
            canvas.rotate(-90f, cx, radius)
            canvas.drawCircle(cx, radius, radius, around)
            canvas.restore()
            canvas.drawCircle(cx, radius, radius, outward)
            val angle = Math.toRadians(hue.toDouble())
            val out = reach * vividness / 100f
            drawThumb(canvas, paint, cx + out * sin(angle).toFloat(), radius - out * cos(angle).toFloat(), thumb, thumbColour)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val x = e.x - width / 2f
            val y = e.y - radius
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    // Beside the circle the dialog can still be scrolled.
                    if (e.actionMasked == MotionEvent.ACTION_DOWN && hypot(x, y) > radius) return false
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val v = (hypot(x, y) / reach * 100).roundToInt().coerceIn(0, 100)
                    // The middle has no direction, so the hue stays what it was.
                    val h = if (v == 0) hue else (Math.toDegrees(atan2(x, -y).toDouble()).roundToInt() + 360) % 360
                    set(h, v)
                }
                MotionEvent.ACTION_UP -> performClick()
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()

        private fun set(h: Int, v: Int) {
            if (h == hue && v == vividness) return
            show(h, v)
            onChange(h, v)
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = android.widget.SeekBar::class.java.name
            info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, 359f, hue.toFloat(),
            )
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            if (vividness < 100) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                R.id.colour_more_vivid, context.getString(R.string.colour_more_vivid)))
            if (vividness > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                R.id.colour_less_vivid, context.getString(R.string.colour_less_vivid)))
        }

        override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
            when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> set((hue + 15) % 360, vividness)
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> set((hue + 345) % 360, vividness)
                R.id.colour_more_vivid -> set(hue, minOf(vividness + 10, 100))
                R.id.colour_less_vivid -> set(hue, maxOf(vividness - 10, 0))
                else -> return super.performAccessibilityAction(action, arguments)
            }
            return true
        }
    }

    /** A gradient track with a ring for a thumb; dragging anywhere along it sets the value. */
    private class Bar(context: Context, val label: Int, private val max: Int, private val onChange: (Int) -> Unit) : View(context) {
        var value = 0
            set(v) {
                field = v.coerceIn(0, max)
                stateDescription = "${(field * 100f / max).roundToInt()}%"
                invalidate()
            }
        var colours: IntArray = intArrayOf(0, 0)
            set(v) {
                field = v.map { it or 0xFF000000.toInt() }.toIntArray()
                shaderFor = -1
                invalidate()
            }
        var thumbColour = 0
            set(v) {
                field = v
                invalidate()
            }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val radius = context.dp(14).toFloat()
        /** The width the track's shader was made for; -1 after the colours change. */
        private var shaderFor = -1

        init {
            contentDescription = context.getString(label)
            isFocusable = true
        }

        override fun onDraw(canvas: Canvas) {
            val inset = radius
            val cy = height / 2f
            val h = context.dp(14) / 2f
            if (shaderFor != width) {
                track.shader = LinearGradient(inset, 0f, width - inset, 0f, colours, null, Shader.TileMode.CLAMP)
                shaderFor = width
            }
            rect.set(inset - h, cy - h, width - inset + h, cy + h)
            canvas.drawRoundRect(rect, h, h, track)
            val x = inset + (width - 2 * inset) * value / max
            drawThumb(canvas, paint, x, cy, radius, thumbColour)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    // A dialog's scrolling parent would otherwise take a slightly slanted drag.
                    parent?.requestDisallowInterceptTouchEvent(true)
                    set(((e.x - radius) / (width - 2 * radius) * max).roundToInt())
                }
                MotionEvent.ACTION_UP -> performClick()
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()

        private fun set(v: Int) {
            val n = v.coerceIn(0, max)
            if (n == value) return
            value = n
            onChange(n)
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = android.widget.SeekBar::class.java.name
            info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, max.toFloat(), value.toFloat(),
            )
            if (value > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            if (value < max) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        }

        override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
            val step = (max / 20).coerceAtLeast(1)
            return when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { set(value + step); true }
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { set(value - step); true }
                else -> super.performAccessibilityAction(action, arguments)
            }
        }
    }
}

/** The ring for a thumb, filled with the colour in use: white, with a dark edge so it shows on white. */
private fun View.drawThumb(canvas: Canvas, paint: Paint, x: Float, y: Float, radius: Float, colour: Int) {
    paint.style = Paint.Style.FILL
    paint.color = colour or 0xFF000000.toInt()
    canvas.drawCircle(x, y, radius - context.dp(3), paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = context.dp(3).toFloat()
    paint.color = 0xFFFFFFFF.toInt()
    canvas.drawCircle(x, y, radius - context.dp(3), paint)
    paint.strokeWidth = context.dp(1).toFloat()
    paint.color = 0x66000000
    canvas.drawCircle(x, y, radius - context.dp(1), paint)
}
