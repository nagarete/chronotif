// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageTest {
    @Test
    fun cardCountsAreRough() {
        assertEquals("0-10", Usage.cardBucket(0))
        assertEquals("0-10", Usage.cardBucket(10))
        assertEquals("10-50", Usage.cardBucket(11))
        assertEquals("10-50", Usage.cardBucket(50))
        assertEquals("50+", Usage.cardBucket(51))
    }

    @Test
    fun countsSurviveBeingKept() {
        val kept = Usage.encodeCounts(mapOf("panel_opened" to 3, "snoozed" to 1, "cleared" to 0))
        assertEquals(mapOf("panel_opened" to 3, "snoozed" to 1), Usage.decodeCounts(kept))
        assertEquals(emptyMap<String, Int>(), Usage.decodeCounts(null))
        assertEquals(emptyMap<String, Int>(), Usage.decodeCounts("garbage;=1;x=y"))
    }

    @Test
    fun speedsSurviveBeingKept() {
        val s = listOf(Usage.Speed(1_000L, 120L, "10-50", kept = true, pulled = false), Usage.Speed(2_000L, 480L, "50+", false, true))
        assertEquals(s, Usage.decodeSpeeds(Usage.encodeSpeeds(s)))
        assertEquals(emptyList<Usage.Speed>(), Usage.decodeSpeeds(""))
    }

    @Test
    fun aCrashSendsItsTypesAndFramesButNeverItsMessage() {
        val e = IllegalStateException("reply to Alice: see you at 6", RuntimeException("Bob's bank code 1234"))
        val props = Usage.crashProps(e)
        assertEquals("java.lang.IllegalStateException", props["exception"])
        assertEquals("java.lang.RuntimeException", props["causes"])
        assertTrue(props["frames"].toString().contains("UsageTest.aCrashSendsItsTypesAndFramesButNeverItsMessage"))
        val all = props.values.joinToString(" ")
        assertFalse(all.contains("Alice"))
        assertFalse(all.contains("1234"))
        assertTrue(props["frames"].toString().lines().size <= Usage.MAX_FRAMES)
    }

    @Test
    fun aWrappedCrashSendsTheFramesOfItsCause() {
        fun frame(name: String) = arrayOf(StackTraceElement(name, "onCreate", "$name.kt", 1))
        val cause = IllegalStateException().apply { stackTrace = frame("app.chronotif.Broken") }
        val props = Usage.crashProps(RuntimeException("Unable to start activity", cause).apply { stackTrace = frame("android.app.ActivityThread") })
        assertEquals("java.lang.RuntimeException", props["exception"])
        assertEquals("app.chronotif.Broken.onCreate(app.chronotif.Broken.kt:1)", props["frames"])
    }

    @Test
    fun namesTheMakersSystem() {
        fun sys(vararg props: Pair<String, String>) = Usage.system { props.toMap()[it] }
        assertEquals("HyperOS 3.0", sys("ro.mi.os.version.name" to "OS3.0", "ro.miui.ui.version.name" to "V816"))
        assertEquals("HyperOS 2.0", sys("ro.mi.os.version.name" to "OS2.0.200.0.VNXMIXM"))
        assertEquals("MIUI 14", sys("ro.miui.ui.version.name" to "V140"))
        assertEquals("MIUI 12.5", sys("ro.miui.ui.version.name" to "V125"))
        assertEquals("MIUI 10", sys("ro.miui.ui.version.name" to "V10"))
        assertEquals("One UI 6.1", sys("ro.build.version.oneui" to "60101"))
        assertEquals("ColorOS 14", sys("ro.build.version.oplusrom" to "V14.0.0"))
        assertEquals("Android", sys())
        assertEquals("Android", sys("ro.mi.os.version.name" to " "))
    }

    @Test
    fun aBatchSentTwiceIsRecordedOnce() {
        val a = Usage.event("install", "daily", 1_000L, emptyMap())
        val b = Usage.event("install", "daily", 1_000L, mapOf("n_panel_opened" to 4))
        assertEquals(a.uuid, b.uuid)
        assertNotEquals(a.uuid, Usage.event("install", "daily", 2_000L, emptyMap()).uuid)
        assertNotEquals(a.uuid, Usage.event("install", "daily", 1_000L, emptyMap(), seq = 1).uuid)
    }

    @Test
    fun theBatchSaysNoPersonProfileAndNoIpLookup() {
        val e = Usage.event("id-1", "daily", 0L, mapOf("system" to "One \"UI\"\n6", "days" to 2, "on" to true, "none" to null))
        val body = Usage.batch("phc_key", "id-1", listOf(e))
        assertTrue(body.startsWith("{\"api_key\":\"phc_key\",\"batch\":[{\"event\":\"daily\""))
        assertTrue(body.contains("\"timestamp\":\"1970-01-01T00:00:00Z\""))
        assertTrue(body.contains("\"system\":\"One \\\"UI\\\"\\n6\""))
        assertTrue(body.contains("\"days\":2"))
        assertTrue(body.contains("\"on\":true"))
        assertTrue(body.contains("\"none\":null"))
        assertTrue(body.contains("\"distinct_id\":\"id-1\""))
        assertTrue(body.contains("\"\$process_person_profile\":false"))
        assertTrue(body.contains("\"\$geoip_disable\":true"))
        assertTrue(body.endsWith("}}]}"))
    }

    @Test
    fun quotesControlCharacters() {
        assertEquals("\"a\\u0001b\\\\c\\t\"", Usage.quote("a\u0001b\\c\t"))
    }

    @Test
    fun setupStepsSurviveBeingKept() {
        val steps = listOf(
            Usage.Step(1L, "handle_shown", mapOf("secs" to "40")),
            Usage.Step(2L, "first_panel_open", mapOf("from" to "tile", "secs" to "95")),
        )
        assertEquals(steps, Usage.decodeSteps(Usage.encodeSteps(steps)))
        assertEquals(emptyList<Usage.Step>(), Usage.decodeSteps(null))
        assertEquals(emptyList<Usage.Step>(), Usage.decodeSteps("x\u001Fy"))
        assertEquals(40L, Usage.stepValue("40"))
        assertEquals("tile", Usage.stepValue("tile"))
    }

    @Test
    fun onlyStoresAndAndroidsInstallerAreNamed() {
        assertEquals("play", Usage.installer("com.android.vending"))
        assertEquals("package_installer", Usage.installer("com.google.android.packageinstaller"))
        assertEquals("fdroid", Usage.installer("org.fdroid.fdroid"))
        assertEquals("obtainium", Usage.installer("dev.imranr.obtainium"))
        // A messenger or file manager would say which other app is installed.
        assertEquals("other", Usage.installer("org.telegram.messenger"))
        assertEquals(null, Usage.installer(null))
    }

    @Test
    fun installSourcesHaveNames() {
        assertEquals("store", Usage.installSource(2))
        assertEquals("downloaded_file", Usage.installSource(4))
        assertEquals(null, Usage.installSource(null))
    }

    @Test
    fun emulatorsAndScannersAreTold() {
        // The emulator in the analytics today, and this project's own AVD.
        assertTrue(Usage.emulator("google/sdk_gphone64_x86_64/emu64xa:16/BP22.250221.010/13193326:user/release-keys", "ranchu", "sdk_gphone64_x86_64", "sdk_gphone64_x86_64"))
        assertTrue(Usage.emulator("generic/sdk/generic:11/RSR1/1:userdebug/test-keys", "goldfish", "Android SDK built for x86", "sdk"))
        // Android-x86, which store scanners run as "Generic Android-x86_64".
        assertTrue(Usage.emulator("Android-x86/android_x86_64/x86_64:9/PI/1:userdebug/test-keys", "android_x86_64", "Generic Android-x86_64", "android_x86_64"))
        assertFalse(Usage.emulator("google/husky/husky:16/BP2A.250605.031/1:user/release-keys", "husky", "Pixel 8 Pro", "husky"))
        assertFalse(Usage.emulator("Xiaomi/zircon/zircon:15/AQ3A/OS2.0:user/release-keys", "qcom", "24117RN76O", "zircon_global"))
        // A GSI on a real phone has a "generic" fingerprint and product.
        assertFalse(Usage.emulator("generic/gsi_arm64/generic_arm64:14/AP2A.240805.005/12025142:user/release-keys", "mt6789", "moto g54 5G", "gsi_arm64"))
    }
}
