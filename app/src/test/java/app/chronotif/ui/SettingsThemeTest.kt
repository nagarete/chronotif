// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.ui

import android.app.Application
import android.content.Context
import app.chronotif.Prefs
import app.chronotif.Tutorial
import app.chronotif.endTutorial
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "notnight")
class SettingsThemeTest {
    @Test fun `the Tutorial is dark when Settings are`() {
        val context: Context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("chronotif", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(context)
        Prefs.settingsTheme = Prefs.THEME_DARK
        val tutorial = Robolectric.buildActivity(TutorialActivity::class.java,
            TutorialActivity.intent(context, Tutorial.Part.NOTIFICATIONS)).setup()
        try {
            assertTrue(M3(tutorial.get()).dark)
        } finally {
            tutorial.pause().stop().destroy()
            endTutorial()
        }
    }
}
