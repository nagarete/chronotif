package app.chronotif.demo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Posts made-up notifications on command:
 *   am broadcast -f 32 -n <pkg>/app.chronotif.demo.Post --es do msg --es conv maya --es from "Maya Chen" --es text "Hi"
 * Commands: msg (adds a message to a conversation and reposts it), repost (posts it again as it is), note, cancel, read, reset.
 * A chat carries a Mark as read button, tagged as such, as real chat apps' do: it runs read.
 * It also carries Reply, which runs reply: the chat is posted again, silently, with your message at the end.
 * `--es in <group>` puts a note in a group, and `--ez lead true` makes it that group's summary.
 * `--ei replyafter <ms>` does that much later (a negative one never), as an app that doesn't update its chat would.
 * Like WhatsApp, `--ei readafter <ms>` makes read cancel the chat that much later (a negative one never), and
 * `--ez summary true` groups the chats under a group summary that read posts again while chats remain.
 * `--es do note --ez mail true` posts a mail with Archive and Mark as read, which answers a press as
 * Gmail does: the same notification again as "Marked as read" with Undo, gone after `--ei confirmfor`
 * milliseconds (4000 unless given; -1 leaves it up).
 */
class Post : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val nm = context.getSystemService(NotificationManager::class.java)
        channels(nm)
        when (intent.getStringExtra("do")) {
            "msg" -> message(context, nm, intent)
            "repost" -> {
                val conv = intent.getStringExtra("conv") ?: "chat"
                val stored = state(context).getString(conv, null)?.let(::JSONObject) ?: return
                nm.notify(conv.hashCode(), build(context, conv, stored, stored.getJSONArray("messages")))
            }
            "note" -> note(context, nm, intent)
            "cancel" -> nm.cancel(intent.getIntExtra("id", 0))
            "read" -> {
                val conv = intent.getStringExtra("conv") ?: "chat"
                val stored = state(context).getString(conv, null)?.let(::JSONObject)
                val after = stored?.optLong("readafter", 0L) ?: 0L
                val summary = stored?.optBoolean("summary", false) == true
                // An app that leaves the chat up after Mark as read.
                if (after < 0) return
                val done = goAsync()
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    state(context).edit().remove(conv).commit()
                    nm.cancel(conv.hashCode())
                    if (summary) summary(context, nm)
                    done.finish()
                }, after)
            }
            "mailpress" -> {
                val id = intent.getIntExtra("id", 1)
                nm.notify(id, builder(context, "updates")
                    .setContentTitle(intent.getStringExtra("said"))
                    .setGroup(intent.getStringExtra("in")).setGroupSummary(intent.getBooleanExtra("lead", false))
                    .addAction(Notification.Action.Builder(null, "Undo", mailIntent(context, intent, id, "cancel", "", 0)).build())
                    .setOnlyAlertOnce(true)
                    .build())
                val after = intent.getIntExtra("confirmfor", 4000)
                if (after < 0) return
                val done = goAsync()
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    nm.cancel(id)
                    done.finish()
                }, after.toLong())
            }
            "reply" -> {
                val conv = intent.getStringExtra("conv") ?: "chat"
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY) ?: return
                val after = state(context).getString(conv, null)?.let(::JSONObject)?.optLong("replyafter", 0L) ?: return
                if (after < 0) return
                val done = goAsync()
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    message(context, nm, Intent().putExtra("conv", conv).putExtra("text", text.toString()), quiet = true)
                    done.finish()
                }, after)
            }
            "reset" -> {
                nm.cancelAll()
                state(context).edit().clear().commit()
            }
        }
    }

    private fun channels(nm: NotificationManager) {
        nm.createNotificationChannels(listOf(
            NotificationChannel("messages", "Messages", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel("activity", "Activity", NotificationManager.IMPORTANCE_LOW),
        ))
    }

    private fun state(context: Context) = context.getSharedPreferences("convs", Context.MODE_PRIVATE)

    private fun message(context: Context, nm: NotificationManager, i: Intent, quiet: Boolean = false) {
        val conv = i.getStringExtra("conv") ?: "chat"
        val prefs = state(context)
        val stored = JSONObject(prefs.getString(conv, null) ?: "{\"messages\":[]}")
        i.getStringExtra("title")?.let { stored.put("title", it) }
        if (i.hasExtra("group")) stored.put("group", i.getBooleanExtra("group", false))
        if (i.hasExtra("readafter")) stored.put("readafter", i.getIntExtra("readafter", 0).toLong())
        if (i.hasExtra("replyafter")) stored.put("replyafter", i.getIntExtra("replyafter", 0).toLong())
        if (i.hasExtra("summary")) stored.put("summary", i.getBooleanExtra("summary", false))
        val messages = stored.getJSONArray("messages")
        messages.put(JSONObject()
            .put("from", i.getStringExtra("from") ?: "me")
            .put("text", i.getStringExtra("text") ?: "")
            .put("time", System.currentTimeMillis() - i.getIntExtra("ago", 0) * 60_000L)
            .put("photo", i.getStringExtra("photo") ?: ""))
        prefs.edit().putString(conv, stored.toString()).commit()
        nm.notify(conv.hashCode(), build(context, conv, stored, messages, quiet))
        if (stored.optBoolean("summary", false)) summary(context, nm)
    }

    /** WhatsApp's group summary over its chats: posted again with each change, gone with the last chat. */
    private fun summary(context: Context, nm: NotificationManager) {
        val chats = state(context).all.values.count { (it as? String)?.let(::JSONObject)?.optBoolean("summary") == true }
        if (chats == 0) {
            nm.cancel(SUMMARY_ID)
            return
        }
        nm.notify(SUMMARY_ID, builder(context, "messages")
            .setContentTitle("$chats chats")
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
            .build())
    }

    private fun build(context: Context, conv: String, stored: JSONObject, messages: JSONArray, quiet: Boolean = false): Notification {
        val me = Person.Builder().setName("You").setKey("me").build()
        val group = stored.optBoolean("group", false)
        val title = stored.optString("title", "")
        val style = Notification.MessagingStyle(me).setGroupConversation(group)
        if (group) style.conversationTitle = title
        var lastSender: Person? = null
        for (k in 0 until messages.length()) {
            val m = messages.getJSONObject(k)
            val from = m.getString("from")
            val person = if (from == "me") null else Person.Builder()
                .setName(from).setKey(from)
                .setIcon(Icon.createWithBitmap(Art.avatar(from))).build()
            if (person != null) lastSender = person
            val msg = Notification.MessagingStyle.Message(m.getString("text"), m.getLong("time"), person)
            m.optString("photo").takeIf { it.isNotEmpty() }?.let {
                msg.setData("image/png", Uri.parse("content://${context.packageName}.photos/$it.png"))
            }
            style.addMessage(msg)
        }
        val b = builder(context, "messages")
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setStyle(style)
            .setOnlyAlertOnce(quiet)
            .setShowWhen(true)
            .setWhen(messages.getJSONObject(messages.length() - 1).getLong("time"))
        if (stored.optBoolean("summary", false)) b.setGroup(GROUP)
        val large = if (group) Art.avatar(title, group = true) else lastSender?.let { Art.avatar(it.name.toString()) }
        large?.let { b.setLargeIcon(it) }
        val reply = PendingIntent.getBroadcast(context, conv.hashCode() + 1,
            Intent(context, Post::class.java).putExtra("do", "reply").putExtra("conv", conv),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        b.addAction(Notification.Action.Builder(null, "Reply", reply)
            .addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Reply").build())
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .build())
        val read = PendingIntent.getBroadcast(context, conv.hashCode(),
            Intent(context, Post::class.java).putExtra("do", "read").putExtra("conv", conv),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        b.addAction(Notification.Action.Builder(null, "Mark as read", read)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .build())
        return b.build()
    }

    private fun note(context: Context, nm: NotificationManager, i: Intent) {
        val ongoing = i.getBooleanExtra("ongoing", false)
        val b = builder(context, i.getStringExtra("channel") ?: if (ongoing) "activity" else "updates")
            .setContentTitle(i.getStringExtra("title"))
            .setContentText(i.getStringExtra("text"))
            .setOngoing(ongoing)
            .setShowWhen(!ongoing)
        i.getStringExtra("in")?.let { b.setGroup(it).setGroupSummary(i.getBooleanExtra("lead", false)) }
        i.getStringExtra("sub")?.let { b.setSubText(it) }
        i.getStringExtra("big")?.let { b.setStyle(Notification.BigTextStyle().bigText(it)) }
        if (i.hasExtra("progress")) b.setProgress(100, i.getIntExtra("progress", 0), false)
        i.getStringExtra("category")?.let { b.setCategory(it) }
        val id = i.getIntExtra("id", 1)
        if (i.getBooleanExtra("mail", false)) {
            val stays = i.getIntExtra("confirmfor", 4000)
            b.addAction(Notification.Action.Builder(null, "Archive", mailIntent(context, i, id, "mailpress", "Archived", stays))
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_ARCHIVE).build())
            b.addAction(Notification.Action.Builder(null, "Mark as read", mailIntent(context, i, id, "mailpress", "Marked as read", stays))
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build())
        }
        nm.notify(id, b.build())
    }

    private fun mailIntent(context: Context, note: Intent, id: Int, what: String, said: String, confirmFor: Int) =
        PendingIntent.getBroadcast(context, "$id$what$said".hashCode(), Intent(context, Post::class.java)
            .putExtra("do", what).putExtra("id", id).putExtra("said", said).putExtra("confirmfor", confirmFor)
            .putExtra("in", note.getStringExtra("in")).putExtra("lead", note.getBooleanExtra("lead", false)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    companion object {
        private const val REPLY = "reply"
        private const val GROUP = "chats"
        private const val SUMMARY_ID = 9_999

        fun builder(context: Context, channel: String): Notification.Builder =
            Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.glyph)
                .setColor(context.getColor(R.color.brand))
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, 0,
                    Intent(context, Open::class.java), PendingIntent.FLAG_IMMUTABLE))
    }
}
