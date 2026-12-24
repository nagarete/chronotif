# Time format can override Android for Chronotif's clocks

Superseded in part by [ADR 0097](0097-settings-pages-are-short-and-quiet.md): the Short switches became the *Weekday* and *Month* rows, over the same saved settings.

Supersedes in part [ADR 0005](0005-header-settings-choose-what-shows-not-how-it-reads.md): 12/24-hour time no longer always follows Android.

A contributor (issue #177) asked for three options from their fork: a panel clock bigger than 64 sp for tablets, a System / 12-hour / 24-hour choice, and separate short-name switches for the weekday and the month. ADR 0005 declined the 24-hour switch, because it disagrees with the rest of the phone. Their reason answers that: they work with people in another country and want a 12-hour clock in front of them without changing the time format of every app on the phone. Changing Android's setting can't do that, so the option earns its place. The user agreed to take all three.

- **Time format** sits in *Settings → Panel → Header*, under Clock size, with System, 12-hour and 24-hour. System is the default, so nothing changes until it's picked. It applies to every time of day Chronotif writes: the Panel header's clock, the lock-screen view's clock and its preview, Search's world-clock, alarm and currency times, Search's calendar events, and the Snooze time picker and its button. The Panel and lock-screen clocks are one face, and someone who wants a 12-hour clock wants it in both; a 12-hour panel over a 24-hour lock screen, or a Snooze button saying 18:30 under a 6:30 clock, would look like a bug. Notification cards show relative times (5m, 2h, Yesterday, a date) and no time of day, so they don't change. The status bar, the stock lock screen and other apps keep Android's setting; Chronotif can't change those. The row is always shown, not only with the panel clock on, since it sets the lock-screen clock too, and its note says what it covers. The clocks keep their face, hours and minutes with no AM/PM; the times in rows and sentences use the locale's own 12- or 24-hour pattern (`getBestDateTimePattern` with `hm` or `Hm`).
- **Clock size** now runs from 32 to 112 sp. The default stays 48. A size the header's width can't hold (112 sp on a phone, or a large system font) shrinks the clock to fit rather than cutting it off; with room again it grows back. It fits the widest time the face can show (a two-digit hour), not the one showing, so the clock and the header don't change size as 12:59 turns to 1:00. A date beside the clock moves under it when they don't both fit, as before.
- **The lock-screen date follows the locale** too. It used a fixed `EEEE, d MMMM`, which reads "Sunday, 13 December" in US English; it now uses the same skeleton approach as the header, full names, so it reads "Sunday, December 13" there. It doesn't follow Short weekday and Short month: those are Panel header settings, in the Panel's Header tab, and the lock-screen view's Clock face has its own settings (ADR 0046). Time format is different because it is about the time itself, which both clocks show.
- **Short weekday** and **Short month** replace the one *Short names* switch. The locale still arranges the date: the switches only pick `EEE` or `EEEE` and `MMM` or `MMMM` in the skeleton handed to `getBestDateTimePattern`. Both start from the old switch's value, so an install that had Short names on keeps its date, and new installs have both off.

## Considered Options

- **Time format for the Panel clock only**: smallest change, but the two clocks Chronotif draws would disagree with each other, and the person asking wanted a 12-hour clock to look at, which the lock screen is as much as the Panel.
- **Time format in the lock-screen settings too**: two rows for one setting, which could be read as two settings. One row, found by Settings search from either place, with a note naming both clocks.
- **A clock size cap per screen width instead of shrinking**: the width a size needs depends on the font, the system font size and the time shown, so no fixed cap is right; measuring is.
- **Keep one Short names switch**: the contributor wanted "Sat, 13 December" as much as "Saturday, 13 Dec".

## Consequences

- ADR 0005's rule now reads: the settings choose what shows, where and how big, and whether the time uses 12 or 24 hours; the locale still decides the date's order, punctuation and spelling. A request for a custom date pattern is still declined.
- Usage data sends `set_time_format`, `set_header_short_weekday` and `set_header_short_month`; `set_header_short_names` is gone.
