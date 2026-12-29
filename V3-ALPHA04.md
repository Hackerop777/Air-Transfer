# AirXfer V3 · Alpha 04 test report

This is a debug-signed Android test build. Install it on both devices. It uses com.airtransfer.app.v3alpha alongside V2. Use non-sensitive samples. A matching verification code establishes a temporary pairing. End the session in Devices when finished.

## Features available

- Home has a theme switch, reduced motion, touch controls and camera gestures. Practice a catch demonstrates the hollow ring and water reveal without sending anything.
- Devices uses Nearby Connections, discovery, a matching code and one verified peer. Offers show type and size. Catch or decline before the 15-second offer expires. The transfer stream includes per-item integrity checks. Interrupted transfers require a fresh send.
- Share files, images, links and text from Android or prepare them inside AirXfer. Multi-item validation allows up to 20 items and 8 GiB subject to space. These are limits in code, not tested capacities.
- Shelf stages selections for reuse. History lists receipts. Both lists are session-local. Save a copy to keep a received file outside private cache. Inspect a link before using Open.
- Quick Settings opens the overlay controls and can stop a session. Pair first for cross-device use. Allow overlays and camera access, and grant Android screen capture consent on the sender. Show a palm then a fist to grab. Hold a fist and open the palm to receive. See V3-OVERLAY.md for camera practice, local screen-grab practice, preview and stop conditions.
- Screen capture sends visible pixels and may include notifications. Protected screens can be blank. Use Share → AirXfer for a working YouTube, Drive or LinkedIn link. Access restrictions remain in effect. The ripple is drawn by AirXfer. External apps control their own screens.

## Changes in this build

- Inspect the full prepared link and set a YouTube start time manually in minutes and seconds or hours, minutes and seconds. The editor preserves unrelated parameters. Opening the time editor turns hand gestures off to prevent sending the previous link. Re-enable them after editing if needed.
- Improved full-text viewing and copying, receipt handling and Back navigation. A consumed receipt should no longer reopen when returning to Home.
- Fixed the timeout path so it cancels the transfer in the session. Improved permission feedback and made practice controls accessible in landscape and at larger font sizes.
- Corrected a bitmap sizing crash on small images, shared the decoder between preview surfaces and fitted the received image inside the preview. Adjusted spacing, text contrast and keyboard handling.

## Evidence from development builds of Alpha 04

- Sent a synthetic YouTube URL through Android ACTION_SEND. Entered 4:32 with the keyboard open. Checked that Apply time remained visible and produced https://youtu.be/sample123?t=272s. Verified that the receiver displayed exactly that link after a 33-byte offer. No video playback was tested.
- Left an offer unanswered and observed Transfer timed out on both devices. Tested Copy, Shelf and camera denial. The denial state showed Camera off and retained manual practice.
- An independent reviewer exercised practice on an Android emulator, rotated the display to 1480 × 720, increased font scale to 145%, released the ring, retried and checked Back. Findings included contrast and bottom spacing. A further independent source and screenshot review flagged the timestamp editing issue, which was fixed before packaging.
- One early pairing disconnected and required pairing again. While restarting both Android emulators the OS also showed a System UI wait prompt. These observations limit reliability conclusions.

## Final APK checks

- Ran Build-Local.ps1 -Lint. All 27 tests passed across six suites covering transfer validation, gesture logic, previews, time parsing and older regression tests. Android lint returned 0 errors and 37 warnings. APK Signature Scheme v2 verified.
- Installed the APK on two Android 14 Google APIs x86_64 emulators, 720 × 1480 and 720 × 1280. Both installed base APKs matched SHA-256 F47B6BA10F47701F1A48369B62DE2BBC8673E58F23D48FDD8089D4FDB0F2E96B.
- Used Android UI hierarchy bounds for touch input and reviewed screenshots. With gestures enabled on the second emulator, opened the timestamp editor and canceled. The gesture prompt disappeared and the URL remained unchanged. Tested the ring, release, completion and Back at 145% font size in landscape, restoring portrait and standard font scale before Back. The ring and controls remained separate.
- Chose AirXferQA.png through the system picker. The full landscape image appeared without a crash. Discovered the second emulator using Nearby, compared the four-digit codes before confirming on both, then tapped Grab and Catch. The receiver showed the full image and Open, Save copy and Done actions. Both devices reported success. The 95,107-byte original and private received file matched SHA-256 3AFE85DE75761C9844B5EE682C4F70BFB20674E5BCD0FC7445DA33036F594438. Verified History and return to Home without a repeated receipt.
- Repeated the Android share, 4:32 edit and delivery on this exact build. The second emulator displayed the expected 33-byte link with t=272s, Copy link and Open actions. Neither Android crash buffer contained an entry at the end.
- Screenshot archive includes finalTime, finalLink, fixed, fileReceipt, finalRing, finalCatch, safetyEditor and finalemulator-5554 from the final build. Other captures are earlier development checks. The image used for transfer is itself a screenshot of practice mode.

## Remaining checks

No physical USB device appeared in ADB during this run. The emulator transfers used tap controls. Physical gesture accuracy, the system-wide overlay, Quick Settings, camera contention, protected apps, external playback, battery impact, frame pacing, range, throughput and sustained large-file reliability still need hardware verification on this build. No production readiness or speed claim is implied.
