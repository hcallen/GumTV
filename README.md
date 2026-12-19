# GumTV

Watch the videos and play the audio you've bought on [Gumroad](https://gumroad.com) on your TV. For Android TV, Google TV and Amazon Fire TV.

| Home | A purchase |
| --- | --- |
| ![Home with the newest videos and audio](docs/home.png) | ![A purchase with its folders](docs/purchase.png) |

<sub>Shown with test data.</sub>

## Features

- **Your whole library**: every purchase on your Gumroad account, with search and sorting by newest purchase or latest update.
- **Filter**: show purchases with audio, with video, with audio or video (how it starts), or all of them. The rows on the home screen, what a purchase lists and what plays next follow it.
- **Easy sign-in**: scan the QR code and type your email and password on your phone or computer, including Gumroad's emailed or authenticator code. You can also sign in with the remote.
- **Audio too**: albums, audiobooks and podcasts (MP3, M4A, AAC, FLAC and WAV) play with their cover on the screen, one after another, with their own playback speed. Audio stops when you leave the player.
- **Continue playing**: the home screen shows what you're in the middle of. Pick a video you've started and GumTV asks whether to continue or start from the beginning. Each purchase also has a Continue button that knows the next video.
- **Newest**: a row on the home screen with the latest videos and audio from everything you own, by upload date (one card for an album). Files a creator has just added, to a purchase or in an update, are marked New until you play them.
- **A picture for every video**: when a creator hasn't added one, GumTV takes a still from the video.
- **Remembers your place** in every video and audio file, on the TV and in your Gumroad account, so the website and the TV pick up from the same spot.
- **Organised like on Gumroad**: a purchase shows its pages and folders; open one to see its videos, and press Back to return to the folders. Bundles and membership updates are there too, with lengths, progress bars and ticks for finished videos.
- **Made for the remote**: search, sorting and the rest are in a menu at the left edge, on the home screen and inside every purchase and folder. While watching, left and right skip 10 seconds (hold to go faster), and the next video starts by itself.
- **Captions and playback speed**, with your speed remembered.
- **Adaptive quality** that follows your connection.
- **Light**: about 1 MB.

## Install

One APK works on Google TV, Android TV and Amazon Fire TV, with Android 7 (Fire OS 6) or newer. The latest version is always at the same link:

```
https://github.com/hcallen/GumTV/releases/latest/download/GumTV.apk
```

It also has a short form that's easier to type with a remote: **`aftv.news/1056831`**, or just the code **`1056831`** in the Downloader app.

### A. Downloader app (easiest)

**Google TV / Android TV**
1. Settings → System → About ▶ click **Android TV OS build** 7 times to turn on Developer options.
2. Install **Downloader** (by AFTVnews) from the Play Store.
3. Settings → Apps → Security & restrictions → **Unknown sources** ▶ allow **Downloader**.
4. Open Downloader, enter **1056831**, and choose **Install**.

**Amazon Fire TV**
1. Install **Downloader** (by AFTVnews) from the Amazon Appstore.
2. Settings → My Fire TV → **Developer options** → **Install unknown apps** ▶ turn on **Downloader**. If Developer options is missing: Settings → My Fire TV → **About** ▶ click your device's name 7 times.
3. Open Downloader, enter **1056831**, and choose **Install**.

### B. From a computer with ADB

The computer and TV connect over your home network; no cable is needed.

**Network ADB (Fire TV and most Google TVs):**
1. On the TV, turn on ADB (enable Developer options first using the steps above):
   - Fire TV: Settings → My Fire TV → Developer options → **ADB debugging**.
   - Google TV / Android TV: Settings → System → Developer options → **USB debugging**. Despite the name, on TVs this also turns on ADB over the home network.
2. Find the TV's IP address: Settings → Network & Internet (Google TV) or Settings → My Fire TV → About → Network (Fire TV).
3. On the computer: `adb connect <tv-ip>:5555`, then accept the **Allow USB debugging?** prompt on the TV (it uses that name for network connections too).
4. `adb install -r GumTV.apk`

**Wireless debugging (Android TV 11 or later on Wi-Fi, if `adb connect <tv-ip>:5555` is refused):**
1. On the TV: Developer options → **Wireless debugging** → turn it on, then **Pair device with pairing code**.
2. `adb pair <tv-ip>:<pair-port>` (enter the code), then `adb connect <tv-ip>:<port>` using the port shown on the Wireless debugging screen.
3. `adb install -r GumTV.apk`

### C. From a phone

Send the APK with "Send Files to TV" (installed on both phone and TV), then open it on the TV.

### Then

GumTV appears in the TV's app row (on Fire TV, under **Your Apps & Games**). Open it, choose **Sign in** and scan the code with your phone.

To update, install the new version the same way. It goes over the old one and keeps your sign-in, settings and place in everything you've played.

## Remote

Left at the start of a row opens the menu. On the home screen, Back does too.

| Button | While playing |
| --- | --- |
| Left / Right | Back / forward 10 seconds; hold to go faster. With audio, the controls stay on the screen and these move between them |
| OK | Show the controls (play, next, captions, speed) |
| Back | Hide the controls (video), then leave |
| Next / Previous | Next / previous file |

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
