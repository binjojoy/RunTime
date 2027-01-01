# RunTime

> **Local-First, Offline-Friendly Transit & Bus Tracking for Android**

[![Status](https://img.shields.io/badge/status-under%20development-orange.svg)]() [![Version](https://img.shields.io/badge/version-0.4.0--alpha-blue.svg)]() [![License](https://img.shields.io/badge/license-MIT-green.svg)]() [![Java 17](https://img.shields.io/badge/Java-17-orange.svg)]() [![Android SDK 36/37](https://img.shields.io/badge/Android-SDK%2036%2F37-brightgreen.svg)]()

RunTime is a native, privacy-first Android application built for commuters who value local data ownership and offline access to saved routes. It estimates ETAs from service-class speed/dwell models, live route progress and validated local history, and logs journeys locally — without cloud accounts, external tracking SDKs, or guaranteed network connectivity. OpenStreetMap place search, stop discovery and route geometry retrieval use external OSM services and require network access; RunTime does not provide a verified live timetable, confirmed live traffic feed or definitive bus-identity detection.

---

## Key Features

* **100% Local & Privacy-First:** Zero cloud backends, zero third-party telemetry, zero login requirements, and zero advertising. Saved routes, stops, and journey histories remain on your device in a local Room SQLite database.
* **Offline route access:** User-supplied route seeds can be available without a live map lookup. Place search and live route geometry use external OpenStreetMap services and require network access; their availability is not guaranteed offline.
* **Multi-Class Service Support:** Tailored handling across transit service tiers:
  * **ORD** (Ordinary — stops at all passing stops)
  * **FSLS** (Fare Stage Limited Stop)
  * **LS** (Limited Stop)
  * **FP** (Fast Passenger)
  * **TT** (Town to Town hub services)
  * **SF** (Super Fast express services)
* **Smart ETA & Dwell Estimation (heuristic):** Estimates remaining journey time from service-class speed/dwell models, live route progress and validated historical patterns. It is not a verified timetable, live traffic feed or guaranteed arrival time.
* **Honest local schedule evidence:** There is no verified live bus timetable, external real-time departure feed or live vehicle feed. The approved friendly "Next bus" section label only describes local evidence: a user-entered usual departure ("Usually departs at …"), or a broad overall typical departure learned from at least three valid completed, non-manual, non-synthetic journeys with observed departures. Learned times are not split into weekday/weekend or departure-window cohorts, and no copied typical mean is presented as a live prediction.
* **GPS-Evidence Boarding & Progress Tracking:** Uses heuristics and accepted GPS fixes to suggest trip boarding, intermediate stops and stand arrivals; it cannot prove which vehicle the phone is in. Live tracking needs precise foreground location.
* **Material You 3 Expressive Theme:** Implements the custom **RunTime Sage** design system featuring pitch-black dark mode (`#1D1A05`), expressive typography (DM Sans + IBM Plex Sans with tabular numbers), and edge-to-edge support for modern Android devices. The approved final UI redesign is implemented and released in `0.4.0-alpha`.
* **Local Data Export:** User-triggered local exports of trip summaries, stop timings and telemetry as JSON, CSV, TXT or ZIP through Android's Storage Access Framework. Exports stay on-device unless the user shares them; there is no cloud sync or database-import workflow.

---

## User Interface Overview

> *Note: RunTime starts with an empty local database (zero saved routes, buses, or journeys). Explicitly approved route-seed assets may be offered as optional route choices, but are not inserted into the database until the user saves a route.*

The user interface follows strict Material You 3 Expressive guidelines, supporting Light, Dark (Pitch Black), and System Appearance modes.

---

## Tech Stack & Architecture

* **Language:** Pure Java 17 (`java.time.*` core library desugaring enabled).
* **UI Architecture:** Android XML Views with ViewBinding and WindowInsetsCompat edge-to-edge rendering. No Kotlin source files, no Jetpack Compose, no WebViews.
* **Local Persistence:** Room 2.8.5 (`annotationProcessor`) with rigorous non-destructive migrations.
* **Network & Mapping:** OkHttp 5.5, Gson, and Google Play Services Location API (`play-services-location`).
* **Design System:** Custom **RunTime Sage** palette (Light, Dark, and System follow) complying with Material You 3 guidelines.

---

## Development Status

> **RunTime is currently in alpha development. Current release baseline: `0.4.0-alpha` (versionCode 19, Room schema 8, tag/release `v0.4.0-alpha`).**
>
> Routes, buses, stop management, live tracking, history/analytics, local export, diagnostics, GPS simulation, process-death recovery, route-deletion history protection, pending-alighting confirmation recovery, partial-journey expected-duration correctness and partial alighting-stop edit synchronization are implemented. The approved `0.4.0-alpha` UI phase (native XML/Java implementation of the final RunTime Sage design across all 30 references, including onboarding, profile, settings, appearance, diagnostics, search, routes, buses, timeline, compass, history and journey summary) is complete, developer-approved and released. All pre-UI correctness fixes (#12–#21) are complete. The published `v0.4.0-alpha` artifact (`RunTime-v0.4.0-alpha-debug.apk`) is a **debug-signed alpha APK, not a production-signed artifact**; production signing is required before Beta/Stable. Alpha releases remain `-alpha` until the beta entry gate is explicitly satisfied and the developer authorizes a beta milestone; each release is published only after automated checks pass and the developer approves the release under the green-flag workflow, with remaining verification tracked in `not_fixed.md`. A stable `1.0.0` release is not promised until its separate release gate is met.
>
> Known limitations: no verified live bus timetable or schedule feed, no confirmed live traffic feed, no definitive bus-identity detection, no route-name rename or unique/fixed stop-code catalogue, unmapped stops cannot be geo-matched, and live OSM features depend on network availability. See `not_fixed.md` for the authoritative status register of source-level gaps, accepted limitations, pending device/network verification and historical completed fixes.

---

## Getting Started (Developers)

1. **Clone the repository:**
   ```bash
   git clone https://github.com/binjojoy/RunTime.git
   cd RunTime
   ```
2. **Build debug APK:**
   ```bash
   ./gradlew assembleDebug
   ```
3. **Run unit tests:**
   ```bash
   ./gradlew testDebugUnitTest
   ```

> Release note: the current alpha distribution (`v0.4.0-alpha`) is a debug-signed alpha APK for testing, not a production-signed release. No production signing configuration is committed to the repository.

---

<p align="center">
  Built with precision for offline-first commuting.
</p>
