<p align="center">
  <img width="140" height="140" alt="PearTV Launcher logo" src="./docs/assets/logo.png" />
</p>

# PearTV Launcher

A custom Android TV home launcher built for tvOS-grade D-pad responsiveness — smooth spring-based motion, real Home Screen Channels content, and a full-screen auto-advancing content carousel, all running on an NVIDIA Shield TV Pro.

## Features

- **Fluid, tvOS-style navigation** — spring-physics focus animations, spatial parallax tilt, and D-pad-first input across the dock, app grid, and folders.
- **Live hero content** — a three-tier hero backdrop: real per-app Home Screen Channels data, TMDB-curated artwork, and a static fallback, so the top of the screen is never just an empty banner.
- **Full-screen content carousel** — an auto-advancing, trailer-capable carousel (tvOS Top Shelf-style) built on real `TvContract` channel data, with D-pad Left/Right/Center support.
- **Sound** — optional navigation sounds for focus, selection, Back and layout edges.
- **App management** — organize apps into folders, edit-mode reordering, and package-change-aware refresh.
- **Deep-link launching** — direct intents into supported streaming providers instead of generic app launch.
- **Settings** — theme toggle, TMDB API key, and a first-launch prompt for enabling Channels content.

## Status

Phase 3, device-verified: both debug and R8-minified release builds succeed, and the app has been installed and run repeatedly on real Shield TV Pro hardware — not just built.

See [`PRODUCT_SPEC.md`](./PRODUCT_SPEC.md) for the full product/technical spec, the Decisions Log (every substantive change with on-device verification evidence), and the current list of open questions and known gaps (§5).

## Installing (no Play Store)

PearTV Launcher isn't on the Play Store — sideload the signed APK from GitHub Releases using [Downloader](https://amzn.to/downloaderapp), the standard sideloading app for Fire TV / Android TV.

1. On your Shield/Fire TV, install **Downloader** from the device's app store.
2. Open Downloader and enter:

   ```
   8672575
   ```

   That's a Downloader code — quicker to type on a remote than a full URL. If it ever stops resolving, fall back to entering the URL directly (it always points at the newest release):

   ```
   https://github.com/darkiris4/peartv-launcher/releases/latest
   ```

   <p align="left">
     <img width="160" height="160" alt="QR code linking to the latest PearTV Launcher release" src="./docs/assets/sideload-qr.png" />
   </p>

   Downloader opens it as a page — tap the `.apk` link on it (e.g. `PearTV-v0.5.0.apk`) to start the download, then install.
3. If prompted, allow installs from Downloader ("unknown sources") — only needed once.

**Tip:** Downloader also has its own optional URL-shortening feature that turns a saved link into a short numeric code, so you can type a few digits on the remote instead of a full URL — handy if you're setting this up on several devices. That's a feature of the Downloader app/service itself (not something this repo controls), so check Downloader's own site if you want to set one up.

See [`docs/RELEASING.md`](./docs/RELEASING.md) for how releases are built and signed.

## Building

Requires JDK 17+ and the Android SDK. The Gradle wrapper is checked in and pinned to Gradle 8.13 / AGP 8.13.2.

```bash
./gradlew assembleDebug
./gradlew installDebug   # requires a connected device/emulator
```

`local.properties` (gitignored) needs an `sdk.dir=` line pointing at your Android SDK if Android Studio hasn't already generated one.

## Setting as the default launcher

```bash
adb shell cmd package set-home-activity com.peartv.launcher/.MainActivity
```

## Layered tile art

A tile can be drawn as two or three layers that separate under the focus tilt. Copy PNGs, 400x240, to the device and restart the launcher:

```
/sdcard/Android/data/com.peartv.launcher/files/tile-layers/<package name>/back.png
/sdcard/Android/data/com.peartv.launcher/files/tile-layers/<package name>/middle.png   (optional)
/sdcard/Android/data/com.peartv.launcher/files/tile-layers/<package name>/front.png
```

## Custom sounds

The bundled navigation sounds can be replaced per device with WAV files, read when the app starts:

```
/sdcard/Android/data/com.peartv.launcher/files/sounds/{focus,focus_small,focus_large,select,back,edge}.wav
```

## Support the project

If you enjoy using PearTV Launcher, consider buying me a coffee.

[<img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me A Coffee" height="41" width="174">](https://www.buymeacoffee.com/darkiris4)

## License

MIT — see [LICENSE](./LICENSE).
