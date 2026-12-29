// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.app.Application
import android.content.Context
import android.os.Looper
import app.chronotif.core.Appearance
import app.chronotif.core.HandleAction
import app.chronotif.core.HandleGesture
import app.chronotif.core.Level
import app.chronotif.core.LockClock
import app.chronotif.core.LockShortcut
import app.chronotif.core.SnoozeFor
import app.chronotif.core.SwipeAction
import app.chronotif.core.TimeFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.reflect.KMutableProperty0

/**
 * What every installed copy has on disk: each setting's key, its type, the default while unset and
 * the form its value is saved in. Changing a row here resets that setting for everyone who set it,
 * so a row changes only together with code in [Prefs.init] that carries the old value over.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SavedSettingsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    /** Everything saved, whichever file it's in. */
    private val saved: Map<String, Any?>
        get() = listOf(Prefs.SETTINGS_FILE, Prefs.STATE_FILE).fold(emptyMap()) { all, f -> all + context.getSharedPreferences(f, Context.MODE_PRIVATE).all }

    @Before
    fun setUp() {
        Prefs.init(context)
    }

    private class Row<T>(val property: KMutableProperty0<T>, val key: String, val default: T, val value: T, val stored: Any?, val read: T)

    private fun <T> row(property: KMutableProperty0<T>, key: String, default: T, value: T, stored: Any? = value, read: T = value) =
        Row(property, key, default, value, stored, read)

    private val rows = listOf(
        // First: it counts as answered once auto_update has been set.
        row(Prefs::autoUpdateNoticed, "auto_update_noticed", false, true),
        row(Prefs::enabled, "enabled", true, false),
        row(Prefs::stackChats, "stack_chats", true, false),
        row(Prefs::keepOrder, "keep_order", true, false),
        row(Prefs::swipeActions, "swipe_actions", false, true),
        row(Prefs::swipeToClear, "swipe_to_clear", true, false),
        row(Prefs::statusSwipeEnabled, "status_swipe_enabled", true, false),
        row(Prefs::handleEnabled, "handle_enabled", true, false),
        row(Prefs::handleRight, "handle_right", true, false),
        row(Prefs::handleY, "handle_y", 0.22f, 0.5f),
        row(Prefs::whatsNewCode, "whats_new_code", 0L, 1_234_567_890_123L),
        row(Prefs::supportShown, "support_shown", 0L, 1_234_567_890_123L),
        row(Prefs::supportTapped, "support_tapped", false, true),
        row(Prefs::settingsSection, "settings_section_name", null, "x"),
        row(Prefs::settingsTheme, "settings_theme", 0, 3),
        row(Prefs::animationSpeed, "animation_speed", 0, 3),
        row(Prefs::instantBlur, "instant_blur", false, true),
        row(Prefs::handleShape, "handle_shape", 5, 3),
        row(Prefs::handleColour, "handle_colour", 0, 3),
        row(Prefs::handleNewColour, "handle_new_colour", 0, 3),
        row(Prefs::handleLook, "handle_look", 0, 3),
        row(Prefs::handleCount, "handle_count_mode", 0, 3),
        row(Prefs::handlePendingColour, "handle_pending_colour", 6, 3),
        row(Prefs::handleHideLandscape, "handle_hide_landscape", true, false),
        row(Prefs::lockMode, "lock_mode", 2, 3),
        row(Prefs::lockHideContent, "lock_hide_content", false, true),
        row(Prefs::lockDoubleTapSleep, "lock_double_tap_sleep", true, false),
        row(Prefs::lockShowTime, "lock_show_time", true, false),
        row(Prefs::lockShowDate, "lock_show_date", true, false),
        row(Prefs::lockShortcutLeftApp, "lock_shortcut_left_app", null, "x"),
        row(Prefs::lockShortcutRightApp, "lock_shortcut_right_app", null, "x"),
        row(Prefs::lockShortcutLeftAction, "lock_shortcut_left_action", null, "x"),
        row(Prefs::lockShortcutRightAction, "lock_shortcut_right_action", null, "x"),
        row(Prefs::lockClockColour, "lock_clock_colour", 0xFFFFFFFF.toInt(), 3),
        row(Prefs::lockPicture, "lock_picture", false, true),
        row(Prefs::qrTileAdded, "qr_tile_added", false, true),
        row(Prefs::superpowersTileAdded, "superpowers_tile_added", false, true),
        row(Prefs::fingerprintTop, "fingerprint_top", 0f, 0.5f),
        row(Prefs::headerClock, "header_clock", true, false),
        row(Prefs::headerDate, "header_date", true, false),
        row(Prefs::headerDateBeside, "header_date_beside", false, true),
        row(Prefs::headerDateAlign, "header_date_align", 2, 3),
        row(Prefs::headerWeekday, "header_weekday", true, false),
        row(Prefs::headerYear, "header_year", false, true),
        row(Prefs::headerSettings, "header_settings", true, false),
        row(Prefs::pullDownSearch, "app_search", true, false),
        row(Prefs::searchSuggestions, "search_suggestions", true, false),
        row(Prefs::searchEngine, "search_engine", 0, 3),
        row(Prefs::searchContacts, "search_contacts", false, true),
        row(Prefs::searchCalls, "search_calls", false, true),
        row(Prefs::currencyRates, "currency_rates", true, false),
        row(Prefs::exchangeRates, "exchange_rates", null, "x"),
        row(Prefs::exchangeRatesFetchedAt, "exchange_rates_at", 0L, 1_234_567_890_123L),
        row(Prefs::widerRates, "wider_rates", null, "x"),
        row(Prefs::widerRatesFetchedAt, "wider_rates_at", 0L, 1_234_567_890_123L),
        row(Prefs::clearing, "clearing", emptySet(), setOf("6\tk")),
        row(Prefs::liveRates, "live_rates", null, "x"),
        row(Prefs::liveRatesFetchedAt, "live_rates_at", 0L, 1_234_567_890_123L),
        row(Prefs::definitions, "definitions", false, true),
        row(Prefs::definitionsJapanese, "definitions_japanese", false, true),
        row(Prefs::definitionsChinese, "definitions_chinese", false, true),
        row(Prefs::searchCalendar, "search_calendar", false, true),
        row(Prefs::searchFiles, "search_files", false, true),
        row(Prefs::tutorialPlace, "tutorial_place", null, "x"),
        row(Prefs::searchTileAdded, "search_tile_added", false, true),
        row(Prefs::autoUpdate, "auto_update", true, false),
        row(Prefs::nightlyUpdates, "nightly_updates", BuildConfig.NIGHTLY, !BuildConfig.NIGHTLY),
        row(Prefs::firstRunDone, "first_run_done", false, true),
        row(Prefs::firstRunSetUpAsked, "first_run_set_up_asked", false, true),
        row(Prefs::firstRunStarted, "first_run_started", false, true),
        row(Prefs::usageData, "usage_data", true, false),
        row(Prefs::usageNoticed, "usage_noticed", false, true),
        row(Prefs::usageId, "usage_id", null, "x"),
        row(Prefs::usageDay, "usage_day", 0L, 1_234_567_890_123L),
        row(Prefs::usageExitsSeen, "usage_exits_seen", 0L, 1_234_567_890_123L),
        row(Prefs::usageOnPending, "usage_on_pending", false, true),
        row(Prefs::firstOpen, "first_open", 0L, 1_234_567_890_123L),
        row(Prefs::usageSetupSince, "usage_setup_since", 0L, 1_234_567_890_123L),
        row(Prefs::updateFailedVersion, "update_failed_version", null, "x"),
        row(Prefs::updateAvailable, "update_available", null, "x"),
        row(Prefs::updateOffered, "update_offered", null, "x"),
        row(Prefs::updateDailyAt, "update_daily_at", 0L, 1_234_567_890_123L),
        row(Prefs::headerShortWeekday, "header_short_weekday", false, true),
        row(Prefs::headerShortMonth, "header_short_month", false, true),
        row(Prefs::whatsNewSeen, "whats_new_seen", null, setOf("a", "b")),
        row(Prefs::tutorialDone, "tutorial_done", emptySet(), setOf("PANEL")),
        row(Prefs::searchSetupSkipped, "search_setup_skipped", emptySet(), setOf("CONTACTS")),
        row(Prefs::priorityLimitHours, "priority_limit_hours", 24, 72),
        // Held to a range, both saved and read.
        row(Prefs::cardSize, "card_size", 100, 999, stored = 150, read = 150),
        row(Prefs::cardCorner, "appearance_card_corner", 22, -1, stored = 0, read = 0),
        row(Prefs::handleCountSize, "handle_count_size", 100, 10, stored = 80, read = 80),
        row(Prefs::handleOpacity, "handle_opacity", 25, 3, stored = 10, read = 10),
        row(Prefs::lockClockPosition, "lock_clock_position", 0, 500, stored = 100, read = 100),
        row(Prefs::lockClockSize, "lock_clock_size", 76, 1, stored = 56, read = 56),
        row(Prefs::headerClockSize, "header_clock_size", 48, 500, stored = 112, read = 112),
        row(Prefs::swipeSnoozeMinutes, "swipe_snooze_minutes", 30, 47, stored = 45, read = 45),
        row(Prefs::blur, "appearance_blur", 50, 500, stored = 100, read = 100),
        row(Prefs::dimBlurred, "appearance_dim_blurred", 20, 500, stored = 90, read = 90),
        row(Prefs::dimPlain, "appearance_dim_plain", 85, -5, stored = 0, read = 0),
        row(Prefs::cardOpacity, "appearance_card_opacity", 95, 1, stored = 40, read = 40),
        row(Prefs::handleColourRgb, "handle_colour_rgb", 0x9A9AA2, 0xFF123456.toInt(), stored = 0x123456, read = 0x123456),
        row(Prefs::handleNewRgb, "handle_new_rgb", 0x0A84FF, 0xFF123456.toInt(), stored = 0x123456, read = 0x123456),
        row(Prefs::handlePendingRgb, "handle_pending_rgb", 0xFF9F0A, 0xFF123456.toInt(), stored = 0x123456, read = 0x123456),
        // Saved by a key or a name of their own.
        row(Prefs::swipeLeft, "swipe_left", SwipeAction.CLEAR, SwipeAction.MARK_READ, stored = "mark_read"),
        row(Prefs::swipeRight, "swipe_right", SwipeAction.CLEAR, SwipeAction.ARCHIVE, stored = "archive"),
        row(Prefs::swipeSnooze, "swipe_snooze", SnoozeFor.HOUR_1, SnoozeFor.CUSTOM, stored = "CUSTOM"),
        row(Prefs::finish, "appearance_finish", Appearance.Finish.FLAT, Appearance.Finish.GLASS, stored = "glass"),
        row(Prefs::accent, "appearance_accent", Appearance.Accent.BLUE, Appearance.Accent.WALLPAPER, stored = "wallpaper"),
        row(Prefs::cardColour, "appearance_card_colour", Appearance.CardColour.of(null), Appearance.CardColour.PURE, stored = "pure"),
        row(Prefs::lockShortcutLeft, "lock_shortcut_left", LockShortcut.FLASHLIGHT, LockShortcut.QR_SCANNER, stored = "qr"),
        row(Prefs::lockShortcutRight, "lock_shortcut_right", LockShortcut.CAMERA, LockShortcut.NONE, stored = "none"),
        row(Prefs::lockClockStyle, "lock_clock_style", LockClock.Style.of(null), LockClock.Style.SERIF, stored = "serif"),
        row(Prefs::lockClockAlign, "lock_clock_align", LockClock.Align.of(null), LockClock.Align.END, stored = "end"),
        row(Prefs::timeFormat, "time_format", TimeFormat.SYSTEM, TimeFormat.H24, stored = 2),
    )

    private fun <T> check(r: Row<T>) {
        val name = r.property.name
        assertFalse("$name isn't saved until it's set", r.key in saved)
        assertEquals("$name's default", r.default, r.property.get())
        r.property.set(r.value)
        assertEquals("$name as saved under ${r.key}", r.stored, saved[r.key])
        assertEquals("$name read back", r.read, r.property.get())
    }

    @Test
    fun eachSettingKeepsItsKeyTypeDefaultAndSavedForm() {
        for (r in rows) check(r)
    }

    @Test
    fun aCustomAccentIsSavedAsItsParts() {
        assertEquals(Appearance.Custom.DEFAULT, Prefs.accentCustom)
        Prefs.accentCustom = Appearance.Custom(200, 40, 60, 0x123456)
        assertEquals(listOf(200, 40, 60, 0x123456), listOf("hue", "vividness", "shade", "rgb").map { saved["appearance_accent_$it"] })
        Prefs.accentCustom = Appearance.Custom(200, 40, 60)
        assertFalse("appearance_accent_rgb" in saved)
    }

    @Test
    fun aStyleIsSavedAsItsNumbersAndStockFollowsThePhoneUntilOneChanges() {
        val parts = listOf("stock", "blur", "dim_blurred", "dim_plain", "card_opacity", "finish")
        fun look() = parts.map { saved["appearance_$it"] }
        Prefs.applyStyle(Appearance.Style.DEEP)
        assertEquals(listOf(false, 70, 50, 90, 85, "flat"), look())
        Prefs.applyStyle(Appearance.Style.STOCK)
        assertTrue(Prefs.stock)
        // Changing one number keeps the rest as Stock drew them on this phone.
        val s = Prefs.stockStyle
        Prefs.dimPlain = 30
        assertEquals(listOf(false, s.blur, s.dimBlurred, 30, s.opacity, s.finish.key), look())
    }

    @Test
    fun aGestureIsSavedWithItsAppAndAction() {
        for (g in HandleGesture.entries) assertEquals(g.default, Prefs.handleAction(g))
        Prefs.setHandleAction(HandleGesture.DOUBLE_TAP, HandleAction.APP, "example.app/.Main#0")
        assertEquals("app", saved["handle_gesture_double_tap"])
        assertEquals("example.app/.Main#0", saved["handle_gesture_double_tap_app"])
        Prefs.setHandleAction(HandleGesture.DOUBLE_TAP, HandleAction.ACTION, null, "id")
        assertEquals("action", saved["handle_gesture_double_tap"])
        assertEquals("id", saved["handle_gesture_double_tap_action"])
        assertFalse("handle_gesture_double_tap_app" in saved)
    }

    @Test
    fun levelsSnoozesPinsAndOpenTimesKeepTheirSavedForm() {
        Prefs.markChecked(1_000L)
        Prefs.setAppLevel("example.chat|0", Level.PRIORITY, now = 2_000L)
        Prefs.setChannelLevel("example.shop|0", "promos", Level.QUIET, now = 3_000L)
        Prefs.snoozed("k1", until = 4_000L)
        Prefs.pin("k2", 5_000L)
        Prefs.markOpened("k3", at = 6_000L)
        Prefs.setSettingsTab("LOCK", "lock_setups")
        Prefs.keepUpdateOutcome("http", 500, manual = true)
        assertEquals(1_000L, saved["last_check"])
        assertEquals(1, (saved["app_levels"] as Set<*>).size)
        assertTrue((saved["app_levels"] as Set<*>).single().toString().startsWith("example.chat|0\u001FPRIORITY\u001F"))
        assertTrue((saved["channel_levels"] as Set<*>).single().toString().startsWith("example.shop|0\u001Fpromos\u001FQUIET\u001F"))
        assertEquals(setOf("4000\tk1"), saved["snoozed"])
        assertEquals(setOf("5000\tk2"), saved["pins"])
        assertEquals(setOf("6000\tk3"), saved["opened"])
        assertEquals("lock_setups", saved["settings_tab_LOCK"])
        assertEquals(listOf("http", 500, true), listOf("update_outcome", "update_outcome_code", "update_outcome_manual").map { saved[it] })
    }

    @Test
    fun onlyWhatMovesCardsRedrawsTheLists() {
        var heard = 0
        val listener = { heard++; Unit }
        fun heard(change: () -> Unit): Int {
            shadowOf(Looper.getMainLooper()).idle()
            heard = 0
            change()
            shadowOf(Looper.getMainLooper()).idle()
            return heard
        }
        NotifStore.addListener(listener)
        try {
            assertEquals(1, heard { Prefs.priorityLimitHours = 4 })
            assertEquals(1, heard { Prefs.markChecked(1_000L) })
            assertEquals("Nothing moved", 0, heard { Prefs.markChecked(500L) })
            assertEquals(1, heard { Prefs.pin("k", 5_000L) })
            assertEquals(0, heard { Prefs.enabled = false; Prefs.keepOrder = false; Prefs.cardSize = 120 })
        } finally {
            NotifStore.removeListener(listener)
        }
    }
}
