---
name: runtime-java-xml-ui
description: "Builds and reviews RunTime Android UI screens using pure Java 17, XML Views, ViewBinding, the authoritative design_ref/final/final_ui design, Material 3 Expressive RunTime Sage theme, and WindowInsetsCompat for targetSdk 36. Do not use for Gradle config, Room DAOs, pure-Java domain math, or unit tests."
---

# RunTime Java + XML UI Skill

## Language & Architecture
- **Pure Java 17 + Android XML Views + ViewBinding** only. Never add Kotlin files, Jetpack Compose, or WebViews rendering `design_ref/` HTML. The final UI HTML is reference only and must never be embedded or shipped.
- **Authoritative design source:** `design_ref/final/final_ui/`. Authority order:
  1. `<screen>/code.html` — exact screen structure, component geometry, text styles, spacing, colors, states, icons and motion.
  2. Matching `screen.png` — optional visual cross-check only (do not read images by default; the developer visually compares on-device).
  3. `runtime_design_system.md` — global tokens and shared component rules.
  4. Flowchart and state screens — navigation, conditional states and edge-case coverage.
  5. Older standalone `.txt` prompt files — supporting intent only; never override the final HTML/screenshot.
- The approved UI is the actual product design, not loose inspiration. Translate exact HTML/CSS tokens, geometry, typography, colors, spacing, states, motion and Material Symbols Rounded iconography into native XML/Java. Do not redesign it, modernise it independently, simplify its geometry or substitute a different design system. `/design_ref/stitch_system_architecture_ui_designer/` is legacy, not current authority.
- **Zero dummy data**: Never hardcode sample routes, stops, buses, timestamps, dates, speeds, counts, metrics or version strings from `design_ref/final/final_ui/`. Use live Room/preferences/session data; read app version dynamically from `BuildConfig.VERSION_NAME`. App starts empty (0 routes, 0 buses, 0 journeys).
- **Prototype-only controls:** Never expose Stitch `State preview`, `Preview state`, offline-toggle or diagnostic selector controls as real product controls. Implement real states through actual app state, real settings, developer diagnostics or tests.
- **Reuse existing modules:** Reuse existing repositories, ViewModels, services, domain helpers and Room entities/DAOs. Do not create parallel data models or tracking engines; extend existing APIs/ViewModels if needed and preserve functional behaviour/data integrity.

## Theme & Design Tokens (`RunTime Sage` Only)
- Support Light, Dark (`#1D1A05` Pitch Black surface), and System follow only. Do not add extra color palette overlays; the final Appearance design offers Light/Dark/System only.
- **Light tokens**: `surface` `#F7F6EE`, `surfaceContainerLow` `#F3F1E7`, `surfaceContainer` `#EFECE0`, `surfaceContainerHigh` `#E6E2D3`, `primary` `#386626` (`onPrimary` `#FFFFFF`), `primaryContainer` `#7FB069` (`onPrimaryContainer` `#1D1A05`), `secondaryContainer` `#FFFBBD`, `warning` `#E6AA68`, `error` `#CA3C25` (`errorText` `#B0301B`, `onError` `#FFFFFF`), `alertSurface` `#FBE9E5`, `outlineVariant` `#E1DEC9`, `trackMuted` `#D9D4C3`, `onSurface` `#1D1A05`, `onSurfaceVariant` `#524E34`.
- **Dark tokens**: `surface` `#1D1A05`, `surfaceContainerLow` `#24210B`, `surfaceContainer` `#2C2810`, `surfaceContainerHigh` `#363218`, `primary` `#7FB069` (`onPrimary` `#1D1A05`), `primaryContainer` `#386626` (`onPrimaryContainer` `#FFFFFF`), `secondaryContainer` `#3E3B16` (`onSecondaryContainer` `#FFFBBD`), `warning` `#E6AA68`, `error` `#CA3C25` (`errorText` `#F28B7D`, `onError` `#FFFFFF`), `alertSurface` `#3B1A12`, `onAlertSurface` `#F2F0E2`, `outlineVariant` `#363218`, `trackMuted` `#363218`, `onSurface` `#F2F0E2`, `onSurfaceVariant` `#B5B091`.
- Source of truth for tokens and shared components: `design_ref/final/final_ui/runtime_design_system.md` plus the assigned screen's `code.html` (read only the sections/tokens needed; do not open `screen.png` by default).

## Typography, Radii, Elevation & Visual Rules
- Bundle `DM Sans` (400, 500) and `IBM Plex Sans` (400, 500) offline in `res/font/`. Use `android:fontFeatureSettings="tnum"` on all numeric times, speeds, durations, distances, and stop codes.
- Strict Material 3 Expressive corner radii: tag `10dp`, control-sm `14dp`, control/button/input `16dp`, card `22dp`, card-featured `26dp`, dialog `24dp`, bottom sheet top `28dp`, chip/avatar circular.
- Elevation: five tonal surface levels; the final design's neutral, subtle card/sheet shadows are permitted where specified (e.g. light-mode card shadow `0px 2px 10px rgba(29, 26, 5, 0.06)`); dark mode uses tonal elevation. Still prohibit colored glows, gradients, blurred blobs/backdrops/orbs, decorative icon tiles, fake badges and unnecessary nested cards.
- Typography/voice: DM Sans for UI copy (400/500 only), IBM Plex Sans tabular numerals for times/speeds/durations/bus numbers; sentence case everywhere; zero ALL-CAPS tracked labels; zero emojis; max font weight `500`; one primary CTA per screen/section; single uniform Material Symbols Rounded vector drawable set.
- Motion: purposeful state changes only, single easing `cubic-bezier(0.22, 1, 0.36, 1)`; press feedback 140ms, bottom sheets/accordions 320ms; no autonomous bouncing/pulsing/spinning animation.
- Navigation & labels: three bottom-nav destinations Home, History, Routes; "Add route" is an action from Routes, not a bottom-nav destination. Preserve "Available buses" and "Next bus"; schedule honesty wording e.g. "Usually departs at {time}" (never a verified public timetable or real-time vehicle feed). Keep Profile and Compass in scope.

## Edge-to-Edge (`targetSdk 36`)
- Apply `WindowInsetsCompat` padding to top app bars, bottom navigation bars, and docked telemetry bars so content never collides with system bars or display cutouts.
