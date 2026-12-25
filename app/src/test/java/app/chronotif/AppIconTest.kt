// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.app.Notification
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.os.Looper
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.widget.ImageView
import app.chronotif.ui.DrawnIcon
import app.chronotif.ui.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class AppIconTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun layer(px: Int, color: Int) =
        BitmapDrawable(context.resources, Bitmap.createBitmap(context.resources.displayMetrics, px, px, Bitmap.Config.ARGB_8888).apply { eraseColor(color) })

    /** The icon a card of [pkg] shows, once loaded. */
    private fun shown(pkg: String, icon: Drawable): Drawable {
        val pm = shadowOf(context.packageManager)
        pm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ApplicationInfo().apply { packageName = pkg } })
        pm.setApplicationIcon(pkg, icon)
        val n = Notification.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_info).build()
        val e = Entry(StatusBarNotification(pkg, pkg, 1, "t", 10999, 0, 0, n, Process.myUserHandle(), 1L), NotificationListenerService.Ranking(), 1L)
        Apps.icon(context, e)
        repeat(2) { Apps.loopers.forEach { shadowOf(it).idle() }; shadowOf(Looper.getMainLooper()).idle() }
        return Apps.icon(context, e)!!
    }

    /** [icon] in an ImageView [px] wide, as a card shows it. */
    private fun drawn(icon: Drawable, px: Int): Bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b ->
        val v = ImageView(context).apply { setImageDrawable(icon) }
        val exact = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)
        v.measure(exact, exact)
        v.layout(0, 0, px, px)
        v.draw(Canvas(b))
    }

    @Test
    fun anAdaptiveIconLooksTheSameWithItsLayersAlreadyDrawn() {
        val adaptive = AdaptiveIconDrawable(ColorDrawable(Color.RED), InsetDrawable(layer(72, Color.BLUE), 18))
        val shown = shown("app.adaptive", adaptive)
        assertTrue("drawn on the main thread each time", shown is DrawnIcon)
        for (px in listOf(14, 36, 64, 96)) assertTrue("at $px px", drawn(adaptive, px).sameAs(drawn(shown, px)))
    }

    @Test
    fun aHugeAdaptiveIconIsKeptNoLargerThanItIsShown() {
        assertEquals(context.dp(96), shown("app.huge", AdaptiveIconDrawable(null, layer(1024, Color.BLUE))).intrinsicWidth)
    }

    @Test
    fun aBitmapIconGetsNoSecondCopy() {
        val plain = layer(48, Color.GREEN)
        assertSame(plain, shown("app.plain", plain))
    }
}
