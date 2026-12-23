---
name: runtime-java-xml-ui
description: "Builds and reviews RunTime Android UI screens using pure Java 17, XML Views, ViewBinding, Material 3 Expressive RunTime Sage theme, and WindowInsetsCompat for targetSdk 36. Do not use for Gradle config, Room DAOs, pure-Java domain math, or unit tests."
---

# RunTime Java + XML UI Skill

## Language & Architecture
- **Pure Java 17 + Android XML Views + ViewBinding** only. Never add Kotlin files, Jetpack Compose, or WebViews rendering `/design_ref/` HTML.
- Read `/design_ref/` HTML and `/design_ref/stitch_system_architecture_ui_designer/runtime_design_system.md` strictly as visual, spacing, typography, color, and UX state specifications.
- **Zero dummy data**: Never hardcode sample routes, stops, buses, timestamps, speeds, or version strings from `/design_ref/`. Read app version dynamically from `BuildConfig.VERSION_NAME`.

## Theme & Design Tokens (`RunTime Sage` Only)
- Support Light, Dark (`#1D1A05` Pitch Black surface), and System follow. Do not add extra color palette overlays until the UI phase defined in `versioning_instructions.md`.
- **Light tokens**: `surface` `#F7F6EE`, `surfaceContainerLow` `#F3F1E7`, `surfaceContainer` `#EFECE0`, `surfaceContainerHigh` `#E6E2D3`, `primary` `#386626` (`onPrimary` `#FFFFFF`), `primaryContainer` `#7FB069` (`onPrimaryContainer` `#1D1A05`), `secondaryContainer` `#FFFBBD`, `warning` `#E6AA68`, `error` `#CA3C25`, `alertSurface` `#FBE9E5`, `outlineVariant` `#E1DEC9`, `trackMuted` `#D9D4C3`, `onSurface` `#1D1A05`, `onSurfaceVariant` `#524E34`.
- **Dark tokens**: `surface` `#1D1A05`, `surfaceContainerLow` `#24210B`, `surfaceContainer` `#2C2810`, `surfaceContainerHigh` `#363218`, `primary` `#7FB069` (`onPrimary` `#1D1A05`), `primaryContainer` `#386626` (`onPrimaryContainer` `#FFFFFF`), `secondaryContainer` `#3E3B16` (`onSecondaryContainer` `#FFFBBD`), `warning` `#E6AA68`, `error` `#CA3C25`, `alertSurface` `#3B1A12`, `onAlertSurface` `#F2F0E2`, `outlineVariant` `#363218`, `trackMuted` `#363218`, `onSurface` `#F2F0E2`, `onSurfaceVariant` `#B5B091`.

## Typography, Radii & Visual Rules
- Bundle `DM Sans` (400, 500) and `IBM Plex Sans` (400, 500) offline in `res/font/`. Use `android:fontFeatureSettings="tnum"` on all numeric times, speeds, durations, distances, and stop codes.
- Strict Material 3 Expressive corner radii: tag `10dp`, control-sm `14dp`, control/button/input `16dp`, card `22dp`, card-featured `26dp`, dialog `24dp`, bottom sheet top `28dp`, chip/avatar circular.
- **Anti-slop rules**: Zero gradients, zero glowing shadows, zero emojis, zero ALL-CAPS tracked labels, sentence case everywhere, max font weight `500`, one primary CTA per screen/section, single uniform Material Symbols Rounded vector drawable set.

## Edge-to-Edge (`targetSdk 36`)
- Apply `WindowInsetsCompat` padding to top app bars, bottom navigation bars, and docked telemetry bars so content never collides with system bars or display cutouts.
