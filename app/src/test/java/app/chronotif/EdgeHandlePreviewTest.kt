// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class EdgeHandlePreviewTest {
    @Test
    fun theShapePicturesKeepTheScreenEdgeOnTheRightInArabic() {
        val context = RuntimeEnvironment.getApplication()
        Prefs.init(context)
        val page = FrameLayout(context).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val picture = EdgeHandle.preview(context, Prefs.SHAPE_HALF_SMALL) as FrameLayout
        page.addView(picture, FrameLayout.LayoutParams(300, 300))
        val exactly = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)
        page.measure(exactly, exactly)
        page.layout(0, 0, 300, 300)
        assertEquals("The edge line", 300, picture.getChildAt(0).right)
    }
}
