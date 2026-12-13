# The camera comes as Photo camera and Video camera

Someone using the edge handle asked for one gesture that opens the camera ready to take a photo and another that opens it ready to film. The one Camera action and Lock-screen shortcut opened photo mode, and filming took a second tap inside the camera.

There are now two choices wherever the camera is offered, in the gesture picker and in each lock-screen corner: **Photo camera** and **Video camera**. Photo camera is the old Camera, under a name that says which mode it opens. Its saved key stays `camera`, so every gesture and corner set to Camera keeps working, as Photo camera. Video camera is saved as `camera_video`. They're different things, so one corner can hold Photo camera while the other holds Video camera.

Video camera sends Android's video request (`MediaStore.INTENT_ACTION_VIDEO_CAMERA`), aimed at one camera the way Photo camera's is: the default camera for that request, else the phone's own, else any. Android has a secure request for photo mode, which opens over the lock screen and shows only what it takes, but none for video mode. So on the lock screen Video camera asks to unlock first, as the QR scanner and apps do, then opens video mode. From the edge handle the phone is already unlocked, so it opens at once.

A camera app that doesn't take the video request, or refuses it, opens in photo mode instead and says it couldn't open in video mode: in a Handle note from the edge handle (ADR 0056), in a short message on the lock screen. Only when no camera opens at all does it say there's no camera.

## Considered Options

- **Keeping the name Camera and adding Video camera.** Rejected: beside Video camera, a plain Camera reads as the same thing or as a choice between modes.
- **A new key for photo mode and a migration from `camera`.** Rejected: the key is also what Usage data sends, and changing it would split one count in two for no gain.
- **Opening video mode over the lock screen with the photo request's lock-screen extras.** Rejected: whether a camera honours them for its video request differs by phone, and a camera that doesn't would either show the full gallery without an unlock or open behind the lock screen.
- **Opening the secure photo camera from the lock screen's Video camera.** Rejected: it opens without unlocking but in the wrong mode, which is the tap Video camera is there to save.
- **Hiding Video camera when no camera app takes the request.** Rejected: checking means asking the package manager each time the picker opens, and a phone without it is rare; falling back to photo mode with a message covers it.
