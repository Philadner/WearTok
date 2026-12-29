<p align="center"><img src="branding/res/drawable-nodpi/weartok.png" width="132" alt="WearTok clock and note"></p>

# WearTok

Watch TikTok on Wear OS. Turn the crown to move through For You, hold a clip for 2× speed or double pinch your fingers to skip on supported watches.

WearTok is an unofficial project. It uses a native watch player and an optional Android companion. TikTok can change the website, limit playback or require a sign-in challenge. WearTok is independent of TikTok and ByteDance.

## Pick a way to watch

| What you want | Where to start |
| --- | --- |
| Try it on the watch alone | Open **TikTok → Public clips** or enter a creator handle. |
| Get your For You feed | Sign in on the [paired phone](docs/browser.md), then tap **Link watch**. |
| Read comments, like, favourite, follow or share | Enable **Allow watch actions** when linking. Swipe left on a video for [account controls](docs/features.md#account-actions). |
| Watch offline | Send an MP4 from Android or [Windows](companion/README.md) and open **Inbox**. |
| Control another screen | Choose **Remote** for [TikTok on your phone](docs/phone-remote.md) or [media controls on Windows](companion/README.md#control-pc-media-from-the-phone-or-watch). |

**Tapping a suggested recipient immediately shares the video.** Leave watch actions off for a read-only link. The separate accessibility service is optional and only used for the phone remote.

## Build and install

Use JDK 17, Android SDK Platform 36, Build Tools 36.1.0 and Platform Tools. Set `ANDROID_HOME` to your SDK directory or use Android Studio. The watch needs API 33 or newer and the phone needs API 28 or newer. For the linked features, pair them through Wear OS and use Google Play services on both.

Build both packages from the same checkout with the same signing key. They share the application ID `uk.me.phi.weartok`. On Windows, run these commands from the repository root. On macOS or Linux, replace `.\gradlew.bat` with `./gradlew`.

```powershell
.\gradlew.bat :watch:assembleDebug :phone:assembleDebug
adb devices -l
adb -s WATCH_SERIAL install -r watch/build/outputs/apk/debug/watch-debug.apk
adb -s PHONE_SERIAL install -r phone/build/outputs/apk/debug/phone-debug.apk
```

Replace the two serials with the corresponding entries from ADB. The commands install local debug builds. Once installed, normal phone and watch use works without a computer.

## First session

1. Open **WearTok → TikTok For You** on Android. Sign in inside WearTok and check that your recommendations appear.
2. Tap **Link watch**, choose a duration and decide whether to allow account actions. Tap **Link** and allow notifications.
3. Open **WearTok → TikTok → For You** on your watch. If you need a fresh batch, choose **Refresh feed → From phone**.
4. Stop the link from the phone notification when you’re done.

The [watch guide](docs/features.md) covers volume, seeking, captions and gestures. See [link troubleshooting and privacy](docs/browser.md) for screen-off behaviour, the [public video provider](docs/tiktok.md) for playback limits or the [bookmark guide](docs/home.md) for manual imports.

## Development

The `watch` and `phone` modules share launcher resources in `branding`. The `companion` directory contains the Windows tools and browser extension. Run the offline checks from the project root with Node.js 20+ and Python 3.10+ alongside the Android toolchain.

```powershell
.\gradlew.bat testDebugUnitTest lintDebug
npm install --no-save --package-lock=false jsdom@26.1.0
node --test phone/src/test/js/feed.test.cjs phone/src/test/js/social.test.cjs phone/src/test/js/chats.test.cjs home-export/home.test.mjs companion/test_extension.mjs
python -m pip install -r companion/requirements-remote.txt
python -m unittest discover -s companion
```

Use FFmpeg and FFprobe for the desktop streaming test. The browser tests use simulated pages. Test a real sign-in, [double pinch](docs/gesture.md) and delivery to an intended recipient separately. Keep account data, message contents, pairing details and private video links out of issues.
