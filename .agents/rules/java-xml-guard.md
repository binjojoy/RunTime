---
trigger: glob
description: "Enforces pure Java 17, XML Views, ViewBinding, and Room 2.8.5 conventions on Android app files"
globs: "app/src/**, app/build.gradle, app/build.gradle.kts"
---

# RunTime Java + XML Scope Guard

- Never create `.kt` Kotlin source files anywhere in `app/src/`. All application code must be pure Java 17.
- Never use Jetpack Compose (`@Composable`, Compose BOM, or Compose Material3) or WebViews rendering `/design_ref/` HTML. Use Android XML Views with ViewBinding.
- Never add Room 3.x dependencies or KSP. Keep Room pinned to `2.8.5` with `annotationProcessor`.
- Never hardcode sample routes, stops, buses, timestamps, or version strings from `/design_ref/`; start with an empty database and read `BuildConfig.VERSION_NAME`.
- Never change Android Studio's generated AGP plugin version or add cloud/auth/telemetry SDKs.
