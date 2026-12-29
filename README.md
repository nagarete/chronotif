# Chronotif

See what happened while you were away, without clearing everything to feel caught up.

Chronotif is a free, open-source notification panel and optional lock-screen view for
Android. It shows notifications newest first, keeps what arrived since your last check
under New, and folds what you've already checked into Earlier. Those notifications
stay accessible without competing for the same attention.

It also has an offline Search, an edge handle and ten styles. See
[What else it does](#what-else-it-does).

**Android 11 or newer.** No accounts or ads. Your notifications stay on your phone. From 0.2.7,
Chronotif sends anonymous [Usage data](docs/usage-data.md), never anything from your notifications,
and you can turn it off under *Settings → Privacy and about*.

[Download stable](https://github.com/nagarete/chronotif/releases/latest) ·
[Nightly builds](https://github.com/nagarete/chronotif/releases?q=nightly&expanded=true) ·
[Website & interactive demo](https://chronotif.com) ·
[Setup help](docs/guide.md#install)

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522app.chronotif%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252Fnagarete%252Fchronotif%2522%252C%2522author%2522%253A%2522nagarete%2522%252C%2522name%2522%253A%2522Chronotif%2522%252C%2522additionalSettings%2522%253A%2522%257B%255C%2522includePrereleases%255C%2522%253Afalse%252C%255C%2522verifyLatestTag%255C%2522%253Atrue%257D%2522%257D"><img src="website/public/badge-obtainium.png" height="48" alt="Get it on Obtainium"></a>





https://github.com/user-attachments/assets/9d86370d-1485-4374-9aa4-5f64a284c57f





<table align="center">
  <tr>
    <td align="center" valign="top" width="33%">
      <img src="website/public/screens/panel-480.webp" width="220" alt="Notification panel: a music player, New 2 with a calendar reminder and a chat, then Earlier from 57 minutes to 1 hour ago."><br>
      <b>The panel</b><br><sub>New since your last check, then Earlier, newest first.</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="website/public/screens/lock-chat-480.webp" width="220" alt="Lock-screen view with a three-message chat opened under New and a 6 earlier pill."><br>
      <b>The lock screen</b><br><sub>What's new, up front. A chat opens into its messages.</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="website/public/screens/arrive-480.webp" width="220" alt="The panel with a group chat back at the top of New after a new message."><br>
      <b>A new message</b><br><sub>Its chat comes back to the top of New.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%">
      <img src="website/public/screens/check-480.webp" width="220" alt="The panel after a check: everything under Earlier, newest first."><br>
      <b>After a check</b><br><sub>Everything you saw moves to Earlier, still in order.</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="website/public/screens/panel-earlier-480.webp" width="220" alt="Earlier with an opened stack of three parcel updates, and a 1 running pill at the bottom."><br>
      <b>Stacks and Running</b><br><sub>A burst from one app folds into a stack; ongoing items wait behind a pill.</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="website/public/screens/preview-480.webp" width="220" alt="A Preview of a chat message with its photo shown large."><br>
      <b>Press and hold</b><br><sub>Preview the message and its photo without opening the app.</sub>
    </td>
  </tr>
</table>
<p align="center"><sub>Screenshots from a Xiaomi 17T Pro. The apps, people and messages are made up, posted by demo apps for these pictures.</sub></p>

## Why I built it

On my iPhone, I could glance at notifications and understand what had happened since
I last checked. On my Xiaomi running MIUI/HyperOS, older Discord or Instagram activity
could appear above newer WhatsApp or Gmail notifications. I had to scan the whole list
to work out what was new. Checking my phone became a small source of anxiety.

Clearing everything made the screen tidier, but removed notifications I might still
need. I built Chronotif so I could catch up, let checked notifications become less
prominent, and keep them available for later.

## How it works

| Section | What you see |
| --- | --- |
| Calls and media | Ongoing calls, then music and video players, at the top. These never count as new. |
| Priority | Apps or channels you mark Priority, and cards you pin. They stay up through checks until you open or clear them. |
| New | Notifications that arrived since your last check, newest first. |
| Earlier | Notifications you've already checked, dimmed and smaller, still newest first. A burst from one app folds into a stack. |
| Running | Services, connected devices, downloads and navigation, behind an "N running" pill at the bottom. |

Open the panel to catch up, then close it: what you saw moves to Earlier, and the next message
appears under New. New means "since your last check", so after two hours away everything from
those two hours is still New. The [guide](docs/guide.md#how-it-works) explains what counts as a
check.

Chronotif works alongside Android's notification shade and lock screen; it doesn't replace them.

## What else it does

- **Offline Search.** Apps, files, contacts, calendar events and Settings pages, plus math, units,
  currencies, world time, timers, alarms, and what English, Japanese and Chinese words mean.
- **Lock-screen view.** A big clock with what's new under it, music artwork, and two corner shortcuts.
- **Edge handle.** A small handle on the screen's side; each gesture does the action you pick.
- **Ten styles.** Classic, Stock, Glass, Frosted, Solid, Clear, Soft, Deep, Smoked and Bright,
  then your own blur, opacity and colours.
- **App levels.** Priority keeps an app on top, Quiet sends it straight to Earlier, Excluded hides it.
- **Pins.** Hold any card and tap *Pin* to keep it on top.
- **Copy code.** A card with a one-time code has a button that copies it (Android 15 and later need a
  [one-time adb step](docs/guide.md#one-time-codes-android-15)).
- **Swipe actions.** Swipe left or right to clear, snooze, mark as read or archive.
- **Reply and act** from the card, without opening the app.
- **Tutorial.** Walks through the panel, Search and the lock screen with made-up notifications.

## Get started

1. Download the APK from [GitHub Releases](https://github.com/nagarete/chronotif/releases)
   and open it. Allow your browser or file manager to install unknown apps if asked.
   [Obtainium](https://github.com/ImranR98/Obtainium) users can use the badge above.
2. Open Chronotif and grant **Notification access**.
3. Allow **Display over other apps** for the edge handle and lock-screen view.
4. Optionally add the **Chronotif** Quick Settings tile, or turn on the
   [status-bar swipe](docs/guide.md#status-bar-swipe).

If Android blocks notification access, or one-time codes show as *Sensitive notification content
hidden*, the [installation guide](docs/guide.md#install) has the fix. Chronotif updates itself
from GitHub Releases unless you turn that off under *Settings → Updates*, where you can also pick
Stable or Nightly.

## Privacy and battery use

Your notifications stay in memory on your phone and are never sent anywhere. Chronotif sends
anonymous [Usage data](docs/usage-data.md) (counts, speeds, settings, phone model, crashes) unless
you turn it off under *Settings → Privacy and about*. No third-party libraries,
and no polling, foreground service or wakelocks. The [guide](docs/guide.md#privacy-and-network)
lists everything it stores and everything that goes online.

*Settings → Send feedback*, or [chronotif.com/feedback](https://chronotif.com/feedback), sends a
problem or an idea privately to the developer.

## Build from source

You need JDK 17+ and the Android SDK with platform 36.

```sh
./gradlew testDebugUnitTest lintDebug assembleRelease
```

The APK is at `app/build/outputs/apk/release/app-release.apk`. Without release signing
settings, this build uses the debug key. See the [build and release guide](docs/guide.md#build)
for signing instructions and the [code map](docs/guide.md#code-map) for a source overview.

## Contribute

Bug reports and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for
how to help and [SECURITY.md](SECURITY.md) to report a vulnerability privately.

Most testing so far has been on Xiaomi phones. Reports from Samsung, Pixel, OnePlus,
and other devices help check how Chronotif behaves across Android versions and
manufacturers. Include your phone model and Android version when reporting a problem.

Chronotif is licensed under [GPL-3.0-or-later](LICENSE). [NOTICE](NOTICE) asks Anthropic not to train on this
repository and reserves text-and-data-mining rights against it; it doesn't change the GPL.

iPhone and iOS are trademarks of Apple Inc. Chronotif is not affiliated with or endorsed by Apple.

Definitions use [Open English WordNet](https://en-word.net) (CC BY 4.0) for English,
[JMdict](https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project) for Japanese, the property
of the [Electronic Dictionary Research and Development Group](https://www.edrdg.org) and used under its
[licence](https://www.edrdg.org/edrdg/licence.html) (CC BY-SA 4.0), and
[CC-CEDICT](https://cc-cedict.org) (CC BY-SA 4.0) for Chinese.
