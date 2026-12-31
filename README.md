Alright first off, I DID vibe code this. I've been using a starfield live wallpaper for years over several devices at this point and I've always wanted more options and more realism.

So this idea was born. Dust clouds, nebulas, binary star systems, ability to see planets orbiting stars when they get close for a flyby, varied size/colors of stars in realistic ratios, and 30/60/90/120 FPS
all with settings to tweak to your liking.

this is all free and open source, give me your suggestions or fork it even, I'm open to everything

## Two ways to fly

Open **Settings** in the app and try a preset. Tap the sky in the preview to hide or show the controls.

- **Quiet Cruise** uses 30 FPS, slower flight, dimmer clouds and sparse galaxies. It switches off trails and spontaneous supernovas and pulsars.
- **Cinematic Voyage** requests 60 FPS with stronger depth, spiral galaxies and more planetary flybys. Built-in presets respect reduced motion and leave spontaneous events off if you turned them off or selected Quiet Cruise. You can enable them again in **Comfort**.

Adjust background brightness separately from stars for legible home-screen icons. Set galaxy density to zero for a classic starfield. Close-up planet detail switches from points to lit disks as planets approach. **Auto** keeps small distant planets inexpensive. Experimental comets, black holes and the extended astronomy showcase remain disabled.

**Star density** sets the peak population. Open space uses one third. Spiral, barred, elliptical, irregular and dwarf galaxies have different stars, gas and dust. Crossings last three times as long as in 2.5.3 at the same **Flight speed**. Shallow crossings last longer.

## Power and performance

**OpenGL ES 3.1 effects** enables GPU star motion and volumetric nebulae on supported devices. Turn it off in **Performance** to use the ES 2.0 renderer. Both modes show larger galaxy passes with stars emerging along the outer arms.

The preview and live wallpaper share the same display-synchronized renderer. The preview reports delivered FPS, the requested limit and runtime quality. These numbers describe the preview surface. Android can deliver a different refresh rate on the home screen.

- Battery Saver can pause motion, cap it to 30 FPS or leave the requested rate in place. An explicit event preview can briefly animate while paused.
- Adaptive quality can halve the background width and height before thinning the starfield. The two resolutions blend over 0.6 seconds. Full detail returns after three seconds of stable recovery. The half-resolution switch keeps that optimization active. Foreground stars and planets render at the surface resolution.
- On Android 10 and newer, moderate heat limits rendering to 60 FPS and severe heat to 30 FPS. The limit relaxes after 30 seconds of cooling. Hidden surfaces stop scheduling frames and release graphics resources after 15 seconds.

## Build and test

Use JDK 21 and the Android SDK with platform 36. Set `ANDROID_HOME` or configure an untracked `local.properties` file. The minimum Android API level is 24.

```sh
bash ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
bash ./gradlew :app:assembleDebugAndroidTest
```

With a connected Android device or emulator, `bash ./gradlew :app:connectedDebugAndroidTest` runs a fixed-seed OpenGL ES test across full and half resolution, rotation and EGL context recreation.

On a phone, compare the preview with the installed wallpaper. Rotate, lock and unlock, switch apps for more than 15 seconds, then enable Battery Saver. Check a continuous flight beyond four minutes. **Performance stats in logcat** logs frame timings under `GlWallpaperThread`.

For a battery comparison, fix brightness, refresh rate and starting temperature. Compare equal-duration runs with a static black wallpaper and with the same preset at 30, 60 and 120 FPS where supported. Measure visible and hidden intervals separately. Use a system trace to check thread wakeups, GPU work and power rails where available. Frame rate alone cannot establish battery savings.
