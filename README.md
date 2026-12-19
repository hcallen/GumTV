# GumTV

Watch the videos and play the audio you've bought on [Gumroad](https://gumroad.com) on your TV. For Android TV, Google TV and Amazon Fire TV.

> [!IMPORTANT]
> **GumTV is an unofficial app.** It's an independent project, not made, endorsed or supported by Gumroad.

![The home screen: what you were playing, then the newest videos and audio](docs/screenshots/home.jpg)

<table>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/purchase.jpg" alt="A course with a lesson and its folders, and the menu at the left edge" width="100%"><br><b>Purchases:</b> lessons and folders, laid out as on Gumroad</td>
<td width="50%" valign="top"><img src="docs/screenshots/folder.jpg" alt="Inside a folder: workshop videos with their pictures and lengths" width="100%"><br><b>Folders:</b> every video with a picture and its length</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/video.jpg" alt="A video with the player’s controls showing" width="100%"><br><b>Video:</b> captions, playback speed, and the next one by itself</td>
<td width="50%" valign="top"><img src="docs/screenshots/audio.jpg" alt="A song playing, with the album cover on the screen" width="100%"><br><b>Audio:</b> albums, audiobooks and podcasts, with their cover</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/continue.jpg" alt="Choosing whether to continue a video or start from the beginning" width="100%"><br><b>Continue</b> where you stopped, here or on the website</td>
<td width="50%" valign="top"><img src="docs/screenshots/filter.jpg" alt="The filter: audio, video, audio and video, or all" width="100%"><br><b>Filter:</b> audio, video, both or everything</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/search.jpg" alt="The search bar above the keyboard" width="100%"><br><b>Search</b> your whole library</td>
<td width="50%" valign="top"><img src="docs/screenshots/menu.jpg" alt="The menu open over the library" width="100%"><br><b>Menu:</b> at the left edge of every page</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/sign-in.jpg" alt="The sign-in screen with a QR code" width="100%"><br><b>Sign in</b> with your phone</td>
<td width="50%" valign="top"><img src="docs/screenshots/update.jpg" alt="The update pop-up with the release notes" width="100%"><br><b>Updates</b> from inside the app</td>
</tr>
</table>

<sub>Shown with made-up purchases.</sub>

## Features

- **Your whole library**, with search, sorting, and a filter for audio, video, both or everything.
- **Video and audio** (MP3, M4A, AAC, FLAC and WAV), one after another, with captions and playback speed.
- **Remembers your place** on the TV and in your Gumroad account, so the website and the TV stay together.
- **Continue playing and Newest** on the home screen, with a New label on what creators have just added.
- **Pages, folders, bundles and memberships**, laid out as on Gumroad, with a picture for every video.
- **Easy sign-in**: scan a QR code and type on your phone, or use the remote.
- **Updates** from inside the app, with what's new in each version.
- **Light and made for the remote**: about 1 MB.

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

### Updating

GumTV looks for a new version once a day. When there is one, a pop-up shows what's new, once; after that it waits in the menu as **Update to** the new version. **Check for updates** in the menu looks right away.

1. Choose **Install now**. The first time, the TV's settings open: allow **GumTV** to install apps, go back, and choose the update in the menu again.
2. When Android asks whether to update, choose **Update**.
3. GumTV closes while it updates. Open it again: your sign-in, settings and place in everything you've played are still there.

GumTV 0.1 and older can't update themselves. Install the new version over them, the same way as the first time.

## Privacy

- You sign in on Gumroad's own page. GumTV keeps the session, as a browser does, and never stores your password.
- What you type on the phone page is encrypted between the phone and the TV, and the page only exists while the sign-in screen is open.
- GumTV talks to Gumroad, the servers it plays from, and GitHub, where it looks for a new version once a day. Like any website, GitHub sees your internet address, but nothing about your account or library.

## Build

Needs JDK 17 and the Android SDK (platform 35).

```sh
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest
```

To try it without an account, run `tools/mock_server.py` and build with `./gradlew assembleDebug -PmockBase=http://<this computer's address>:8787`. It installs beside the real app as "GumTV debug". Sign in with any email, the password `secret` and the code `123456`.
