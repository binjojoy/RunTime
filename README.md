# RunTime 🚍⏳

> **Local-First, Offline-Friendly Transit & Bus Tracking for Android**

[![Status](https://img.shields.io/badge/status-under%20development-orange.svg)]() [![Version](https://img.shields.io/badge/version-0.2.x--alpha-blue.svg)]() [![License](https://img.shields.io/badge/license-MIT-green.svg)]() [![Java 17](https://img.shields.io/badge/Java-17-orange.svg)]() [![Android SDK 36/37](https://img.shields.io/badge/Android-SDK%2036%2F37-brightgreen.svg)]()

RunTime is a native, privacy-first Android application built for commuters who value reliability, speed, and offline capability. Designed from the ground up for regional and urban transit networks, RunTime gives you precise ETAs, offline routing, and real-time trip logging without requiring cloud accounts, external tracking SDKs, or constant internet connectivity.

---

## ✨ Key Features

* **🛡️ 100% Local & Privacy-First:** Zero cloud backends, zero third-party telemetry, zero login requirements, and zero advertising. All your routes, stops, and journey histories stay securely on your device in a local Room SQLite database.
* **🧭 Offline-Capable Transit Engine:** Powered by embedded OpenStreetMap (OSM) tools, Nominatim geocoding, OSRM routing, and Overpass queries. Works reliably even when cellular coverage drops.
* **🚌 Multi-Class Service Support:** Tailored handling for all transit service tiers:
  * **ORD** (Ordinary — stops at all passing stops)
  * **FSLS** (Fare Stage Limited Stop)
  * **LS** (Limited Stop)
  * **FP** (Fast Passenger)
  * **TT** (Town to Town hub services)
  * **SF** (Super Fast express services)
* **⏱️ Smart ETA & Dwell Prediction:** Dynamic estimation factoring in historical stop dwell times, route traffic conditions, and cruise speed coefficients.
* **📍 Intelligent Boarding & Progress Tracking:** Automatic detection of trip boarding, mid-route passing stops, and final stand arrivals with background-friendly telemetry.
* **🎨 Material You 3 Expressive Theme:** Implements the custom **RunTime Sage** design system featuring pitch-black dark mode (`#1D1A05`), expressive typography (DM Sans + IBM Plex Sans with tabular numbers), and edge-to-edge support for modern Android 16 devices.
* **📦 Complete Data Portability:** Easily export and import your transit databases and logs via local JSON, CSV, or ZIP backups.

---

## 📸 User Interface Preview

> *Note: RunTime starts completely clean on first launch with zero hardcoded routes or default clutter. The previews below illustrate the Material You 3 RunTime Sage design system and high-fidelity layout states.*

### 🌟 Home & Welcome Experience
<p align="center">
  <img src="design_ref/stitch_system_architecture_ui_designer/home_light/code.html" width="45%" alt="Home Light Mode">
  <img src="design_ref/stitch_system_architecture_ui_designer/home_dark_mode/code.html" width="45%" alt="Home Dark Mode (Pitch Black)">
</p>

### 🗺️ Live Route Timelines & Transit Navigation
<p align="center">
  <img src="design_ref/stitch_system_architecture_ui_designer/live_route_timeline_light/code.html" width="45%" alt="Live Route Timeline Light">
  <img src="design_ref/stitch_system_architecture_ui_designer/live_route_timeline_dark_mode/code.html" width="45%" alt="Live Route Timeline Dark">
</p>

### ⚙️ Settings & System Appearance
<p align="center">
  <img src="design_ref/stitch_system_architecture_ui_designer/settings/code.html" width="45%" alt="Settings Screen">
  <img src="design_ref/stitch_system_architecture_ui_designer/appearance_theme/code.html" width="45%" alt="Appearance & Theme">
</p>

---

## 🛠️ Tech Stack & Architecture

* **Language:** Pure Java 17 (`java.time.*` core library desugaring enabled).
* **UI Architecture:** Android XML Views with ViewBinding and WindowInsetsCompat edge-to-edge rendering. **No Kotlin source files, no Jetpack Compose, no WebViews.**
* **Local Persistence:** Room 2.8.5 (`annotationProcessor`) with rigorous non-destructive migrations.
* **Network & Mapping:** OkHttp 5.5, Gson, and Google Play Services Location API (`play-services-location`).
* **Design System:** Custom **RunTime Sage** palette (Light, Dark, and System follow) complying with strict Material You 3 Expressive guidelines.

---

## ⚠️ Development Status

> **RunTime is currently under active development (`0.2.x-alpha` phase).** 
> 
> Core domain logic, Room persistence, OSM client integrations, and algorithmic ETA predictors are actively being expanded and hardened. While the codebase is fully functional for local testing and debugging, a stable production release (`v1.0.0`) will be published upon completion of the integration (`0.3.0-alpha`) and UI redesign (`0.4.0-alpha`) phases.

---

## 🚀 Getting Started (Developers)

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

---

<p align="center">
  Built with precision for offline-first commuting.
</p>
