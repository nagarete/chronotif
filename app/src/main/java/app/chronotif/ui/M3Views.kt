// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.chronotif.R

// The pieces Settings and the screens around it share, in their Material 3 look.

/** Text in Settings' look; its lines stand a little apart unless [spacing] says otherwise. */
internal fun M3.label(
    context: Context, s: CharSequence, sp: Float, weight: Int = 400, color: Int = text, spacing: Float = 1.1f,
) = TextView(context).apply {
    text = s
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    if (weight != 400) typeface = Typeface.create(Typeface.DEFAULT, weight, false)
    setTextColor(color)
    setLineSpacing(0f, spacing)
}

/** A round icon button, made to be laid out 48 dp square; TalkBack reads [name]. */
internal fun M3.iconButton(context: Context, icon: Int, name: Int, color: Int = text, onTap: () -> Unit) = ImageView(context).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(color)
    scaleType = ImageView.ScaleType.CENTER
    background = pressable(0, dp(24).toFloat())
    contentDescription = context.getString(name)
    setOnClickListener { onTap() }
}

/** A pill-shaped button: filled for the thing to do next, tonal otherwise. */
internal fun M3.pill(context: Context, s: CharSequence, filled: Boolean, onTap: () -> Unit) = label(context, s, 14f, weight = 600).apply {
    gravity = Gravity.CENTER
    minHeight = dp(40)
    setPadding(dp(20), 0, dp(20), 0)
    paintPill(this, filled)
    setOnClickListener { onTap() }
}

/** Makes a [pill] filled or tonal. */
internal fun M3.paintPill(pill: TextView, filled: Boolean) {
    pill.setTextColor(if (filled) onPrimary else text)
    pill.background = pressable(if (filled) primary else highest, pill.dp(20).toFloat())
}

/** [views] side by side as [M3.segment]s of one width, picked by tapping one. */
internal fun M3.segments(context: Context, views: List<TextView>, selected: Int, onPick: (Int) -> Unit) = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    dividerDrawable = GradientDrawable().apply { setSize(dp(4), 0) }
    showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    fun paint(at: Int) = views.forEachIndexed { i, v -> segment(v, i == at) }
    paint(selected)
    views.forEachIndexed { i, v ->
        v.setOnClickListener { paint(i); onPick(i) }
        addView(v, LinearLayout.LayoutParams(0, -1, 1f))
    }
}

/** The field that searches a list of apps, for [appSearchBar]. */
internal fun M3.appSearchField(context: Context) = EditText(context).apply {
    background = null
    hint = context.getString(R.string.app_levels_search)
    setHintTextColor(textSecondary)
    setTextColor(this@appSearchField.text)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    isSingleLine = true
    imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    setPadding(0, 0, 0, 0)
}

/** The bar around [field], which a tap anywhere on it types in; the field stops [end] short of the bar's end. */
internal fun M3.appSearchBar(context: Context, field: EditText, end: Int = 0) = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    background = Ui.rounded(high, dp(26).toFloat())
    addView(ImageView(context).apply {
        setImageResource(R.drawable.ic_search)
        imageTintList = ColorStateList.valueOf(textSecondary)
        scaleType = ImageView.ScaleType.CENTER
    }, LinearLayout.LayoutParams(dp(48), -1).apply { marginStart = dp(4) })
    addView(field, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = end })
    setOnClickListener {
        field.requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
    }
}
