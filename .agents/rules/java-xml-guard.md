---
trigger: glob
description: "Enforces pure Java 17, XML Views, ViewBinding, Room 2.8.5, and authoritative final UI design conventions on Android app files"
globs: "app/src/**, app/build.gradle, app/build.gradle.kts"
---

# RunTime Java + XML Scope Guard

- Never create `.kt` Kotlin source files anywhere in `app/src/`. All application code must be pure Java 17.
- Never use Jetpack Compose (`@Composable`, Compose BOM, or Compose Material3) or WebViews rendering `/design_ref/` HTML. The final UI HTML in `design_ref/final/final_ui/` is reference only and must never be embedded or shipped in the app. Use Android XML Views with ViewBinding.
- Translate the approved `design_ref/final/final_ui/` HTML/CSS tokens, geometry, typography, colors, spacing, states, motion and Material Symbols Rounded iconography into native XML/Java; do not independently redesign or substitute another design system.
- Never expose Stitch prototype-only controls (`State preview`, `Preview state`, offline-toggle or diagnostic selector controls) as real product controls; implement real states through actual app state, settings, diagnostics or tests.
- Never hardcode sample routes, stops, buses, timestamps, dates, speeds, counts, metrics, or version strings from `design_ref/`; start with an empty database (0 routes, 0 buses, 0 journeys) and read `BuildConfig.VERSION_NAME`.
- Never add Room 3.x dependencies or KSP. Keep Room pinned to `2.8.5` with `annotationProcessor`. Any Room schema change must be a non-destructive migration with exported schema.
- Never change Android Studio's generated AGP plugin version or add cloud/auth/analytics/telemetry SDKs.
- Reuse existing repositories, ViewModels, services and domain models; do not create parallel data models or tracking engines.
- Preserve WindowInsetsCompat edge-to-edge handling for targetSdk 36 (compileSdk 37, minSdk 24).
