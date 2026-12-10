# The Panel header's date can be turned off

A user suggested a switch to hide the date in the Panel's header, to get more of the screen for notifications. The header already had switches for the clock and the gear, but the date always showed. *Settings → Panel → Header* gets a *Date* switch, on by default so no installed Panel changes. With it off only the date line goes: the clock and the gear stay where they were, and the date's own rows (Date position, Line up with the clock, Show weekday, Show year, Short names) hide, as Clock size already hides with the clock. The old *Date* row, Under or Beside the clock, becomes *Date position*.

Hiding the date alone gives the cards only its line, about 20 dp under a 48 sp clock. The room the user asked for comes from turning off all three: with Clock, Date and Settings button off, the header is gone with its padding, and the first card sits right under the status bar. With only the gear left, the header is a row holding the gear.

This fits ADR 0005: the setting chooses what shows, not how the date reads. When the date shows, its day and month still always show.

## Considered Options

- **One switch that hides the whole header.** Rejected: the Clock and Settings button switches already exist, and three switches that add up to no header say the same without a fourth that overrides them.
- **Hiding the date leaves the header's padding when nothing else shows.** Rejected: an empty band at the top is the room the user wanted back.
- **Keep a fixed date and only allow hiding parts of it, such as the month.** Rejected: a day without its month is ambiguous (ADR 0005), and it saves no room.

## Consequences

- Settings search finds the switch by "date", "day", "month" and "hide".
- Usage data reports it as `set_header_date`.
- Only the Panel changes. The lock-screen view keeps its own clock and date.
