// SPDX-License-Identifier: GPL-3.0-or-later

package app.chronotif

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

/**
 * What Search can do once allowed, offered at the top of Settings → Search until each step is on or
 * the user said Not now; the switches on its Finds Tab turn each on or off later. The home-screen
 * widget and the Search tile are offered on the page too, and never count toward what's left.
 */
object SearchSetup {

    enum class Step(val counted: Boolean = true) {
        CONTACTS,
        CALLS,
        CALENDAR,
        FILES,
        CURRENCY,
        DEFINITIONS,
        WIDGET(counted = false),
        TILE(counted = false),
    }

    /** The steps that count toward "N steps left", in the order they're shown. */
    val counted: List<Step> = Step.entries.filter { it.counted }

    fun done(ctx: Context, step: Step): Boolean = when (step) {
        Step.CONTACTS -> PersonalData.contactsOn(ctx)
        Step.CALLS -> PersonalData.callsOn(ctx)
        Step.CURRENCY -> Prefs.currencyRates
        Step.DEFINITIONS -> Dictionary.entries.any { it.on }
        Step.CALENDAR -> PersonalData.calendarOn(ctx)
        Step.FILES -> Files.on(ctx)
        Step.WIDGET -> widgetPlaced(ctx)
        Step.TILE -> Prefs.searchTileAdded
    }

    fun skipped(step: Step) = step.name in Prefs.searchSetupSkipped

    /** Not now: the step stops counting as left, and can still be done from its switch. */
    fun skip(step: Step) {
        Prefs.searchSetupSkipped = Prefs.searchSetupSkipped + step.name
    }

    fun handled(ctx: Context, step: Step) = done(ctx, step) || skipped(step)

    fun left(ctx: Context) = counted.count { !handled(ctx, it) }

    /** Whether a Search widget, the bar or the round one, sits on a home screen. */
    fun widgetPlaced(ctx: Context): Boolean {
        val widgets = AppWidgetManager.getInstance(ctx) ?: return false
        return listOf(SearchWidget::class.java, SearchIconWidget::class.java).any {
            widgets.getAppWidgetIds(ComponentName(ctx, it)).isNotEmpty()
        }
    }

    fun title(step: Step) = when (step) {
        Step.CONTACTS -> R.string.search_find_contacts
        Step.CALLS -> R.string.search_calls
        Step.CURRENCY -> R.string.search_currency_rates
        Step.DEFINITIONS -> R.string.search_definitions

        Step.CALENDAR -> R.string.search_find_calendar
        Step.FILES -> R.string.search_find_files
        Step.WIDGET -> R.string.search_setup_widget
        Step.TILE -> R.string.search_setup_tile
    }

    /** Whether the home screen lets apps place a widget for the user to confirm. */
    fun canPinWidget(ctx: Context) = AppWidgetManager.getInstance(ctx)?.isRequestPinAppWidgetSupported == true

    /** Asks the home screen to place the Search bar; the step shows whether it did once the user is back. */
    fun pinWidget(ctx: Context) {
        if (!canPinWidget(ctx)) return
        AppWidgetManager.getInstance(ctx).requestPinAppWidget(ComponentName(ctx, SearchWidget::class.java), null, null)
    }

    /** Asks Android (13 and newer) to add the Search tile to Quick Settings, then calls [answered]. */
    fun addTile(ctx: Context, answered: () -> Unit = {}) =
        askToAddTile(ctx, SearchTile::class.java, R.string.search_tile_label, R.drawable.ic_search) { added ->
            if (added) Prefs.searchTileAdded = true
            answered()
        }
}
