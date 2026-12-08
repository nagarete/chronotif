// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import app.chronotif.R
import app.chronotif.core.Appearance

// The rows Settings' pages are made of, added to the page's open group ([SetupActivity.target]).

internal fun SetupActivity.text(s: CharSequence, sp: Float, weight: Int = 400, secondary: Boolean = false) =
    TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (weight != 400) typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        setTextColor(if (secondary) c.textSecondary else c.text)
        setLineSpacing(0f, 1.1f)
    }

internal fun SetupActivity.gap(top: Int) = Ui.lp().apply { topMargin = dp(top) }

/**
 * Rows joined into one [SettingGroup], under an optional heading. The helpers called in [block]
 * add their rows to it.
 */
internal fun SetupActivity.group(heading: Int? = null, block: () -> Unit): SettingGroup {
    if (heading != null) body.addView(text(getString(heading), 14f, weight = 600).apply {
        setTextColor(c.primary)
        setPadding(dp(16), 0, dp(16), 0)
    }, gap(24))
    val g = SettingGroup(this, c)
    body.addView(g, gap(if (heading != null) 10 else 16))
    target = g
    block()
    target = body
    return g
}

/** Small print between groups. */
internal fun SetupActivity.footnote(s: CharSequence, top: Int = 12) {
    body.addView(text(s, 13f, secondary = true).apply { setPadding(dp(4), 0, dp(4), 0) }, gap(top))
}

/**
 * A row: optional [title], optional [desc], then [content] below or [trailing] beside them.
 * Settings' search finds a titled row once it's listed in res/xml/settings_search.xml, where
 * SettingsSearchTest expects every one.
 */
internal fun SetupActivity.item(
    title: Int?,
    desc: CharSequence? = null,
    trailing: View? = null,
    content: View? = null,
    onClick: (() -> Unit)? = null,
): LinearLayout {
    val texts = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        if (title != null) addView(text(getString(title), 16f, weight = 500))
        if (desc != null) addView(text(desc, 13.5f, secondary = true), if (title != null) gap(3) else Ui.lp())
    }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        minimumHeight = dp(56)
        if (title != null) tag = title
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            if (trailing != null) addView(trailing, Ui.lp(-2).apply { marginStart = dp(16) })
        }, Ui.lp())
        if (content != null) addView(content, gap(if (title != null || desc != null) 12 else 0))
        if (onClick != null) setOnClickListener { onClick() }
    }
    target.addView(row, Ui.lp())
    return row
}

/** The arrow at the end of a row that opens a page of its own. */
internal fun SetupActivity.chevron() = ImageView(this).apply {
    setImageResource(R.drawable.ic_chevron_end)
    imageTintList = ColorStateList.valueOf(c.textSecondary)
    scaleType = ImageView.ScaleType.CENTER
    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
}

/**
 * A row that opens [to], a page of this section, with [summary] saying how it's set, kept in step
 * as settings change. It's the page's way in, not a setting, so search finds the page instead.
 */
internal fun SetupActivity.link(title: Int, to: SetupActivity.Page, summary: () -> String?): LinearLayout {
    val row = item(title, "", trailing = chevron()) { go(to) }
    row.tag = to
    val desc = ((row.getChildAt(0) as LinearLayout).getChildAt(0) as LinearLayout).getChildAt(1) as TextView
    refreshers += {
        val s = summary()
        desc.text = s
        desc.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
    }
    return row
}

/** A pill-shaped button: filled for the thing to do next, tonal otherwise. */
internal fun SetupActivity.button(label: CharSequence, filled: Boolean, onClick: () -> Unit) = text(label, 14f, weight = 600).apply {
    gravity = Gravity.CENTER
    minHeight = dp(40)
    setPadding(dp(20), 0, dp(20), 0)
    setTextColor(if (filled) c.onPrimary else c.text)
    background = c.pressable(if (filled) c.primary else c.highest, dp(20).toFloat())
    setOnClickListener { onClick() }
}

internal fun SetupActivity.styleButton(b: TextView, filled: Boolean) {
    b.setTextColor(if (filled) c.onPrimary else c.text)
    b.background = c.pressable(if (filled) c.primary else c.highest, dp(20).toFloat())
}

internal fun SetupActivity.toggle(title: Int, desc: Int?, value: () -> Boolean, onChange: (Boolean) -> Unit): M3Switch {
    val sw = M3Switch(this, c)
    sw.setChecked(value(), animate = false)
    val row = item(title, desc?.let { getString(it) }, trailing = sw)
    row.accessibilityDelegate = M3Switch.RowAccessibility(sw)
    row.setOnClickListener {
        sw.setChecked(!sw.isChecked, animate = true)
        onChange(sw.isChecked)
        changed()
    }
    // Kept in step with the setting, which a permission taken away may change.
    refreshers += { if (sw.isChecked != value()) sw.setChecked(value(), animate = true) }
    return sw
}

/**
 * A permission Chronotif asks for elsewhere, with a button that opens it. [granted] null means
 * Android can't tell us, so the button just opens the page.
 */
internal fun SetupActivity.permission(
    title: Int,
    desc: Int,
    granted: (() -> Boolean)?,
    broken: () -> Boolean = { false },
    onClick: () -> Unit,
): View {
    val button = button("", filled = true, onClick)
    val row = item(title, getString(desc), trailing = button)
    val refresh = {
        if (granted == null) {
            button.setText(R.string.open)
            styleButton(button, filled = false)
        } else {
            // Stays tappable when granted: ROMs can drop a grant (or the binding) behind
            // our back, and the settings screen is the only way to repair it.
            val ok = granted() && !broken()
            button.setText(when {
                !granted() -> R.string.grant
                broken() -> R.string.reconnect
                else -> R.string.granted
            })
            styleButton(button, filled = !ok)
        }
    }
    refresh()
    refreshers += refresh
    return row
}

/**
 * A setup step: a check once [done], else a button that does it. A [broken] step (done but not
 * working) gets the button back, and [hint] explains what's wrong.
 */
internal fun SetupActivity.step(
    title: Int,
    desc: Int,
    done: () -> Boolean,
    broken: () -> Boolean = { false },
    hint: () -> String? = { null },
    onClick: () -> Unit,
) {
    val mark = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER }
    val titleView = text(getString(title), 16f, weight = 500)
    val descView = text("", 13.5f, secondary = true)
    val hintView = text("", 13f, secondary = true)
    val action = button(getString(R.string.allow), filled = true, onClick)
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(16), dp(14), dp(18), dp(14))
        tag = title
        addView(mark, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(1) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleView)
            addView(descView, gap(3))
            addView(hintView, gap(6))
            addView(action, gap(12).apply { width = -2 })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        // Done stays tappable: ROMs drop grants, and their settings page is where to fix it.
        setOnClickListener { onClick() }
    }
    target.addView(row, Ui.lp())
    refreshers += {
        val ok = done() && !broken()
        mark.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (ok) setColor(c.goodContainer) else setStroke(dp(2), if (broken()) c.error else c.outline)
        }
        mark.setImageResource(if (ok) R.drawable.ic_check else 0)
        mark.imageTintList = ColorStateList.valueOf(c.good)
        descView.text = if (ok) getString(R.string.step_allowed) else getString(desc)
        descView.setTextColor(if (ok) c.good else c.textSecondary)
        val h = if (ok) null else hint()
        hintView.text = h
        hintView.visibility = if (h == null) View.GONE else View.VISIBLE
        action.visibility = if (ok) View.GONE else View.VISIBLE
        action.setText(if (broken()) R.string.reconnect else R.string.allow)
    }
}

/**
 * A checklist's card: [done] of [total] on a ring, the steps left (or "All set"), [next] under
 * them, and [extra] (a button) below. Tapping it runs [onClick].
 */
internal fun SetupActivity.progressCard(
    done: () -> Int,
    total: Int,
    next: () -> String,
    extra: View? = null,
    onClick: (() -> Unit)? = null,
): View {
    val ring = ProgressRing(this)
    val title = text("", 17f, weight = 600).apply { setTextColor(c.onPrimaryContainer) }
    val desc = text("", 13.5f).apply { setTextColor(c.onPrimaryContainer); alpha = 0.85f }
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = c.pressable(c.primaryContainer, dp(28).toFloat())
        addView(ring, LinearLayout.LayoutParams(dp(60), dp(60)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(desc, gap(4))
            if (extra != null) addView(extra, gap(12).apply { width = -2 })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(16) })
        if (onClick != null) {
            addView(chevron().apply { imageTintList = ColorStateList.valueOf(c.onPrimaryContainer) },
                LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(8) })
            setOnClickListener { onClick() }
        }
    }
    body.addView(card, gap(16))
    refreshers += {
        val n = done()
        val left = total - n
        ring.set(n, total, c.onPrimaryContainer)
        title.text = if (left == 0) getString(R.string.setup_all_set)
        else resources.getQuantityString(R.plurals.setup_steps_left, left, left)
        desc.text = next()
    }
    return card
}

/** A pick of one, picked by tapping it. Notifies [onPick]. */
internal fun SetupActivity.choose(views: List<View>, selected: Int, style: (View, Boolean) -> Unit, onPick: (Int) -> Unit) {
    views.forEachIndexed { i, v ->
        style(v, i == selected)
        v.setOnClickListener {
            views.forEachIndexed { j, w -> style(w, j == i) }
            onPick(i)
            changed()
        }
    }
}

/** Two or three options joined into a button group, the picked one a filled pill with a check. */
internal fun SetupActivity.segmented(title: Int, labels: List<String>, selected: Int, note: String? = null, onPick: (Int) -> Unit): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        dividerDrawable = GradientDrawable().apply { setSize(dp(2), 0) }
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    }
    val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    val full = dp(20).toFloat()
    val tight = dp(6).toFloat()
    val check = getDrawable(R.drawable.ic_check)!!.mutate()
    val views = labels.map { l ->
        text(l, 14f, weight = 500).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            minHeight = dp(40)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            compoundDrawablePadding = dp(4)
        }.also { row.addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }
    }
    fun radii(i: Int, picked: Boolean): FloatArray {
        if (picked) return FloatArray(8) { full }
        val first = if (rtl) i == labels.size - 1 else i == 0
        val last = if (rtl) i == 0 else i == labels.size - 1
        val l = if (first) full else tight
        val r = if (last) full else tight
        return floatArrayOf(l, l, r, r, r, r, l, l)
    }
    choose(views, selected, { v, on ->
        val i = views.indexOf(v)
        v.background = c.pressable(if (on) c.primary else c.highest, radii(i, on))
        (v as TextView).setTextColor(if (on) c.onPrimary else c.text)
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(if (on) check else null, null, null, null)
        v.compoundDrawableTintList = ColorStateList.valueOf(c.onPrimary)
        v.isSelected = on
    }, onPick)
    return item(title, note, content = row).also { labelStyle(it, title) }
}

/** Options as tiles in [columns], each with an optional picture above its name, one picked. */
internal fun SetupActivity.tiles(
    title: Int,
    options: List<Pair<String, (() -> View)?>>,
    columns: Int,
    selected: Int,
    note: String? = null,
    onPick: (Int) -> Unit,
): View {
    val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val views = options.map { (name, picture) ->
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(12), dp(6), dp(12))
            minimumHeight = dp(52)
            picture?.let { addView(it(), LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(6) }) }
            addView(text(name, 13f, weight = 500).apply {
                gravity = Gravity.CENTER
                maxLines = 3
            })
        }
    }
    choose(views, selected, { v, on ->
        v.background = c.pressable(if (on) c.primaryContainer else c.high, dp(if (on) 22 else 14).toFloat())
        ((v as LinearLayout).getChildAt(v.childCount - 1) as TextView).setTextColor(if (on) c.onPrimaryContainer else c.text)
        v.isSelected = on
    }, onPick)
    views.chunked(columns).forEachIndexed { r, chunk ->
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (col in 0 until columns) {
            val v = chunk.getOrNull(col) ?: View(this)
            row.addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { if (col > 0) marginStart = dp(6) })
        }
        grid.addView(row, gap(if (r == 0) 0 else 6))
    }
    return item(title, note, content = grid).also { labelStyle(it, title) }
}

/** The width a row's content has: the screen, less the home list beside it and the margins. */
internal fun SetupActivity.rowRoom() =
    resources.displayMetrics.widthPixels - (if (wide) homeWidth else 0) - dp(32 + 36)

/** Colour dots, wrapping to fit; a null colour is "none", drawn struck through. */
internal fun SetupActivity.swatches(title: Int, colours: List<Int?>, names: List<Int>, selected: Int, onPick: (Int) -> Unit): View {
    val size = dp(40)
    val gapPx = dp(6)
    val perRow = (rowRoom() / (size + gapPx)).coerceAtLeast(3)
    val views = colours.mapIndexed { i, col -> Swatch(this, col, c.high, c.primary).apply { contentDescription = getString(names[i]) } }
    choose(views, selected, { v, on -> (v as Swatch).picked = on; v.isSelected = on }, onPick)
    val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    views.chunked(perRow).forEachIndexed { r, chunk ->
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chunk.forEach { row.addView(it, LinearLayout.LayoutParams(size, size).apply { marginEnd = gapPx }) }
        grid.addView(row, gap(if (r == 0) 0 else 4))
    }
    return item(title, null, content = grid).also { labelStyle(it, title) }
}

/** A thick Material 3 slider; [label] replaces the title with one that shows the value. */
internal fun SetupActivity.slider(
    title: Int, max: Int, progress: Int, label: ((Int) -> String)? = null, onDone: (() -> Unit)? = null,
    onChange: (Int) -> Unit,
): View {
    val bar = SeekBar(this).apply {
        this.max = max
        this.progress = progress
        val r = dp(8).toFloat()
        progressDrawable = LayerDrawable(arrayOf(
            Ui.rounded(if (c.dark) c.highest else c.primaryContainer, r),
            ClipDrawable(Ui.rounded(c.primary, r), Gravity.START, ClipDrawable.HORIZONTAL),
        )).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
        // A narrow bar with a gap either side, cut out of the track.
        thumb = InsetDrawable(GradientDrawable().apply {
            setColor(c.primary)
            cornerRadius = dp(2).toFloat()
            setSize(dp(4), dp(40))
        }, dp(6), 0, dp(6), 0)
        splitTrack = true
        minHeight = dp(16)
        maxHeight = dp(16)
        setPadding(dp(8), 0, dp(8), 0)
        background = null
    }
    val row = item(title, null, content = bar).also { labelStyle(it, title) }
    val titleView = (row.getChildAt(0) as LinearLayout).getChildAt(0).let { (it as LinearLayout).getChildAt(0) as TextView }
    if (label != null) titleView.text = label(progress)
    bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
            if (!fromUser) return
            if (label != null) titleView.text = label(p)
            onChange(p)
            Panel.drop()
        }
        override fun onStartTrackingTouch(s: SeekBar) {}
        override fun onStopTrackingTouch(s: SeekBar) {
            changed()
            onDone?.invoke()
        }
    })
    return row
}

/** A control's title reads as a small label over it, so the control is what stands out. */
internal fun SetupActivity.labelStyle(row: View, title: Int) {
    val texts = ((row as LinearLayout).getChildAt(0) as LinearLayout).getChildAt(0) as LinearLayout
    (texts.getChildAt(0) as TextView).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(c.textSecondary)
    }
    row.tag = title
}

/**
 * Greys out a setting that the Card finish has set aside, leaving its note readable so it
 * can say why.
 */
internal fun unavailable(row: View) {
    fun off(v: View) {
        v.isEnabled = false
        v.isClickable = false
        if (v is ViewGroup) for (i in 0 until v.childCount) off(v.getChildAt(i))
    }
    off(row)
    val content = (row as ViewGroup).getChildAt(row.childCount - 1)
    content.alpha = 0.38f
}

/** One colour dot; picked, it's ringed in the accent colour. Made in code only. */
@android.annotation.SuppressLint("ViewConstructor")
internal class Swatch(context: Context, private val colour: Int?, private val empty: Int, private val accent: Int) : View(context) {
    var picked = false
        set(v) {
            field = v
            invalidate()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        background = Ui.pressable(0, context.dp(20).toFloat(), 0x22808080)
    }

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val r = c - context.dp(6)
        paint.style = Paint.Style.FILL
        paint.color = colour?.let { it or 0xFF000000.toInt() } ?: empty
        canvas.drawCircle(c, c, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dp(1).toFloat()
        paint.color = 0x55808080
        canvas.drawCircle(c, c, r, paint)
        if (colour == null) {
            // None: struck through.
            paint.strokeWidth = context.dp(2).toFloat()
            paint.color = 0xFF808088.toInt()
            val d = r * 0.7f
            canvas.drawLine(c - d, c + d, c + d, c - d, paint)
        }
        if (picked) {
            paint.strokeWidth = context.dp(2).toFloat()
            paint.color = accent
            canvas.drawCircle(c, c, c - context.dp(2), paint)
        }
    }
}

/** The colour picker's dot: a colour wheel, or the colour made with it, ringed, once picked. Made in code only. */
@android.annotation.SuppressLint("ViewConstructor")
internal class RainbowSwatch(context: Context, private val accent: Int) : View(context) {
    var custom: Int? = null
        set(v) {
            field = v
            invalidate()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wheel = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        background = Ui.pressable(0, context.dp(20).toFloat(), 0x22808080)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val colours = IntArray(13) { Appearance.hsl(it * 30f, 0.85f, 0.55f) or 0xFF000000.toInt() }
        wheel.shader = android.graphics.SweepGradient(w / 2f, h / 2f, colours, null)
    }

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val r = c - context.dp(6)
        canvas.drawCircle(c, c, r, wheel)
        val chosen = custom
        if (chosen != null) {
            paint.style = Paint.Style.FILL
            paint.color = chosen or 0xFF000000.toInt()
            canvas.drawCircle(c, c, r * 0.62f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = context.dp(2).toFloat()
            paint.color = accent
            canvas.drawCircle(c, c, c - context.dp(2), paint)
        }
    }
}
