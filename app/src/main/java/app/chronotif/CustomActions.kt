// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.chronotif.core.CustomAction
import app.chronotif.core.Template
import app.chronotif.ui.ActionLook
import app.chronotif.ui.SearchActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The Custom actions library (ADR 0060): kept on the phone, read once per process off the main
 * thread, and run only when the user picks one. A request's header values are encrypted with a
 * key in Android's keystore before they're written, and nothing here logs an action's address,
 * headers, body or reply.
 */
object CustomActions {
    /** Reads and writes: one thread, so a save never races a load. */
    private val lane = Lane("chronotif-actions")
    /** Checks and requests, on a thread of their own so a slow server never holds up the library. */
    private val network = Lane("chronotif-action-requests")
    private val main = Handler(Looper.getMainLooper())
    private const val FILE = "custom_actions"
    private const val KEY = "actions"
    private const val KEY_BACKUP = "actions_unreadable"
    private const val KEY_ALIAS = "chronotif_custom_actions"

    /** The library once read; null before the first [load]. Written on [lane], read anywhere. */
    @Volatile private var cached: List<CustomAction>? = null
    /**
     * The stored library couldn't be parsed. Saving is refused until the process restarts, so a
     * save made from the empty list it loaded as never writes over what's there (a backup is kept).
     */
    @Volatile private var unreadable = false
    private val watchers = ArrayList<() -> Unit>()

    /** The library as last read, or empty before the first [load] finished. */
    val now: List<CustomAction> get() = cached.orEmpty()

    /** Whether the library has been read this process. */
    val loaded: Boolean get() = cached != null

    /** The library, read from disk the first time, handed to [done] on the main thread. */
    fun load(context: Context, done: (List<CustomAction>) -> Unit) {
        cached?.let { return done(it) }
        val app = context.applicationContext
        lane.run({ cached ?: read(app).also { cached = it } }, done)
    }

    /** The action [id] names, or null once it's deleted. */
    fun find(context: Context, id: String?, done: (CustomAction?) -> Unit) =
        load(context) { all -> done(all.firstOrNull { it.id == id }) }

    /** How many actions there are, for Usage data: counted from what's stored, with nothing decrypted. */
    fun count(context: Context): Int = cached?.size ?: runCatching {
        JSONArray(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null) ?: "[]").length()
    }.getOrDefault(0)

    /** Told on the main thread after each [save]. */
    fun watch(w: () -> Unit) { watchers += w }
    fun unwatch(w: () -> Unit) { watchers -= w }

    /**
     * Replaces the library, off the main thread; the Share targets follow it (ADR 0062). [done] hears
     * on the main thread whether it was written. It isn't when a header can't be sealed (the
     * keystore refused) or the stored library couldn't be read; the library then stays as it was.
     */
    fun save(context: Context, list: List<CustomAction>, done: (Boolean) -> Unit = {}) {
        val app = context.applicationContext
        lane.run({
            // Load first, so a save never races the first read and an unreadable library is known.
            if (cached == null) cached = read(app)
            val ok = !unreadable && write(app, list)
            if (ok) {
                cached = list
                ShareTargets.update(app, list)
            }
            ok
        }) { ok ->
            if (ok) watchers.toList().forEach { it() }
            done(ok)
        }
    }

    /** Runs on [lane] before each read from disk; tests use it to hold the read back. */
    @Volatile internal var beforeRead: (() -> Unit)? = null

    /** Forgets what was read, so the next [load] reads again. For tests. */
    internal fun forget() = lane.run {
        cached = null
        unreadable = false
    }

    fun newId(): String = java.util.UUID.randomUUID().toString()

    // --- Storage. One JSON list in its own preferences file, which backups and transfers skip
    // (data_extraction_rules.xml): the keystore key wouldn't travel with it.

    // Runs on [lane]. A library that doesn't parse is copied aside once, as it was, and saving is
    // refused for the rest of the process rather than replacing it with what loaded (nothing).
    @android.annotation.SuppressLint("ApplySharedPref")
    private fun read(context: Context): List<CustomAction> {
        beforeRead?.invoke()
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching { decode(JSONArray(raw)) { reveal(it) } }.getOrElse {
            unreadable = true
            if (prefs.getString(KEY_BACKUP, null) == null) prefs.edit().putString(KEY_BACKUP, raw).commit()
            emptyList()
        }
    }

    // Runs on [lane]: committing there keeps the write off the main thread and in order with loads.
    @android.annotation.SuppressLint("ApplySharedPref")
    private fun write(context: Context, list: List<CustomAction>): Boolean {
        val json = encode(list) { hide(it) } ?: return false
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, json.toString()).commit()
    }

    /**
     * The library as JSON; [hide] turns the headers' JSON into what's stored. Null when [hide]
     * fails for any action, so nothing is written without the headers it was given. Headers that
     * couldn't be unsealed when read go back as they were stored. Public for tests.
     */
    fun encode(list: List<CustomAction>, hide: (String) -> String?): JSONArray? = JSONArray().apply {
        for (a in list) put(JSONObject().apply {
            put("id", a.id)
            put("name", a.name)
            put("kind", a.kind.key)
            put("keyword", a.keyword)
            put("favourite", a.favourite)
            a.app?.let { put("app", it) }
            put("target", a.target)
            put("travel", a.travel.key)
            put("check", a.check.key)
            put("method", a.method)
            put("body", a.body)
            put("pkg", a.pkg)
            put("extras", pairs(a.extras))
            when {
                a.headers.isNotEmpty() -> put("headers", hide(pairs(a.headers).toString()) ?: return null)
                a.sealedHeaders != null -> put("headers", a.sealedHeaders)
            }
        })
    }

    fun decode(array: JSONArray, reveal: (String) -> String?): List<CustomAction> = (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        val stored = o.optString("headers").ifBlank { null }
        val headers = stored?.let(reveal)?.let { runCatching { pairs(JSONArray(it)) }.getOrNull() }.orEmpty()
        CustomAction(
            id = o.optString("id").ifBlank { return@mapNotNull null },
            name = o.optString("name"),
            kind = CustomAction.Kind.of(o.optString("kind")),
            keyword = o.optString("keyword"),
            favourite = o.optBoolean("favourite"),
            app = o.optString("app").ifBlank { null },
            target = o.optString("target"),
            travel = CustomAction.Travel.of(o.optString("travel")),
            check = CustomAction.Check.of(o.optString("check")),
            method = o.optString("method", "GET"),
            body = o.optString("body"),
            pkg = o.optString("pkg"),
            extras = pairs(o.optJSONArray("extras")),
            headers = headers,
            // Headers that can't be unsealed (a new keystore key) are kept sealed, never shown garbled.
            sealedHeaders = stored?.takeIf { headers.isEmpty() },
        )
    }

    private fun pairs(list: List<Pair<String, String>>) = JSONArray().apply {
        for ((k, v) in list) put(JSONArray().put(k).put(v))
    }

    private fun pairs(array: JSONArray?): List<Pair<String, String>> = array?.let { a ->
        (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { it.optString(0) to it.optString(1) } }
    }.orEmpty()

    // --- Encryption: AES-GCM with a key that never leaves the keystore.

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return gen.generateKey()
    }

    private fun hide(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(sealed, Base64.NO_WRAP)
    }.getOrNull()

    private fun reveal(stored: String): String? = runCatching {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }.getOrNull()

    // --- Running.

    /** How a run ended, for Search's card or a toast. */
    sealed class Ran {
        /** An app or link opened; whoever ran it gets out of the way. */
        object Opened : Ran()
        /** A reply to show: an IP, whether the phone is online, a request's status and text. */
        class Answer(val title: String, val text: String, val ok: Boolean) : Ran()
    }

    /**
     * Runs [action] with [input] as its `{text}`, and [file] as a request's body when shared one.
     * Opening an app or a link happens at once; a check or a request goes over the network on
     * [network], and [done] hears either on the main thread. Nothing here asks to unlock: whoever
     * calls it does that first.
     */
    fun run(context: Context, action: CustomAction, input: String, file: Uri? = null, done: (Ran) -> Unit) {
        val app = context.applicationContext
        when (action.kind) {
            CustomAction.Kind.APP -> done(open(context, action, input))
            CustomAction.Kind.LINK -> done(view(context, Template.address(Template.fill(action.target, input, Template.Mode.ADDRESS)), action))
            CustomAction.Kind.PLACE -> done(place(context, action))
            CustomAction.Kind.BROADCAST -> done(broadcast(context, action, input))
            CustomAction.Kind.NETWORK -> overNetwork(app, Job(action, "", null), done) { check(app, action) }
            CustomAction.Kind.REQUEST -> overNetwork(app, Job(action, input, file), done) { request(app, action, input, file) }
        }
    }

    /** One run: the same action on the same text or file is the same run. */
    private data class Job(val action: CustomAction, val input: String, val file: Uri?)

    /** The checks and requests under way, and who waits for each; read and written on the main thread. */
    private val inFlight = HashMap<Job, MutableList<(Ran) -> Unit>>()

    /**
     * Runs [work] on [network]. A second tap while the same [job] is still under way sends nothing
     * and hears the first one's answer, so a double tap never sends a request twice. Anything [work] throws comes back as a failure
     * rather than ending the app, since the lane itself catches nothing.
     */
    private fun overNetwork(context: Context, job: Job, done: (Ran) -> Unit, work: () -> Ran) {
        inFlight[job]?.let {
            it += done
            return
        }
        inFlight[job] = arrayListOf(done)
        network.run({ runCatching(work).getOrElse { failed(context, job.action, R.string.action_request_failed) } }) { ran ->
            inFlight.remove(job)?.forEach { it(ran) }
        }
    }

    /**
     * Starts the action [id] names from where nothing can be typed: an edge-handle gesture or a
     * Lock-screen shortcut. One that takes text and has a keyword opens Search with the keyword
     * typed, so the text goes after it; one that takes text without a keyword isn't run with none,
     * and says to run it from Search or Share. Any other runs. What it has to say (a reply, or why
     * it didn't run) goes to [tell] with an icon: a Handle note from the handle (ADR 0056), a toast
     * over the lock-screen view, which is in front, so the toast shows.
     * [first] runs before anything opens, such as the lock-screen view's unlock.
     */
    fun startAlone(
        context: Context,
        id: String?,
        first: (() -> Unit) -> Unit = { it() },
        tell: (icon: Int, text: CharSequence) -> Unit = { _, text ->
            android.widget.Toast.makeText(context.applicationContext, text, android.widget.Toast.LENGTH_LONG).show()
        },
    ) {
        val app = context.applicationContext
        find(context, id) { a ->
            if (a == null || !a.complete) {
                tell(R.drawable.ic_bolt, app.getString(R.string.action_gone))
                return@find
            }
            first {
                if (a.takesText && a.keyword.isNotBlank()) {
                    runCatching { SearchActivity.open(context, a.keyword + " ") }
                    return@first
                }
                val icon = ActionLook.icon(a.kind)
                if (a.takesText) {
                    tell(icon, app.getString(R.string.action_needs_text))
                    return@first
                }
                run(context, a, "") { ran ->
                    if (ran is Ran.Answer) tell(icon, app.getString(R.string.action_answer, ran.title, ran.text))
                }
            }
        }
    }

    private fun failed(context: Context, action: CustomAction, text: Int) =
        Ran.Answer(action.name, context.getString(text), ok = false)

    private fun start(context: Context, intent: Intent): Boolean =
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    private fun putExtras(intent: Intent, extras: List<Pair<String, String>>, input: String) {
        for ((k, v) in extras) if (k.isNotBlank()) intent.putExtra(k.trim(), Template.fill(v, input, Template.Mode.PLAIN))
    }

    /**
     * An app: at its link when one is set, sent only to that app so nothing else answers it; else its
     * launcher screen, with the extras when there are any. An app in a work profile or a dual copy
     * can only be opened at its launcher screen, through LauncherApps.
     */
    private fun open(context: Context, action: CustomAction, input: String): Ran {
        val a = Launchables.find(context, action.app) ?: return failed(context, action, R.string.action_app_gone)
        val link = action.target.trim()
        if (a.mine && (link.isNotEmpty() || action.extras.isNotEmpty())) {
            val intent = if (link.isNotEmpty()) {
                Intent(Intent.ACTION_VIEW, Uri.parse(Template.fill(link, input, Template.Mode.ADDRESS))).setPackage(a.component.packageName)
            } else {
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(a.component)
            }
            putExtras(intent, action.extras, input)
            return if (start(context, intent)) Ran.Opened else failed(context, action, R.string.action_link_refused)
        }
        return if (Launchables.launch(context, a)) Ran.Opened else failed(context, action, R.string.action_app_gone)
    }

    private fun view(context: Context, url: String, action: CustomAction): Ran {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        if (url.startsWith("http", ignoreCase = true)) intent.addCategory(Intent.CATEGORY_BROWSABLE)
        return if (start(context, intent)) Ran.Opened else failed(context, action, R.string.action_no_app)
    }

    /**
     * Directions start in Google Maps when it's there, which is the only map app with a public
     * intent for turn-by-turn; any other map app gets a geo: link to the place and starts from there.
     */
    private fun place(context: Context, action: CustomAction): Ran {
        val q = Uri.encode(action.target.trim())
        val maps = "com.google.android.apps.maps"
        val hasMaps = runCatching { context.packageManager.getPackageInfo(maps, 0) }.isSuccess
        if (hasMaps && start(context, Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q&mode=${action.travel.mode}")).setPackage(maps))) {
            return Ran.Opened
        }
        return if (start(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q")))) Ran.Opened
        else failed(context, action, R.string.action_no_maps)
    }

    /**
     * A broadcast, for Tasker, MacroDroid and Automate, whose intent triggers listen while they
     * run. Sent to [CustomAction.pkg] when set, so only that app hears it.
     */
    private fun broadcast(context: Context, action: CustomAction, input: String): Ran {
        val intent = Intent(action.target.trim())
        if (action.pkg.isNotBlank()) intent.setPackage(action.pkg.trim())
        putExtras(intent, action.extras, input)
        // Android refuses an action only the system may send, such as BOOT_COMPLETED.
        if (runCatching { context.sendBroadcast(intent) }.isFailure) return failed(context, action, R.string.action_broadcast_refused)
        return Ran.Answer(action.name, context.getString(R.string.action_broadcast_sent), ok = true)
    }

    /** Where the public IP comes from: Cloudflare's trace page, which answers with `ip=` and nothing personal. */
    @Volatile var traceUrl = "https://one.one.one.one/cdn-cgi/trace"
    /** What the online check asks for: Google's empty page, the one Android's own check uses. */
    @Volatile var onlineUrl = "https://www.gstatic.com/generate_204"

    private fun check(context: Context, action: CustomAction): Ran = when (action.check) {
        CustomAction.Check.PUBLIC_IP -> {
            val reply = fetch(traceUrl, "GET", emptyList(), null, null)
            val ip = reply?.text?.lineSequence()?.firstOrNull { it.startsWith("ip=") }?.substringAfter("ip=")
            if (ip != null) Ran.Answer(action.name, ip, ok = true) else failed(context, action, R.string.action_offline)
        }
        CustomAction.Check.LOCAL_IP -> {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val net = cm.activeNetwork
            val addresses = net?.let { cm.getLinkProperties(it) }?.linkAddresses.orEmpty().map { it.address }
            val ip = (addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull { !it.isLinkLocalAddress })?.hostAddress
            if (ip != null) Ran.Answer(action.name, ip, ok = true) else failed(context, action, R.string.action_no_network)
        }
        CustomAction.Check.ONLINE -> {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            if (caps == null) {
                failed(context, action, R.string.action_no_network)
            } else {
                val via = via(caps)?.let(context::getString)
                val started = android.os.SystemClock.elapsedRealtime()
                val reply = fetch(onlineUrl, "GET", emptyList(), null, null)
                val ms = android.os.SystemClock.elapsedRealtime() - started
                if (reply != null && reply.code in 200..399) {
                    Ran.Answer(action.name, if (via != null) context.getString(R.string.action_online, via, ms)
                        else context.getString(R.string.action_online_plain, ms), ok = true)
                } else {
                    Ran.Answer(action.name, if (via != null) context.getString(R.string.action_online_not, via)
                        else context.getString(R.string.action_online_not_plain), ok = false)
                }
            }
        }
    }

    /** The name of the connection [caps] is over, or null for one with no everyday name. */
    private fun via(caps: NetworkCapabilities): Int? = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> R.string.action_via_wifi
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> R.string.action_via_mobile
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> R.string.action_via_ethernet
        caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> R.string.action_via_bluetooth
        else -> null
    }

    private fun request(context: Context, action: CustomAction, input: String, file: Uri?): Ran {
        val url = Template.address(Template.fill(action.target, input, Template.Mode.ADDRESS))
        val headers = action.headers.filter { it.first.isNotBlank() }.map { it.first.trim() to Template.fill(it.second, input, Template.Mode.PLAIN) }
        val contentType = headers.firstOrNull { it.first.equals("Content-Type", ignoreCase = true) }?.second
        val body: Body? = when {
            action.takesFile -> file?.let { uri ->
                // The sharing app's provider answers this; a provider that throws is an unreadable file.
                val type = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "application/octet-stream"
                val bytes = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_UPLOAD + 1) }
                }.getOrNull() ?: return failed(context, action, R.string.action_file_unreadable)
                if (bytes.size > MAX_UPLOAD) return failed(context, action, R.string.action_file_too_big)
                Body(bytes, type)
            } ?: return failed(context, action, R.string.action_needs_file)
            action.body.isNotBlank() ->
                Body(Template.fill(action.body, input, Template.bodyMode(action.body, contentType)).toByteArray(Charsets.UTF_8), null)
            else -> null
        }
        val reply = fetch(url, action.method, headers, body?.bytes, body?.type)
            ?: return failed(context, action, R.string.action_request_failed)
        if (reply.timedOut) return failed(context, action, R.string.action_timed_out)
        return Ran.Answer(action.name, reply.summary(), ok = reply.code in 200..299)
    }

    private class Body(val bytes: ByteArray, val type: String?)

    class Reply(val code: Int, val message: String, val text: String, val timedOut: Boolean = false) {
        /** The status, then the reply's first words on one line, for a card or a toast. */
        fun summary(): String {
            val status = "$code ${message}".trim()
            val first = text.replace(Regex("\\s+"), " ").trim().take(SHOWN_CHARS)
            return if (first.isEmpty()) status else "$status · $first"
        }
    }

    /** How long a check or a request may take in all before it's cut off; tests shorten it. */
    @Volatile var deadlineMs = 20_000L
    private val deadlines = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "chronotif-action-deadline").apply { isDaemon = true }
    }

    /**
     * One request. A redirect isn't followed; its status is the reply. The reply's text is read up
     * to [MAX_REPLY]; a body over that is cut. Null when the server couldn't be reached. The
     * timeouts bound each step, and [deadlineMs] the whole: a server that answers a byte at a time
     * is disconnected then, and the reply says it timed out. A request with a body and no
     * Content-Type header says JSON when it looks like JSON.
     */
    fun fetch(url: String, method: String, headers: List<Pair<String, String>>, body: ByteArray?, type: String?): Reply? {
        val c = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        val cut = java.util.concurrent.atomic.AtomicBoolean(false)
        val deadline = deadlines.schedule({
            cut.set(true)
            c.disconnect()
        }, deadlineMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        return try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            // A redirect is shown, not followed: following would send the headers, a token among
            // them, on to wherever it points, and a streamed body can't be sent twice anyway.
            c.instanceFollowRedirects = false
            c.requestMethod = method.uppercase().ifBlank { "GET" }
            c.setRequestProperty("User-Agent", "Chronotif/${AppVersion.name}")
            for ((k, v) in headers) c.setRequestProperty(k, v)
            if (body != null && c.requestMethod != "GET") {
                if (headers.none { it.first.equals("Content-Type", ignoreCase = true) }) {
                    val looksJson = body.firstOrNull()?.toInt()?.toChar()?.let { it == '{' || it == '[' } == true
                    c.setRequestProperty("Content-Type", type ?: if (looksJson) "application/json" else "text/plain; charset=utf-8")
                }
                c.doOutput = true
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            // Read in pieces and stop at the deadline: disconnecting from another thread doesn't
            // end a blocked read on every HttpURLConnection, and a dripping server never blocks long.
            val text = stream?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (out.size() < MAX_REPLY && !cut.get()) {
                    val n = input.read(buf, 0, minOf(buf.size, MAX_REPLY - out.size()))
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }.orEmpty()
            if (cut.get()) Reply(0, "", "", timedOut = true) else Reply(code, c.responseMessage.orEmpty(), text)
        } catch (_: Exception) {
            if (cut.get()) Reply(0, "", "", timedOut = true) else null
        } finally {
            deadline.cancel(false)
            c.disconnect()
        }
    }

    /** What a card or toast shows of a reply. */
    private const val SHOWN_CHARS = 160
    private const val MAX_REPLY = 64 * 1024
    /** A shared file larger than this isn't sent: it'd be read whole into memory first. */
    private const val MAX_UPLOAD = 25 * 1024 * 1024

    /** An app's name for [pkg], for the editor's Broadcast row; null when it isn't installed. */
    fun appName(context: Context, pkg: String): String? = runCatching {
        val pm = context.packageManager
        @Suppress("DEPRECATION") pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()
}
