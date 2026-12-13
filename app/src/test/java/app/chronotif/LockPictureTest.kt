// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A Lock setup's own picture (ADR 0064): how it's fitted, kept and let go. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LockPictureTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun setup() {
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        LockPicture.drop()
    }

    private fun idleUntil(done: () -> Boolean) {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
    }

    private fun png(w: Int, h: Int, colour: Int): File {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }
        return File(context.cacheDir, "src-$w-$h.png").also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    /** Robolectric's ImageDecoder reads a buffer, not a file. */
    private fun bytes(f: File) = ImageDecoder.createSource(java.nio.ByteBuffer.wrap(f.readBytes()))

    @Test fun aLongPanoramaIsDecodedOnlyAsFarAsTheScreenShows() {
        val (tw, th, crop) = LockPicture.fit(20000, 1000, 1080, 2400)
        assertEquals("Never decoded bigger than the image", 20000 to 1000, tw to th)
        assertEquals("Only a screen-shaped middle is kept", Rect(9775, 0, 10225, 1000), crop)
    }

    @Test fun aBigPhotoIsScaledToCoverTheScreenThenCropped() {
        val (tw, th, crop) = LockPicture.fit(4000, 3000, 1080, 2400)
        assertEquals(3200 to 2400, tw to th)
        assertEquals(1080, crop.width())
        assertEquals(2400, crop.height())
        assertEquals("from the middle", (3200 - 1080) / 2, crop.left)
    }

    @Test fun aSavedPictureHasTheScreensShapeAndNoTransparency() {
        val src = png(800, 400, Color.TRANSPARENT)
        assertTrue(LockPicture.write(context, 5, 1080, 2400) { bytes(src) })
        val saved = BitmapFactory.decodeFile(LockPicture.file(context, 5).path)
        assertEquals("Upright, in the screen's shape", 1080 / 2400f, saved.width / saved.height.toFloat(), 0.02f)
        assertTrue("No bigger than the image allows", saved.height <= 400)
        val px = saved.getPixel(saved.width / 2, saved.height / 2)
        assertEquals("Transparent becomes black, not see-through", 0xFF, Color.alpha(px))
        assertTrue(Color.red(px) < 16 && Color.green(px) < 16 && Color.blue(px) < 16)
    }

    @Test fun aPictureThatCantBeReadKeepsNothing() {
        val bad = File(context.cacheDir, "bad.png").apply { writeText("not an image") }
        assertFalse(LockPicture.write(context, 6, 1080, 2400) { bytes(bad) })
        assertFalse(LockPicture.file(context, 6).exists())
        assertFalse("No half-written file is left", File(context.noBackupFilesDir, "lock-setup-6.tmp").exists())
    }

    @Test fun switchingSetupsLetsGoOfTheKeptPicture() {
        LockSetups.add(context)
        LockPicture.keep(context, 2, Bitmap.createBitmap(10, 20, Bitmap.Config.ARGB_8888))
        assertNotNull("Kept for the next wake", LockPicture.ready(2))
        LockSetups.use(1)
        assertNull("Switching away let it go", LockPicture.ready(2))
    }

    @Test fun removingASetupLetsGoOfItsKeptPicture() {
        LockSetups.add(context)
        LockPicture.keep(context, 2, Bitmap.createBitmap(10, 20, Bitmap.Config.ARGB_8888))
        LockSetups.remove(context, 2)
        assertNull(LockPicture.ready(2))
    }
}
