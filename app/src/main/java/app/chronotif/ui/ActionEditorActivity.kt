// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.chronotif.CustomActions
import app.chronotif.Launchables
import app.chronotif.R
import app.chronotif.core.ActionLines
import app.chronotif.core.CustomAction
import app.chronotif.core.HandleAction

/**
 * Settings → Actions → a Custom action (ADR 0060): its name and kind, what the kind needs, its
 * Search keyword and whether it's a favourite. Save keeps it; Try runs it as it's set up now,
 * with no text, so a request can be tried before it's saved. Back with unsaved changes asks first.
 */
class ActionEditorActivity : Activity() {
    private val c by lazy { M3(this) }
    private lateinit var body: LinearLayout
    private lateinit var kindBox: LinearLayout
    private lateinit var result: TextView
    private lateinit var save: TextView
    private var all: List<CustomAction> = emptyList()
    /** The action as it's been edited so far; [saved] is as it was opened. */
    private var draft = CustomAction(CustomActions.newId(), "", CustomAction.Kind.LINK)
    private var saved: CustomAction? = null
    private var isNew = true
    /** The library is read and the page built, so [draft] is what's on screen. */
    private var ready = false
    /** The draft from before Android made this screen again, until [ready]: as it was, or sealed. */
    private var kept: CustomAction? = null
    private var keptSealed: String? = null

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        applyOverrideConfiguration(Ui.settingsNight(base) ?: return)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.edgeToEdge(window)
        window.decorView.setBackgroundColor(c.surface)
        val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (c.dark) 0 else light, light)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(32))
        }
        val page = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        save = pill(getString(R.string.save), filled = true) { save() }.apply {
            // The library is read off the main thread; saving before it's read would write this
            // action alone over all the others.
            isEnabled = false
            alpha = 0.4f
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(12), dp(8))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_arrow_back)
                imageTintList = ColorStateList.valueOf(c.text)
                scaleType = ImageView.ScaleType.CENTER
                background = Ui.pressable(0, dp(24).toFloat(), c.ripple)
                contentDescription = getString(R.string.close)
                setOnClickListener { leave() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(save, Ui.lp(-2))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, Ui.lp())
            addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
                insets
            }
        }
        setContentView(root)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { leave() }
        }
        // Dark mode or a text size change hands the draft straight over; after Android closed
        // Chronotif it comes back from the saved state.
        @Suppress("DEPRECATION")
        kept = lastNonConfigurationInstance as? CustomAction
        keptSealed = savedInstanceState?.getString(DRAFT)
        val sealed = keptSealed
        if (kept == null && sealed != null) CustomActions.unseal(sealed) {
            kept = it
            load()
        } else load()
    }

    private fun load() {
        val id = kept?.id ?: intent.getStringExtra(EXTRA_ID)
        CustomActions.load(this) { list ->
            all = list
            save.isEnabled = true
            save.alpha = 1f
            list.firstOrNull { it.id == id }?.let {
                draft = it
                saved = it
                isNew = false
            }
            kept?.let { draft = it }
            ready = true
            build()
        }
    }

    @Deprecated("Activity API")
    override fun onRetainNonConfigurationInstance(): Any? = if (ready) draft else kept

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // A change of configuration hands the draft over as it is, and an unchanged one is read from
        // the library again, so the keystore works here only for a draft that would be lost. Android
        // wants the state before this returns, and the screen is already out of sight.
        if (!isChangingConfigurations) outState.putString(DRAFT, if (!ready) keptSealed else if (changed()) CustomActions.seal(draft) else null)
    }

    private fun build() {
        body.removeAllViews()
        body.addView(text(getString(if (isNew) R.string.action_new else R.string.action_edit), 30f, weight = 500).apply {
            setPadding(dp(4), dp(4), dp(4), 0)
        }, Ui.lp())
        group {
            field(R.string.action_name, draft.name, hint = getString(R.string.action_name_hint), single = true) { draft = draft.copy(name = it) }
        }
        heading(R.string.action_kind)
        body.addView(kindTiles(), gap(10))
        kindBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(kindBox, Ui.lp())
        buildKind()
        heading(R.string.action_in_search)
        group {
            field(R.string.action_keyword, draft.keyword, hint = getString(R.string.action_keyword_hint), single = true) {
                draft = draft.copy(keyword = it.trim())
            }
            val sw = M3Switch(this, c).apply { setChecked(draft.favourite, animate = false) }
            row(R.string.action_favourite, getString(R.string.action_favourite_desc), trailing = sw).apply {
                accessibilityDelegate = M3Switch.RowAccessibility(sw)
                setOnClickListener {
                    sw.setChecked(!sw.isChecked, animate = true)
                    draft = draft.copy(favourite = sw.isChecked)
                }
            }
        }
        footnote(getString(R.string.action_template_note))
        result = text("", 14f).apply {
            visibility = View.GONE
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = Ui.rounded(c.high, dp(16).toFloat())
            setTextIsSelectable(true)
        }
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pill(getString(R.string.action_try), filled = false) { tryIt() })
            if (!isNew) addView(pill(getString(R.string.action_delete), filled = false) { delete() }.apply {
                setTextColor(c.error)
            }, Ui.lp(-2).apply { marginStart = dp(8) })
        }, gap(20))
        body.addView(result, gap(12))
    }

    /** The fields of [draft]'s kind. Switching kind keeps what was typed in the others. */
    private fun buildKind() {
        kindBox.removeAllViews()
        target = kindBox
        when (draft.kind) {
            CustomAction.Kind.APP -> group {
                appRow()
                field(R.string.action_app_link, draft.target, hint = getString(R.string.action_app_link_hint), single = true, uri = true) {
                    draft = draft.copy(target = it)
                }
                field(R.string.action_extras, ActionLines.format(draft.extras, '='), hint = getString(R.string.action_extras_hint)) {
                    draft = draft.copy(extras = ActionLines.parse(it, '='))
                }
            }
            CustomAction.Kind.LINK -> group {
                field(R.string.action_url, draft.target, hint = getString(R.string.action_url_hint), single = true, uri = true) {
                    draft = draft.copy(target = it)
                }
            }
            CustomAction.Kind.PLACE -> group {
                field(R.string.action_place, draft.target, hint = getString(R.string.action_place_hint), single = true) {
                    draft = draft.copy(target = it)
                }
                choice(R.string.action_travel, CustomAction.Travel.entries.map { getString(travelLabel(it)) },
                    draft.travel.ordinal) { draft = draft.copy(travel = CustomAction.Travel.entries[it]) }
            }
            CustomAction.Kind.NETWORK -> group {
                choice(R.string.action_check, CustomAction.Check.entries.map { getString(checkLabel(it)) },
                    draft.check.ordinal) { draft = draft.copy(check = CustomAction.Check.entries[it]) }
            }
            CustomAction.Kind.REQUEST -> group {
                choice(R.string.action_method, METHODS, METHODS.indexOf(draft.method).coerceAtLeast(0)) {
                    draft = draft.copy(method = METHODS[it])
                }
                field(R.string.action_url, draft.target, hint = getString(R.string.action_request_url_hint), single = true, uri = true) {
                    draft = draft.copy(target = it)
                    cleartext?.visibility = if (plain(it)) View.VISIBLE else View.GONE
                }
                // Headers saved sealed that this phone can't open stay as stored until they're typed again.
                val note = getString(if (draft.sealedHeaders != null) R.string.action_headers_unreadable else R.string.action_headers_desc)
                field(R.string.action_headers, ActionLines.format(draft.headers, ':'), hint = getString(R.string.action_headers_hint),
                    note = note) {
                    draft = draft.copy(headers = ActionLines.parse(it, ':'), sealedHeaders = null)
                }
                field(R.string.action_body, draft.body, hint = getString(R.string.action_body_hint)) { draft = draft.copy(body = it) }
            }
            CustomAction.Kind.BROADCAST -> group {
                field(R.string.action_intent, draft.target, hint = getString(R.string.action_intent_hint), single = true) {
                    draft = draft.copy(target = it.trim())
                }
                field(R.string.action_package, draft.pkg, hint = getString(R.string.action_package_hint), single = true) {
                    draft = draft.copy(pkg = it.trim())
                    anyApp?.visibility = if (draft.pkg.isBlank()) View.VISIBLE else View.GONE
                }
                field(R.string.action_extras, ActionLines.format(draft.extras, '='), hint = getString(R.string.action_extras_hint)) {
                    draft = draft.copy(extras = ActionLines.parse(it, '='))
                }
            }
        }
        target = null
        // With no app named, every app listening for the action hears it, extras and all.
        anyApp = if (draft.kind != CustomAction.Kind.BROADCAST) null
        else text(getString(R.string.action_broadcast_any), 13f, color = c.textSecondary).apply {
            setPadding(dp(4), 0, dp(4), 0)
            visibility = if (draft.pkg.isBlank()) View.VISIBLE else View.GONE
            kindBox.addView(this, gap(12))
        }
        cleartext = if (draft.kind != CustomAction.Kind.REQUEST) null
        else text(getString(R.string.action_cleartext), 13f, color = c.textSecondary).apply {
            setPadding(dp(4), 0, dp(4), 0)
            visibility = if (plain(draft.target)) View.VISIBLE else View.GONE
            kindBox.addView(this, gap(12))
        }
    }

    /** The warning under a broadcast while it names no app, which follows the typing. */
    private var anyApp: TextView? = null

    /** The warning under a request's address while it's http://, which follows the typing. */
    private var cleartext: TextView? = null

    private fun plain(url: String) = url.trim().startsWith("http://", ignoreCase = true)

    private fun kindTiles(): View {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tiles = ArrayList<Pair<CustomAction.Kind, LinearLayout>>()
        fun paint() = tiles.forEach { (k, t) ->
            val on = k == draft.kind
            val fg = if (on) c.onPrimaryContainer else c.text
            t.background = c.pressable(if (on) c.primaryContainer else c.high, dp(if (on) 24 else 16).toFloat())
            t.isSelected = on
            (t.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(fg)
            (t.getChildAt(1) as TextView).setTextColor(fg)
        }
        CustomAction.Kind.entries.chunked(3).forEachIndexed { r, chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEachIndexed { col, k ->
                val t = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(14), dp(6), dp(12))
                    addView(ImageView(context).apply {
                        setImageResource(ActionLook.icon(k))
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }, LinearLayout.LayoutParams(dp(24), dp(24)))
                    addView(text(getString(ActionLook.label(k)), 13f, weight = 500).apply {
                        gravity = Gravity.CENTER
                        maxLines = 2
                    }, Ui.lp().apply { topMargin = dp(8) })
                    setOnClickListener {
                        if (draft.kind == k) return@setOnClickListener
                        draft = draft.copy(kind = k)
                        paint()
                        buildKind()
                    }
                }
                tiles += k to t
                row.addView(t, LinearLayout.LayoutParams(0, -1, 1f).apply { if (col > 0) marginStart = dp(8) })
            }
            grid.addView(row, Ui.lp().apply { if (r > 0) topMargin = dp(8) })
        }
        paint()
        return grid
    }

    /** The app an App action opens, picked on the same sheet as a gesture's app. */
    private fun appRow() {
        val value = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(c.textSecondary)
            maxLines = 1
            text = getString(R.string.action_app_pick)
        }
        val icon = ImageView(this)
        val trailing = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) })
            addView(value)
        }
        draft.app?.let { key ->
            app.chronotif.Background.run({ runCatching { Launchables.find(applicationContext, key) }.getOrNull() }) { a ->
                if (a == null) {
                    value.text = getString(R.string.lock_shortcut_app_missing)
                    return@run
                }
                value.text = a.label
                Launchables.icon(this, a) { icon.setImageDrawable(RoundedIcon(it)) }
            }
        }
        row(R.string.action_app, null, trailing = trailing).setOnClickListener {
            ShortcutPicker(this, c, getString(R.string.action_app), emptyList(), HandleAction.APP, draft.app, lens = true) { _, chosen ->
                if (chosen == null) return@ShortcutPicker
                draft = draft.copy(app = Launchables.key(this, chosen), name = draft.name.ifBlank { chosen.label })
                build()
            }.show()
        }
    }

    /** Whether the draft can be saved and run; says what's missing when it can't. */
    private fun canRun(): Boolean {
        if (!draft.complete) say(if (draft.name.isBlank()) R.string.action_needs_name else R.string.action_needs_more)
        return draft.complete
    }

    private fun save() {
        if (!canRun()) return
        val list = if (isNew) all + draft else all.map { if (it.id == draft.id) draft else it }
        store(list)
    }

    /** Writes [list]; stays open and says so when it couldn't be written, so nothing is lost unseen. */
    private fun store(list: List<CustomAction>) {
        save.isEnabled = false
        CustomActions.save(this, list) { ok ->
            if (isFinishing || isDestroyed) return@save
            if (ok) return@save finish()
            save.isEnabled = true
            say(R.string.action_save_failed)
        }
    }

    private fun delete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.action_delete_ask, draft.name))
            .setPositiveButton(R.string.action_delete) { _, _ ->
                store(all.filter { it.id != draft.id })
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun tryIt() {
        if (!canRun()) return
        result.visibility = View.VISIBLE
        result.setTextColor(c.textSecondary)
        result.text = getString(R.string.action_running, draft.name)
        CustomActions.run(this, draft, "") { ran ->
            when (ran) {
                CustomActions.Ran.Opened -> result.visibility = View.GONE
                is CustomActions.Ran.Answer -> {
                    result.setTextColor(if (ran.ok) c.text else c.error)
                    result.text = ran.text
                }
            }
        }
    }

    /** Something would be lost by leaving. For a new action, only having picked its kind doesn't count. */
    private fun changed() = draft != (saved ?: CustomAction(draft.id, "", draft.kind))

    private fun leave() {
        if (!changed()) return finish()
        AlertDialog.Builder(this)
            .setMessage(R.string.action_discard_ask)
            .setPositiveButton(R.string.action_discard) { _, _ -> finish() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // Up to Android 15, Back arrives as a key: 13 to 15 use the callback above only for apps that opt in.
    @android.annotation.SuppressLint("GestureBackNavigation")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) leave()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun say(text: Int) = android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show()

    // --- Building blocks, in Settings' look.

    /** Where [row] and [field] add themselves: a [SettingGroup], or the page between groups. */
    private var target: LinearLayout? = null

    private fun group(block: () -> Unit) {
        val parent = target ?: body
        val g = SettingGroup(this, c)
        parent.addView(g, gap(if (parent === body) 16 else 10))
        val before = target
        target = g
        block()
        target = before
        g.reshape()
    }

    private fun heading(title: Int) {
        body.addView(text(getString(title), 14f, weight = 600, color = c.primary).apply {
            setPadding(dp(16), 0, dp(16), 0)
        }, gap(24))
    }

    private fun footnote(s: CharSequence) {
        body.addView(text(s, 13f, color = c.textSecondary).apply { setPadding(dp(4), 0, dp(4), 0) }, gap(12))
    }

    private fun row(title: Int, desc: CharSequence?, trailing: View? = null, content: View? = null): LinearLayout {
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(getString(title), 16f, weight = 500))
            if (desc != null) addView(text(desc, 13.5f, color = c.textSecondary), gap(3))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            minimumHeight = dp(56)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
                if (trailing != null) addView(trailing, Ui.lp(-2).apply { marginStart = dp(16) })
            }, Ui.lp())
            if (content != null) addView(content, gap(10))
        }
        (target ?: body).addView(row, Ui.lp())
        return row
    }

    private fun field(
        title: Int,
        value: String,
        hint: String,
        single: Boolean = false,
        uri: Boolean = false,
        note: String? = null,
        onChange: (String) -> Unit,
    ) {
        val edit = EditText(this).apply {
            setText(value)
            this.hint = hint
            setTextColor(c.text)
            setHintTextColor(c.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = Ui.rounded(c.highest, dp(12).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            inputType = when {
                uri -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                single -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            if (single || uri) isSingleLine = true else {
                minLines = 2
                gravity = Gravity.TOP or Gravity.START
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty())
            })
        }
        row(title, note, content = edit)
    }

    private fun choice(title: Int, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            dividerDrawable = android.graphics.drawable.GradientDrawable().apply { setSize(dp(4), 0) }
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        }
        val views = labels.map { l ->
            text(l, 13f, weight = 500).apply {
                gravity = Gravity.CENTER
                // One line that shrinks to fit: a word too long for its segment, such as Motorcycle among
                // five, would otherwise break mid-word onto a second line.
                maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                minHeight = dp(40)
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }.also { row.addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }
        }
        fun paint(at: Int) = views.forEachIndexed { i, v -> c.segment(v, i == at) }
        paint(selected)
        views.forEachIndexed { i, v -> v.setOnClickListener { paint(i); onPick(i) } }
        row(title, null, content = row)
    }

    private fun pill(label: String, filled: Boolean, onClick: () -> Unit) = text(label, 14f, weight = 600).apply {
        gravity = Gravity.CENTER
        minHeight = dp(40)
        setPadding(dp(20), 0, dp(20), 0)
        setTextColor(if (filled) c.onPrimary else c.text)
        background = c.pressable(if (filled) c.primary else c.highest, dp(20).toFloat())
        setOnClickListener { onClick() }
    }

    private fun text(s: CharSequence, sp: Float, weight: Int = 400, color: Int = c.text) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (weight != 400) typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        setTextColor(color)
        setLineSpacing(0f, 1.1f)
    }

    private fun gap(top: Int) = Ui.lp().apply { topMargin = dp(top) }

    private fun travelLabel(t: CustomAction.Travel) = when (t) {
        CustomAction.Travel.DRIVE -> R.string.action_travel_drive
        CustomAction.Travel.MOTORCYCLE -> R.string.action_travel_motorcycle
        CustomAction.Travel.WALK -> R.string.action_travel_walk
        CustomAction.Travel.BIKE -> R.string.action_travel_bike
        CustomAction.Travel.TRANSIT -> R.string.action_travel_transit
    }

    private fun checkLabel(k: CustomAction.Check) = when (k) {
        CustomAction.Check.PUBLIC_IP -> R.string.action_check_public_ip
        CustomAction.Check.LOCAL_IP -> R.string.action_check_local_ip
        CustomAction.Check.ONLINE -> R.string.action_check_online
    }

    companion object {
        const val EXTRA_ID = "id"
        private const val DRAFT = "draft"
        private val METHODS = listOf("GET", "POST", "PUT", "PATCH", "DELETE")

        fun open(context: Context, id: String?) {
            context.startActivity(Intent(context, ActionEditorActivity::class.java).putExtra(EXTRA_ID, id))
        }
    }
}
