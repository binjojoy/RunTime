---
name: runtime-ui-styling
description: "RunTime UI styling guide for the 0.4.0-alpha UI phase: authoritative design_ref/final/final_ui/ design authority, native XML/Java translation, RunTime Sage light/dark tokens, typography, radii, shadow/motion rules, targetSdk 36 WindowInsetsCompat edge-to-edge, stop-code rendering, and shared UI contract. Use when editing UI, layouts, themes, or visual resources."
---

# RunTime UI & Theme Styling

## Authoritative design source & dummy-data warning
- The approved design is at `design_ref/final/final_ui/`. Authority order:
  1. `<screen>/code.html` — exact screen structure, component geometry, text styles, spacing, colors, states, icons and motion.
  2. Matching `screen.png` — visual verification of the rendered page.
  3. `runtime_design_system.md` — global tokens and shared component rules.
  4. Flowchart and state screens — navigation, conditional states and edge-case coverage.
  5. Older standalone `.txt` prompt descriptions — supporting intent only; never override the final HTML/screenshot.
- The UI is the actual product design, not loose inspiration. Preserve the visual result with native Android XML/Java components; do not independently redesign, modernise, simplify geometry or substitute a different design system. Older `/design_ref/stitch_system_architecture_ui_designer/` files and old archives are legacy references only, not current visual authority.
- Never use the HTML as a WebView or ship `design_ref/` content in the app.
- CRITICAL: Every place name, stop name, bus name/number, timestamp, date, speed, count, version label (e.g. "v2.4.0"), and trip stat inside `design_ref/final/final_ui/` is DUMMY VISUAL SAMPLE DATA ONLY.
- NEVER hardcode any sample route, stop, bus, trip, date, time, metric or count into app code, resources or first-launch databases. The app MUST start completely empty on first launch (0 routes, 0 buses, 0 journeys) and use live Room/preferences/session data.
- Never expose Stitch prototype-only controls (`State preview`, `Preview state`, offline-toggle or diagnostic selector controls) as real product controls. Implement real states through actual app state, real settings, developer diagnostics or tests.
- Version strings displayed in Splash/Settings must read dynamically from `BuildConfig.VERSION_NAME`; never hardcode a version string in the UI.

## Theme scope (`RunTime Sage` only)
- Implement ONLY the approved "RunTime Sage" Material You 3 Expressive theme (Light, Dark using Pitch Black `#1D1A05`, and System follow).
- Do NOT add extra color palette overlays (Ocean, Plum, Terracotta, Graphite, Device Material You) that appear only in older exploration files; the final Appearance design offers Light/Dark/System only.

## Design tokens
Source of truth: `design_ref/final/final_ui/runtime_design_system.md` plus the assigned screen's `code.html`/`screen.png`.

- Light: surface #F7F6EE, surfaceContainerLow #F3F1E7, surfaceContainer #EFECE0, surfaceContainerHigh #E6E2D3, primary #386626 (onPrimary #FFFFFF), primaryContainer #7FB069 (onPrimaryContainer #1D1A05), secondaryContainer #FFFBBD (onSecondaryContainer #1D1A05), warning #E6AA68 (onWarning #1D1A05), error #CA3C25 (errorText #B0301B, onError #FFFFFF), alertSurface #FBE9E5, onAlertSurface #1D1A05, outlineVariant #E1DEC9, trackMuted #D9D4C3, onSurface #1D1A05, onSurfaceVariant #524E34.
- Dark: surface #1D1A05 (Pitch Black), surfaceContainerLow #24210B, surfaceContainer #2C2810, surfaceContainerHigh #363218, primary #7FB069 (onPrimary #1D1A05), primaryContainer #386626 (onPrimaryContainer #FFFFFF), secondaryContainer #3E3B16 (onSecondaryContainer #FFFBBD), warning #E6AA68 (onWarning #1D1A05), error #CA3C25 (errorText #F28B7D, onError #FFFFFF), alertSurface #3B1A12, onAlertSurface #F2F0E2, outlineVariant #363218, trackMuted #363218, onSurface #F2F0E2, onSurfaceVariant #B5B091.
- Fonts bundled offline in `res/font/`: DM Sans (400, 500) + IBM Plex Sans (400, 500, `fontFeatureSettings="tnum"` for all numeric times, speeds, durations, distances, and codes).
- Strict Material You 3 Expressive radii: tag 10dp, control-sm 14dp, control/button/input 16dp, card 22dp, card-featured 26dp, dialog 24dp, bottom sheet top 28dp, chip/avatar circular.
- Elevation: neutral, subtle card/sheet shadows are permitted where the final design specifies (e.g. light-mode card shadow `0px 2px 10px rgba(29, 26, 5, 0.06)`); dark mode uses tonal elevation only. Colored/glowing shadows, gradients, blurred blobs/backdrops/orbs, decorative icon tiles, fake badges and unnecessary nested cards are prohibited.
- Motion: purposeful state changes only, single easing `cubic-bezier(0.22, 1, 0.36, 1)`; press feedback 140ms, bottom sheets/accordions 320ms; no autonomous bouncing/pulsing/spinning animation.
- Style rules: ZERO emojis, ZERO ALL-CAPS tracked labels, sentence case everywhere, max font weight 500, one primary CTA per screen/section, single uniform Material Symbols Rounded vector drawable set.

## Stop code display rules
- STAND and MAJOR_HUB nodes have an optional editable `stopCode` (e.g., "AWY", "KDLM", "PBVR", "NPR"). PASSING_STOP nodes keep `stopCode = null` and ALWAYS render their full name.
- Compact cards/headers/summaries use codes when available ("AWY -> KDLM"); timeline rows show full names (with a subtle code tag for stands only).

## UI implementation contract (0.4.0-alpha)
- Translate the exact HTML/CSS tokens, geometry, typography, colors, spacing, states, motion and iconography into native XML/Java/ViewBinding; no Kotlin, Compose, or WebView.
- Reuse existing repositories, ViewModels, services, domain helpers and Room entities/DAOs; do not create parallel data models or tracking engines. Preserve functional behaviour and data integrity (Fixes #12–#21).
- Keep Home, History and Routes as the three bottom-navigation destinations; "Add route" is an action from Routes, not a bottom-nav tab.
- Preserve the user-friendly labels "Available buses" and "Next bus". Explain schedule evidence truthfully with wording such as "Usually departs at {time}"; never claim a verified public timetable or real-time vehicle feed.
- Keep Profile and Compass in scope as approved features to implement.
- Follow the prompt sequence/statuses in `UI_IMPLEMENTATION_PLAN.md` (UI-00 setup, UI-01 bars, UI-02 live timeline, UI-03 compass/alerts, UI-04 Home, UI-05 Search, UI-06 Search Results, UI-07 Routes, UI-08 Add/Edit Route, UI-09 Add/Manage Bus, then secondary screens and final QA). Implement only the assigned prompt's scope.
- Do not bump the app version per UI prompt; keep the current version until the entire `0.4.0-alpha` milestone is implemented, tested, visually reviewed and developer-approved.

## Edge-to-edge (`targetSdk 36`)
- Apply WindowInsetsCompat padding to top app bars, bottom navigation bars, and docked telemetry bars for targetSdk 36 edge-to-edge rendering.
