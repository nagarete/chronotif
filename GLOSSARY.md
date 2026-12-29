# Chronotif

Chronotif separates notifications that arrived since the last check from those already checked.

## Language

**Panel**:
Chronotif's notification screen, opened on demand on top of whatever is in use. Wherever Android allows, what's underneath keeps running, as it does under the system shade.
_Avoid_: Shade (the system's), drawer

**Card size**:
How big the Panel's notification list is drawn, 80% to 150% of its usual size, set in *Settings → Panel → General* (ADR 0065). Text, icons and spacing scale together; the header and the lock-screen view don't.
_Avoid_: Zoom, card scale, text size

**Animation speed**:
How long Chronotif's own animations take: Quick, Normal or Relaxed. It stretches motion that plays on its own, such as the Panel sliding in, never motion that follows a finger. Android's animation scale applies on top.
_Avoid_: Animation scale (Android's), transition speed

**Appearance**:
How the Panel, Search and the lock-screen view's cards look and what they sit on, as the user set it under *Settings → Appearance*: a Style, the Backdrop, card opacity, the Card finish, Corner radius, the Accent colour and the card colour. It never changes what shows, where, or in what order.
_Avoid_: Theme (Settings' light or dark), skin, customisation

**Style**:
One of the starting points for Appearance, each setting the Backdrop, card opacity and Card finish at once: Classic (Chronotif's own look), Stock, Glass, Frosted, Solid, Clear, Soft, Deep, Smoked and Bright. Moving a slider afterwards makes it Custom and keeps the Card finish. Only Stock changes colours.
_Avoid_: Preset, theme, Look (the edge handle's group)

**Backdrop**:
What the Panel and Search lay over the screen behind them: a blur and a dim. The lock-screen view has none; it sits on the wallpaper, or its Lock setup's Own picture, and Search opened from it lays only the dim kept for no blur. Where the phone offers no blur (before Android 12, or with blur turned off, as Battery saver does), the dim kept for no blur is used.
_Avoid_: Scrim, background

**Instant blur**:
The Appearance switch that gives a status-bar pull the Backdrop's blur from its start, rather than fading it in once the Panel has opened (ADR 0053). Off unless turned on. Other ways of opening the Panel blur at once either way.
_Avoid_: Fast blur, blur animation

**Stock**:
The Style that copies the look of the phone's own notification shade, worked out again each time the Panel is built, so it follows a system update. Only looks checked on a real phone are copied: on HyperOS 4 it's Glass. Elsewhere it's Classic with the phone's system card colours.
_Avoid_: System style, native, default

**Card finish**:
How a card's surface is drawn, apart from its colour and opacity: Flat or Glass.
_Avoid_: Material, texture

**Corner radius**:
How round a card's corners are, 0 to 32 dp (22 unless changed), in the Panel, Search and the lock-screen view (ADR 0088). Slivers, compact cards, the Media player's artwork and the pills beside the cards (Clear, "N running", an open stack's and a Preview's buttons, the lock-screen view's count) keep their share of it (ADR 0102).
_Avoid_: Roundness, corner size, border radius

**Glass**:
The Card finish (and the Style that sets it with a strong blur) where a card is a thin light veil with a bright rim and a soft glow inside the edge, so what's behind shows through, lighter than the gaps between cards. It takes the place of the card colour and card opacity. Where there is no blur behind it, as on the lock-screen view, a dark layer under the veil keeps text readable.
_Avoid_: Liquid glass, Frosted (no rim, keeps the card colour)

**Frosted**:
The Style where cards are see-through over a strong Backdrop blur, so what's behind shows through them softened. Without a blur, the cards are see-through over the dim alone. Its cards are Flat.
_Avoid_: Acrylic, transparent mode, Glass (has a rim and no card colour)

**Accent colour**:
The one colour Chronotif's own highlights take in the Panel, Search and the lock-screen view: counts, Send, links, progress, and the edge handle's New tint when that is left at the accent colour. Settings' colours are built from it too. The wallpaper's colour unless the user picks one of the fixed colours or makes their own with the colour picker; then Settings use the phone's own palette.
_Avoid_: Theme colour, primary colour

**Colour picker**:
Where the user makes a colour of their own: a colour wheel for Hue (around) and Vividness (outward), a Shade slider and a Hex code field with a round swatch of the colour beside it. For the Accent colour it keeps to colours that read on light and dark cards, moving a typed code to the nearest one that does; for the edge handle's colours it takes any colour as typed (ADR 0033, ADR 0067, ADR 0071).
_Avoid_: Colour wheel, custom colour (in prose)

**New**:
Notifications that brought new activity since the user's last meaningful check. For a conversation, only its messages that arrived since that check are New. A conversation whose New messages were all swiped away isn't New, even if checked messages remain.

**Earlier**:
Still-active notifications the user has already checked, receded but still newest first. A conversation folds into a Conversation stack, and one app's neighbouring cards fold into an App stack. A conversation can sit in New and Earlier at once, split by message.

**Conversation stack**:
A conversation shown as one card per message, collapsed to its latest message with a count until opened.

**Own reply**:
A message the user sent, as the app lists it in the conversation, whether typed in Chronotif or sent another way. It shows as a "You: …" line on the card of the message it came after and never counts as New. A conversation that lists only Own replies shows them on one card in Earlier.
_Avoid_: Outgoing message, sent message

**App stack**:
One app's cards that sit next to each other in Earlier or Priority and arrived within 30 minutes of the newest of them, collapsed to that newest card, with a count of its cards, until opened. Opening it shows its cards in the same place, so it never puts an old card above a newer one from another app. A Conversation stack with several messages never joins one. With *Stack chats from different people* off, a chat's card joins only cards from the same chat.
_Avoid_: Group, per-app stack (the old design that gathered all of an app's cards)

**Account row**:
The line above a card's title naming the app and its sub text, such as "Gmail · maya.chen@example.com". An expanded card always shows it; a Gmail card shows it collapsed too, so mail to different accounts can be told apart (ADR 0081).
_Avoid_: Header (the Panel's clock and date), subtitle

**Conversation history**:
The messages Android currently supplies for a conversation, including messages already checked. It is distinct from the Earlier section.

**Avatar**:
The picture of the person or group a conversation is with, shown in place of the app icon (which shrinks to a badge on it). Only conversations have one, and it is never shown when content is hidden.
_Avoid_: Large icon, profile pic

**Attachment**:
An image, or a video's still frame, sent inside a message. Its card shows it as a thumbnail; the Preview shows it large, and from there it opens full screen and can be saved without opening the app.
_Avoid_: Picture (a non-conversation notification's single image, which opens the same way)

**Preview**:
One card held up on its own over a dimmed screen by pressing and holding it: its full text, its Attachment large, and the app's buttons. Nothing in the app is opened or marked read.
_Avoid_: Peek, long-press menu

**Copy code**:
The button on a card that shows a one-time code, named for what it copies ("Copy 482913"). It copies the code and leaves the card as it is (ADR 0096).
_Avoid_: Copy OTP, smart action

**Snooze**:
Hiding a notification for a chosen time, from its Preview. Android hides it everywhere and posts it again when the time is up; it then counts as New.
_Avoid_: Remind me, later

**Wake session**:
One continuous period from the display waking until it sleeps. Chronotif and the stock lock screen share this period.

**Double-tap to sleep**:
Double-tapping empty space on the lock-screen view puts the display to sleep, ending the Wake session, as double-tapping the stock lock screen does on phones that offer it. Like the display timing out, it is not a check.
_Avoid_: Double-tap to lock (the phone is already locked), screen off

**Clock face**:
The date and the time together at the top of the lock-screen view. *Show time* and *Show date* in *Settings → Lock screen → Clock* hide either or both (ADR 0046); with both hidden the Clock face takes no room and the list starts under the status bar.
_Avoid_: Clock widget, lock clock

**Time format**:
Whether Chronotif's clocks and times of day use 12 or 24 hours: System (Android's setting, the default), 12-hour or 24-hour, set in *Settings → Panel → Header* (ADR 0057). It covers the Panel and lock-screen clocks, Search and Snooze, not the status bar or other apps.
_Avoid_: Clock format, hour format, 24-hour switch

**Clock position**:
How far down the lock-screen view's Clock face rests, from the top to just above *Tap to unlock*, set in *Settings → Lock screen → Clock* along with its size (ADR 0036). A lowered clock leaves room for fewer whole New cards, rises to clear the first card, the "N earlier" line, a call or a player, and goes to the top while a Media player's artwork shows.
_Avoid_: Clock style, clock layout

**Lock setup**:
A saved look for Chronotif's lock-screen view: its Clock face, Clock position and size, the clock's typeface, colour and side, its own picture or the phone's wallpaper, and both Lock-screen shortcuts (ADR 0063). One is in use at a time. Holding empty space or the clock on the view opens the switcher, where a tap puts another in use or adds one; *Settings → Lock screen → Setups* does the same. How the view behaves (when it shows, hiding content, Double-tap to sleep) is not part of a setup. An install from before setups has one, setup 1, holding what it had.
_Avoid_: Profile, theme, preset, lock screen (the phone's own lock screen is a different thing)

**Own picture**:
A Lock setup's wallpaper drawn by Chronotif's lock-screen view itself, instead of the phone's lock wallpaper showing through (ADR 0064). Only Chronotif's view shows it; the stock lock screen keeps the phone's wallpaper.
_Avoid_: Wallpaper (that is the phone's, set in its own settings)

**Lock-screen shortcut**:
One of two buttons in the bottom corners of Chronotif's lock-screen view, each set by the user to the flashlight, the photo camera, the video camera, the QR scanner, Do Not Disturb, an app, a Custom action, or nothing. Holding one uses it; a tap only says to hold. The stock lock screen's own shortcuts are a different thing and are covered while Chronotif's view shows.
_Avoid_: Quick affordance, corner button, quick action

**QR scanner**:
Scanning a code with Google Lens, from a Lock-screen shortcut or the Chronotif QR scanner tile. Chronotif has no scanner of its own, so without Lens it isn't available.
_Avoid_: Code scanner, Scanner (HyperOS's own)

**Off**:
Chronotif's standing surfaces (the edge handle, the status-bar swipe and the lock-screen view) are withheld and nothing runs in the background: notifications aren't tracked and updates aren't checked for. The Quick Settings tile opens Settings. Permissions and the user's surface settings are kept for when Chronotif is turned back on.
_Avoid_: Disabled, Paused

**Pile**:
How the lock-screen view holds the Priority and New cards that don't fit under the clock at rest: folded under the last whole card, as slivers and "N more". As many cards as fit rest whole above it, Priority first, each newest first (ADR 0091), and each can be opened on its own, as in the list. Unfolding the Pile lays the same cards out in the same order. It is a resting state of the view, not a grouping.
_Avoid_: Stack (Conversation and App stacks), Peek, compact view

**Put away**:
The lock-screen view with its resting cards slid off the bottom and "N notifications" in their place, after one was dragged down (ADR 0108). It lasts until they're brought back, something new arrives, or the next wake. Nothing is cleared or checked.
_Avoid_: Hidden (content the lock screen withholds), Dismissed, Cleared

**Held order**:
The list's order as it was when the Panel opened or the lock-screen view woke, minus whatever has been removed since, plus whatever has arrived. Clearing a card takes only that card away: the others, and the cards in each stack, stay where they were until the next open or wake sorts by time again. A notification with new activity is an arrival and goes to the top. On unless turned off (ADR 0068).
_Avoid_: Frozen order, sticky order, paused sorting

**Undo row**:
The thin row "Cleared · Undo" that takes a cleared card's place for 5 seconds; tapping it brings back what that clear took. Android cancels the notifications only once it goes. One row covers a whole stack or section, and only the last clear has one (ADR 0099). A swipe set to Mark as read, Archive or Snooze leaves one too, "Marked as read · Undo", and is done only once it goes (ADR 0105).
_Avoid_: Snackbar, toast, undo bar

**Swipe action**:
What swiping a card left or right does, one for each direction: Clear, Snooze, Mark as read, Archive or None. Mark as read and Archive press the app's own button; a card without one is cleared. Snooze is for the one Snooze length picked with them. Off unless turned on, and then a swipe either way clears, as it always did (ADR 0069).
_Avoid_: Swipe gesture (the finger's movement), quick action, Handle action (the edge handle's)

**Snooze length**:
How long a swipe set to Snooze snoozes for: 15 minutes, 1 hour, 3 hours, Tomorrow morning, or a **Custom length** of the user's own, from 5 minutes to 24 hours (ADR 0094).
_Avoid_: Snooze time (when it comes back), snooze duration

**Confirmation**:
What an app posts in place of a notification right after its Mark as read, Archive or Delete button is pressed, such as Gmail's "Marked as read" with Undo, until it removes it a few seconds later. After Chronotif pressed the button, it stays hidden (ADR 0080), and one still there after 10 seconds is cleared in Android (ADR 0100).
_Avoid_: Undo card, toast

**Media player**:
A playback control for an app that is playing or paused, shown above everything else and never counted as New. On the lock-screen view at rest, the newest one shows its artwork large above it (ADR 0012). A paused or stopped Media player may be swiped away, or closed with the × it then shows (ADR 0101), using Android's normal cancellation for clearable notifications, or the sending app's deleteIntent for protected media. The player stays visible if no real dismissal occurs. Active playback cannot be dismissed.
_Avoid_: Now playing card

**Running**:
Notifications for work that continues in the background (always-running services, connected devices, step counters, downloads, navigation, timers). They sit collapsed below Earlier. One that Android itself posts (USB debugging, charging via USB) shows in New when it arrives, at its time, until the next check; it still never counts as New on the edge handle, the tile or the lock-screen view. Ongoing calls are not Running; they stay at the top with Media players.
_Avoid_: Ongoing, Background

**App level**:
What the user made an app, or one of its channels: Priority, Normal, Quiet or Excluded. Every app is Normal until picked, and a channel follows its app until given its own.
_Avoid_: Tier, app priority (the old Settings name), importance (Android's channel setting)

**Priority app**:
An app the user has picked so its notifications aren't lost among other apps'. Its cards sit in Priority instead of New.
_Avoid_: Important (Android's channel importance), Favourite

**Priority**:
The section above New holding Priority apps' cards and Pinned cards, newest first, with App stacks as in Earlier. A check doesn't move a card out of it; a Priority app's card leaves once it is opened, cleared, or older than the Priority time limit.
_Avoid_: Top

**Pinned card**:
One notification the user has pinned so it stays in Priority, whatever its app's level, for the length picked when pinning, at most until the user unpins it. A pinned conversation keeps all its messages, new ones included, in Priority.
_Avoid_: Priority card (any card in Priority), favourite, starred

**Priority time limit**:
How long a Priority app's card may stay in Priority unopened, counted from its arrival: 4 hours, 24 hours, 3 days or Never. It doesn't apply to Pinned cards.
_Avoid_: Expiry, timeout

**Quiet app**:
An app the user has picked so its notifications never count as New. Its cards go straight to Earlier at their own time. Chronotif can't silence it; its sound stays Android's.
_Avoid_: Muted (suggests no sound), Blocked, Hidden

**Excluded app**:
An app the user has left out of Chronotif: its notifications, calls and Media players included, never show in the Panel or the lock-screen view. Android still shows, sounds and wakes for it as usual.
_Avoid_: Hidden (a message swiped away is hidden), Blocked, Off (sounds like Android's setting), Muted

**Status-bar swipe**:
Opening the panel by swiping down on, or tapping, the notification side of the status bar, in place of the system shade. One of the things Superpowers unlock.
_Avoid_: Top swipe, top-edge gesture

**Superpowers**:
Chronotif's accessibility service, by the name Settings and Android's Accessibility list give it, and what it unlocks: the Status-bar swipe, the System actions, and Sleep and Double-tap to sleep locking the phone (ADR 0078). Off until the user turns it on in Android's Accessibility settings. The Superpowers tile turns them off and leads back there.
_Avoid_: SuperDev (sounds like Developer options), Accessibility mode, the status-bar swipe's service (older name)

**Superpowers tile**:
The Chronotif Superpowers Quick Settings switch: lit while Superpowers are on, a tap turns them off, and while they're off a tap opens Android's page to turn them on (ADR 0079). For apps that won't run beside an accessibility service.
_Avoid_: Accessibility tile, banking mode

**Open panel**:
The entry gesture apps and launchers bind to: a shortcut on a long press of the app icon, listed to other apps' shortcut pickers as *Chronotif panel*, and an exported activity behind it. It opens the Panel, or closes it if open (ADR 0028).
_Avoid_: panel shortcut, trampoline

**Edge handle**:
A small handle on the side of the screen, in a shape, style and opacity the user picks, that works without the accessibility service. Each Handle gesture does the Handle action the user set for it; holding it and dragging moves it. Unless the user turns it off, it is tinted while anything is New, and in the Pending colour, if one is picked, while anything is Pending.
_Avoid_: Edge bar, sidebar, handle strip

**Handle style**:
How heavily the edge handle is drawn: Subtle or Bold. The thin line has neither (ADR 0045).
_Avoid_: Fill, width, look

**Handle count**:
The number drawn on the edge handle, in either Handle style, as *Count* sets it: Off, New (the New count) or All (the New count while anything is New, else the Pending count) (ADR 0045, ADR 0055).
_Avoid_: Badge, With count, Show count

**Pending**:
Notifications that wait to be cleared: every card in Priority, New or Earlier, Quiet apps' included, one per notification. Not Pinned cards, Running work, Media players or calls. Checking doesn't end it; clearing does (ADR 0055).
_Avoid_: Unread, uncleared, Earlier (only part of it)

**Pending colour**:
The colour the edge handle takes while anything is Pending and its New colour doesn't apply. Don't change unless picked (ADR 0055). Like the handle's other colours, it can be any colour made with the colour picker (ADR 0067).
_Avoid_: Earlier colour

**Handle gesture**:
One of the ways to touch the edge handle that the user can give an action: tap, double-tap, hold, swipe down, swipe up or swipe inward.
_Avoid_: Trigger, binding, shortcut

**Handle action**:
What a Handle gesture does: open the Panel or Search, Sleep, Home, Play/pause, a System action, one of the Lock-screen shortcut's actions, a Custom action, or nothing.
_Avoid_: Shortcut, command, binding

**System action**:
A Handle action only the accessibility service can do: Recents, Back, Screenshot, Quick Settings, Lock screen, Power menu, Split screen and the Edit actions. Each runs while Superpowers are on and says in a Handle note that it needs Superpowers otherwise.
_Avoid_: Global action (Android's name for the call), accessibility action

**Edit action**:
A System action that acts on the text field being typed in, as the field's own menu would: Cut, Copy, Paste or Select all. It works through the accessibility service's input method, which Android has from 13 on (ADR 0077).
_Avoid_: Clipboard action, text action

**Launch hop**:
A blank, see-through page of Chronotif's that opens for a moment when a Handle action opens another app or the home screen, and opens it from there, so Android counts Chronotif as the app in use and lets it (ADR 0085). It never shows in Recents.
_Avoid_: Trampoline, bounce, proxy activity

**Handle note**:
A small card that slides out of the edge handle with an icon and a short line, saying why a Handle action couldn't run or did nothing, then slides back (ADR 0056). One that offers something, such as *Get Google Lens*, does it on a tap.
_Avoid_: Toast, popup, snackbar, error

**Sleep**:
The Handle action that turns the display off from whatever is on screen, ending the Wake session. With the status-bar swipe's accessibility service on, it locks the phone as the power button does; otherwise whether the phone then locks is the phone's own setting. The System action Lock screen does only the first (ADR 0073). Like the display timing out, it is not a check.
_Avoid_: Lock, screen off

**Search**:
Opened by pulling down at the top of the Panel or, off its resting cards, the lock-screen view, or from Chronotif's handle, tile, widget or app shortcut. It finds and opens apps, contacts, calendar events and Files, answers quick math and currency, gives Definitions, and hands anything else to the web, in a normal or a private tab, or to an app's own search (the Play Store, Maps, YouTube, Spotify, YouTube Music). It never searches notifications.
_Avoid_: Spotlight, App search

**Custom action**:
Something the user sets up once under *Settings → Actions*, of one of six kinds (open an app, open a link, directions, a network check, a web request, a broadcast), and runs from Search, an edge-handle gesture, a Lock-screen shortcut or the Share menu. It runs only when picked.
_Avoid_: Plugin, shortcut, macro, automation, routine

**Keyword**:
A Custom action's optional word that, typed first in Search, offers that action with the rest of what's typed as its text.
_Avoid_: Command, trigger, alias

**Favourite action**:
A Custom action set to *Show when Search opens*, listed in Search's *Actions* row before anything is typed.
_Avoid_: Pinned action, quick action

**Template**:
A Custom action's address, body, header or extra with `{text}`, `{url}` or `{file}` in it, filled in when it runs with what was typed or shared.
_Avoid_: Variable, placeholder, parameter

**ECB rates**:
The European Central Bank's daily reference rates, which Search converts currencies with whenever the bank publishes both currencies of a question.
_Avoid_: Official rates, reference rates (alone)

**Wider rates**:
The daily rates Search uses for a currency question the ECB rates can't answer: currencies the bank doesn't publish, such as the ruble and tenge, and the ten largest cryptocurrencies when they're newer than the saved Live prices. A question takes both of its rates from Wider rates, never one from each source, and its answer names the source and date (ADR 0052).
_Avoid_: Fallback rates, crypto rates, currency-api (the provider, which may change)

**Live prices**:
The ten largest cryptocurrencies' prices in euros, fetched from Binance when a coin question is on screen and the saved ones are over a minute old. A coin's side of a question comes from Live prices and the other side from the ECB rates or Wider rates, and the answer names both with the price's time (ADR 0052).
_Avoid_: Real-time rates, crypto rates

**Private row**:
The row under Search's web row that opens the same search or address in a private (Incognito) tab of the default browser. A browser that won't take a search from other apps, such as Chrome, gets an empty private tab instead, with the search copied to paste (ADR 0038).
_Avoid_: Incognito row, Tab row

**Suggestions**:
The row of up to four apps Search shows before anything is typed: the apps that notified most recently, newest first. On unless turned off in *Settings → Search → General*.
_Avoid_: Suggestion bar, Recent apps, Siri Suggestions

**Files**:
What Search finds on the phone's storage by name: music, videos and photos, and documents too where Chronotif is allowed every file. Off until turned on in *Settings → Search → Finds*.
_Avoid_: Media search, Documents

**Definition**:
What Search shows for an English, Japanese or Chinese word: how it's read and what it means in English, from a dictionary kept on the phone. Each language is off until turned on in *Settings → Search → Finds*.
_Avoid_: Dictionary, Word lookup, Look Up, Translation

**Stable**:
A tested release of Chronotif, tagged `vX.Y.Z`, and the update channel that receives only those. The default channel.
_Avoid_: Production, latest

**Nightly**:
A build of the next Stable while it is still being tested, and the update channel that receives those builds.
_Avoid_: Beta, preview, dev build

**Auto-update**:
Chronotif installing new builds of its channel, Stable or Nightly, without a tap, where Android allows it. On unless turned off; the setting reads *Install updates by themselves*.
_Avoid_: Self-update, OTA, opt-in updater

**Update available**:
The notice that a newer build is downloaded and installs with one tap, when Auto-update is off or Android won't let it install without asking. On Stable it returns each day until installed; on Nightly it shows once per build.
_Avoid_: Update prompt, nag

**Release notes**:
The plain-language account of what a Stable changed for the people using it, plus one entry for the next Stable while it is in Nightly. Changes that don't reach the app, such as website or build work, are left out.
_Avoid_: Changelog, What's Changed (GitHub's generated list of pull requests)

**First run**:
The pages a new install opens on before Settings, one thing to each: a welcome whose *See it* shows the Panel with the Tutorial's sample cards, then each permission with why it's needed, then a done page. It shows until it is finished or skipped, also to an install that still lacks Notification access, and can be replayed from Settings. Auto-update and Usage data are told on its done page, after the app has been seen.
_Avoid_: Onboarding, Welcome screen, Setup wizard

**Tutorial**:
A hands-on run through Chronotif in the real Panel, with its own place in Settings above Tips, which says the same in writing. It comes in parts by topic, each taken on its own. Each step asks you to try one thing for real on sample cards from made-up people and apps, and shows when it worked. While a part runs, your own notifications and Custom actions are hidden behind samples, nothing is sent anywhere, and nothing counts as a check; a setting a step asks you to change, such as the handle's place or a Lock setup, changes for real.
_Avoid_: Tour, Onboarding, Demo (demo mode is the debug build's setup for recording the promo video)

**What's new**:
The sheet over the Panel's cards on its first open after an update, listing the Release notes not shown before. While it shows, the Panel isn't seen, so it counts toward no check.
_Avoid_: Changelog, update dialog

**Usage data**:
Anonymous counts, speeds, settings and crash reports Chronotif sends to improve the app, tied to a random install ID and the country, never to anything from notifications, contacts, calendar or Search. On unless turned off; turning it off sends one last note that it was turned off, then nothing.
_Avoid_: Telemetry, Analytics, Tracking

**Setup step**:
One point in a new install's setup that Usage data reports once, as it happens: a permission granted, restricted settings in the way, All set, the edge handle first shown, a Tutorial part finished, the first Panel open (ADR 0082).
_Avoid_: Funnel event, onboarding step

**Feedback**:
A message a user writes and sends on purpose, from the app or the website, to the maintainer privately. It is never public; the maintainer files an issue from it when it needs work. It is not Usage data: nothing is sent until the user taps Send.
_Avoid_: Bug report, Issue (an issue is public and lives on GitHub)

**Support**:
Paying the maintainer by choice, through Ko-fi, outside the app. It unlocks nothing and the app records nothing about it. Its place is the last section of Settings, which the Support sheet points to.
_Avoid_: Donate, Tip, Premium, Pro (nothing is paid for)

**Settings backup**:
The file *Export settings* saves and *Import settings* reads, under *Settings → General → Backup*: every setting, and the Custom actions without their headers' values (ADR 0109). Importing one replaces the settings and adds the actions. Android's own backup is separate and carries the settings alone.
_Avoid_: Profile, settings sync

**Support sheet**:
The sheet that now and then slides up over Settings, never over the Panel or the lock screen, asking whether Chronotif is worth supporting and leading to the Support section. Closing it costs nothing.
_Avoid_: Donation popup, Nag, Toast

**Section**:
One of the entries in Settings' section list, such as Panel, Edge handle or Lock screen, each opening its own page. On a phone the list is what Settings open on, and Back from a Section returns to it; on a wide screen it stays beside the page.
_Avoid_: Page, category, screen

**Tab**:
One part of a Section with a lot in it, chosen from the row under Settings' search bar, such as the Edge handle's Gestures or Look. Choosing one swaps what the Section shows.
_Avoid_: Sub-page, sub-section, chip
