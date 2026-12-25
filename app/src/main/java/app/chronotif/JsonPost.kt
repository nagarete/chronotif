// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.os.Process
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** What Usage data and Feedback send with. */
internal object JsonPost {
    /** One background-priority thread that takes work in order and ends when idle. */
    fun worker(name: String): Executor = ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, name)
    }

    /** Posts [body] to [url] and returns the HTTP status. Never on the main thread. */
    fun send(url: String, body: String, readTimeoutMs: Int): Int {
        val bytes = body.toByteArray()
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = readTimeoutMs
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", "Chronotif/${AppVersion.name}")
        c.setFixedLengthStreamingMode(bytes.size)
        return try {
            c.outputStream.use { it.write(bytes) }
            c.responseCode
        } finally {
            c.disconnect()
        }
    }
}
