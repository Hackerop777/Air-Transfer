# AirXfer V3 • Alpha 07

This is a debug-signed test APK. Install it on both phones. Alpha 07 uses a new Nearby service ID and cannot pair with Alpha 06. Updating keeps the same application ID.

## Pair, trust and forget

1. Open Devices on both phones. Choose Search nearby on both and select the other phone on one side. Check that the four digits agree on both displays. Only then choose Codes match on both.
2. To make a future connection faster, tap Trust this device on each phone. This is optional. The app saves a name and public key fingerprint in private app preferences. The private signing key remains in Android Keystore.
3. After ending a session, open Devices and tap Reconnect for the matching saved phone on each side. The devices choose which one initiates. Each phone must prove possession of the pinned key for the new Nearby connection. Matching the model name alone is insufficient. Reconnect advertises a shortened key identifier during that search, so a nearby observer could recognize repeated searches.
4. Select a file, link or other content. The receiver still chooses whether to Catch or Decline. Trust does not grant unattended file acceptance or permanent camera access.
5. Use Forget and confirm to remove the saved key on this phone. This also ends a connection to that peer. If one phone loses its key or forgets the other, pair manually again and re-establish trust. Clear both lists if you no longer want either device saved.

Reconnect is user-initiated. During a trusted search some transient connection failures get up to two retries with a short backoff. A disconnect after pairing requires Reconnect again. Interrupted files require a fresh transfer.

## Performance and integrity

The app displays average MiB/s, progress, an estimated time remaining and completion summaries. One MiB is 1,048,576 bytes. The receiver times Catch through stream decoding, file close, integrity verification and return to the UI thread. The sender measures its own interval from acceptance until a receipt comes back. It may report different numbers. The timer excludes discovery, time spent deciding whether to accept and staging from Android's file picker. Digest checks verify the local copy but do not guarantee persistence through power loss.

Tests used two Android 14 Google APIs emulators on the same Windows computer. They used the app's Nearby Connections transport and UI controls. ADB staged test data and drove controls using Android UI hierarchy bounds. ADB push speed is excluded. Virtual networking, CPU load and storage contention affect these numbers. Do not project them onto physical Wi-Fi, Bluetooth, range or battery life. The Alpha 06 comparison uses a local rebuild with the same elapsed-time probe. There was a work interruption between the initial measurements and the direct-stream runs.

## Receiver measurements

| Build | MiB | Times in seconds | Rates in MiB/s | Median MiB/s |
|---|---:|---|---|---:|
| Alpha 06 | 16 | 2.993, 3.972, 3.164 | 5.34, 4.03, 5.06 | 5.06 |
| Discarded descriptor experiment | 16 | 5.742, 4.784, 3.982 | 2.79, 3.34, 4.02 | 3.34 |
| Direct stream candidate | 16 | 4.090, 6.714, 3.162 | 3.91, 2.38, 5.06 | 3.91 |
| Alpha 07 final | 16 | 3.272, 2.889, 3.347 | 4.89, 5.54, 4.78 | 4.89 |
| Alpha 07 final | 64 | 19.585, 13.017, 12.297 | 3.27, 4.92, 5.20 | 4.92 |

The 16 MiB median fell about 3.3% relative to Alpha 06. These small samples overlap and do not establish a throughput improvement. Only the first final 64 MiB run included screenshots during transfer. The other two followed cancellation, session shutdown and trusted reconnection. Device load varied. There is no 64 MiB Alpha 06 comparison.

## Final build verification

- Version 3.0.0-alpha07, code 9. APK Signature Scheme v2 verified. Both installed APKs matched SHA-256 `C1E197F8001EC883169963FF4B9715F308D61591B05999D033898A0A1CA07455`.
- 44 unit tests passed. Android lint found 0 errors and 38 warnings including dependencies, unused resources and obsolete version checks.
- Tested manual pairing after one side forgot the other, comparing the four digits, saving trust, explicit Catch, sender and receiver progress, receipt, cancel during a separate 64 MiB send and trusted reconnection without another code. The receiver folder listing returned to its previous state after cancellation. Both emulators had empty crash logs on the final check.
- All six completed final transfers matched independently computed SHA-256 hashes. The 16 MiB digest was `AB40E61F5E90FC9A1436E722538C470CFEB26AD71EC908DD8D67E6C29F8C58C2`. The 64 MiB digest was `2A4C0913165C4DD8EAF83656662CF36868793F4CE55B4DFDE4E3C22DDEBE7318`.
- The Sent or Received summary refers to the most recent completed transfer. It can remain visible while selecting a new item until the next offer starts.

## What changed in Alpha 07

- The sender now reads directly from one staged file at a time, replacing the extra app-side producer and pipe. One ordered stream carries the headers, content and SHA-256 trailer for each item. The receiver buffers writes, checks each digest and removes unfinished copies on failure.
- Live updates are limited to roughly one every 150 ms plus completion. After the last byte the sender waits for the receiver to verify the transfer. It requests a missing receipt once after 10 seconds without progress. After 60 seconds with no confirmation it asks you to check the other phone before retrying. A new transfer does not automatically resend the old file.
- Existing features include file and batch sharing, links and text, timed YouTube links, the Android share target, Quick Settings, gesture overlays, practice mode, the ring and ripple effects, Shelf, History, theme switching and reduced motion. The Alpha 07 live test scope was pairing and file delivery. The older gesture, YouTube and overlay flows were not revalidated end to end in this run.

## Independent checks

An independent reviewer verified saved devices and reconnection after restarting the apps. A second review covered the direct stream, verification and trusted-device UI. On the candidate build the reviewer cancelled Forget and confirmed trust remained. Confirming Forget disconnected the other device. After force-stop and launch, the forgotten peer was still absent. The review identified ambiguous timeouts and a race if a new offer arrived before a receipt query. The final build distinguishes unconfirmed delivery and answers a query for the most recent receipt even during another offer.

Unit tests cover the timer boundaries and one-query limit. No deliberate loss of a receipt or live transport fault injection was performed. Physical phones, actual radio throughput, multi-gigabyte files, roaming and sustained background use remain unverified.
