# AirXfer V3 · Alpha 05

This debug-signed Android build uses com.airtransfer.app.v3alpha, version code 7. It upgrades Alpha 04. Install the same build on both devices. Use sample data during testing.

## Try it first

1. Open Home and choose Practice a catch. Select Show ring, then Release. No pairing, screen capture or camera is required for this path. For camera practice, enable Use hand gestures and show a fist, then an open palm.
2. Open Devices on both phones. Search nearby on both, choose the other phone on one side, compare the verification codes, then confirm on both.
3. Choose Files or Link or text. You can also use Android Share → AirXfer. Tap Grab, then Catch on the receiver before the 15-second offer expires. Save a copy of files you want to keep.
4. To try an overlay, choose Gestures over other apps. Android requires permission to draw over apps. Use Preview effect without camera before testing real captures. The Quick Settings tile opens setup and can stop a session. See V3-OVERLAY.md for limits.

## What changed since Alpha 04

- Home uses a blue and violet illustrated practice panel with a hollow light ring, separate file and link actions, a prominent system gesture control and labeled switches. The entrance animation stops once Home settles.
- Light and dark palettes extend into the overlay setup dialog. Theme choice and reduced motion persist between launches. The overlay reads the motion preference at session start.
- Pairing shows the local phone and a distinct confirmation code. Shelf and History explain how to populate an empty list and offer a route back to Home.
- Practice and the system overlay share a luminous cyan and violet ring, orbiting arcs and a breathing effect. The 760 ms wave pulls inward before expanding to the corners. Supported hardware uses a refraction shader. Lower capability devices use the expanding reveal and wave crests.
- The sender preview contracts into a lock with a separate cancel control. A numeric percentage accompanies progress while sending. A received image has to decode before its ripple begins. Received links still require an explicit tap to open.
- No new automatic screen reading, permanent pairing or video recognition. Screen capture sends pixels. Share the original URL to send a playable link. Android and the receiving app decide whether a link can open.

## Independent review

The reviewer identified early or double ripple triggers and a landscape Cancel action below the fold. The follow-up build moves the reveal to receipt readiness and pins Cancel outside the scrolling content. On the first candidate the reviewer used Android UI-tree coordinates on emulator-5554, held the ring through rotation to landscape and 145% font size, released, inspected the result and returned Home. No overlap or clipping was observed in that flow. The Android System UI wait prompt during boot cleared after Wait. The app crash buffer was empty.

## Final build and emulator checks

- Ran Build-Local.ps1 -Lint. All 30 tests in seven suites passed. Three new tests cover contraction and expansion, overshoot and receipt readiness. Android lint reported 0 errors and 37 warnings. APK Signature Scheme v2 verified.
- Installed with adb on Android 14 Google APIs x86_64 virtual phones at 720 × 1480 and 720 × 1280. Both installed APKs and the download matched SHA-256 B8997D199963547FE2807D553FA092D1E1A87F637C65BC18E89536C98C528477.
- Captured the Home → Practice a catch → Show ring → Release → Back flow at 720 × 1480 using Android screenrecord. The MP4 contains the actual screen capture with video only. The recording averaged about 14 encoded frames per second including static screens. This does not measure render performance on real phones.
- Enabled dark theme and reduced motion, force-stopped the app and restarted it. Both preferences remained true in private settings. Restored light mode and normal motion. Visually inspected both palettes, Shelf and History.
- Temporarily allowed overlays on the test emulator, opened Preview effect without camera and captured the ripple over Clock. The effect was not visible in screenshots over Android Settings. Restored the default overlay permission. A Quick Settings tile launch was not tested.
- The initial pairing attempt stayed in discovery. Retried selecting the peer, compared matching four-digit codes, confirmed both sides and used real Nearby Connections with manual Grab and Catch.
- Sent AirXferQA.png from the larger screen to the smaller one. Both the 95,107-byte source and new received cache file matched SHA-256 3AFE85DE75761C9844B5EE682C4F70BFB20674E5BCD0FC7445DA33036F594438. The PNG contains a screenshot from an earlier practice test.
- Repeated the offer, rotated to landscape and tapped Cancel without scrolling. Both phones reported cancellation. Then sent https://youtu.be/sample123?t=272s in the reverse direction through Android ACTION_SEND. Confirmed the exact text and Open and Copy controls on receipt. No external video playback was attempted.
- Final Android crash buffers were empty on both devices. Shut down both virtual phones after testing.

## Scope

No physical phone appeared in ADB. Gesture recognition in real environments, camera accuracy, Quick Settings activation, protected surfaces, large files, frame pacing, battery cost and throughput need separate device testing. Do not assume universal overlay support. This is an alpha for evaluation. The screenshot archive includes audit05Large and audit05Caught from the independent candidate review. Other images show the rebuilt APK.
