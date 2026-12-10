# The lock-screen view can stay after a face or fingerprint unlock

A user suggested an option to stay on the lock screen after face recognition. On their phone, face unlock opens the phone the moment the screen wakes, and the lock-screen view closes with it, before they've read anything. The view closes on purpose: on `USER_PRESENT`, and on resuming over an unlocked keyguard, it steps aside so a biometric unlock goes straight to the phone.

*Settings → Lock screen → General → Stay after face or fingerprint unlock*, off by default, keeps the view up instead. When the phone opens without Chronotif asking (no `requestDismissKeyguard` of its own pending), the view stays over the open phone. It marks the change with an open padlock and *Tap to open*, shows cards as the Panel would, hides the edge handle, and goes to the phone on a tap, the swipe up, Back or Home, with no second prompt. The screen turning off closes it as before. New is checked when it closes rather than at the unlock, so cards don't move to Earlier while they're being read.

Android leaves a show-when-locked activity on top, resumed and focused, when the keyguard is dismissed under it. So staying needs only Chronotif to stop finishing, and no new permission. This was checked on the Android 16 emulator with a fingerprint that wakes and unlocks from screen-off.

On the owner's Xiaomi (HyperOS), that alone wasn't enough. Logs from two face-unlock wakes showed HyperOS unlocking while the screen was still off (`isBiometricUnlockInScreenOff: true`) and resuming the launcher before Chronotif's screen-on check ran. Once, the view still launched about 120 ms after `keyguardGoingAway` and stayed up as intended. The other time no view launched, because the check already saw an unlocked phone. HyperOS's own *Stay on Lock screen after unlocking* was on and didn't help: with an app covering the lock screen, a face match opens the phone regardless.

So with the setting on, the view also comes up after the unlock when face or fingerprint opened the phone as it woke. Android doesn't say how the phone was opened, so Chronotif goes by timing: the unlock (`USER_PRESENT`) and the screen-on (`SCREEN_ON`) within two seconds of each other, in either order. It needs a secure screen lock, since a swipe-only lock opens without a biometric, and it happens at most once a wake. It never happens when the view already came up the usual way, which is the only way a PIN or pattern unlock reaches it, and a PIN can't be typed that fast after a wake anyway. An unlock long after the wake is outside the window. The home screen or last app shows for a moment before the view: Android gives an app no earlier signal, and HyperOS starts the launcher as the keyguard goes.

## Considered Options

- **Point people at the phone's own setting** (TCL's *Stay on lock screen after unlocking*, Pixel's *Skip lock screen* off): costs nothing. But what then stays is the stock lock screen under Chronotif's view, unlocked, and the person who asked wanted Chronotif's view after the face match, not the stock one. The behaviour of that combination wasn't verified either.
- **Only for face unlock**: what was asked. Android doesn't tell an app which biometric opened the phone, so it can't be told apart from fingerprint (or Smart Lock).
- **Never bring the view up over a phone that's already open**: the first version of this decision. It avoids a lock-screen-looking view arriving after the fact, but on HyperOS it left the setting doing nothing most of the time, as the logs above show. The owner chose to try the launch, behind the same setting, which is off by default.
- **Detect a face unlock specifically**: HyperOS logs `isBiometricUnlockInScreenOff`, but no app can read it, and Android has no public signal for how the phone was opened.
- **Keep listening for face or fingerprint while the view is up**: not possible. The system's lock screen does the listening, and stock Android stops it while another window covers it. The emulator showed fingerprint authentication cancelled as soon as the view appeared. No accessibility service, device admin or Shizuku, as with ADR 0014.

## Consequences

- While it stays, the phone is unlocked but looks locked. Anyone who picks it up can tap through, as with the stock *stay on lock screen* modes. The open padlock and *Tap to open* say so, and the short keyguard screen timeout still applies, so the screen turns off soon after it's left alone.
- An unlock as the screen wakes brings the view up even when it beats Chronotif's screen-on check, after a moment of the home screen or last app. A phone that blocks or delays a background launch after the unlock may still go straight to the phone.
- A fingerprint unlock from a dark screen counts the same as face, and so would a trust agent that opens the phone as it wakes.
- A fingerprint touched while the view is already up does nothing on stock Android, as without the setting. *Tap to unlock* brings the system's prompt.
- Back folds an open list first, as on the locked view, then goes to the phone instead of the stock lock screen.
