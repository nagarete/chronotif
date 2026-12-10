# The lock-screen view can stay after a face or fingerprint unlock

A user suggested an option to stay on the lock screen after face recognition. On their phone, face unlock opens the phone the moment the screen wakes, and the lock-screen view closes with it, before they've read anything. The view closes on purpose: on `USER_PRESENT`, and on resuming over an unlocked keyguard, it steps aside so a biometric unlock goes straight to the phone.

*Settings → Lock screen → General → Stay after face or fingerprint unlock*, off by default, keeps the view up instead. When the phone opens without Chronotif asking (no `requestDismissKeyguard` of its own pending), the view stays over the open phone. It marks the change with an open padlock and *Tap to open*, shows cards as the Panel would, hides the edge handle, and goes to the phone on a tap, the swipe up, Back or Home, with no second prompt. The screen turning off closes it as before. New is checked when it closes rather than at the unlock, so cards don't move to Earlier while they're being read.

Android leaves a show-when-locked activity on top, resumed and focused, when the keyguard is dismissed under it. So staying needs only Chronotif to stop finishing, and no new permission. This was checked on the Android 16 emulator with a fingerprint that wakes and unlocks from screen-off, the same path a fast face unlock takes. Face unlock on a real phone wasn't tested.

## Considered Options

- **Point people at the phone's own setting** (TCL's *Stay on lock screen after unlocking*, Pixel's *Skip lock screen* off): costs nothing. But what then stays is the stock lock screen under Chronotif's view, unlocked, and the person who asked wanted Chronotif's view after the face match, not the stock one. The behaviour of that combination wasn't verified either.
- **Only for face unlock**: what was asked. Android doesn't tell an app which biometric opened the phone, so it can't be told apart from fingerprint (or Smart Lock).
- **Bring the view up even when the phone opened before Chronotif decided to show it**: it would cover face unlocks that win the race outright. But it means launching a lock-screen-looking view over an open phone after the fact. That's intrusive when the person just wanted their phone, and on some phones a launch from the background after the unlock is blocked or delayed.
- **Keep listening for face or fingerprint while the view is up**: not possible. The system's lock screen does the listening, and stock Android stops it while another window covers it. The emulator showed fingerprint authentication cancelled as soon as the view appeared. No accessibility service, device admin or Shizuku, as with ADR 0014.

## Consequences

- While it stays, the phone is unlocked but looks locked. Anyone who picks it up can tap through, as with the stock *stay on lock screen* modes. The open padlock and *Tap to open* say so, and the short keyguard screen timeout still applies, so the screen turns off soon after it's left alone.
- It covers only unlocks that happen as the view comes up or while it's up. If face unlock opens the phone before Chronotif decides to show the view, nothing shows. How often that happens depends on the phone.
- A fingerprint touched while the view is already up does nothing on stock Android, as without the setting. *Tap to unlock* brings the system's prompt.
- Back folds an open list first, as on the locked view, then goes to the phone instead of the stock lock screen.
