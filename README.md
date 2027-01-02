# Orchard

A Home Screen for Android TV with two looks: **Prism**, which takes the best of Google TV, PlayStation, YouTube, Samsung and macOS, and
**Classic**, in the manner of Apple TV. Kotlin and Jetpack Compose. Built to stay smooth on a 32-bit box with 3 GB of RAM.

## Prism

Switch under **Settings → Interface**. Apps, folders, Dock and settings are shared, so going back and forth loses nothing.

- **Top bar** you put together yourself: pages, search, recent apps, what is playing, weather, clock, network, memory, sleep timer and more, each at the
  left, in the center or at the right. Hold Select on anything there to move, remove or add, or use **Settings → Top Bar**. It stands on no
  background, on glass islands, or on one pane of glass.
- **Your apps in one line.** The highlighted one grows, and the artwork of what you are watching in it fills the screen.
- **One feed**: Continue Watching from every app in one row, last watched first, then what each app recommends. NuvioTV's titles and
  TizenTube's recommendations come in the way described [below](#where-continue-watching-comes-from).
- **Apps page** with favorites, all apps and folders; hold Select and choose *Rearrange* to move them around.
- **Search** with its own keyboard, in both looks: your apps, titles they have published, and YouTube videos, which open in TizenTube, or else in
  SmartTube or another YouTube app. The last icon looks up the same words in the Play Store. What you type goes to YouTube; no account is used.
- **Control Panel**: volume, network, Bluetooth with the name of what is connected, sound, display, recent apps, wallpaper, sleep timer, memory and what is playing.
- **Recent Apps** come up on a tray from the bottom.
- **Accent color** for the light around what you highlight, or taken from the artwork.

Glass bends light at its edges on Android 10 and later, without the shader programs that need Android 13: a pane is a mesh that one blurred
picture is stretched over (`design/FluidLens.kt`), so it costs as much as drawing a picture, and nothing is blurred while drawing.

## Install

1. Open **Actions → Release build → latest run** and download the artifact (or take an APK from **Releases** if you tagged one).
2. Sideload `orchard-…-armeabi-v7a.apk` on a 32-bit TV. `universal` runs on anything.
3. Open Orchard. The first run walks you through the two things that need your OK:
   - **Continue Watching**: lets Orchard read the titles other apps publish.
   - **Default launcher**: makes Home open Orchard.

If your TV refuses either one, these do the same from a computer:

```sh
adb shell pm grant dev.orchard.launcher android.permission.READ_TV_LISTINGS
adb shell cmd package set-home-activity dev.orchard.launcher/.MainActivity
```

After an install or update from an APK, Android only translates the app's code as it goes, which stutters. Orchard offers once to fix
that (**Settings → Performance → Optimize for This TV**): it installs its own APK again with a profile, and Android 9 or later compiles
it on the way. Allow Orchard to install apps and choose *Update* if Android asks. The screen goes dark for a minute or two meanwhile; all settings stay.

Many Google TV builds keep giving Home to the stock launcher whatever you choose. For those, turn on
**Settings → Default Launcher → Home Button Takeover**, which uses an accessibility service to catch the Home button.

## Remote

| Press | Does |
| --- | --- |
| Up from the Dock | Continue Watching and other titles of the highlighted app, full screen |
| Hold Select | Menu for that app, folder or title |
| Hold Back, or Menu | Control Center |
| Back twice on the Home Screen, or Home twice | App Switcher |
| A button of your choice | App Switcher: **Settings → Remotes and Buttons → App Switcher Button** |
| Home, or Back in the grid | Back to the top |

## Where Continue Watching comes from

Android TV has a shared database that apps write to: *Watch Next* for things you started, and *channels* for
recommendations. Orchard shows, per app, whatever that app publishes there. NuvioTV publishes both. An app that publishes
nothing gets its logo there instead; there is no way for a launcher to look inside it.

The Dock stands on your wallpaper, slightly blurred (**Settings → Appearance → Background Blur**, from 0 to 50 in steps of 5). Move up to a title and its artwork
fills the screen.

**TizenTube** publishes nothing, because it wraps YouTube's TV site. If SmartTube or the YouTube app is installed too and signed in,
Orchard shows their rows for TizenTube as well and plays the videos there. SmartTube is preferred when both are.
Orchard asks SmartTube for its rows whenever the Home Screen comes up. SmartTube only answers if it finds a launcher it knows on the TV
(the one from Google, or Projectivy Launcher; it doesn't have to be in use). Settings → Continue Watching says so when none is there.

## Weather

The top left corner shows the sky and the temperature, from [Open-Meteo](https://open-meteo.com). **Settings → Appearance → Weather**
turns it off, switches between Celsius and Fahrenheit, and sets the city. Without a city of yours, Orchard asks
[GeoJS](https://www.geojs.io) (or ipwho.is) where your internet connection roughly is.

## Smoothness

- Blur is computed once per picture, off the main thread, at 240×135, and stretched. Glass costs one textured quad per pane plus
  one refraction pass, not a full-screen blur per frame.
- Icons and title cards are baked into GPU bitmaps with their corners, rim light and shadow, so a tile is a plain quad: no clipping,
  no elevation. The wallpaper and the shading on it are one draw call.
- Animated values are read only while drawing. Nothing recomposes per frame, and one small engine (`design/Moving.kt`) moves everything
  without a coroutine per animation.
- Pictures, logos and text of the neighbouring apps are prepared ahead on two low-priority threads, nearest first.
- Every movement is an interruptible spring, so holding a direction never queues up animations.
- **Glass Quality: Auto** watches real frame times on your TV and steps down from Liquid to Frosted if it cannot keep up. The blur stays either way.
- The release build is R8-optimised and ships a baseline profile that covers the whole launcher; see *Optimize for This TV* above. The
  same from a computer: `adb shell cmd package compile -m speed-profile -f dev.orchard.launcher`

## Build

JDK 21, then:

```sh
./gradlew :app:assembleRelease        # app/build/outputs/apk/release/
./gradlew :app:testDebugUnitTest      # logic tests, plus stills of every screen in captures/
./gradlew :app:testDebugUnitTest --tests '*Reel*' -Pfilms=true -Pforks=3   # 60 fps clips of every animation; needs ffmpeg
```

Tests render the real UI off-device on a virtual clock. The clips therefore show exactly what the code draws at 60 fps; they are not
a recording of a particular TV's performance.

`.github/workflows/release.yml` builds release APKs on every push and publishes a GitHub release for tags like `v1.0.0`.

### Signing

`signing/sideload.keystore` is a public key (password `android`) so that builds install over each other without any setup. Anyone can
sign with it. For a key of your own, add the repository secrets `ORCHARD_KEYSTORE_BASE64`, `ORCHARD_KEYSTORE_PASSWORD`,
`ORCHARD_KEY_ALIAS` and `ORCHARD_KEY_PASSWORD`; the workflow then uses that. Changing keys means uninstalling once.

## Credits

- Refraction and highlights in Classic on Android 13 and later: [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant0, Apache-2.0.
- Type: [Inter](https://rsms.me/inter/), SIL Open Font License (`licenses/Inter-OFL.txt`).
- Photo wallpapers: photographers on Unsplash and Pexels, and NASA; see `licenses/WALLPAPERS.md`.
- Weather data by [Open-Meteo.com](https://open-meteo.com), city names from GeoNames, both CC BY 4.0.
- The six Orchard Originals, the six Silk wallpapers, the icon and the demo artwork: generated by the scripts in `tools/art`.

Not affiliated with Apple. No Apple fonts, artwork or code are used.
