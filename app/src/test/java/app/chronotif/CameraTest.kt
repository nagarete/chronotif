// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.provider.MediaStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Video camera's fallbacks (ADR 0058): a camera that can't take the video request still opens, in photo mode. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CameraTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    private fun listVideoCamera() {
        val video = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "example.camera"
                name = "example.camera.Video"
                applicationInfo = ApplicationInfo().apply { packageName = "example.camera" }
            }
        }
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA), video)
    }

    @Test fun aCameraThatTakesTheVideoRequestOpensInVideoMode() {
        listVideoCamera()
        assertEquals(Camera.Opened.YES, Camera.openVideo(app))
        assertEquals(MediaStore.INTENT_ACTION_VIDEO_CAMERA, shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity.action)
    }

    @Test fun aCameraThatListsVideoButRefusesItOpensInPhotoMode() {
        listVideoCamera()
        val started = mutableListOf<String?>()
        val refusing = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) {
                if (intent.action == MediaStore.INTENT_ACTION_VIDEO_CAMERA) throw SecurityException("not exported")
                started += intent.action
            }
        }
        assertEquals(Camera.Opened.PHOTO_INSTEAD, Camera.openVideo(refusing))
        assertEquals(listOf(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), started)
    }

    @Test fun withNoCameraStartingAtAllItSaysNo() {
        val nothing = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) = throw android.content.ActivityNotFoundException()
        }
        assertEquals(Camera.Opened.NO, Camera.openVideo(nothing))
    }
}
