# AirXfer V3 Alpha 09

Version code 11. This is a debug-signed test release. Use Alpha 09 on both phones. Installing over Alpha 08 signed with the same key keeps saved devices. The new Nearby service identifier separates the new protocol from previous versions.

## Getting started

1. Complete setup on both phones. Enable Wi-Fi, Bluetooth and Nearby access. Allow notifications for session controls.
2. Open Devices. For a new pair, search on both phones, choose the other phone on one side and compare the four digits before confirming. Trust the peer on each side.
3. Choose Enable Nearby Ready on both phones for the same pair. This opts into automatic connection on app launch, with ongoing discovery under the connection notification. Only one trusted peer can be selected at a time. Discovery exposes a shortened stable key identifier. The full key must prove possession on the new Nearby session. No background camera is started.
4. New offers require Catch or Decline. While unlocked, use the notification to respond, pause eligible transfers or cancel. The tile opens the compact panel. End session stops discovery and disables Nearby Ready. Turning off Ready alone while connected keeps the current connection.
5. During an accepted single-file transfer, Pause keeps the partial file. Resume continues the same transfer. Discard or Cancel deletes the partial copy. After an unexpected app termination, reopen AirXfer on the affected phone. No service bypasses Android force-stop or starts automatically on boot.

## Transport and recovery

Nearby remains the authenticated control channel. For supported files of at least 512 KiB remaining between saved peers, the receiver can open a temporary Wi-Fi listener. The sender requires a private IPv4 address on its local subnet. A dedicated Android Keystore certificate delivered over the authenticated channel anchors the TLS connection and a one-use ticket gates the stream. Direct Wi-Fi is enabled by default. Switch it off in Devices for Nearby-only transfers. The Direct Wi-Fi choice is saved per trusted device. Rename changes only your local label. Devices also shows the last connection time for offline peers and a warning if Android reports background restrictions. The older Prioritize speed option concerns Nearby radio changes and may affect internet access.

Recovery covers one accepted staged photo, document or video. The journal uses private preferences and app-private files. It stores the peer, ID, expected size, metadata, direction and pause state. The file length determines the restart point. The sender and receiver hash the retained prefix locally and check SHA-256 over the entire result. Recovery is rejected after 24 hours, if trust or the local file is missing, or if file lengths are inconsistent. Temporary screen grabs, text, links and batches need a fresh offer. Files are eligible for housekeeping on later app launches. There is no multi-job persistent queue.

## Verification

The final APK uses signature scheme v2. SHA-256 `34AA744CC4795466249CD0B1A6492D1E1566582E838573C903C310F6B4C1F7A8` matched both installed copies. Android lint reported 0 errors and 38 warnings. All 52 local tests passed, including recovery expiry, peer mismatch, missing or malformed local files, prefix integrity, local network restrictions and invalid endpoint handling.

Two Android 14 Google APIs emulators on one Windows host used the real app controls and network transports. UI automation selected controls by their Android accessibility bounds. No physical phone was available through ADB. Receiver measurements run from acceptance to verified file completion, including route negotiation, excluding discovery, user decision time and file staging.

| Final build test | Receiver seconds | MiB/s |
|---|---|---|
| Direct Wi-Fi TLS, 16 MiB | 2.917, 2.691, 2.668 | 5.49, 5.95, 6.00 |
| Nearby fallback, 16 MiB | 3.250, 2.775, 2.750 | 4.92, 5.77, 5.82 |
| Wi-Fi TLS in background, 64 MiB | 10.401 | 6.15 |
| Wi-Fi TLS after process restart, remaining segment | 9.147 | 5.32 |
| Notification Catch, 64 MiB | 11.412 | 5.61 |

Direct Wi-Fi measured about 3% higher median throughput in this sample. Three sequential trials per mode do not establish a general speed advantage. Physical-device throughput of 15–30 MiB/s is still a target. Sender-side Direct Wi-Fi was switched off for the fallback trials while the receiver had it enabled. Both devices retained trust across updates, reconnected on launch without manual discovery and still required a new Catch for each fresh file.

- Both launchers were visible while the 64 MiB background transfer ran. Service dumps confirmed active foreground services. The file completed before either app was reopened.
- Force-stopped both apps mid-transfer. The receiver retained 16,089,088 bytes. After reopening both apps the same file resumed at exactly that position and verified. The segment time excludes downtime, reconnect and earlier bytes.
- Every completed trial above matched independently checked SHA-256. For 16 MiB the digest was `AB40E61F5E90FC9A1436E722538C470CFEB26AD71EC908DD8D67E6C29F8C58C2`. For 64 MiB it was `2A4C0913165C4DD8EAF83656662CF36868793F4CE55B4DFDE4E3C22DDEBE7318`.
- The independent reviewer flagged paused-state persistence, recovery controls, cleanup and loss of background receipts. The fixes save the pause state and unviewed receipt metadata, protect active files and expose Discard. The reviewer paused a transfer from the receiver on the prior candidate, stopped and relaunched both apps and confirmed that they reconnected without resuming. Manual resume from 27,459,584 bytes then produced the correct hash. On the final build Pause and Discard removed the partial file and returned both sides to idle.
- The evidence bundle separates candidate measurements (test09) and final measurements (release09). Android hardware, manufacturer power restrictions, sustained screen-off operation, live roaming, multi-gigabyte stress, gesture accuracy and third-party apps were not tested in this pass.

The reviewer also tested Rename on the final build, checked both UI labels and restored the original. The Quick Settings tile opened the compact controls. For notification QA, POST_NOTIFICATIONS was temporarily granted on the receiving emulator and restored to its previous denied state afterwards. The collapsed notification had to be expanded to access Catch. An initial offer expired without acceptance. On the second offer, Catch from the notification delivered the file while the launcher remained in front. After force-stop before viewing it, reopening restored Open and Save copy for the completed file. Both final crash buffers were empty.

## Remaining work

One preferred trusted peer and one interrupted file are supported. There is no persistent multi-file queue, automatic Wi-Fi Direct group creation, multi-device ranking, custom avatar editor or battery-life guarantee. Retrying requires the original trusted key and retained app data. Direct Wi-Fi depends on a compatible local network. Long radio outages, Android process limits and Wi-Fi isolation can affect availability.
