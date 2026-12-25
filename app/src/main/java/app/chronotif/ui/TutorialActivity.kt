// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.chronotif.R
import app.chronotif.Tutorial

/**
 * The tutorial screen: the current step's card, for the steps that happen outside the Panel
 * (opening it), and where a part ends. While it's shown, a [Tutorial] run is on and the Panel
 * opens with the samples; leaving it with the Panel closed ends the run.
 */
class TutorialActivity : Activity() {

    companion object {
        private const val EXTRA_PART = "part"
        private const val EXTRA_FROM_START = "from_start"
        private const val STATE_FINISHED = "finished"

        fun intent(context: Context, part: Tutorial.Part, fromStart: Boolean = false): Intent =
            Intent(context, TutorialActivity::class.java)
                .putExtra(EXTRA_PART, part.name)
                .putExtra(EXTRA_FROM_START, fromStart)
    }

    /** The part on screen: the one asked for, then whichever the run moves on to. */
    private var part = Tutorial.Part.NOTIFICATIONS
    /** [part] was finished here: kept past the run's end, so coming back shows its finished card. */
    private var finished = false
    private lateinit var title: TextView
    private val follow: () -> Unit = {
        Tutorial.run?.let {
            part = it.part
            finished = it.finished
            title.setText(it.part.title)
        }
    }

    /** Light or dark as Settings, which it opens from. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        applyOverrideConfiguration(Ui.settingsNight(base) ?: return)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(window)
        val c = M3(this)
        window.decorView.setBackgroundColor(c.surface)
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (c.dark) 0 else light, light)
        part = (savedInstanceState?.getString(EXTRA_PART) ?: intent.getStringExtra(EXTRA_PART))
            ?.let { runCatching { Tutorial.Part.valueOf(it) }.getOrNull() } ?: part
        finished = savedInstanceState?.getBoolean(STATE_FINISHED) ?: false
        Tutorial.start(this, part, fromStart = savedInstanceState == null && intent.getBooleanExtra(EXTRA_FROM_START, false),
            finished = finished)

        // One bar, as on a Settings page (ADR 0097), and the card at the bottom, where the Panel and
        // the lock-screen stand-in keep it too, so it stays put as they come and go.
        title = Ui.text(this, 24f, c.text).apply {
            typeface = Typeface.create(Typeface.DEFAULT, 500, false)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setText(part.title)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(16), 0)
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_arrow_back)
                imageTintList = ColorStateList.valueOf(c.text)
                scaleType = ImageView.ScaleType.CENTER
                background = c.pressable(0, dp(24).toFloat())
                contentDescription = getString(R.string.tutorial_leave)
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(title, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(FrameLayout(context).apply {
                setPadding(dp(12), dp(12), dp(12), dp(12))
                clipToPadding = false // The card's shadow falls on the margin.
                addView(TutorialGuide(context, inPanel = false) { finish() }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            })
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, Ui.lp(h = dp(64)))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
        Tutorial.addListener(follow)
    }

    override fun onStart() {
        super.onStart()
        // Back after the run ended (the Panel closed while this screen was away): carry on where it was.
        if (Tutorial.run == null) Tutorial.start(this, part, finished = finished)
        Tutorial.shown(Tutorial.Surface.SCREEN, true)
    }

    override fun onResume() {
        super.onResume()
        Tutorial.recheck(this)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString(EXTRA_PART, part.name)
        out.putBoolean(STATE_FINISHED, finished)
    }

    override fun onDestroy() {
        Tutorial.removeListener(follow)
        super.onDestroy()
    }

    override fun onStop() {
        Tutorial.shown(Tutorial.Surface.SCREEN, false)
        super.onStop()
    }
}
