# AirXfer 3.0.0-alpha08

Debug test build, version code 10. Both sides need Alpha 08 because the Nearby service ID and acceptance messages changed. Existing Alpha 07 device keys carry over on an in-place update with the same signature.

## Getting started

- Open AirXfer. Allow nearby access for pairing, camera for gestures and notifications for session controls. Older versions of Android can also require location. The checklist links to Wi-Fi, Bluetooth, overlay and optional playback access. Playback access is an Android notification listener permission with broad access. You can skip optional permissions. Screen capture still requires separate consent for each capture session.
- Add AirXfer to Quick Settings via Android's tile editor. Tap it to manage a session or select Hand gestures. Android controls how the shade collapses and whether blur is available.
- On each phone open Devices. Optionally turn on Prioritize speed before connecting. Leave it off for ordinary use. The faster mode allows Nearby to change wireless connections and may interrupt internet use. See [Google's connection types](https://developers.google.com/android/reference/com/google/android/gms/nearby/connection/ConnectionType).
- Select Search nearby on both phones. Choose one peer, check matching codes and confirm on both. Save trust on each phone for automatic recovery. For an existing saved pair, tap Reconnect on both sides. Each peer proves possession of its saved key on the fresh Nearby connection. A short stable key hint is visible during trusted discovery.
- During discovery and connected sessions a connected-device foreground service shows a notification. Tap it to open AirXfer or choose End session. CPU wake locks are limited to active transfers. Sessions do not restart on boot or force-stop. Android or manufacturer power controls can still stop the process.

## Recovery scope

A dropped trusted link triggers a bounded attempt to find the same phone. A previously accepted, staged single photo, video or document may continue from the receiver's file length. Both sides hash the retained prefix locally. The receiver checks the complete file before issuing a receipt. The displayed speed on resume counts only newly transferred bytes. Refresh link on the sender deliberately interrupts the link to recover a stalled transfer.

Keep both processes alive. There is no durable queue across process death. Explicit cancellation, forgetting a device and ending the session discard recovery state. Batch, temporary screen grabs, links and text need a new offer. New offers require consent. No promise of indefinite unattended discovery, camera operation or background launches.

## QA results

Tested on two Android 14 Google APIs emulators on one host using real Nearby transfers, a 720×1480 sender and 720×1280 receiver. Both installed APKs matched SHA-256 `A38A139D727FB882C0F02B91E2C9C4FBA28F6C20A1DA0FD47C7617D4A5ED83D0`. APK signature v2 verified. All 48 local tests passed, including corrupt prefix rejection, offset limits, trailer-only recovery and resumed rate calculations. Lint reported 0 errors and 38 warnings.

| Final APK | Size | Receiver times in seconds | Median MiB/s |
|---|---:|---|---:|
| Balanced | 16 MiB | 4.882, 4.708, 4.534 | 3.40 |
| Prioritize speed | 16 MiB | 4.402, 4.208, 4.521 | 3.63 |
| Background, speed enabled | 64 MiB | 16.938 | 3.78 |
| Resumed segment, speed enabled | 47.125 MiB remaining | 11.292 | 4.17 |

Receiver timing runs from Catch to verified delivery. It excludes staging, discovery and waiting for consent. The resumed figure excludes the initial segment and reconnect time. ADB staged the source, drove UI controls and independently hashed received files. All eight final files matched. Digests were `AB40E61F5E90FC9A1436E722538C470CFEB26AD71EC908DD8D67E6C29F8C58C2` for 16 MiB and `2A4C0913165C4DD8EAF83656662CF36868793F4CE55B4DFDE4E3C22DDEBE7318` for 64 MiB.

The speed mode median was 7% higher in this sequential test. Three samples per mode cannot separate transport effects from changing host load. The previous Alpha 07 median of 4.89 MiB/s was higher on another run. No overall improvement over Alpha 07 or physical Wi-Fi throughput is established. The earlier Alpha 08 candidate measured 2.18 MiB/s for 16 MiB. The final build reduces continuous sender animation while streaming.

- Both phones left the app after acceptance. Android reported both launchers in front and both LinkService instances in foreground-service mode. Delivery finished before reopening either activity.
- Refresh link triggered disconnect during an accepted 64 MiB transfer. Recovery reused the same receiver file from byte 17,694,720 without another code or Catch. Another transfer was cancelled. Folder listings before and after cancellation matched. End session returned both to idle, with no active LinkService in either service dump.
- Invoked the installed Quick Settings tile via Android's status bar command. Verified the compact panel, blurred background, corrected heading contrast, saved device and explicit Open AirXfer action.
- Independent source review found repeated-disconnect state loss, stale checkpoints and the temporary screenshot lifetime issue. Fixes preserve the staged file on repeated offers, clear failed state and exclude temporary grabs on the sender. A reviewer reproduced an early candidate hang during Wi-Fi setup. The final version moves radio checks off the UI thread. The reviewer confirmed warnings and restored Wi-Fi and Bluetooth via Android prompts on the final build. Emulator System UI and Pixel Launcher reported boot delays. No final AirXfer crash was observed.
- These devices already had nearby access and saved keys. A clean install permission grant sequence, physical radio loss, prolonged screen-off use, OEM battery restrictions, camera tracking and YouTube playback were not independently verified in this build.
