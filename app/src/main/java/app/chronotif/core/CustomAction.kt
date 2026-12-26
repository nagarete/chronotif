// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

/**
 * A Custom action (ADR 0060): something the user set up once in Settings → Actions and starts
 * from Search, an edge-handle gesture, a Lock-screen shortcut or Android's Share menu. Nothing
 * runs until the user picks it, and nothing runs in the background.
 *
 * The fields are flat, each read by the [Kind]s that use it, so the editor can switch kinds
 * without losing what was typed. [target] is the main address for each kind: the app's link,
 * the URL, the place, the request's URL, or the broadcast's intent action.
 */
data class CustomAction(
    /** Kept by a gesture or a shortcut that runs this action; never changes, never sent. */
    val id: String,
    val name: String,
    val kind: Kind,
    /** Typed in Search as the first word, it offers this action with the rest as its text (ADR 0061). */
    val keyword: String = "",
    /** Shown in Search's Actions row before anything is typed (ADR 0061). */
    val favourite: Boolean = false,
    /** [Kind.APP]'s app, as Launchables.key. */
    val app: String? = null,
    val target: String = "",
    val travel: Travel = Travel.DRIVE,
    val check: Check = Check.PUBLIC_IP,
    /** [Kind.REQUEST]'s HTTP method. */
    val method: String = "GET",
    /** [Kind.REQUEST]'s headers; their values are the secrets, kept encrypted at rest. */
    val headers: List<Pair<String, String>> = emptyList(),
    /**
     * Headers saved sealed that this phone's keystore can no longer open, kept as stored so a save
     * of any action never erases them; cleared only when the user types the headers again.
     */
    val sealedHeaders: String? = null,
    /** [Kind.REQUEST]'s body template. */
    val body: String = "",
    /** [Kind.APP]'s and [Kind.BROADCAST]'s intent extras, as text. */
    val extras: List<Pair<String, String>> = emptyList(),
    /** [Kind.BROADCAST]'s receiving app, or blank for any app listening. */
    val pkg: String = "",
) {
    /** What an action does. [key] is what's saved and what Usage data counts by, so it never changes. */
    enum class Kind(val key: String) {
        /** Opens an app, optionally at a link inside it, with optional extras. */
        APP("app"),
        /** Opens a web address or any other link. */
        LINK("link"),
        /** Starts directions to a saved place. */
        PLACE("place"),
        /** Answers with the public IP, the local IP or whether the phone is online. */
        NETWORK("network"),
        /** Sends an HTTP request and shows the reply's status and the start of its text. */
        REQUEST("request"),
        /** Sends a broadcast intent, as Tasker and MacroDroid listen for. */
        BROADCAST("broadcast");

        companion object {
            fun of(key: String?): Kind = entries.firstOrNull { it.key == key } ?: LINK
        }
    }

    /**
     * How [Kind.PLACE] gets there. [mode] is Google Maps' navigation mode. Saved by [key], so the
     * order here is only the editor's order.
     */
    enum class Travel(val key: String, val mode: String) {
        DRIVE("drive", "d"),
        // Maps' two-wheeler mode, which Maps offers only in some countries.
        MOTORCYCLE("motorcycle", "l"),
        WALK("walk", "w"),
        BIKE("bike", "b"),
        TRANSIT("transit", "r");

        companion object {
            fun of(key: String?): Travel = entries.firstOrNull { it.key == key } ?: DRIVE
        }
    }

    /** What [Kind.NETWORK] answers. */
    enum class Check(val key: String) {
        PUBLIC_IP("public_ip"),
        LOCAL_IP("local_ip"),
        ONLINE("online");

        companion object {
            fun of(key: String?): Check = entries.firstOrNull { it.key == key } ?: PUBLIC_IP
        }
    }

    /** Every template this action fills in when it runs. */
    private fun templates(): List<String> = when (kind) {
        Kind.APP -> listOf(target) + extras.map { it.second }
        Kind.LINK, Kind.PLACE -> listOf(target)
        Kind.NETWORK -> emptyList()
        Kind.REQUEST -> listOf(target, body) + headers.map { it.second }
        Kind.BROADCAST -> extras.map { it.second }
    }

    /** It has a place for typed or shared text: `{text}` or `{url}` somewhere in its templates. */
    val takesText: Boolean get() = templates().any { t -> Template.TEXT in t || Template.URL in t }

    /** It sends a shared file as its request body, from Android's Share menu only (ADR 0062). */
    val takesFile: Boolean get() = kind == Kind.REQUEST && body.trim() == Template.FILE

    /** Ready to run: what each kind can't do without. */
    val complete: Boolean get() = name.isNotBlank() && when (kind) {
        Kind.APP -> !app.isNullOrBlank()
        Kind.NETWORK -> true
        else -> target.isNotBlank()
    }
}

/**
 * The words a Custom action fills in when it runs (ADR 0060): `{text}` is what was typed after its
 * keyword or shared to it, `{url}` the first web address in that text, or the whole text when it
 * has none. In an address they're percent-encoded. In a JSON body they're escaped as JSON
 * string content, and in a form body form-encoded, so a quote or a newline can't break the body or
 * add fields; in any other body, a header or an extra they go in as they are. `{file}`, as a
 * request's whole body, sends a shared file.
 */
object Template {
    const val TEXT = "{text}"
    const val URL = "{url}"
    const val FILE = "{file}"

    private val web = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /**
     * The first web address in [text], or null. Trailing punctuation is left off, and so is a closing
     * bracket the address doesn't open itself: `/Mercury_(planet)` keeps its own.
     */
    fun firstUrl(text: String): String? {
        var url = web.find(text)?.value ?: return null
        while (true) {
            val last = url.last()
            val open = when (last) { ')' -> '('; ']' -> '['; '}' -> '{'; else -> null }
            val trims = if (open == null) last in ".,;:!?" else url.count { it == last } > url.count { it == open }
            if (!trims) return url
            url = url.dropLast(1)
        }
    }

    /** How the text is written into a template. */
    enum class Mode {
        /** Percent-encoded, spaces as `%20`: an address. */
        ADDRESS,
        /** Escaped as the inside of a JSON string; the template supplies the quotes. */
        JSON,
        /** Form-encoded, spaces as `+`: an `application/x-www-form-urlencoded` body. */
        FORM,
        /** As it is: a plain-text body, a header, an extra. */
        PLAIN,
    }

    /**
     * How a request body is filled: JSON when its Content-Type says so or, with none set, when it
     * starts with `{` or `[`; form-encoded for a form Content-Type; as it is otherwise.
     */
    fun bodyMode(body: String, contentType: String?): Mode {
        val type = contentType?.lowercase().orEmpty()
        return when {
            "json" in type -> Mode.JSON
            "x-www-form-urlencoded" in type -> Mode.FORM
            type.isNotBlank() -> Mode.PLAIN
            body.trimStart().startsWith("{") || body.trimStart().startsWith("[") -> Mode.JSON
            else -> Mode.PLAIN
        }
    }

    /** [s] escaped as the content of a JSON string, without the quotes. */
    fun jsonEscape(s: String): String = buildString {
        for (ch in s) when {
            ch == '"' -> append("\\\"")
            ch == '\\' -> append("\\\\")
            ch == '\n' -> append("\\n")
            ch == '\r' -> append("\\r")
            ch == '\t' -> append("\\t")
            ch < ' ' || ch == '\u2028' || ch == '\u2029' -> append("\\u%04x".format(ch.code))
            else -> append(ch)
        }
    }

    /** [template] with [input] put in, written as [mode] asks. */
    fun fill(template: String, input: String, mode: Mode): String {
        if (Template.TEXT !in template && Template.URL !in template) return template
        val text = input.trim()
        val url = firstUrl(text) ?: text
        fun put(s: String) = when (mode) {
            Mode.ADDRESS -> java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
            Mode.FORM -> java.net.URLEncoder.encode(s, "UTF-8")
            Mode.JSON -> jsonEscape(s)
            Mode.PLAIN -> s
        }
        // One pass, so a shared text that itself holds "{url}" isn't filled in a second time.
        return Regex(Regex.escape(TEXT) + "|" + Regex.escape(URL)).replace(template) { m ->
            put(if (m.value == TEXT) text else url)
        }
    }

    /**
     * An address the user typed, with `https://` added when it has no scheme. A link to an app
     * (`rustdesk://`, `ssh://`, `intent:`) keeps its own, and so does a phone number (`tel:`, `sms:`).
     * A host and port (`nas.local:8080/hook`) isn't a scheme, though it looks like one.
     */
    fun address(s: String): String {
        val t = s.trim()
        return if (Regex("^((?i:tel|sms|smsto|mms|mmsto):|[a-zA-Z][a-zA-Z0-9+.-]*:(?!\\d+(/|\\?|#|$)))").containsMatchIn(t)) t else "https://$t"
    }
}

/**
 * Search's matching of Custom actions to what's typed (ADR 0061). The first word typed equal to an
 * action's keyword offers it with the rest as its text; otherwise a query of two or more letters
 * that begins a keyword, or a word of a name, offers the action with no text yet.
 */
object ActionMatch {
    class Hit(val action: CustomAction, val input: String, val keyword: Boolean)

    fun search(actions: List<CustomAction>, query: String): List<Hit> {
        val trimmed = query.trimStart()
        val first = trimmed.substringBefore(' ')
        val rest = if (' ' in trimmed) trimmed.substringAfter(' ').trim() else ""
        val folded = AppMatch.fold(first)
        val exact = actions.filter { it.keyword.isNotBlank() && AppMatch.fold(it.keyword) == folded }
            .map { Hit(it, rest, keyword = true) }
        if (exact.isNotEmpty()) return exact
        val whole = AppMatch.fold(query)
        if (whole.length < 2) return emptyList()
        return actions.filter { a ->
            val name = AppMatch.Key(a.name)
            (a.keyword.isNotBlank() && AppMatch.fold(a.keyword).startsWith(whole)) ||
                (AppMatch.tier(name, whole) ?: 2) < 2 ||
                // A word with punctuation of its own: "c++" in "My C++ notes".
                " $whole" in name.folded
        }.map { Hit(it, "", keyword = false) }
    }
}

/**
 * Headers and extras as the editor shows them: one per line, a header as `Name: value`, an extra as
 * `key=value`. A line without the separator, or with nothing before it, is dropped.
 */
object ActionLines {
    fun parse(text: String, separator: Char): List<Pair<String, String>> = text.lineSequence().mapNotNull { line ->
        val at = line.indexOf(separator)
        if (at <= 0) return@mapNotNull null
        val k = line.substring(0, at).trim()
        if (k.isEmpty()) null else k to line.substring(at + 1).trim()
    }.toList()

    fun format(pairs: List<Pair<String, String>>, separator: Char): String =
        pairs.joinToString("\n") { (k, v) -> if (separator == ':') "$k: $v" else "$k$separator$v" }
}
