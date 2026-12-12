# GumTV

Watch the videos you've bought on [Gumroad](https://gumroad.com) on your TV. For Android TV, Google TV and Amazon Fire TV.

| Home | A purchase |
| --- | --- |
| ![Home with Continue watching](docs/home.png) | ![A purchase with its videos and folders](docs/purchase.png) |

<sub>Shown with test data.</sub>

## Features

- **Your whole library**: every purchase on your Gumroad account, with search and sorting by newest purchase or latest update.
- **Videos only**: shows just the purchases with something to watch; one press in the menu brings back the rest.
- **Easy sign-in**: scan the QR code and type your email and password on your phone or computer, including Gumroad's emailed or authenticator code. You can also sign in with the remote.
- **Continue watching**: the home screen shows what you're in the middle of. Pick a video you've started and GumTV asks whether to continue or start from the beginning. Each purchase also has a Continue button that knows the next video.
- **Newest videos**: a row on the home screen with the latest videos from everything you own, by upload date. Videos a creator has just added, to a purchase or in an update, are marked New until you play them.
- **A picture for every video**: when a creator hasn't added one, GumTV takes a still from the video.
- **Remembers your place** in every video, on the TV and in your Gumroad account, so the website and the TV pick up from the same spot.
- **Organised like on Gumroad**: a purchase shows its pages and folders; open one to see its videos, and press Back to return to the folders. Bundles and membership updates are there too, with lengths, progress bars and ticks for finished videos.
- **Made for the remote**: search, sorting and the rest are in a menu at the left edge of the home screen. While watching, left and right skip 10 seconds (hold to go faster), and the next video starts by itself.
- **Captions and playback speed**, with your speed remembered.
- **Adaptive quality** that follows your connection.
- **Light**: about 1 MB.

## Install

1. Download **GumTV.apk** from the [latest release](https://github.com/hcallen/GumTV/releases/latest), or build it (below).
2. On the TV, allow installing from unknown sources, then `adb connect <TV address>` and `adb install -r GumTV.apk`.
3. Open GumTV, choose **Sign in** and scan the code.

## Remote

On the home screen, Left at the start of a row (or Back) opens the menu.

| Button | While watching |
| --- | --- |
| Left / Right | Back / forward 10 seconds; hold to go faster |
| OK | Show the controls (play, next, captions, speed) |
| Back | Hide the controls, then leave |
| Next / Previous | Next / previous video |

## Privacy

- You sign in on Gumroad's own page. GumTV keeps the session, as a browser does, and never stores your password.
- What you type on the phone page is encrypted between the phone and the TV, and the page only exists while the sign-in screen is open.
- GumTV talks to Gumroad and the servers it plays videos from, and to nobody else.

## Build

Needs JDK 17 and the Android SDK (platform 35).

```sh
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest
```

To try it without an account, run `tools/mock_server.py` and build with `./gradlew assembleDebug -PmockBase=http://<this computer's address>:8787`. It installs beside the real app as "GumTV debug". Sign in with any email, the password `secret` and the code `123456`.

---

GumTV is an independent app and isn't made or endorsed by Gumroad.
