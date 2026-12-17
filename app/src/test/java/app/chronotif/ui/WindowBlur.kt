// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.content.Context
import android.view.View
import android.view.WindowManager
import java.util.function.Consumer
import org.junit.Assert.assertTrue
import org.robolectric.RuntimeEnvironment
import org.robolectric.util.ReflectionHelpers

/** A phone that blurs behind windows, for tests: Robolectric has no compositor to say so. */
internal object WindowBlur {
    private val listeners: Class<*> = Class.forName("android.view.CrossWindowBlurListeners")
    private val listener = Consumer<Boolean> { }

    fun on(context: Context) {
        // Without it a Window ignores its blur radius. Read once from the build's properties.
        ReflectionHelpers.setStaticField(listeners, "CROSS_WINDOW_BLUR_SUPPORTED", true)
        // The first listener asks the window manager, whose answer is then set as a phone that
        // blurs would give it. It stays until off(), since the next first one would ask again.
        context.getSystemService(WindowManager::class.java).addCrossWindowBlurEnabledListener(listener)
        enabled(true)
        assertTrue(Backdrop.blurs(context))
    }

    /** These outlive the test in Robolectric's sandbox, and other tests expect neither. */
    fun off() {
        RuntimeEnvironment.getApplication().getSystemService(WindowManager::class.java)
            .removeCrossWindowBlurEnabledListener(listener)
        enabled(false)
        ReflectionHelpers.setStaticField(listeners, "CROSS_WINDOW_BLUR_SUPPORTED", false)
    }

    private fun enabled(on: Boolean) =
        ReflectionHelpers.setField(listeners.getMethod("getInstance").invoke(null), "mCrossWindowBlurEnabled", on)

    /** The blur the window whose decor is [root] was asked to draw behind itself, in px. */
    fun radius(root: View): Int = ReflectionHelpers.getField(root, "mOriginalBackgroundBlurRadius")
}
