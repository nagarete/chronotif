// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.os.Looper
import app.chronotif.core.ButtonTitles
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Runs [block] with every read of an app's button titles finding what [titles] gives, or failing on null. */
internal fun withButtonTitles(titles: () -> ButtonTitles?, block: () -> Unit) =
    withButtonReads({ _, _, _, _ ->
        object : AppButtons.Read {
            override fun phoneLanguages() = everyLanguage()
            override fun everyLanguage() = titles() ?: error("Can't be read")
        }
    }, block)

internal fun withButtonReads(read: (android.content.Context, Entry, ButtonTitles.Names, () -> Boolean) -> AppButtons.Read, block: () -> Unit) {
    val real = AppButtons.read
    AppButtons.drop()
    AppButtons.read = read
    try {
        block()
    } finally {
        AppButtons.read = real
        AppButtons.drop()
    }
}

/** Lets the reads under way finish and land. */
internal fun settleButtons() {
    val done = CountDownLatch(1)
    AppButtons.lane.run { done.countDown() }
    check(done.await(10, TimeUnit.SECONDS))
    shadowOf(Looper.getMainLooper()).idle()
}
