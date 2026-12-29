# Chronotif guide

[Back to the overview](../README.md)

Setup help, notification behaviour, privacy rules, and development details.

## How it works

| Piece | What it does | Cost when idle |
|---|---|---|
| Notification listener | Mirrors active notifications in memory; opens/dismisses/acts on them | Event-driven, no polling |
| Edge handle | A small button on the screen edge. Tap it for Search, swipe down on it for the panel, hold and drag to move it, or pick what each gesture does. Tinted with your accent colour while something is NEW | One tiny overlay window, no timers |
| Status-bar swipe (optional) | An invisible touch area on the left half of the status bar. Tap or swipe down there to open the panel instead of the system notifications | Two tiny overlay windows, no timers |
| Quick Settings tile | Another way into the panel; shows "N new" | Only when the shade is open |
| Panel | The shade-like screen: blurred backdrop, calls and media, NEW / EARLIER, collapsed Running. Drawn over the current app like the system shade, so videos and games keep running underneath | Exists only while open |
| Lock-screen view | Shown over the locked keyguard when the screen turns on | Started only on screen-on |

No foreground service, wakelocks or alarms. The only scheduled work is the once-a-day update
check, on any network, an install that waits for the battery not to be low, and the dictionary's
download once Definitions is turned on.

### What counts as a "meaningful check"

- The panel was open for at least 1.5 s, or you interacted with it. When it closes, everything
  it showed moves to EARLIER.
- On the lock screen, glancing isn't enough. Like iOS, the lock-screen notifications move to
  EARLIER when you **unlock** after they were shown.
- A notification comes back to NEW only when it actually brings something new: e.g. a new
  message in an existing chat. Incoming messages count even when the app marks the update
  "alert only once". Timestamp refreshes and progress updates don't.

The last-check time is saved with your settings; see [Privacy and network](#privacy-and-network)
for everything Chronotif stores.

### Lock-screen privacy

- Content is only hidden when the device has a secure lock (PIN/pattern/password), matching
  Android itself.
- **Secret** notifications (by the app, or your per-channel setting) are not shown at all.
- **Private** notifications are redacted ("App · Notification", or the app's public version)
  when Android's *hide sensitive content* setting is on, or when you turn on
  *Hide sensitive content* in Chronotif.
- If Android's *show notifications on lock screen* is off, the lock-screen view never appears.
- Replies and buttons that work in the background run while locked, unless the app marks them
  as needing an unlock (ADR 0013). Opening an app, from a card or a button, always goes through
  the system unlock first; before Android 12, which can't tell which buttons open an app, every
  button but a reply asks to unlock. Swiping a notification away doesn't. Redacted cards show no
  reply or buttons.
- It never covers a ringing call or an alarm/call screen.

## Privacy and network

### What's stored

Notifications stay in memory on the phone. Chronotif saves your settings, the time of your last
check, when each of the last few apps notified (for Search's suggestions, never what they said),
which cards you pinned, snoozed or opened, the names of apps' notification channels (for App
levels), the Custom actions you set up, copies of photos you pick for the lock screen, Search's
currency rates and dictionaries, and Usage data waiting to be sent, all in app-private storage.
Android's backup carries your settings and nothing else (ADR 0030). They come along when you copy
apps to a new phone or use *Back up now* in Android's settings. Android's own daily backup waits
until an app isn't running, and Chronotif nearly always is, so don't count on that one alone.
*Actions* aren't in the backup, since a request's headers may hold a token (ADR 0060).

To keep your settings yourself, for a reinstall or another phone, use *Settings → General → Backup*
(ADR 0109). *Export settings* saves one file wherever you choose, with your settings and Actions but
no header values and no lock-screen pictures. Actions' addresses and message bodies can be read in it.
*Import settings* replaces the settings on the phone with the file's and adds its Actions to yours.

If you turn them on for Search, contacts and calendar events are read on the phone when you search
and never stored, and files are looked up by name in Android's own index, using All files access
(in the Play build, the photo, video and music permissions). They show while locked unless the lock
screen hides sensitive content. Calling from Search, also off by default, uses the phone-call
permission only when you tap a call button.

### What goes online

1. **The updater**, once a day, reading GitHub Releases. It sends nothing about you.
2. **Currency rates** for Search, only when you type a currency: the European Central Bank, or
   currency-api through jsDelivr or Cloudflare for currencies it doesn't publish, and Binance for
   ten cryptocurrencies. On by default; turn it off under *Settings → Search*.
3. **The dictionaries** for Definitions, each off until you turn it on under *Settings → Search*:
   Open English WordNet (CC BY 4.0) for English, JMdict for Japanese and CC-CEDICT for Chinese (both
   CC BY-SA 4.0). Each downloads once from this repo's GitHub Releases, and words are looked up on
   the phone.
4. **Usage data**, on unless you turn it off under *Settings → Privacy and about*: counts of what
   you use, how far setup got and how Chronotif was installed, Panel speeds, your settings, the
   phone's model, Android version and country, and crash reports, sent to PostHog's servers in the EU with a random install ID. Never your notifications
   or which apps sent them, your contacts, calendar or Search, your phone's identifiers or your IP
   address. Turning it off sends one last note that it was turned off, deletes the install ID and
   sends nothing more. [What Chronotif sends](usage-data.md) lists every field, and ADR 0016
   explains why.
5. **Feedback**, only when you write a message under *Settings → Send feedback* (or at
   [chronotif.com/feedback](https://chronotif.com/feedback)) and tap Send. It's emailed privately
   to the developer and never posted. A way to reach you is optional and only used to reply.
6. **Custom actions**, only when you run one you set up under *Settings → Actions*. A web request
   goes to the address you gave it, with the text or file you hand it. A public IP check asks
   Cloudflare (`one.one.one.one`), and an online check asks Google (`gstatic.com`).

### The accessibility service

The optional status-bar swipe uses an accessibility service to place a touch area over the left
half of the status bar, and to close the system shade when you open Chronotif from its Quick
Settings tile. While it's on, the same service also locks the phone for Sleep and Double-tap to
sleep, and runs the edge handle's system actions (Back, Recents, Screenshot, Quick Settings, Lock
screen, the power menu and split screen), which Android allows no other way. On Android 13 and
later, while an edge-handle gesture is set to Cut, Copy, Paste or Select all, the service also acts
as a second input method beside your keyboard, so it can edit the text field you're typing in. The
service subscribes to no accessibility events and can't retrieve other apps' screen content;
notification content comes separately through notification access.

Some banking apps refuse to run while any accessibility service is on. Add the **Chronotif
Superpowers** Quick Settings tile to switch the service off before opening one; tap it again to
get to Android's page to turn it back on. On Android 13 and later, Settings → Superpowers offers
the tile; on 11 and 12, edit Quick Settings (the pencil) and drag it in. An app can turn its own
service off but not on.

## Install

1. Download `chronotif-vX.Y.Z.apk` from
   [Releases](https://github.com/nagarete/chronotif/releases) (verify against the `.sha256` file if you like) and open it from
   your file manager or browser. Allow "install unknown apps" for that app if asked.
   Google Play Protect may stop the install because it hasn't seen the app before; see
   [Google Play Protect](#google-play-protect) below.
2. Open **Chronotif** and work through *Permissions*:
   - **Notification access.** Android 13+ blocks this for apps installed outside the Play
     Store, so the first attempt shows **"App was denied access: access to this permission
     can put your personal and financial info at risk"** (or a greyed-out toggle). That is
     expected. Press **Close**, then allow it once:
     1. Open **Settings → Apps → Chronotif** (or long-press the app icon → *App info*).
     2. Tap **⋮** (top right) → **Allow restricted settings**, and confirm with your PIN or
        fingerprint if asked. On **HyperOS** it's a switch instead: scroll down App info to
        **Advanced settings → Allow restricted settings**.
     3. Go back to Chronotif and tap **Grant** on *Notification access* again; this time the
        toggle works.

     *Allow restricted settings* only appears after you have tried to enable the permission
     once. If you don't see it, try the toggle first, then come back.

     <img src="../website/public/screens/install-denied.webp" width="300" alt="Android's 'App was denied access' dialog, with a Close button.">
     <img src="../website/public/screens/install-restricted.webp" width="300" alt="App info on HyperOS, with the Allow restricted settings switch under Advanced settings highlighted.">
   - **Display over other apps**: for the edge handle, the lock-screen view, and opening the
     panel over the current app without pausing it.
3. Optional: add the **Chronotif** Quick Settings tile (button in setup on Android 13+).
4. Optional: turn on the **status-bar swipe** (see [Status-bar swipe](#status-bar-swipe)).

After that you never need to open the app again. Use the edge handle or the tile.

### Updates

Choose **Stable** or **Nightly** under **Settings → Updates → Update channel**. Stable is the
default in stable APKs. Installing a nightly APK opts into Nightly unless you already chose a
channel. Both channels use the same app ID and signing key, so updates keep your settings and
permissions. Nightly contains changes still being tested. Switching back to Stable waits for
that version's stable release or a newer one; it does not downgrade the app.

Get stable from [the latest release](https://github.com/nagarete/chronotif/releases/latest)
and nightlies from [the release list](https://github.com/nagarete/chronotif/releases?q=nightly&expanded=true).
v0.2.2 and older have no channel setting. Install a nightly APK once to opt into Nightly.
Older updaters ignore nightly tags and continue to receive stable versions.

To update through [Obtainium](https://github.com/ImranR98/Obtainium), use the
[Get it on Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522app.chronotif%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252Fnagarete%252Fchronotif%2522%252C%2522author%2522%253A%2522nagarete%2522%252C%2522name%2522%253A%2522Chronotif%2522%252C%2522additionalSettings%2522%253A%2522%257B%255C%2522includePrereleases%255C%2522%253Afalse%252C%255C%2522verifyLatestTag%255C%2522%253Atrue%257D%2522%257D) link in the README or on chronotif.com. It adds
`app.chronotif` with *Include prereleases* off and *Verify the 'latest' tag* on, so Obtainium
follows the same stable releases as GitHub's latest link and skips nightlies, which are
prereleases. Chronotif's own updater keeps running too; turn off *Install updates by themselves*
if you'd rather Obtainium decides when to install.

Chronotif checks GitHub Releases once a day, on any network; the check reads a few kilobytes.
It doesn't check while *Chronotif is on* is switched off.
A newer version downloads on any network, since the APK is small (ADR 0027). A download cut
short by losing the network tries again later. The APK is checked against the release's
`.sha256` file, then:

- If *Settings → Updates → Install updates by themselves* is on (it is unless you turn it off)
  and **Install unknown apps** is allowed for Chronotif (Android 12+), the update installs
  silently once the battery isn't low, and you get an "updated" notification.
- Otherwise an **Update available** notification asks you to install it, and one tap does. On
  Stable it comes back each day until the update is installed; on Nightly it shows once per
  build, since a new one comes most days.

*Settings → Updates* warns when notifications are off, since then Update available can't reach you.

*Check for updates* does the same thing on demand, on any network. The check reads the public release pages
on github.com and sends nothing about you or your notifications. If GitHub is limiting
requests from your network, the check says so; try again later or on another network. Android only accepts an update signed with
the same key as the installed app, so a tampered APK can't install.

Updating from **v0.1.0** has to be done by hand once: uninstall it, then install the new
version. v0.1.0 has no updater and was signed with a temporary key.

### Google Play Protect

Chronotif isn't on the Play Store, so **Google Play Protect** checks it the first time you
install it (and sometimes after an update). This is about the app being unknown to Google, not
about a problem with the APK. What you see depends on the phone and Play Protect version:

- **"Send app for a security check?"** or **"App scan recommended"**: tap **Scan app** (or
  **Send**). The install continues once the scan finishes.
- **"Blocked by Play Protect"** or **"Unsafe app blocked"**: tap **More details → Install
  anyway**.
- A bare **"App not installed"**: see below.

#### "App not installed"

Installing an unknown, newly released app from a file manager can also fail with a bare
"App not installed" (in `adb logcat`: `INSTALL_FAILED_VERIFICATION_FAILURE: Install not
allowed`). That's Play Protect too. Pause its scanning for a day, then open the APK again:

1. Open the **Play Store**, tap your profile icon, then **Play Protect**.
2. Tap **⚙** (top right).
3. Switch off **Scan apps with Play Protect**.
4. Choose **Pause**, not *Turn off*. Scanning turns itself back on the next day.

Or install over USB with `adb install chronotif-vX.Y.Z.apk`, which skips the on-device check.

<img src="../website/public/screens/install-playprotect-menu.webp" width="300" alt="The Play Store profile menu, with Play Protect highlighted.">
<img src="../website/public/screens/install-playprotect-home.webp" width="300" alt="The Play Protect screen, with the settings gear at the top right highlighted.">
<img src="../website/public/screens/install-playprotect-settings.webp" width="300" alt="Play Protect settings, with the Scan apps with Play Protect switch highlighted.">
<img src="../website/public/screens/install-playprotect-pause.webp" width="300" alt="Pause app scanning instead? dialog, with the Pause button highlighted.">

### Xiaomi / HyperOS / MIUI (Poco X3 NFC, Xiaomi 17T Pro)

Xiaomi adds its own permission layer. In setup, the *Xiaomi permissions* and *Xiaomi autostart*
buttons jump to the right screens:

- **Other permissions → Show on Lock screen**: required for the lock-screen view.
- **Other permissions → Display pop-up windows while running in the background**: required for
  the handle and lock-screen view to open.
- **Autostart**: on. Required: without it, MIUI blocks Chronotif from reconnecting after you
  clear recent apps, after a reboot, or whenever it closes Chronotif in the background.
  Notification access stays granted, but Chronotif stops receiving notifications until you turn
  access off and on again. Setup shows a warning when this happens.
- **Battery saver → No restrictions** for Chronotif (App info → Battery saver).

Optionally, lock Chronotif in Recents so the system doesn't kill it.

If you use the status-bar swipe, Xiaomi Security may now and then ask whether Chronotif should
keep its accessibility access. Choose to keep it, or the swipe stops working.

### Status-bar swipe

Android doesn't let apps receive touches on the status bar, except through an accessibility
service. Chronotif's is optional. It places an invisible touch area over the **left half** of
the status bar (on HyperOS, the side that opens notifications). Tap or swipe down there and
Chronotif opens instead of the system notifications. The right half keeps its normal system
behaviour, e.g. Control Center. When you use the Quick Settings tile, it also closes the system
shade, so the panel can open over your app without pausing it.

While it's on, the edge handle can also run the actions Android allows only through this service:
Recents, Back, Screenshot, Quick Settings, Lock screen, Power menu and Split screen. Pick them under
*Settings → Edge handle → Gestures*. **Lock screen** locks the phone at once, as the power button
does. **Sleep** does the same while the service is on; without it, Sleep turns the screen black and
waits for Android's shortest screen timeout.

**Cut**, **Copy**, **Paste** and **Select all** act on the text field you're typing in, as its own
menu would. They need Android 13 or later. While a gesture is set to one, the service acts as a
second input method beside your keyboard: Android then tells it when a text field starts and where
the cursor is, and it edits only that field. It doesn't read the text.

The service subscribes to no accessibility events and can't retrieve other apps' screen
content. Notification content still comes only through notification access.

It also needs **Display over other apps**: besides the touch area, Chronotif keeps a 1-pixel,
fully transparent, untouchable overlay that tells it when a fullscreen app hides the status bar.
Without that permission the touch area isn't shown.

To turn it on, open **Settings → Superpowers**, tap **Grant** next to *Accessibility*, and turn on
Chronotif's service in Android's Accessibility settings. Depending on the phone it's listed as
**Chronotif Superpowers** or **Chronotif**, sometimes under *Downloaded apps*. Back in Settings,
Chronotif offers to take you to the edge handle's gestures, where the actions Superpowers unlock
(Recents, Back, Screenshot, Lock screen, Cut, Copy, Paste and more) are picked. Android 13+ may block this for sideloaded apps the same way as
notification access; use **Allow restricted settings** as described in [Install](#install), then
try again. Android shows a warning that the service can control your device; that's the
standard warning for every accessibility service.

The touch area is hidden while the phone is locked, in landscape, while Chronotif's own panel or
lock-screen view is open, and when *Superpowers → Status-bar swipe* or *Chronotif is on* is off. While a
fullscreen app hides the status bar, touches pass through to the app. It covers the main display
only.

**Phones that take the swipe** (Android 16, and TCL's Android 15; not HyperOS): the system takes
a downward swipe on the status bar for its own shade, even over Chronotif's touch area. Chronotif
notices, closes that shade and then opens its panel, so the system shade shows for about half a
second first. A tap on the status bar opens Chronotif directly.

**Fullscreen apps** (videos, games): the status-bar swipe doesn't work there. When you swipe the
status bar in temporarily, the system handles swipes on it itself, so they open the system shade.
To open Chronotif in fullscreen, use the Quick Settings tile, or turn off the edge handle's
*Hide in landscape*.

### One-time codes (Android 15+)

From Android 15, the system hides notifications it marks as sensitive, mostly one-time codes,
from notification listeners it doesn't trust. Chronotif then gets only the app's name and
**Sensitive notification content hidden**, and shows that. The system shade still shows the
code. Android trusts a listener that holds a permission only system and preinstalled apps can
get, so a sideloaded app can't ask for it on screen. You can allow it once over adb from a
computer, with USB debugging on:

```sh
adb shell appops set app.chronotif RECEIVE_SENSITIVE_NOTIFICATIONS allow
```

For the debug build, use `app.chronotif.debug`. The Play build uses `app.chronotif` too.

Android decides whether to trust a listener when it connects, so reconnect Chronotif afterwards:
turn its notification access off and on, restart the phone, or run

```sh
adb shell cmd notification disallow_listener app.chronotif/app.chronotif.ListenerService
adb shell cmd notification allow_listener app.chronotif/app.chronotif.ListenerService
```

New codes then show in full, with a button that copies them. `adb shell appops get app.chronotif RECEIVE_SENSITIVE_NOTIFICATIONS`
shows the current setting: `allow` once granted, `ignore` or `default` otherwise. Updates keep the
setting; uninstalling Chronotif clears it, so run the command again after a reinstall. To undo it,
run the first command with `default` instead of `allow`, then reconnect.

The codes are then treated like any other notification: kept in memory on the phone, and on the
lock-screen view shown or hidden by Android's lock-screen privacy setting.

## Using it

- **Open the panel**: swipe down on the edge handle, or use the QS tile. *Settings → Edge handle →
  Gestures* picks what each gesture does. With the
  [status-bar swipe](#status-bar-swipe) on, tap or swipe down on the left half of the status bar.
- **Close**: back, tap empty space, or fling up at the end of the list.
- **Open a notification**: tap it.
- **Dismiss**: swipe sideways. Swiping a collapsed stack dismisses the whole stack.
  **Clear** clears EARLIER; × clears an expanded stack.
- **Swipe actions** (*Settings → Panel → General*, off at first): pick what swiping left and right
  does. Mark as read and Archive press the app's own button, and a card without one is cleared.
  For Gmail, swiping to Archive needs *Archive* picked in Gmail under *Settings → General settings
  → Default notification action*. Mark as read works for Google accounts. *Snooze length* sets how
  long a swipe snoozes for; *Custom* takes any length from 5 minutes to 24 hours.
- **Expand**: tap the chevron. Expanded cards show full text, all conversation messages
  Android currently supplies, pictures and actions. Conversation history includes already-checked
  messages without requiring you to open EARLIER first.
- **Preview**: press and hold a card to see its full message and photo, with its buttons, Pin and
  Snooze. It doesn't open the app or mark the card read.
- **Copy a one-time code**: tap *Copy 482913* on the card. On Android 15 and later, codes have to be
  [allowed over adb](#one-time-codes-android-15) first.
- **Reply**: expand, tap the reply action, type, send. Once the app adds it to the chat, your reply
  shows as "You: …" under the message it came after.
- **Lock screen**: tap outside a card or swipe up (or use fingerprint/face) to unlock; back
  reveals the system lock screen. Left untouched, Chronotif stays visible until Android puts the
  display to sleep, without a timed handoff to the stock lock screen. This follows the stock lock
  screen's short timeout, not the device's longer display timeout. Double-tap empty space to turn
  the screen off: it goes black at once and the display sleeps a few seconds later (ADR 0014).
  Tap the clock for your alarms or the date for your calendar; both ask you to unlock first.
  *Settings → Lock screen* chooses Off / *When something is new* /
  *Whenever there are notifications* (default; installs from before 0.2.7 keep *When something is new*), and *Double-tap to sleep* (on by default) turns the
  double tap off.
- **Search**: find and open apps, do quick math, convert units, check the time in another city,
  convert currencies, find a contact or calendar event, jump to a Settings page, or hand anything else to your browser, all without the accessibility
  service. Pull down at the top of the panel or the lock-screen view, tap the edge handle or swipe it inward, tap the
  *Search* Quick Settings tile or home-screen widget, or long-press Chronotif's icon and pick
  *Search*. Before you type, it suggests the four apps that notified most recently, unless *Settings → Search → Suggestions* is off. Tap an answer
  to copy it. On the lock screen, opening anything asks you to unlock first. Contacts and events
  show while locked unless the lock screen hides sensitive content; then they stay hidden until
  you unlock. *Settings → Search* turns the pull-down off, picks the web
  search engine, turns currency rates off (on for new installs, off for installs from before 0.2.7 until turned on), and turns on contacts, calendar events and calling from Search, each off until you allow it.
  Until they're on or put off with *Not now*, it opens with a button for each, and it has buttons
  to add the Search widget and the Search tile.
- **Card size**: *Settings → Panel → General → Card size* draws the panel's notifications from
  80% to 150% of their usual size, text, icons and spacing together, with the system font size on
  top. The header and the lock screen keep their size.
- **Header**: the clock and date at the top of the panel, with a settings gear at the end. Tap the
  clock to open your alarms, the date to open your calendar, or the gear to open Android's
  Settings; tapping elsewhere in the header closes the panel.
  *Settings → Panel → Header* turns the clock off (then only the date shows), sets its size
  (32–112 sp, growing with the system font size, shrinking to fit a narrow screen), picks the
  Time format (System, 12-hour or 24-hour, also used by the lock-screen clock and Search), puts the
  date under or beside the clock (lined up at the top, center or bottom), chooses whether the
  weekday and year show and whether the weekday and month are short, and hides the gear. The
  date's order follows your language. A date that doesn't fit beside the clock moves under it.
- **Tutorial**: *Settings → Tutorial* runs the real panel with made-up notifications, a step at a
  time, each with Back and Continue. Its five parts are Notifications, Edge handle, Search, Actions
  and Lock screen (on a stand-in). Your own notifications are hidden meanwhile and nothing reaches
  an app or counts as a check. The step you left at is kept.
- **Turn it off**: switch off *Settings → Chronotif is on* to hide the edge handle, status-bar
  swipe and lock-screen view and stop everything in the background, update checks included. Your
  permissions and settings are kept for when you turn it back on. The Quick Settings tile shows
  "Off" and opens Settings.

The panel opens as a window over the current app only when Chronotif may *display over other
apps* and the phone is unlocked. Otherwise it opens as a regular screen, which pauses the app
underneath. From the Quick Settings tile it only opens as a window when the
[status-bar swipe](#status-bar-swipe) is in use (its service closes the system shade first) and
the phone runs Android 12 or newer.

## Limitations

Android doesn't let a third-party app replace the system shade or lock screen, so Chronotif
works **alongside** them:

- Swiping down from the top still opens the system shade, unless you turn on the
  [status-bar swipe](#status-bar-swipe); even then, the right half of the status bar and the
  launcher's own swipe down on the home screen and swipes in fullscreen apps still open the
  system's. Heads-up banners are
  still the system's.
- The lock-screen view is an activity on top of the (still locked) keyguard. You may briefly see
  the system lock screen as the screen turns on. It shows your home wallpaper.
- On stock Android 8+, the system posts "Chronotif is displaying over other apps". Long-press it
  to turn that notification off.
- Custom notification layouts (RemoteViews) are rendered from their text, not pixel-for-pixel.
  When such a notification has no large icon, the biggest photo inside its layout shows instead.
- On Android 15+, one-time codes show as *Sensitive notification content hidden* until you allow
  them over adb; see [One-time codes](#one-time-codes-android-15).
- Apps that refuse input while *any* overlay is on screen (rare, mostly banking) may complain.
  Disable the edge handle and the status-bar swipe, and use the tile instead.

## Build

Requirements: JDK 17+ and the Android SDK (platform 36).

```sh
./gradlew testDebugUnitTest lintDebug assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

Without signing variables, release builds are signed with the debug key. To sign properly:

```sh
keytool -genkeypair -v -keystore release.jks -alias chronotif -keyalg RSA -keysize 4096 -validity 10000
export CHRONOTIF_KEYSTORE=$PWD/release.jks CHRONOTIF_KEYSTORE_PASSWORD=… \
       CHRONOTIF_KEY_ALIAS=chronotif CHRONOTIF_KEY_PASSWORD=…
./gradlew assembleRelease
```

Keep the keystore safe and out of git. Android only installs updates signed with the same key,
so losing it means every user has to uninstall and reinstall.

### Releasing on GitHub

`.github/workflows/build.yml` builds and tests pushes to main and pull requests, except those
that only touch `website/` (`website.yml` builds and deploys those; see `website/README.md`) or text
no build reads, such as `docs/` and Markdown files. Published
APKs require these repository secrets: `KEYSTORE_B64` (`base64 -w0 release.jks`),
`KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`. Both channels use this same signing key.
Each release includes an APK and its SHA-256 checksum, named `chronotif-<tag>.apk` and
`chronotif-<tag>.apk.sha256`. The in-app updater builds the download URLs from the tag, so keep
these names.

A pull request runs its checks side by side, each on its own runner: the tests, lint, the stable
and nightly release builds, and a debug APK for testers, under *test APK* in the Checks tab. Pushes
to main run them in one job, which saves the Gradle cache that publishes reuse.

`versionName` in `app/build.gradle.kts` is the next stable version. Nightlies append
`-nightly.<build>` and use tags `nightly-<version>-<build>`. Their version codes increase with
the build number; the stable version reserves the highest code in that version's range so
it can replace its nightlies. Build numbers must be 1 through 9998. Only the release build
gets the nightly number, and only in its manifest: code reads the version through `AppVersion`,
not `BuildConfig` (ADR 0034).

Each push to main saves Gradle's cache, and a publish restores the newest one. A publish of a
commit main has already built takes its tests, lint and compiled code from that cache, and the
website job gets ready alongside the APK build, so the release and the site are out in about a
minute. A manual run started while main's build is still going waits for it, then reuses it. A
commit main hasn't built, such as a tag on an older commit, builds in full and takes a few minutes.

At 01:00 Asia/Jakarta each day, CI publishes a nightly from main if its commit changed since
the last nightly. You can also run the build workflow manually to publish a nightly from a
selected branch. Scheduled and manual builds use the workflow run number. GitHub only runs
the schedule once this workflow is on the default branch. To hold changes back from nightly users,
pause the schedule with `gh variable set NIGHTLY_PAUSED --body true` and resume it with
`gh variable delete NIGHTLY_PAUSED`. While paused, manual runs and pushed tags still publish.

To publish a specific commit as a nightly, commit it and push a tag with an unused build
number greater than previous nightlies for the same version:

```sh
git tag nightly-0.4.0-1
git push origin nightly-0.4.0-1
```

To build that nightly locally:

```sh
./gradlew testDebugUnitTest lintDebug assembleRelease -PnightlyBuild=1
```

Release notes for chronotif.com/releases live in `website/src/releases.json`, written for people
using the app, not as a list of pull requests. `next` describes the coming stable: add to it in
the same pull request as a user-visible change that lands on main. Before tagging stable, move
`next` into the top of `stable` with that day's date (`YYYY-MM-DD`, UTC) and remove `next` until
there's something new to say. The website redeploys after each published release, so the notes
must be on main when the tag is pushed. A release video goes in `website/public/video/` as
`release-<version>.mp4` with a `-poster.webp` beside it, or as numbered parts listed under the
entry's `videos` (see `website/video/README.md`); the entry shows a video only once its file exists.

The app bundles the same file and shows its notes as What's new after an update, one line at a
time: a line added since the last build shows as new, and so does a reworded one. Reword a line
only when it's worth showing again.

To publish stable, push a tag matching `versionName`:

```sh
git tag v0.4.0
git push origin v0.4.0
```

Stable releases are marked as GitHub's latest release, including 0.x versions. Nightlies are
prereleases and never replace that link. After publishing stable, bump `versionName` to the
next patch version before publishing more nightlies. v0.4.1 is the current stable release.

### The dictionaries for Definitions

Search's Definitions download one file a language from this repo's releases (ADR 0026, ADR 0112).
English is built from an
[Open English WordNet](https://github.com/globalwordnet/english-wordnet/releases) release:

```sh
python3 -I tools/definitions/build.py english-wordnet-2025.xml.gz out/
gh release create definitions-oewn-2025 out/definitions-oewn-2025.db.gz --prerelease --latest=false \
  --title "Dictionary for Definitions (Open English WordNet 2025)" \
  --notes "Open English WordNet 2025, CC BY 4.0, https://en-word.net. Downloaded by Chronotif when Definitions is turned on."
```

It must be a prerelease: the stable updater follows `/releases/latest`, and a dictionary release
there would hide the app's. Never replace a published file; the app pins its SHA-256. For a newer
one, build it, publish it under a new tag, and change its version, hash and two sizes in
`Dictionary.kt` from what the script prints. Phones with that language on fetch it on Wi-Fi after the
update, and keep the old one until then.

Japanese and Chinese are built from the day's [JMdict](http://ftp.edrdg.org/pub/Nihongo/JMdict_e.gz)
and [CC-CEDICT](https://www.mdbg.net/chinese/dictionary?page=cc-cedict), and named after its date:

```sh
python3 -I tools/definitions/build_glosses.py japanese JMdict_e.gz out/
python3 -I tools/definitions/build_glosses.py chinese cedict_1_0_ts_utf-8_mdbg.txt.gz out/
gh release create definitions-jmdict-2026-12-28 out/definitions-jmdict-2026-12-28.db.gz --prerelease --latest=false \
  --title "Dictionary for Japanese definitions (JMdict 2026-12-28)" \
  --notes "Built from JMdict, the property of the Electronic Dictionary Research and Development Group (https://www.edrdg.org), used under its licence: https://www.edrdg.org/edrdg/licence.html. This file is CC BY-SA 4.0. Downloaded by Chronotif when Japanese definitions are turned on."
gh release create definitions-cedict-2026-12-28 out/definitions-cedict-2026-12-28.db.gz --prerelease --latest=false \
  --title "Dictionary for Chinese definitions (CC-CEDICT 2026-12-28)" \
  --notes "Built from CC-CEDICT, published by MDBG (https://cc-cedict.org). This file is CC BY-SA 4.0. Downloaded by Chronotif when Chinese definitions are turned on."
```

Take a newer JMdict and CC-CEDICT with each stable release: both are corrected daily, and an app that
ships an old copy keeps its mistakes.

## Code map

```
app/src/main/java/app/chronotif/
  core/                 logic that needs no Android, unit-tested; core/Attention.kt is the
                        attention model: Priority, New and Earlier, and stacks
  ListenerService.kt    the notification listener; screen on, off and unlock events
  NotifStore.kt         in-memory mirror of active notifications
  CardSource.kt         where the panel and lock-screen list get notifications and send what the
                        user does: the real ones, or made-up samples that never reach Android
  EdgeHandle.kt, StatusBarSwipe.kt, PanelTile.kt   the ways into the panel
  LockPolicy.kt         when the lock view appears and what it may reveal
  Prefs.kt              saved settings and the last check
  ui/Panel.kt           opens the panel; ui/PanelView.kt is its content and gestures
  ui/LockActivity.kt    the lock-screen view
  ui/NotifList.kt       draws the sections for both; ui/CardView.kt is one card or stack
  ui/SearchOverlay.kt   Search
  ui/FirstRunActivity.kt, ui/SetupActivity.kt   the first setup pages, and Settings
```

The files that use the network are listed in [CONTRIBUTING.md](../CONTRIBUTING.md).

## Contributing

Issues and pull requests are welcome. See [CONTRIBUTING.md](../CONTRIBUTING.md) for the ground
rules (local-first, lightweight) and [SECURITY.md](../SECURITY.md) to report
vulnerabilities privately.

## License

Chronotif is free software, licensed under the **GNU General Public License v3.0 or later**
(GPL-3.0-or-later). See [LICENSE](../LICENSE). You may use, study, modify and share it. Modified
versions you distribute must stay open source under the same license.
