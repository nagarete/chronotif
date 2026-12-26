// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.content.res.ColorStateList
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import app.chronotif.Act
import app.chronotif.R

/** Where a reply is typed, with its Send button, [heightDp] tall on one line: on a card and in the Preview. */
@SuppressLint("ViewConstructor")
internal class ReplyField(
    context: Context, pal: Palette, fill: Int, heightDp: Int, textSp: Float, padXDp: Int, padYDp: Int, iconPadDp: Int, lines: Int,
    /** Fully round on one line, unless it follows the Corner radius (ADR 0102). */
    radius: Float = context.dp(heightDp / 2).toFloat(), onSend: () -> Unit,
) : LinearLayout(context) {
    private val input = EditText(context)
    val send = ImageView(context)
    /** What's typed, or empty. */
    val text get() = input.text?.toString()?.trim().orEmpty()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.BOTTOM
        input.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            setTextColor(pal.text)
            setHintTextColor(pal.textSecondary)
            background = Ui.rounded(fill, radius)
            setPadding(dp(padXDp), dp(padYDp), dp(padXDp), dp(padYDp))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            maxLines = lines
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_SEND) onSend()
                id == EditorInfo.IME_ACTION_SEND
            }
        }
        send.apply {
            setImageResource(R.drawable.ic_send)
            imageTintList = ColorStateList.valueOf(pal.onAccent)
            background = Ui.rounded(pal.accent, radius)
            setPadding(dp(iconPadDp), dp(iconPadDp), dp(iconPadDp), dp(iconPadDp))
            contentDescription = context.getString(R.string.send)
            setOnClickListener { onSend() }
        }
        addView(input, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(send, Ui.lp(dp(heightDp), dp(heightDp)).apply { marginStart = dp(8) })
    }

    /** Shows what the app's reply button [a] asks for. */
    fun hint(a: Notification.Action) {
        input.hint = Act.replyInput(a)?.label ?: context.getString(R.string.reply_hint)
    }

    /** Starts an empty reply, with the keyboard up. */
    fun start() {
        input.setText("")
        input.requestFocus()
        input.post {
            context.getSystemService(InputMethodManager::class.java).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }
}
