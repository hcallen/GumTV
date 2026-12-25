# GumTV

Watch the videos and play the audio you've bought on [Gumroad](https://gumroad.com) right on your TV. GumTV runs on Android TV, Google TV and Amazon Fire TV.

> [!IMPORTANT]
> **GumTV is an unofficial app.** It's an independent project, not made, endorsed or supported by Gumroad.

![The home screen: What you were playing, then the newest videos and audio](docs/screenshots/home.jpg)

<table>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/purchase.jpg" alt="A course with a lesson and its folders, and the menu at the left edge" width="100%"><br><b>Purchases:</b> Lessons and folders, laid out as they are on Gumroad</td>
<td width="50%" valign="top"><img src="docs/screenshots/folder.jpg" alt="Inside a folder: Workshop videos with their pictures and lengths" width="100%"><br><b>Folders:</b> Every video with a picture and its length</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/video.jpg" alt="A video with the player's controls showing" width="100%"><br><b>Video:</b> Captions, playback speed and automatic play of the next one</td>
<td width="50%" valign="top"><img src="docs/screenshots/audio.jpg" alt="A song playing, with the album cover on the screen" width="100%"><br><b>Audio:</b> Albums, audiobooks and podcasts, with their covers</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/continue.jpg" alt="Choosing whether to continue a video or start from the beginning" width="100%"><br><b>Continue</b> where you stopped, or start from the beginning</td>
<td width="50%" valign="top"><img src="docs/screenshots/filter.jpg" alt="The filter: Audio, video, audio and video, or all" width="100%"><br><b>Filter:</b> Audio, video, both or everything</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/search.jpg" alt="The search bar above the keyboard" width="100%"><br><b>Search</b> your whole library</td>
<td width="50%" valign="top"><img src="docs/screenshots/menu.jpg" alt="The menu open over the library" width="100%"><br><b>Menu:</b> Home, search, sort, filter, refresh and updates, at the left edge of every page</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/sign-in.jpg" alt="The sign-in screen with a QR code" width="100%"><br><b>Sign in</b> with your phone, by scanning a QR code</td>
<td width="50%" valign="top"><img src="docs/screenshots/update.jpg" alt="The update pop-up with the release notes" width="100%"><br><b>Updates</b> from inside the app, with what's new</td>
</tr>
</table>

<sub>Shown with made-up purchases.</sub>

## Features

- **Your whole library**, with search, sorting, and a filter for audio, video, both or everything.
- **Video and audio** (MP3, M4A, AAC, FLAC and WAV), one after another, with captions and playback speed.
- **Remembers your place** on the TV and in your Gumroad account, so the website and the TV stay in sync.
- **Continue playing and Newest** on the home screen: Pick one and it plays, with a New label on what creators have just added.
- **Pages, folders, bundles and memberships**, laid out as they are on Gumroad, with a picture for every video.
- **Easy sign-in**: Scan a QR code and type on your phone, or use the remote.
- **Updates** from inside the app, with what's new in each version.
- **Small and made for the remote**: The app is only about 1 MB.

## Install

One APK works on Google TV, Android TV and Amazon Fire TV devices running Android 7 (Fire OS 6) or newer.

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

Download [GumTV.apk](https://github.com/hcallen/GumTV/releases/latest/download/GumTV.apk) to the computer. The computer and TV connect over your home network; no cable is needed.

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

Download [GumTV.apk](https://github.com/hcallen/GumTV/releases/latest/download/GumTV.apk) on the phone and send it with "Send Files to TV" (installed on both phone and TV), then open it on the TV.

### After installing

GumTV appears in the TV's app row (on Fire TV, under **Your Apps & Games**). Open it, choose **Sign in** and scan the code with your phone.

### Updating

GumTV looks for a new version once a day. When there is one, a pop-up shows what's new. The pop-up appears only once; after that, the update waits in the menu as **Update to**, followed by the version number. **Check for updates** in the menu looks right away.

1. Choose **Install now**. The first time, the TV's settings open: Allow **GumTV** to install apps, go back, and choose the update in the menu again.
2. When Android asks whether to update, choose **Update**.
3. GumTV closes while it updates. Open it again: Your sign-in, your settings and your place in everything you've played will still be there.

GumTV 0.1 and older versions can't update themselves. Install the new version over the old one, the same way you did the first time.

## Privacy

- You sign in on Gumroad's own page. GumTV keeps the session, as a browser does, and never stores your password.
- What you type on the phone page is encrypted between the phone and the TV, and the page exists only while the sign-in screen is open.
- GumTV talks to Gumroad, the servers it plays from, and GitHub, where it looks for new versions and downloads them. Like any website, GitHub sees your internet address, but nothing about your account or library.

## Build

You need JDK 17 and the Android SDK (platform 35).

```sh
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest
```

To try it without an account, run `tools/mock_server.py` (it needs ffmpeg the first time) and build with `./gradlew assembleDebug -PmockBase=http://<this computer's address>:8787`. The debug build installs alongside the real app as "GumTV debug". Sign in with any email, the password `secret` and the code `123456`.

## Credits

- Videos and audio: Your own [Gumroad](https://gumroad.com) library, which belongs to its creators
- Icons: Google's [Material icons](https://github.com/google/material-design-icons) (Apache 2.0)
- Playback: [AndroidX Media3 / ExoPlayer](https://developer.android.com/media/media3) (Apache 2.0)
- Lists: [AndroidX RecyclerView](https://developer.android.com/jetpack/androidx/releases/recyclerview) (Apache 2.0)
- QR code on the sign-in screen: Project Nayuki's [QR Code generator](https://www.nayuki.io/page/qr-code-generator-library) (MIT)
- Also inside the app, brought along by Media3 and RecyclerView: Other [AndroidX](https://developer.android.com/jetpack/androidx) libraries, [Guava](https://github.com/google/guava), the [Kotlin standard library](https://kotlinlang.org) and [JetBrains annotations](https://github.com/JetBrains/java-annotations) (all Apache 2.0)
