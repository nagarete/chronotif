// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import java.util.UUID

/**
 * Usage data (ADR 0016), the parts that don't need Android: what an event is, how the day's counts
 * are kept and how a batch is written for PostHog. Nothing here may carry anything from a
 * notification, a contact, a calendar event or a Search query; the names below are the whole list
 * of what's counted, and `docs/usage-data.md` lists them for people using the app.
 */
object Usage {
    /** What's counted per day. A count is how often, never what. */
    enum class Count(val key: String) {
        PANEL_OPENED("panel_opened"),
        LOCK_SHOWN("lock_shown"),
        STACK_OPENED("stack_opened"),
        PREVIEW_OPENED("preview_opened"),
        NOTIFICATION_OPENED("notification_opened"),
        ACTION_TAPPED("action_tapped"),
        REPLY_SENT("reply_sent"),
        CLEARED("cleared"),
        SNOOZED("snoozed"),
        MEDIA_DISMISSED("media_dismissed"),
        SEARCH_OPENED("search_opened"),
        SEARCH_APP("search_app"),
        SEARCH_CONTACT("search_contact"),
        SEARCH_CALENDAR("search_calendar"),
        SEARCH_SETTING("search_setting"),
        SEARCH_WEB("search_web"),
        SEARCH_FILE("search_file"),
        /** A hand-off row: the Play Store, Maps, YouTube, Spotify or YouTube Music, never which. */
        SEARCH_HANDOFF("search_handoff"),
        /** A typed phone number called or messaged. */
        SEARCH_NUMBER("search_number"),
        /** A timer started or an alarm set from Search. */
        SEARCH_CLOCK("search_clock"),
        DOUBLE_TAP_SLEEP("double_tap_sleep"),
        /** Sleep from an edge-handle gesture. */
        HANDLE_SLEEP("handle_sleep"),
        /** Home and Play/pause from an edge-handle gesture. */
        HANDLE_HOME("handle_home"),
        HANDLE_PLAY_PAUSE("handle_play_pause"),
        /**
         * The System actions from an edge-handle gesture (ADR 0050, ADR 0051, ADR 0073), counted even when
         * they couldn't run without the status-bar swipe.
         */
        HANDLE_RECENTS("handle_recents"),
        HANDLE_BACK("handle_back"),
        HANDLE_SCREENSHOT("handle_screenshot"),
        HANDLE_QUICK_SETTINGS("handle_quick_settings"),
        HANDLE_LOCK_SCREEN("handle_lock_screen"),
        HANDLE_POWER_MENU("handle_power_menu"),
        HANDLE_SPLIT_SCREEN("handle_split_screen"),
        /** The Edit actions (ADR 0077), counted even when no text field was in use. */
        HANDLE_CUT("handle_cut"),
        HANDLE_COPY("handle_copy"),
        HANDLE_PASTE("handle_paste"),
        HANDLE_SELECT_ALL("handle_select_all"),
        /** A Lock-screen shortcut's action from an edge-handle gesture; never which one or which app. */
        HANDLE_SHORTCUT("handle_shortcut"),
        /** Lock-screen shortcuts used, by what they're set to; never which app. */
        SHORTCUT_FLASHLIGHT("shortcut_flashlight"),
        SHORTCUT_CAMERA("shortcut_camera"),
        SHORTCUT_CAMERA_VIDEO("shortcut_camera_video"),
        SHORTCUT_QR("shortcut_qr"),
        SHORTCUT_DND("shortcut_dnd"),
        SHORTCUT_APP("shortcut_app"),
        QR_TILE("qr_tile"),
        /** The Chronotif Superpowers tile (ADR 0079): Superpowers turned off, or their Accessibility page opened to turn them on. */
        SUPERPOWERS_TILE_OFF("superpowers_tile_off"),
        SUPERPOWERS_TILE_ON("superpowers_tile_on"),
        /** A Custom action run (ADR 0060), by where it was started from; never which action, what it holds or what came back. */
        CUSTOM_ACTION_SEARCH("custom_action_search"),
        CUSTOM_ACTION_HANDLE("custom_action_handle"),
        CUSTOM_ACTION_SHORTCUT("custom_action_shortcut"),
        CUSTOM_ACTION_SHARE("custom_action_share"),
        /** An app or channel made Priority, Quiet or Excluded, from a Preview or Settings; never which. */
        PRIORITY_SET("priority_set"),
        QUIET_SET("quiet_set"),
        EXCLUDED_SET("excluded_set"),
        /** A card pinned or unpinned; never which. */
        PINNED("pinned"),
        UNPINNED("unpinned"),
        TUTORIAL_PART_DONE("tutorial_part_done"),
        ANR("anr"),
        NATIVE_CRASH("native_crash"),
    }

    /** A rough size for a list of cards, so a slow open can be told apart from a full one. */
    fun cardBucket(cards: Int): String = when {
        cards <= 10 -> "0-10"
        cards <= 50 -> "10-50"
        else -> "50+"
    }

    // --- Day counts, kept as "key=n;key=n" ---

    fun decodeCounts(s: String?): Map<String, Int> = s.orEmpty().split(';').mapNotNull { pair ->
        val i = pair.indexOf('=')
        if (i <= 0) null else pair.substring(i + 1).toIntOrNull()?.let { pair.substring(0, i) to it }
    }.toMap()

    fun encodeCounts(counts: Map<String, Int>): String =
        counts.filterValues { it > 0 }.entries.joinToString(";") { "${it.key}=${it.value}" }

    // --- Panel speed samples, kept as "at:ms:bucket:kept:pulled;..." ---

    /** One timed Panel open: when, how many ms until its cards were drawn, and how it opened. */
    data class Speed(val at: Long, val ms: Long, val cards: String, val kept: Boolean, val pulled: Boolean) {
        fun encode() = "$at:$ms:$cards:${if (kept) 1 else 0}:${if (pulled) 1 else 0}"
    }

    /** The most samples kept per day; later opens that day aren't timed. */
    const val MAX_SPEEDS = 30

    fun decodeSpeeds(s: String?): List<Speed> = s.orEmpty().split(';').mapNotNull { one ->
        val p = one.split(':')
        if (p.size != 5) return@mapNotNull null
        val at = p[0].toLongOrNull() ?: return@mapNotNull null
        val ms = p[1].toLongOrNull() ?: return@mapNotNull null
        Speed(at, ms, p[2], p[3] == "1", p[4] == "1")
    }

    fun encodeSpeeds(speeds: List<Speed>) = speeds.joinToString(";") { it.encode() }

    // --- Setup steps (ADR 0082) ---

    /** How far a new install got through setup; each is sent once per install, as it happens. */
    enum class SetupStep(val key: String) {
        LISTENER_GRANTED("listener_granted"),
        OVERLAY_GRANTED("overlay_granted"),
        /** Back from Notification access on Android 13+, still without it, on an install no store made. */
        RESTRICTED_BLOCKED("restricted_blocked"),
        ALL_SET("all_set"),
        HANDLE_SHOWN("handle_shown"),
        /** Once per Tutorial part. */
        TUTORIAL_DONE("tutorial_done"),
        FIRST_PANEL_OPEN("first_panel_open"),
        /** First run's pages (ADR 0083). */
        WELCOME("welcome"),
        SEE_IT("see_it"),
        /** First run's Notification access page showed the restricted-settings guide. */
        RESTRICTED_GUIDE_SHOWN("restricted_guide_shown"),
        XIAOMI("xiaomi"),
        DONE("done"),
        SKIPPED("skipped"),
    }

    /** Where a Panel open started. */
    enum class PanelFrom(val key: String) {
        HANDLE("handle"),
        TILE("tile"),
        /** A pull or swipe down from the status bar. */
        STATUS_BAR("status_bar"),
        /** The Open panel button in Settings. */
        SETTINGS("settings"),
        /** The Open panel launcher entry. */
        SHORTCUT("shortcut"),
        TUTORIAL("tutorial"),
        LOCK("lock"),
        OTHER("other"),
    }

    /** A setup step waiting to be sent: when, which, and its few fields (`from`, `part`, `secs`, …). */
    data class Step(val at: Long, val step: String, val props: Map<String, String>)

    // Kept as "at\u001Fstep\u001Fk=v\u001Fk=v\u001E…"; no field holds either separator.
    private const val STEP_FIELD = '\u001F'
    private const val STEP_RECORD = '\u001E'

    fun encodeSteps(steps: List<Step>): String = steps.joinToString(STEP_RECORD.toString()) { s ->
        (listOf(s.at.toString(), s.step) + s.props.map { "${it.key}=${it.value}" }).joinToString(STEP_FIELD.toString())
    }

    fun decodeSteps(s: String?): List<Step> = s.orEmpty().split(STEP_RECORD).mapNotNull { one ->
        val f = one.split(STEP_FIELD)
        if (f.size < 2) return@mapNotNull null
        val at = f[0].toLongOrNull() ?: return@mapNotNull null
        val props = f.drop(2).mapNotNull { p ->
            val i = p.indexOf('=')
            if (i <= 0) null else p.substring(0, i) to p.substring(i + 1)
        }.toMap()
        Step(at, f[1], props)
    }

    /**
     * The field values a step carries are sent as numbers or true/false when they are one, so
     * PostHog can chart `secs`.
     */
    fun stepValue(v: String): Any = v.toLongOrNull() ?: v.toBooleanStrictOrNull() ?: v

    /**
     * Android's word for who installed the app, from `PackageInstaller.PACKAGE_SOURCE_*`
     * (Android 13+); null before Android 13, which doesn't say.
     */
    fun installSource(code: Int?): String? = when (code) {
        null -> null
        0 -> "unspecified"
        1 -> "other"
        2 -> "store"
        3 -> "local_file"
        4 -> "downloaded_file"
        else -> "unknown_$code"
    }

    /**
     * The installing app, named only when it's a store or Android's own installer. Any other
     * installer (a messenger, a file manager) would say which other app is on the phone, so it's
     * `other`; null when nothing installed it (adb).
     */
    fun installer(pkg: String?): String? = when (pkg) {
        null -> null
        "com.android.vending" -> "play"
        "com.google.android.packageinstaller", "com.android.packageinstaller" -> "package_installer"
        "org.fdroid.fdroid", "org.fdroid.basic" -> "fdroid"
        "com.looker.droidify" -> "droidify"
        "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid" -> "obtainium"
        else -> "other"
    }

    /**
     * Whether the phone is an emulator, from `Build` fields alone so it's safe anywhere: Google's
     * emulators (`ranchu`, `goldfish`, `sdk_gphone…`), and the x86 machines store scanners run
     * (Android-x86, Genymotion's `vbox86`). No phone sold today has x86 hardware. A "generic"
     * fingerprint alone isn't enough: GSIs and some custom ROMs on real phones have one.
     */
    fun emulator(fingerprint: String, hardware: String, model: String, product: String): Boolean {
        val hw = hardware.lowercase()
        val m = model.lowercase()
        val p = product.lowercase()
        return hw == "ranchu" || hw == "goldfish" || hw.contains("x86") || hw.contains("vbox") ||
            fingerprint.contains("emulator") ||
            m.contains("sdk_gphone") || m.contains("emulator") || m.contains("android sdk built for") ||
            p.contains("sdk_gphone") || p.contains("emulator") || p.contains("vbox86")
    }

    // --- Crashes ---

    /** The most stack frames sent for a crash. */
    const val MAX_FRAMES = 25

    /**
     * A crash as its exception types and stack frames, never its messages: a message can quote
     * whatever value the app was handling, and in Chronotif that's often a notification. The frames
     * are the innermost cause's: Android wraps a failure while a screen or service starts in an
     * exception of its own, whose frames say nothing about Chronotif.
     */
    fun crashProps(t: Throwable): Map<String, Any?> {
        val chain = generateSequence(t) { it.cause.takeIf { c -> c !== it } }.take(5).toList()
        val types = chain.map { it.javaClass.name }
        val frames = (chain.lastOrNull { it.stackTrace.isNotEmpty() } ?: t).stackTrace.take(MAX_FRAMES).joinToString("\n") { f ->
            "${f.className}.${f.methodName}(${f.fileName ?: "?"}:${f.lineNumber})"
        }
        return mapOf("exception" to types.first(), "causes" to types.drop(1).joinToString(" < "), "frames" to frames)
    }

    // --- The phone's system ---

    /**
     * The maker's name and version for the phone's system, such as "HyperOS 3.0" or "One UI 6.1",
     * from the system properties [prop] reads; "Android" when it's none of those.
     */
    fun system(prop: (String) -> String?): String {
        prop("ro.mi.os.version.name")?.takeIf { it.isNotBlank() }?.let { v ->
            // "OS3.0" on HyperOS 3; the build after it ("OS3.0.4.0.WOCMIXM") says nothing more useful.
            val n = Regex("""(\d+(?:\.\d+)?)""").find(v)?.value
            return if (n != null) "HyperOS $n" else "HyperOS"
        }
        prop("ro.miui.ui.version.name")?.takeIf { it.isNotBlank() }?.let { v ->
            // "V140" is MIUI 14, "V125" MIUI 12.5, "V10" MIUI 10.
            val d = v.removePrefix("V")
            return when {
                d.length == 3 && d[2] == '0' -> "MIUI ${d.take(2)}"
                d.length == 3 -> "MIUI ${d.take(2)}.${d[2]}"
                else -> "MIUI $d"
            }
        }
        prop("ro.build.version.oneui")?.toIntOrNull()?.let { v ->
            // 60101 is One UI 6.1.1; the patch is left out.
            return "One UI ${v / 10000}.${v / 100 % 100}"
        }
        prop("ro.build.version.oplusrom")?.takeIf { it.isNotBlank() }?.let { v ->
            return "ColorOS ${v.removePrefix("V").substringBefore('.')}"
        }
        return "Android"
    }

    // --- Events, written for PostHog's batch endpoint ---

    class Event(val name: String, val at: Long, val props: Map<String, Any?>, val uuid: String)

    /**
     * An event whose id comes from what it is, so a batch sent twice (its answer lost on the way)
     * is recorded once.
     */
    fun event(install: String, name: String, at: Long, props: Map<String, Any?>, seq: Int = 0) =
        Event(name, at, props, UUID.nameUUIDFromBytes("$install:$name:$at:$seq".toByteArray()).toString())

    /**
     * The request body. Every event says it has no person profile (an install is all there is)
     * and that PostHog mustn't look up where the IP address is: the country comes from the phone.
     */
    fun batch(key: String, install: String, events: List<Event>): String = buildString {
        append("{\"api_key\":").append(quote(key)).append(",\"batch\":[")
        events.forEachIndexed { i, e ->
            if (i > 0) append(',')
            val props = e.props + mapOf(
                "distinct_id" to install,
                "\$process_person_profile" to false,
                "\$geoip_disable" to true,
                "\$lib" to "chronotif",
            )
            append("{\"event\":").append(quote(e.name))
            append(",\"uuid\":").append(quote(e.uuid))
            append(",\"timestamp\":").append(quote(java.time.Instant.ofEpochMilli(e.at).toString()))
            append(",\"properties\":{")
            props.entries.forEachIndexed { j, (k, v) ->
                if (j > 0) append(',')
                append(quote(k)).append(':').append(value(v))
            }
            append("}}")
        }
        append("]}")
    }

    private fun value(v: Any?): String = when (v) {
        null -> "null"
        is Boolean, is Int, is Long -> v.toString()
        is Number -> v.toDouble().takeIf { it.isFinite() }?.toString() ?: "null"
        else -> quote(v.toString())
    }

    fun quote(s: String): String = buildString {
        append('"')
        for (ch in s) when {
            ch == '"' -> append("\\\"")
            ch == '\\' -> append("\\\\")
            ch == '\n' -> append("\\n")
            ch == '\r' -> append("\\r")
            ch == '\t' -> append("\\t")
            ch < ' ' -> append("\\u%04x".format(ch.code))
            else -> append(ch)
        }
        append('"')
    }
}
