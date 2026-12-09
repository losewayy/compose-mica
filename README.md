# compose-mica

A wallpaper-aware window backdrop for **Compose Desktop** — painted entirely in
Compose. It reads the real OS wallpaper, blurs and veils it in screen space, and
crops it to wherever the window currently sits, so the window's base layer is
tinted by the user's own desktop. On top of that it ships wallpaper-driven
theming and a recipe layer for liquid-glass surfaces.

No custom native renderer or window-system hooks — everything is drawn inside Compose,
so it runs anywhere Skia does.

![Demo: wallpaper-derived backdrop, dragging a refractive liquid-glass card](docs/demo.gif)

## What's inside

| Module | Contents |
|---|---|
| `:mica` | `SystemWallpaper` (registry wallpaper discovery + fill styles), `MicaWallpaperLayer` (position-tracked backdrop), `WallpaperLayer`/`WallpaperContentVeil` (custom wallpaper + adaptive dim), `WallpaperColorExtractor` (region-weighted palette), `AmbientBackdrop` (drifting fallback), `SystemTheme` (light/dark + reduced-motion hints) |
| `:glass` | `GlassSurface`/`GlassCapsule` recipe layer on top of the `backdrop` library — six usage tiers, press deformation via `layerBlock`, CSS `box-shadow`-compatible elevation |
| `:example` | Runnable demo: wallpaper-aware backdrop + draggable refractive glass card |

## How it works

- **Same signal source as the OS material.** The layer reads the actual
  wallpaper file (`HKCU\Control Panel\Desktop\Wallpaper`) and honours
  center, stretch, fit, and fill placement. Tile and span currently use
  a single-screen fill approximation. On Windows, an open window notices a new wallpaper,
  style, or replacement of the image at the same path (changed file metadata)
  on the next five-second poll. Registry reads use JNA in-process; probing and
  decoding happen off the UI thread. An unchanged file is not decoded again.
- **Screen-anchored.** The wallpaper is laid out in screen coordinates and the
  window shows the slice it covers; moving the window re-crops, it never
  re-blurs.
- **Readability built in.** An adaptive dim curve
  (`effective = dim × (0.55 + luminance)`) darkens bright wallpapers harder
  than dark ones, and `WallpaperColorExtractor` produces per-region tints
  (top strip → topbar, left strip → sidebar, bottom-center → composer) so
  chrome picks up the wallpaper's hue.
- **Fails soft everywhere.** Non-Windows, no wallpaper set, unreadable file —
  the demo uses an ambient gradient until a wallpaper is available. A failed
  refresh keeps the last good image; explicitly switching to a solid desktop
  clears it after two consecutive empty readings.

## What it is not

This is a *visual equivalent*, not the compositor material: it does not sample
pixels through the window, and the blur/luminosity constants are empirical
(the OS blend has no public formula). That honesty is also what makes it
portable — the same code runs on any desktop OS.

## What we built vs. what we built on

- **The wallpaper/Mica pipeline is ours**: wallpaper discovery, screen-space
  layout and position tracking, the dim curve, the color extraction.
- **The glass module is a recipe layer** over Kyant's open-source
  `backdrop` library (`io.github.kyant0:backdrop-desktop`): the refraction
  engine is theirs; our tier parameters, press-deformation formula and effect
  ordering follow their documented examples. Credited in [NOTICE](NOTICE).

## Using the published libraries

Both artifacts are JVM/Compose Desktop libraries. Declare the native runtime in
the **application**, not in another reusable library:

```kotlin
dependencies {
    implementation("io.github.losewayy:compose-mica:0.1.1")
    implementation("io.github.losewayy:compose-mica-glass:0.1.1")
    runtimeOnly(compose.desktop.currentOs)
}
```

The published 0.1.0 metadata pins a Windows x64 runtime. Upgrade both dependencies to 0.1.1 and
let the application select its runtime as above. No source changes are required. Windows wallpaper
discovery remains Windows-only; other desktop systems can use the ambient or
custom backdrop and the glass surfaces.

For a release smoke test, run `python verification/verify_publication.py` with
JDK 21 and Python 3. It publishes only to a temporary Maven repository, checks
the POM and Gradle module metadata, and runs a separate consumer.

## Usage

```kotlin
// Behind everything, inside a layerBackdrop recording scope:
val surface = rememberSystemWallpaperSurface()
if (surface != null) {
    MicaWallpaperLayer(
        surface = surface,
        windowX = windowState.position.x.value,
        windowY = windowState.position.y.value,
        blurDp = 30f,
        veilAlpha = 0.35f,
    )
} else {
    AmbientBackdrop() // non-Windows, or no wallpaper set
}

// On top, any liquid-glass surface:
GlassSurface(backdrop = backdrop, tier = GlassTier.OVERLAY, cornerRadius = 28.dp) {
    /* content */
}
```

## Requirements

- Compose Desktop (JVM), Kotlin 2.x
- Windows for wallpaper/theme registry reads — every read fails soft, so the
  same code runs on macOS/Linux with the ambient backdrop
- `:glass` depends on `io.github.kyant0:backdrop-desktop` + `shapes-desktop`

## Run the demo

```bash
gradle :example:run
```

## License

Apache-2.0 — see [LICENSE](LICENSE) and [NOTICE](NOTICE).

Maintainers: **Windows wallpaper refresh** (Actions) verifies the native path on
a disposable Windows runner. It sets two solid-color BMPs through Win32, keeps
one Compose scene alive and checks that its rendered center changes from red
to blue. The test restores the old wallpaper and uploads the two rendered
frames and JUnit output. Normal local test runs skip this test. This checks the
application layer, not DWM output or a physical display.
