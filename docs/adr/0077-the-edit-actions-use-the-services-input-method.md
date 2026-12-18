# The Edit actions use the accessibility service's input method

Extends ADR 0051: Cut, Copy, Paste and Select all join the System actions.

Copying and pasting on a phone means a long press, then finding the right word in a small menu that covers what you were reading. An edge-handle gesture can do it from the side of the screen with one finger. Android gives other apps no way to edit a text field in another app, so the Edit actions, **Cut**, **Copy**, **Paste** and **Select all**, go through the status-bar swipe's accessibility service, like the other System actions. They sit in the same picker group, on the same terms: offered in every gesture picker, dimmed but pickable while the service is off, and a Handle note says they need the swipe when it is.

The service acts on the field through Android 13's accessibility input method. While a gesture is set to an Edit action, the service sets `FLAG_INPUT_METHOD_EDITOR` on itself, and Android binds it as a second input method beside the keyboard. It hears when a text field starts and ends input and where the selection is, and asks that field to run its own Cut, Copy, Paste or Select all (`performContextMenuAction`), as the keyboard's clipboard keys do. It never reads the field's text or the screen. On Android 11 and 12, which have no such input method, a gesture set to one shows a Handle note: *Copy needs Android 13 or later*.

The flag is on only while a gesture is set to an Edit action, and goes off with the last one. As an input method the service is told about every text field and every cursor move in every app, which nobody needs it to hear otherwise.

With no text field in use, the note says *Tap a text field first*. Cut and Copy with nothing selected would do nothing, so the note says *Select some text first*. Paste with nothing copied does nothing, as the field's own Paste does: Android doesn't let a background app see whether the clipboard holds anything.

## Considered Options

- **Act on the focused field through the window content** (`canRetrieveWindowContent` and the node's own Cut, Copy and Paste actions): works on Android 11 and later, but the service would then be allowed to read every app's screen. Android's prompt for turning it on would say so, and phones with the service already on would get that ability on update without being asked again. Decided with the person who asked: Android 13 and later only.
- **Both**, the input method on 13 and later and window content on 11 and 12: still needs the window-content permission, with the same cost.
- **The keyboard shortcuts** (Ctrl+C and the others as key events through the input method): fields that take hardware keys handle them, but a field that handles the menu actions and not the keys would do nothing. The menu actions are what Android's own keyboards send.
- **The input method always on while the service is**: one switch less, but the service would hear every field and cursor move for people who never use these actions.

## Consequences

- The service has a fourth job: while an Edit action is set, it is a second input method. It still subscribes to no accessibility events and reads no window content.
- The service reaches a field only once it starts input after the flag is set. The action is picked in Chronotif's own Settings, so every field used after that counts.
- Phones on Android 11 and 12 see the four actions in the picker, and a note when they use one.
- Usage data sends `cut`, `copy`, `paste` and `select_all` as a gesture's action and counts each one's uses as `n_handle_cut`, `n_handle_copy`, `n_handle_paste` and `n_handle_select_all`, including ones that couldn't run.
