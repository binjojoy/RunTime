---
name: runtime-ui-styling
description: "RunTime UI styling guide: /design_ref/ usage, RunTime Sage light/dark tokens, typography, radii, anti-AI-slop rules, targetSdk 36 WindowInsetsCompat edge-to-edge, stop-code rendering, and the core-phase UI freeze. Use only when editing UI, layouts, themes, or visual resources."
---

# RunTime UI & Theme Styling

## `/design_ref/` visual specification & dummy-data warning
- Use `/design_ref/` (unzipped `runtime_final_1.zip`) ONLY as a visual, spacing, typography, color, layout, and UX state specification.
- CRITICAL: Every place name, stop name, bus name/number, timestamp, speed, version label (e.g. "v2.4.0"), and trip stat inside `/design_ref/` HTML files is DUMMY VISUAL SAMPLE DATA ONLY.
- NEVER hardcode any route, stop, bus, trip, or timestamp into app code or first-launch databases. The app MUST start completely empty on first launch (0 routes, 0 buses, 0 journeys) and fetch/create all routes, stops, and baseline durations dynamically from location/map APIs or user input.
- Version strings displayed in Splash/Settings must read dynamically from `BuildConfig.VERSION_NAME`; never hardcode a version string in the UI.

## Theme scope for Alpha
- Implement ONLY the default "RunTime Sage" Material You 3 Expressive theme (Light, Dark using Pitch Black #1D1A05, and System follow).
- Do NOT implement extra color palette overlays (Ocean, Plum, Terracotta, Graphite, Device Material You) until the UI phase defined in `versioning_instructions.md`.

## Offline-First Design Tokens
Source of truth: `/design_ref/stitch_system_architecture_ui_designer/runtime_design_system.md`.

- Light: surface #F7F6EE, surfaceContainerLow #F3F1E7, surfaceContainer #EFECE0, surfaceContainerHigh #E6E2D3, primary #386626 (onPrimary #FFFFFF), primaryContainer #7FB069 (onPrimaryContainer #1D1A05), secondaryContainer #FFFBBD (onSecondaryContainer #1D1A05), warning #E6AA68 (onWarning #1D1A05), error #CA3C25 (onError #FFFFFF), alertSurface #FBE9E5, onAlertSurface #1D1A05, outlineVariant #E1DEC9, trackMuted #D9D4C3, onSurface #1D1A05, onSurfaceVariant #524E34.
- Dark: surface #1D1A05 (Pitch Black), surfaceContainerLow #24210B, surfaceContainer #2C2810, surfaceContainerHigh #363218, primary #7FB069 (onPrimary #1D1A05), primaryContainer #386626 (onPrimaryContainer #FFFFFF), secondaryContainer #3E3B16 (onSecondaryContainer #FFFBBD), warning #E6AA68 (onWarning #1D1A05), error #CA3C25 (onError #FFFFFF), alertSurface #3B1A12, onAlertSurface #F2F0E2, outlineVariant #363218, trackMuted #363218, onSurface #F2F0E2, onSurfaceVariant #B5B091.
- Fonts bundled offline in `res/font/`: DM Sans (400, 500) + IBM Plex Sans (400, 500, `fontFeatureSettings="tnum"` for all numeric times, speeds, durations, distances, and codes).
- Strict Material You 3 Expressive radii: tag 10dp, control-sm 14dp, control/button/input 16dp, card 22dp, card-featured 26dp, dialog 24dp, bottom sheet top 28dp, chip/avatar circular.
- Anti-AI-slop rules: ZERO gradients, ZERO glowing shadows, ZERO emojis, ZERO ALL-CAPS tracked labels, sentence case everywhere, max font weight 500, one primary CTA per screen/section, single uniform Material Symbols Rounded vector drawable set.

## Stop code display rules
- STAND and MAJOR_HUB nodes have an optional editable `stopCode` (e.g., "AWY", "KDLM", "PBVR", "NPR"). PASSING_STOP nodes keep `stopCode = null` and ALWAYS render their full name.
- Compact cards/headers/summaries use codes when available ("AWY -> KDLM"); timeline rows show full names (with a subtle code tag for stands only).

## Core-phase UI freeze
- Do not redesign the application UI during the core-functionality phase. Do not change layouts, typography, colours, spacing, card shapes, visual hierarchy, navigation styling, animations or other visual details during this phase. Functional navigation changes are allowed when required by an assigned fix (for example, correcting a destination, route or user flow), but retain the existing visual treatment. The UI/UX redesign is deferred until `0.4.0-alpha` as specified in `versioning_instructions.md`.
- Existing XML layouts and ViewBinding must be retained. Add only the minimum functional wiring, controls or data exposure needed to make the current implementation work.

## Edge-to-edge (`targetSdk 36`)
- Apply WindowInsetsCompat padding to top app bars, bottom navigation bars, and docked telemetry bars for targetSdk 36 edge-to-edge rendering.
