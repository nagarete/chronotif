// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import app.chronotif.core.CustomAction
import app.chronotif.ui.Panel
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Settings backup (ADR 0109): the settings Android's backup carries (ADR 0030) and the Custom
 * actions without their header values, as one readable JSON file the user saves and opens through
 * Android's file picker. Nothing that comes from notifications is in it. All reading and writing
 * runs on [lane].
 */
object SettingsBackup {
    private const val TAG = "SettingsBackup"
    private val lane = Lane("chronotif-settings-backup")

    /** Raised only when an older version could no longer read the file; a new setting doesn't need it. */
    internal const val FORMAT = 1
    /** Far above any real backup, so a video picked by mistake isn't read into memory. */
    private const val MAX_BYTES = 4 * 1024 * 1024

    /** A file read and checked, ready to put in place of the current settings. */
    class Contents internal constructor(internal val settings: Map<String, Any>, internal val actions: List<CustomAction>) {
        /** Some action came without its header values, which the user has to type again. */
        val hasHeaders get() = actions.any { it.headers.isNotEmpty() }
    }

    sealed class Read {
        class Ready(val contents: Contents) : Read()
        /** Written by a version whose files this one can't read. */
        object TooNew : Read()
        object Unreadable : Read()
    }

    // --- What each setting is. An import takes only a value of its own type: another type under a
    // key would crash every start that reads it. A key that isn't here is left out of the import.

    private enum class Type { FLAG, WHOLE, MOMENT, FRACTION, TEXT, TEXTS }

    private fun typeOf(key: String): Type? = TYPES[key] ?: when {
        key.startsWith("defaults_") -> Type.FLAG
        key.startsWith("handle_gesture_") || key.startsWith("lock_shortcut_") -> Type.TEXT
        else -> null
    }

    private val TYPES: Map<String, Type> by lazy {
        HashMap<String, Type>().apply {
            fun all(type: Type, keys: String) = keys.split(' ', '\n').filter(String::isNotEmpty).forEach { put(it, type) }
            all(Type.FLAG, """
                enabled stack_chats keep_order swipe_actions swipe_to_clear status_swipe_enabled handle_enabled handle_right
                handle_hide_landscape handle_count appearance_stock instant_blur lock_hide_content lock_double_tap_sleep lock_show_time lock_show_date
                lock_picture header_clock header_date header_date_beside header_weekday header_year header_settings
                header_short_weekday header_short_month header_short_names app_search search_suggestions search_contacts
                search_calls search_calendar search_files currency_rates definitions definitions_japanese definitions_chinese auto_update auto_update_noticed
                nightly_updates first_run_done first_run_set_up_asked first_run_started usage_data usage_noticed support_tapped
            """)
            all(Type.WHOLE, """
                appearance_blur appearance_dim_blurred appearance_dim_plain appearance_card_opacity appearance_card_corner
                appearance_accent_rgb card_size settings_theme animation_speed handle_shape handle_colour handle_new_colour
                handle_pending_colour handle_look handle_count_mode handle_count_size handle_colour_rgb handle_new_rgb
                handle_pending_rgb handle_opacity lock_mode lock_setup lock_clock_position lock_clock_size lock_clock_colour
                header_date_align header_clock_size time_format search_engine priority_limit_hours swipe_snooze_minutes
            """)
            all(Type.MOMENT, "whats_new_code support_since support_shown")
            all(Type.FRACTION, "handle_y fingerprint_top")
            all(Type.TEXT, """
                swipe_left swipe_right swipe_snooze appearance_finish appearance_accent appearance_card_colour
                lock_clock_style lock_clock_align lock_setups fingerprint_model
            """)
            all(Type.TEXTS, "app_levels channel_levels whats_new_seen tutorial_done search_setup_skipped")
        }
    }

    /** Where Settings was last open says nothing about how the user set things up. */
    private fun isPlace(key: String) = key == "settings_section_name" || key.startsWith("settings_tab_")

    /** Keys saved in the settings that an import would drop. For tests: a new setting needs its type above. */
    internal fun untyped(saved: Map<String, *>): List<String> =
        saved.filter { (k, v) -> !isPlace(k) && (v == null || typeOf(k)?.let { value(it, json(v)) } != v) }.map { it.key }

    private fun json(v: Any): Any = when (v) {
        // Through its text, so 0.22 isn't written as 0.2199999988079071.
        is Float -> v.toString().toDouble()
        is Set<*> -> JSONArray(v.map { it as String }.sorted())
        else -> v
    }

    /** [raw] from the file as [type], or null when it's something else. */
    private fun value(type: Type, raw: Any?): Any? = when (type) {
        Type.FLAG -> raw as? Boolean
        Type.WHOLE -> whole(raw)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
        Type.MOMENT -> whole(raw)
        Type.FRACTION -> (raw as? Number)?.toFloat()?.takeIf { it.isFinite() }
        Type.TEXT -> raw as? String
        Type.TEXTS -> (raw as? JSONArray)?.let { a -> (0 until a.length()).map { a.opt(it) as? String ?: return null }.toSet() }
    }

    private fun whole(raw: Any?): Long? = (raw as? Number)?.takeIf { it is Int || it is Long }?.toLong()

    // --- The file.

    internal fun encode(settings: Map<String, *>, actions: List<CustomAction>): String {
        val kept = JSONObject()
        for ((k, v) in settings.toSortedMap()) if (v != null && !isPlace(k)) kept.put(k, json(v))
        // A header's value may be a token: only its name goes in the file (ADR 0060).
        val bare = actions.map { a -> a.copy(headers = a.headers.map { it.first to "" }, sealedHeaders = null) }
        return JSONObject()
            .put("app", "chronotif")
            .put("format", FORMAT)
            .put("version", AppVersion.name)
            .put("settings", kept)
            .put("actions", CustomActions.encode(bare) { it })
            .toString(2)
    }

    /** Checks all of [text] before anything is changed, so a broken file changes nothing. */
    internal fun decode(text: String): Read {
        val file = runCatching { JSONObject(text) }.getOrNull() ?: return Read.Unreadable
        val format = file.opt("format") as? Int
        if (file.opt("app") != "chronotif" || format == null || format < 1) return Read.Unreadable
        if (format > FORMAT) return Read.TooNew
        val saved = file.optJSONObject("settings") ?: return Read.Unreadable
        val settings = HashMap<String, Any>()
        for (key in saved.keys()) {
            val type = typeOf(key) ?: continue
            settings[key] = value(type, saved.opt(key)) ?: return Read.Unreadable
        }
        (settings["lock_setups"] as String?)?.let { settings["lock_setups"] = LockSetups.encode(setups(it)) }
        val actions = file.optJSONArray("actions") ?: JSONArray()
        return runCatching { Read.Ready(Contents(settings, CustomActions.decode(actions) { it }.distinctBy { it.id })) }
            .getOrDefault(Read.Unreadable)
    }

    /** The Lock setups in [saved], each holding only the look's own keys, in their own types. */
    private fun setups(saved: String) = LockSetups.decode(saved).map { s ->
        LockSetups.Setup(s.id, s.look.filter { (k, v) -> LockSetups.isLook(k) && typeOf(k)?.let { value(it, json(v)) } == v })
    }

    /** Writes the backup to the file at [uri]; [done] hears on the main thread whether it's all there. */
    fun export(context: Context, uri: Uri, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        CustomActions.load(app) { actions ->
            // An unreadable library loads as empty: a backup without the actions would look complete.
            if (CustomActions.unreadable) return@load done(false)
            val settings = Prefs.store.all
            lane.run({
                runCatching {
                    // "wt" empties the file first when the user picks one that's already there.
                    app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(encode(settings, actions).toByteArray()) }
                }.onFailure { Log.w(TAG, "Couldn't write the backup", it) }.isSuccess
            }, done)
        }
    }

    /** Reads the file at [uri] and checks it, changing nothing yet. */
    fun read(context: Context, uri: Uri, done: (Read) -> Unit) {
        val app = context.applicationContext
        lane.run({
            runCatching {
                val bytes = app.contentResolver.openInputStream(uri)!!.use { it.readNBytesCompat(MAX_BYTES + 1) }
                if (bytes.size > MAX_BYTES) Read.Unreadable else decode(String(bytes, Charsets.UTF_8))
            }.onFailure { Log.w(TAG, "Couldn't read the backup", it) }.getOrDefault(Read.Unreadable)
        }, done)
    }

    /**
     * The library after an import: the phone's own actions stay, and the file's are added or take
     * the place of the one with their id. The file has no header values, so an action keeps the
     * phone's while it goes to the same address; to another, they'd hand a token to it.
     */
    internal fun merge(here: List<CustomAction>, file: List<CustomAction>): List<CustomAction> {
        val coming = file.associateBy { it.id }
        val ids = here.mapTo(HashSet()) { it.id }
        return here.map { old ->
            val new = coming[old.id] ?: return@map old
            if (new.kind != old.kind || new.target != old.target) return@map new
            if (old.sealedHeaders != null) return@map new.copy(headers = emptyList(), sealedHeaders = old.sealedHeaders)
            val values = old.headers.toMap()
            new.copy(headers = new.headers.map { (name, value) -> name to value.ifEmpty { values[name].orEmpty() } })
        } + file.filter { it.id !in ids }
    }

    /**
     * Puts [contents] in place of the current settings and adds its Custom actions. [done] hears on
     * the main thread whether it worked; when it didn't, everything is as it was. Main thread.
     */
    fun import(context: Context, contents: Contents, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        CustomActions.load(app) { here ->
            // The actions first: they can be refused, and then nothing else has changed.
            val merged = merge(here, contents.actions)
            fun keep(list: List<CustomAction>, then: (Boolean) -> Unit) =
                if (contents.actions.isEmpty()) then(true) else CustomActions.save(app, list, then)
            keep(merged) { saved ->
                if (!saved) return@keep done(false)
                val before = Prefs.store.all.toMap()
                val next = settle(contents.settings, before)
                lane.run({
                    val pictures = LockPicture.kept(app)
                    replace(withPictures(next, pictures)).also { if (!it) replace(before) }
                }) { ok ->
                    if (ok) took(app, before) else keep(here) {}
                    done(ok)
                }
            }
        }
    }

    /** The settings to write: the file's, except for what this phone's own answer decides. */
    private fun settle(file: Map<String, Any>, here: Map<String, *>): Map<String, Any> = HashMap(file).apply {
        // Import is reached from Settings, so First run is behind this phone whatever the file says.
        put("first_run_done", true)
        // A file never turns Usage data back on for someone who turned it off here (ADR 0016).
        if (here["usage_data"] == false) put("usage_data", false)
        for ((k, v) in here) if (isPlace(k) && v != null) put(k, v)
    }

    /**
     * Pictures aren't in the file: a setup keeps its picture only while this phone has one under its
     * id in [pictures], and shows the phone's wallpaper otherwise.
     */
    private fun withPictures(settings: Map<String, Any>, pictures: Set<Int>): Map<String, Any> = HashMap(settings).apply {
        val current = this["lock_setup"] as Int? ?: 1
        if (current !in pictures && this["lock_picture"] == true) remove("lock_picture")
        val setups = LockSetups.decode(this["lock_setups"] as String?)
        if (setups.isNotEmpty()) put("lock_setups", LockSetups.encode(setups.map { s ->
            if (s.id in pictures || s.look["lock_picture"] != true) s else LockSetups.Setup(s.id, s.look - "lock_picture")
        }))
    }

    /** One write on disk, so a stop in between leaves the old settings or the new ones, never a mix. */
    @android.annotation.SuppressLint("ApplySharedPref")
    private fun replace(settings: Map<String, *>): Boolean {
        val edit = Prefs.store.edit().clear()
        for ((k, v) in settings) when (v) {
            is Boolean -> edit.putBoolean(k, v)
            is Int -> edit.putInt(k, v)
            is Long -> edit.putLong(k, v)
            is Float -> edit.putFloat(k, v)
            is String -> edit.putString(k, v)
            is Set<*> -> edit.putStringSet(k, v.mapTo(HashSet()) { it as String })
        }
        return edit.commit()
    }

    /** Has everything that runs follow the new settings, each as its own switch in Settings does. */
    private fun took(app: Context, before: Map<String, *>) {
        Prefs.flushNotified()
        val used = before["usage_data"] as Boolean? ?: true
        // Reads what's cached again, and brings a file from an older version up to date as an update does.
        Prefs.init(app)
        Prefs.clockSetBack(System.currentTimeMillis())
        // Turned off by the file: put back for a moment, so it's turned off the way the switch does it.
        if (used && !Prefs.usageData) {
            Prefs.usageData = true
            UsageData.set(false)
        }
        // The update found before may be the other channel's.
        Prefs.updateAvailable = null
        Prefs.updateOffered = null
        LockPicture.drop()
        LockPicture.keepOnly(app, LockSetups.all().mapTo(HashSet()) { it.id })
        OnSwitch.set(app, Prefs.enabled)
        ListenerService.instance?.refreshHandle()
        for ((dictionary, key) in listOf(Dictionary.ENGLISH to "definitions", Dictionary.JAPANESE to "definitions_japanese",
            Dictionary.CHINESE to "definitions_chinese")) {
            if (dictionary.on) {
                // Nobody just tapped its switch, so its download waits for Wi-Fi (ADR 0030).
                if (before[key] != true) dictionary.asked = false
                dictionary.sync(app)
            } else if (before[key] == true) {
                dictionary.turnOff(app)
            }
        }
        Panel.drop()
        NotifStore.changed()
    }
}
