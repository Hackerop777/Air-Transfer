# AirXfer V3 · Alpha 06 • YouTube moments

This is an Android debug build for testing. Install the matching APK on both phones. It uses com.airtransfer.app.v3alpha, version code 8, alongside V2. Do not treat this as a stable release.

## Grab a video

1. Pair both phones under Devices. Check the four digits on each screen before confirming. Stay on Home on the receiving phone.
2. Play a video in YouTube. Open AirXfer → YouTube moment. You can also use the AirXfer Quick Settings tile after allowing overlays.
3. To read a player position, optionally enable AirXfer playback access in Android notification access. This is a broad Android permission. AirXfer queries active media sessions on demand and implements no notification-content callbacks. Revoke access in Settings when finished. No notification access is needed on the receiver.
4. Choose Check playback. Confirm the title, source package, video ID and last known time. Capture current time rechecks the player and freezes a link for review. Use Grab to offer it. For a gesture, pair first, allow overlays, choose Grab with my hand, allow camera access, return to the video, then show a palm and close your fist within 60 seconds. The service checks the position at recognition time. The YouTube mode sends only a URL and does not capture the screen.
5. On the receiver, optionally turn on Open YouTube after catch for this offer, then Catch or use the enabled hand gestures. By default, review the link and tap Open YouTube at the indicated time. In Receive over apps, the optional timed-link switch applies to the upcoming handoff. Android may restrict launches from overlays. If blocked, use the receipt in AirXfer.

## When detection is unavailable

Use YouTube → Share → AirXfer. In a caption with one identifiable YouTube link, choose Use YouTube link only to remove the caption. Timestamped links show their start time. Use Set YouTube start time to enter minutes and seconds or hours, minutes and seconds.

If the official YouTube session exposes a title and position but omits the video ID, share the correct video link first. Recheck playback and explicitly confirm the title matches. AirXfer cannot independently prove the match in that case. Missing timing, ambiguous sessions, stopped playback, unknown duration or a changed player may require manual entry. Live streams, ads, device-specific metadata, private videos and account restrictions may affect playback. The handoff targets a whole second, without continuous synchronization.

## What changed

The sender reads an Android media session, handles playback speed and time elapsed since the player's last update, checks the original session and title again, and creates a canonical HTTPS YouTube watch URL. Automatic opening is off by default. Only a supported host, an 11-character video ID and a recognized timestamp qualify. The timed open action strips unrelated parameters, including playlist and tracking data. Copy link keeps the received text. The opening action prefers the official YouTube app and falls back to Android's web handler if no YouTube activity is available.

## Independent review and build checks

- Independent source inspection found a missing mode declaration, a cancellation race in the automatic-open effect and a stale playback selection risk. All three were corrected before final packaging.
- The reviewer operated the first working Alpha 06 APK on Android 14. Tested the opt-in notice without granting access, shared a caption via Android ACTION_SEND, extracted one URL, verified 4:32 and cleared the selection. No crashes appeared in the reviewer’s log.
- The first working build rejected a stale session when the QA player stopped between checking and capture.
- Final Gradle build with Android lint succeeded. All 35 unit tests passed across eight suites. The five new tests cover caption extraction, link rejection, canonical routing, elapsed-time calculations and unavailable or ended playback. Lint reported 0 errors and 38 warnings. APK Signature Scheme v2 verified.

### Camera regression found during live QA

The first two-device candidate transferred 50 bytes and launched YouTube with the correct URL. The following offer returned to automatic opening off and Decline canceled it. Attempting a camera grab on that candidate crashed when CameraX selected an x86-64 library but MediaPipe had no matching native binary. We changed the APK to advertise only architectures with both libraries and added a LinkageError fallback. The independent reviewer checked the package and earlier fixes. Alpha 06 now supports arm64-v8a, armeabi-v7a and x86. Devices restricted to x86-64 without translation cannot install it. Android lint flags that ChromeOS limitation.

### Test method and limits

No USB phone was attached to ADB. Both test phones are Android 14 Google APIs virtual devices, 720 × 1480 and 720 × 1280. A separate local QA app (example.airqa) published a paused Android MediaSession at 272,800 ms with an explicit YouTube URI. It played no media and is excluded from AirXfer. The evidence ZIP contains its Java and manifest sources for repeatability. AirXfer used the real Android session API and the normal Nearby Connections transport. Touch controls were driven from UI hierarchy bounds.

The emulator's installed YouTube app displays a mandatory update prompt. This image has no market activity to perform the update. The Android activity record showed the explicit launch targeting com.google.android.youtube with https://www.youtube.com/watch?v=M7lc1UVf-VE&t=272s. This verifies forwarding of the video ID and timestamp, not playback or the behavior of YouTube's own session metadata. No camera gesture with a real hand, playback accuracy, synchronized playback, system overlay launch on a physical phone or device throughput was measured.

### Final APK

SHA-256 032AEAB2952F4A0003129EF380598B031154E787B5693F250E61C850B45B07C0.

Both emulators installed the final hash and selected arm64-v8a through the emulator's ARM translation support. Repeated capture at 4:32, discovery and verification on both phones. With automatic opening off, the receiver showed Open YouTube at 4:32. After a second transfer with explicit opt-in, Android showed the matching YouTube ACTION_VIEW URL including t=272s, then YouTube required an update. The sender reported delivery both times.

On the sender we allowed overlay, camera and notification access for testing and tapped Grab with my hand. Android confirmed the foreground service with action YOUTUBE. MediaPipe initialized and CameraX bound to the virtual front camera while the test player was visible. At session end the engine stopped and the camera disconnected. Neither final-build Android crash buffer contained entries at the end of the test. We removed the QA app, revoked the temporary listener, camera and notification grants, restored the default overlay permission and shut down the emulators.

Evidence images beginning with review06 and stale06 were taken on development candidates. The other screenshots document the final build. The bundled QA player sources are separate from the app and contain no actual video.
