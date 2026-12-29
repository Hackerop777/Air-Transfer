# AirXfer V3 · Android alpha 02

This build installs beside V2 as com.airtransfer.app.v3alpha. Both phones need this version and Google Play services. V2 cannot join a private V3 session. Use sample data until real-device verification is complete.

## A one-phone preview

Choose **Practice a catch**. Tap **Show ring**, then **Release** to reveal a local lake scene. For camera practice tap **Use hand gestures** in practice, show a closed fist until the light appears, then open your palm. Reduce motion disables the wave. Neither pairing nor screen recording is required for practice.

## A two-phone handoff

1. Open **Devices → Search nearby** on both unlocked phones. Grant nearby access, enable Bluetooth and Wi-Fi and keep the phones awake. On older Android versions location access may also be needed.
2. Select the other phone on one side only. Compare the digits on both displays. Tap **Codes match** on each phone only if they agree. Choose **Share with …** on each device to return to Home.
3. On the receiver enable **Hand gestures**, or leave the camera off and use **Catch**. Keep Home visible. On the sender choose Files, Link or text, or use Share → AirXfer from another app.
4. On the sender tap **Grab** or enable Hand gestures and show a steady open palm followed by a closed fist. An offer expires after 15 seconds. Bring the fist in front of the receiver and open it after the light appears. A second person can perform this step.
5. Wait for the delivery status. Use **Save copy** to keep received files. Inspect the destination before tapping Open. Only explicit HTTPS links have an Open button. Send the actual YouTube, LinkedIn or Drive link via Share. Access rights stay with the destination app.
6. Use **Devices → End session** when finished. Pairing is temporary. Shelf and received history are in memory. Files are staged in private cache and may be evicted. Old cache entries are cleaned on a later app launch after 24 hours. Removing a listing does not immediately erase the cached file.

## Screen grab

Pair first. On Home choose **Grab screen**, grant camera and screen capture access and switch to the intended app. Show an open palm then a fist. The next screenshot is offered to the verified phone. Capture ends after one grab, a 60-second timeout, screen lock or Stop. The Quick Settings tile opens AirXfer when idle and can end active screen capture. Screen mode transfers pixels, including whatever notifications are visible. Protected content can be blank.

## Known limits

- This is a debug build. Device pairing, stream behaviour, GPU rendering, camera timing, lock and background behaviour still need physical testing. Use non-sensitive examples.
- Receiving gestures run in the foreground. The ripple renders on AirXfer’s full-screen receiving surface. In-app sends briefly show a contracting preview, then hide it behind a lock. Other apps control their own windows. External links require a tap. No universal video identification or automatic timestamp extraction.
- Up to 20 non-empty items and 8 GiB per batch, subject to private storage and device support. These are validation limits, not measured throughput or tested maximum sizes. Restart interrupted transfers manually. No persistent trust, group delivery, QR pairing or Windows receiver yet.
- The old V2 service source remains for reference. It is not registered in the V3 manifest. V3 uses a separate service ID, verified connections, small invitations and a single accepted byte stream with per-item digest checks.

## Build and test

The local PowerShell helper Build-Local.ps1 uses the adjacent D-drive tools installation. Pass -Tools for another matching tools directory and -Lint for Android lint. Gradle, Android user data and temporary files are directed to the sibling .tooling directory for the process. For a standard Android setup use the repository Gradle wrapper with testDebugUnitTest and assembleDebug.

For device acceptance, log phone models and Android versions. Repeat both directions with a photo, a link, a multi-file batch and a screenshot. Check cancellation before catch, a wrong pairing code, a third phone, disconnection, locked screens, denied camera access and low storage. Compare file digests, frame pacing and elapsed times before making performance claims.
