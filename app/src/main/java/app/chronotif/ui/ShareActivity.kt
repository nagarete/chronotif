// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.chronotif.CustomActions
import app.chronotif.Prefs
import app.chronotif.R
import app.chronotif.UsageData
import app.chronotif.core.CustomAction
import app.chronotif.core.Usage

/**
 * What Chronotif's entry in Android's Share menu opens (ADR 0062): a sheet of the Custom actions
 * that take what was shared, text and links for those with `{text}` or `{url}`, a file for a
 * request whose body is `{file}`. Picking one runs it with what was shared; a reply shows on the
 * sheet. Picking is always a tap, even with one action, so a stray share sends nothing anywhere.
 */
class ShareActivity : Activity() {
    private val c by lazy { M3(this) }
    private lateinit var list: LinearLayout
    private lateinit var result: TextView
    private var text = ""
    private var file: Uri? = null
    private var running = false

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val night = when (Prefs.settingsTheme) {
            Prefs.THEME_LIGHT -> android.content.res.Configuration.UI_MODE_NIGHT_NO
            Prefs.THEME_DARK -> android.content.res.Configuration.UI_MODE_NIGHT_YES
            else -> return
        }
        applyOverrideConfiguration(android.content.res.Configuration().apply {
            uiMode = (base.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(window)
        readShare(intent)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        result = text("", 14f, color = c.text).apply {
            visibility = View.GONE
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = Ui.rounded(c.high, dp(16).toFloat())
            setTextIsSelectable(true)
        }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            val r = dp(28).toFloat()
            background = GradientDrawable().apply {
                setColor(c.drawer)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(16), dp(12), dp(16), dp(16))
            addView(View(context).apply {
                background = Ui.rounded(c.outline and 0x00FFFFFF or 0x66000000, dp(2).toFloat())
            }, LinearLayout.LayoutParams(dp(32), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(text(getString(R.string.share_title), 22f).apply { setPadding(dp(8), 0, dp(8), 0) }, Ui.lp().apply { topMargin = dp(16) })
            val shown = file?.let { getString(R.string.share_a_file) } ?: text
            addView(text(shown, 13f, color = c.textSecondary).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(8), 0, dp(8), 0)
            }, Ui.lp().apply { topMargin = dp(4) })
            addView(ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(list)
                // The weight lets a long list shrink, so a reply under it always has room.
            }, Ui.lp().apply { topMargin = dp(12); weight = 1f })
            addView(result, Ui.lp().apply { topMargin = dp(12) })
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(0x66000000)
            setOnClickListener { finish() }
            addView(sheet, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(bars.left, bars.top, bars.right, 0)
                sheet.setPadding(dp(16), dp(12), dp(16), dp(16) + bars.bottom)
                insets
            }
        }
        setContentView(root)
        // The Tutorial's Actions part shares a sample link to its sample actions (ADR 0066).
        val samples = app.chronotif.Tutorial.sampleActions(this)
        practice = samples != null
        if (samples != null) fill(samples) else CustomActions.load(this) { all -> fill(all) }
    }

    /** Opened by the Tutorial with its sample actions. */
    private var practice = false

    override fun onStart() {
        super.onStart()
        if (practice) app.chronotif.Tutorial.shown(app.chronotif.Tutorial.Surface.SHARE, true)
    }

    override fun onStop() {
        if (practice) app.chronotif.Tutorial.shown(app.chronotif.Tutorial.Surface.SHARE, false)
        super.onStop()
    }

    private fun readShare(i: Intent) {
        if (i.action != Intent.ACTION_SEND) return
        @Suppress("DEPRECATION")
        file = if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else i.getParcelableExtra(Intent.EXTRA_STREAM)
        // Only a content:// grant from the sharing app, never a file:// path or Chronotif's own
        // provider: either would let another app have Chronotif read its own private files. An
        // authority can carry a user id before an @, which Android drops when it opens the address.
        if (file?.scheme != android.content.ContentResolver.SCHEME_CONTENT ||
            file?.authority?.substringAfterLast('@')?.startsWith(packageName) == true) file = null
        // A subject beside a file is only its title.
        text = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?: if (file == null) i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty() else ""
        // Text shared with a stream beside it is still text; a stream without any is the file.
        if (text.isNotBlank()) file = null
    }

    private fun fill(all: List<CustomAction>) {
        val fits = all.filter { it.complete && if (file != null) it.takesFile else it.takesText }
        list.removeAllViews()
        if (fits.isEmpty()) {
            list.addView(text(getString(R.string.share_none), 14f, color = c.textSecondary).apply {
                setPadding(dp(8), dp(16), dp(8), dp(16))
            })
            return
        }
        fits.forEachIndexed { i, a ->
            list.addView(row(a), Ui.lp().apply { if (i > 0) topMargin = dp(4) })
        }
    }

    private fun row(a: CustomAction): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(60)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = c.pressable(c.high, dp(16).toFloat())
        val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        ActionLook.bind(context, icon, a, c.text)
        addView(icon, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(14) })
        addView(text(a.name, 16f, weight = 500).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { run(a) }
    }

    private fun run(a: CustomAction) {
        if (running) return
        running = true
        result.visibility = View.VISIBLE
        result.setTextColor(c.textSecondary)
        result.text = getString(R.string.action_running, a.name)
        if (app.chronotif.Tutorial.runSample(this, a, text, shared = true, ::ran)) return
        UsageData.count(Usage.Count.CUSTOM_ACTION_SHARE)
        CustomActions.run(this, a, text, file, ::ran)
    }

    private fun ran(ran: CustomActions.Ran) {
        running = false
        when (ran) {
            CustomActions.Ran.Opened -> finish()
            is CustomActions.Ran.Answer -> {
                if (isFinishing || isDestroyed) return
                result.setTextColor(if (ran.ok) c.text else c.error)
                result.text = getString(R.string.action_answer, ran.title, ran.text)
            }
        }
    }

    private fun text(s: CharSequence, sp: Float, weight: Int = 400, color: Int = c.text) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (weight != 400) typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        setTextColor(color)
    }
}
