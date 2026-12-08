# Opening a browser's new tab or private tab from another app

Asked in Feedback: "allow shortcuts in search like chrome new tab and new incognito tab shortcuts." These are the long-press shortcuts on the browser's icon. This note records what an ordinary app such as Chronotif can do about them. It was checked on 2026-12-08 against Chromium `main`, Firefox for Android (Fenix) `main`, and a phone with Chrome 158, Brave 1.100, Firefox 161 and Arc installed. ADR 0038 is the decision built on it.

## Launcher shortcuts can't be listed or started

The shortcuts on a long-pressed icon come from `ShortcutManager`. Only the default launcher, or the default assistant, can read and start another app's shortcuts. `LauncherApps.getShortcuts()` and `startShortcut()` throw `SecurityException` unless `LauncherApps.hasShortcutHostPermission()` is true, and Android grants that only to those two roles ([LauncherApps docs](https://developer.android.com/reference/android/content/pm/LauncherApps#hasShortcutHostPermission())). Chronotif is neither, and taking either role is ruled out by ADR 0008. So Chronotif can't copy a browser's shortcuts. It can only use entry points the browser exports to every app.

## Chrome and other Chromium browsers

**Incognito: works, through `IncognitoTabLauncher`.** Chromium exports an activity, with no permission, for the intent action `org.chromium.chrome.browser.incognito.OPEN_PRIVATE_TAB` ([AndroidManifest.xml](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/android/java/AndroidManifest.xml), `IncognitoTabLauncher`, `android:exported="true"`). When it starts, it builds Chrome's own trusted intent, `IntentHandler.createTrustedOpenNewTabIntent(this, true)`, and starts it. So the new Incognito tab opens whoever called ([IncognitoTabLauncher.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/android/java/src/org/chromium/chrome/browser/incognito/IncognitoTabLauncher.java)). Only one thing depends on the caller. `shouldFocusOmnibox()` puts the cursor in the address bar only for a Google-signed app (`ExternalAuthUtils.isGoogleSigned`), so from Chronotif the Incognito tab opens without the keyboard. The component is disabled in the manifest. Chrome enables it at start-up while Incognito is allowed for the profile (`updateComponentEnabledState`, called from [ProcessInitializationHandler.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/android/java/src/org/chromium/chrome/browser/init/ProcessInitializationHandler.java)), and turns it off when a policy or parental controls disable Incognito. On the test phone it was enabled in both Chrome 158 and Brave 1.100 (`cmd package query-activities -a org.chromium.chrome.browser.incognito.OPEN_PRIVATE_TAB`).

**The extra `EXTRA_OPEN_NEW_INCOGNITO_TAB`: ignored from other apps.** `IntentHandler.shouldIgnoreIntentUrl` drops any intent carrying `com.google.android.apps.chrome.EXTRA_OPEN_NEW_INCOGNITO_TAB` unless it came from Chrome itself, is a Custom Tab, or matches the URL Chrome itself handed out (`isAllowedIncognitoIntent`) ([IntentHandler.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/android/java/src/org/chromium/chrome/browser/IntentHandler.java)). So adding that extra to a `VIEW` intent does nothing.

**A blank new tab: not reachable. The search box is.** Chrome's own "New tab" shortcut opens the New Tab Page with a trusted intent (`createTrustedOpenNewTabIntent(context, false)`), which another app can't forge. The NTP's `chrome-native://` address is also refused from untrusted callers (`isUrlUnsafe`). `Browser.EXTRA_CREATE_NEW_TAB` on a `VIEW` intent does open a new tab (`getTabOpenType`), but only for a web address, never the NTP. What any app can open is Chrome's search box. Its `SearchActivity` is exported for `android.intent.action.WEB_SEARCH`. With no query it shows the address bar with the keyboard up, and what's typed there opens in a new tab (`SearchActivity.openChromeBrowser`) ([SearchActivity.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/android/java/src/org/chromium/chrome/browser/searchwidget/SearchActivity.java), [SearchActivityUtils.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/android/java/src/org/chromium/chrome/browser/searchwidget/SearchActivityUtils.java)). Chrome's home-screen search widget opens the same box. Brave ships the same activity.

**Incognito Custom Tabs** (`EXTRA_ENABLE_EPHEMERAL_BROWSING` and friends) open a private page inside the calling app, not a tab in the browser, so they don't answer the request.

**While locked**, Chrome can ignore intents (`ChromeFeatureList.sBlockIntentsWhileLocked` in `shouldIgnoreIntentUrl`). Chronotif asks to unlock before opening anything, so this doesn't apply.

## Firefox

Firefox's "New tab" and "New private tab" shortcuts send the actions `org.mozilla.fenix.OPEN_TAB` and `org.mozilla.fenix.OPEN_PRIVATE_TAB`. `IntentReceiverActivity` handles them through `NewTabShortcutIntentProcessor`, which opens the search bar in a new normal or private tab (or the homepage, if *Homepage as new tab* is on), and it doesn't check who sent them ([NewTabShortcutIntentProcessor.kt](https://github.com/mozilla-firefox/firefox/blob/main/mobile/android/fenix/app/src/main/java/org/mozilla/fenix/shortcut/NewTabShortcutIntentProcessor.kt), [IntentReceiverActivity.kt](https://github.com/mozilla-firefox/firefox/blob/main/mobile/android/fenix/app/src/main/java/org/mozilla/fenix/IntentReceiverActivity.kt)).

No intent filter declares those actions, and Android 13 blocks an explicit intent that matches none of the target component's filters ([Android 13 behaviour changes](https://developer.android.com/about/versions/13/behavior-changes-13#intent-filters)). So sending them straight to `IntentReceiverActivity`, which has `VIEW` filters, would be blocked. That rule skips components with no intent filters at all. Firefox keeps `org.mozilla.gecko.BrowserApp`, an exported `activity-alias` of `IntentReceiverActivity` from the old Fennec days, with no filters ([AndroidManifest.xml](https://github.com/mozilla-firefox/firefox/blob/main/mobile/android/fenix/app/src/main/AndroidManifest.xml)). Explicit intents with either action go through that alias. The alias resolves in Firefox 161 on the test phone.

## Not checked

Samsung Internet, Edge, Opera, DuckDuckGo and Vivaldi weren't checked one by one. Any Chromium browser that keeps `IncognitoTabLauncher` or `SearchActivity` gets the matching row, as Brave does, and any Fenix build (Beta, Nightly, forks) with the alias gets Firefox's. A browser with neither gets no row. Arc (`company.thebrowser.arc`) has neither.

## Still to confirm on a phone

The test phone was locked during this research, so none of the rows were opened. Before release, check on a phone:

- Chrome: *New Incognito tab* opens an Incognito tab, and *New tab* opens the search box, where typing an address opens it in a new tab.
- Brave: both rows, the same way.
- Firefox: both rows open a new tab through the alias, which confirms Android 13's filter rule lets it through.
