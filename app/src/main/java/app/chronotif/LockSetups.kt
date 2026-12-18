// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * The saved Lock setups (ADR 0063): each one is a look for the lock-screen view, its clock, its
 * picture and its Lock-screen shortcuts, and one is in use.
 *
 * The one in use lives in the ordinary settings keys, so the view, Settings and Usage data read it
 * as they always did, and an install from before setups is setup 1 with nothing to move. The others
 * are kept as copies of those keys. Picking one swaps the keys over in a single write.
 */
object LockSetups {
    /** Enough to keep a few looks to hand; each with a picture keeps one screen-sized JPEG on disk. */
    const val MAX = 8

    internal const val CURRENT = "lock_setup"
    private const val PICTURE = "lock_picture"
    private const val SAVED = "lock_setups"

    /** The keys of the look besides the Lock-screen shortcuts' own. */
    private val KEYS = setOf(
        "lock_show_time", "lock_show_date", "lock_clock_position", "lock_clock_size",
        "lock_clock_style", "lock_clock_colour", "lock_clock_align", "lock_picture",
    )

    /**
     * Every key under this belongs to the Lock-screen shortcuts, so a kind of shortcut that keeps
     * what it points at under a key of its own travels with its setup without a change here.
     */
    private const val SHORTCUT_PREFIX = "lock_shortcut_"

    fun isLook(key: String): Boolean = key in KEYS || key.startsWith(SHORTCUT_PREFIX)

    /** One saved look: its id, which names its picture and never changes, and the keys it sets. */
    class Setup(val id: Int, val look: Map<String, Any>) {
        fun int(key: String, default: Int) = look[key] as? Int ?: default
        fun bool(key: String, default: Boolean) = look[key] as? Boolean ?: default
        fun string(key: String): String? = look[key] as? String
    }

    private val sp: SharedPreferences get() = Prefs.store

    /** The id of the one in use. */
    val current: Int get() = Prefs.lockSetup

    /**
     * Every setup in the order they were added, the one in use read from the settings. With none
     * saved, that one alone: the settings from before setups, as setup 1.
     */
    fun all(): List<Setup> {
        val cur = current
        val live = Setup(cur, liveLook())
        val saved = decode(sp.getString(SAVED, null))
        if (saved.none { it.id == cur }) return saved + live
        return saved.map { if (it.id == cur) live else it }
    }

    /** The setup in use, as the switcher and Settings draw it. */
    fun inUse(): Setup = Setup(current, liveLook())

    /**
     * Saves a copy of the setup in use as a new one and puts it in use, so the lock-screen view
     * looks no different until it's changed. Null when there are [MAX] already. A picture is
     * copied too; until the copy is written the new setup shows the phone's wallpaper, so it never
     * points at a file that isn't there.
     */
    fun add(ctx: android.content.Context, pictureReady: () -> Unit = {}): Setup? {
        val list = all()
        if (list.size >= MAX) return null
        val from = current
        val look = liveLook()
        val picture = look[PICTURE] == true
        val added = Setup(list.maxOf { it.id } + 1, look - PICTURE)
        sp.edit().putString(SAVED, encode(list + added)).putInt(CURRENT, added.id).remove(PICTURE).apply()
        LockPicture.drop()
        if (picture) LockPicture.copy(ctx, from, added.id) { ok ->
            if (ok) pictureCopied(ctx, added.id)
            pictureReady()
        }
        return added
    }

    /** Turns setup [id]'s picture on once its copy is written, wherever it is in the list by then. */
    private fun pictureCopied(ctx: android.content.Context, id: Int) {
        if (id == current) {
            Prefs.lockPicture = true
            LockPicture.warm(ctx)
            return
        }
        val list = all()
        if (list.none { it.id == id }) {
            LockPicture.delete(ctx, id)
            return
        }
        sp.edit().putString(SAVED, encode(list.map { if (it.id == id) Setup(id, it.look + (PICTURE to true)) else it })).apply()
    }

    /**
     * Puts setup [id] in use: the one in use is saved as it is, and [id]'s look replaces it. The
     * decoded picture of the one before goes with it (ADR 0064).
     */
    fun use(id: Int) {
        if (id == current) return
        val list = all()
        val next = list.firstOrNull { it.id == id } ?: return
        val edit = sp.edit()
        // A key the setup never set goes, so its default applies, as it did when it was saved.
        for (key in sp.all.keys) if (isLook(key) && key !in next.look) edit.remove(key)
        for ((key, v) in next.look) put(edit, key, v)
        edit.putString(SAVED, encode(list)).putInt(CURRENT, id).apply()
        LockPicture.drop()
    }

    /**
     * Forgets setup [id] and deletes its picture, unless it's the last setup. Removing the one in
     * use puts the one before it in use, or the next when it was first.
     */
    fun remove(ctx: android.content.Context, id: Int) {
        val list = all()
        if (list.size <= 1) return
        val at = list.indexOfFirst { it.id == id }
        if (at < 0) return
        if (id == current) use(list[if (at > 0) at - 1 else 1].id)
        sp.edit().putString(SAVED, encode(all().filter { it.id != id })).apply()
        LockPicture.delete(ctx, id)
    }

    /** Opens *Settings → Lock screen → Setups*, where the setup in use is edited. */
    fun openSettings(ctx: android.content.Context) {
        Prefs.setSettingsTab("LOCK", "lock_setups")
        ctx.startActivity(android.content.Intent(ctx, app.chronotif.ui.SetupActivity::class.java)
            .putExtra(app.chronotif.ui.SETTINGS_SECTION, "LOCK")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    private fun liveLook(): Map<String, Any> =
        sp.all.filter { (k, v) -> v != null && isLook(k) }.mapValues { it.value!! }

    private fun put(edit: SharedPreferences.Editor, key: String, v: Any) {
        when (v) {
            is Boolean -> edit.putBoolean(key, v)
            is Int -> edit.putInt(key, v)
            is Long -> edit.putLong(key, v)
            is Float -> edit.putFloat(key, v)
            is String -> edit.putString(key, v)
        }
    }

    // Each value keeps its type in a one-letter tag, since JSON can't tell an Int from a Float.

    internal fun encode(list: List<Setup>): String = JSONArray().apply {
        for (s in list) put(JSONObject().apply {
            put("id", s.id)
            put("look", JSONObject().apply {
                for ((k, v) in s.look) {
                    val tag = when (v) {
                        is Boolean -> "b"
                        is Int -> "i"
                        is Long -> "l"
                        is Float -> "f"
                        is String -> "s"
                        else -> continue
                    }
                    put(k, JSONObject().put(tag, if (v is Float) v.toDouble() else v))
                }
            })
        })
    }.toString()

    internal fun decode(json: String?): List<Setup> {
        if (json.isNullOrEmpty()) return emptyList()
        return runCatching {
            val a = JSONArray(json)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val look = o.getJSONObject("look")
                val map = HashMap<String, Any>()
                for (k in look.keys()) {
                    val t = look.getJSONObject(k)
                    map[k] = when {
                        t.has("b") -> t.getBoolean("b")
                        t.has("i") -> t.getInt("i")
                        t.has("l") -> t.getLong("l")
                        t.has("f") -> t.getDouble("f").toFloat()
                        t.has("s") -> t.getString("s")
                        else -> continue
                    }
                }
                Setup(o.getInt("id"), map)
            }
        }.getOrElse {
            android.util.Log.w("Chronotif", "Lock setups unreadable", it)
            emptyList()
        }
    }
}
