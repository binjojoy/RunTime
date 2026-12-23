# RunTime — Versioning Instructions

## Version roadmap

| Version | Fixes / milestone | Version code | Scope |
|---|---|---:|---|
| `0.1.0-alpha` | Existing baseline | 1 | Original implementation; preserve permanently as the first GitHub release. |
| `0.2.0-alpha` | Development baseline | 2 | Starting point for the first development cycle. |
| `0.2.1-alpha` | Fixes 1–3 | 3 | Data models and trip lifecycle, route/stop data handling, manual stop editing. |
| `0.2.2-alpha` | Fix 4 | 4 | Realistic bus ETA and journey-time estimation. |
| `0.2.3-alpha` | Fixes 5–6 | 5 | Boarding detection, route progress, live tracking and tracking-state logic. |
| `0.2.4-alpha` | Fixes 7–8 | 6 | Routes/bus discovery and optional automatic bus detection. |
| `0.2.5-alpha` | Fixes 9–10 | 7 | Trip history and summaries, permissions, onboarding, settings and reliability. |
| `0.3.0-alpha` | Fix 11 | 8 | Integration, regression testing and end-to-end validation of the core functionality. Completed baseline; preserve. |
| `0.3.1-alpha` | Fix 12 | 9 | Developer GPS simulation correctness. |
| `0.3.2-alpha` | Fix 13 | 10 | Live remaining-route ETA and per-stop propagation. |
| `0.3.3-alpha` | Fix 14 | 11 | Partial journey / intermediate alighting. |
| `0.3.4-alpha` | Fix 15 | 12 | Process-death recovery and unfinished-session reconciliation. |
| `0.3.5-alpha` | Fix 16 | 13 | Route/history stop data isolation and active-edit guards. |
| `0.3.6-alpha` | Fix 17 | 14 | Permission/OEM settings handoff correctness. |
| `0.4.0-alpha` | UI phase | 15 | UI/UX redesign and visual refinement, only after all functionality fixes above are implemented and verified. |

## Pre-UI functionality follow-up (Fix #12–#17)

After the `0.3.0-alpha` integration baseline, a post-Fix #11 audit identified six functional/data-integrity follow-ups to complete before the UI phase: simulator correctness (Fix #12), live remaining-route ETA and per-stop wiring (Fix #13), partial journey / intermediate alighting (Fix #14), safe interrupted-session recovery (Fix #15), route/history stop-data isolation and active-edit guards (Fix #16), and permission/OEM settings handoff (Fix #17). These follow-ups are functional correctness work only. Preserve the current Java/XML architecture and UI styling; the UI redesign remains deferred to `0.4.0-alpha`.

## Rules to follow

1. **Do not bump the version for every commit or prompt.** Keep the current version while implementing a milestone. Move to the next version only after all fixes assigned to that milestone are implemented and the developer has verified the build and tests. Each version on this roadmap is published on GitHub by the developer after all fixes assigned to it are complete, built, and tested, and after explicit developer approval.
2. Set Gradle `versionName` to the exact version in the roadmap. Keep the `-alpha` suffix until a later release decision changes it.
3. `versionCode` must always increase for every APK distributed or published. Never reuse or decrease a code. The baseline `0.1.0-alpha` uses code `1`; start `0.2.0-alpha` at code `2`, then use the next available integer for each subsequent distributed build. The current verified baseline is `0.3.0-alpha` / code `8` / Room schema `6`. If an additional APK is distributed inside a milestone, allocate the next unused integer and shift every later code upward.
4. Before marking a milestone complete, the developer runs the relevant unit tests and build checks. Do not bump the version or claim completion when required checks fail; report blockers instead.
5. **Actor rule:** The agent does not bump versions on its own, run Gradle, install APKs, run phone/device checks, commit, push, create tags, publish GitHub Releases, or upload APKs. The agent updates code/tests/`not_fixed.md`, reports what it changed, and tells the developer what verification and versioning step is due. The developer runs `.\gradlew.bat assembleDebug`, `.\gradlew.bat testDebugUnitTest`, required `.\gradlew.bat connectedDebugAndroidTest` / manual phone checks, commits/pushes, and performs releases only after explicit approval.
6. For each completed milestone, update the changelog/version references and report the proposed version/commit step to the developer. Only the developer commits and pushes after explicit approval. Keep each milestone traceable to its commit.
7. Whenever all fixes assigned to a new version/milestone are implemented and the developer's build and tests pass, the developer may publish that version: set Gradle `versionName`/`versionCode` per this roadmap and the last distributed APK, build the release APK for that version, create the matching Git tag (for example `v0.3.1-alpha`), publish a GitHub Release, and attach the APK. Do not publish from a failing or unverified build. The agent must not perform any of these publishing steps.
8. Never overwrite or move an existing release tag, rewrite Git history, force-push, or reuse/decrease a `versionCode`. Preserve the `v0.1.0-alpha` baseline permanently.
9. Keep the `0.2.x` / `0.3.x` phase focused on functionality. Do not start the UI/UX redesign until the pre-UI fixes `0.3.1-alpha`–`0.3.6-alpha` are completed and verified. The planned UI phase starts at `0.4.0-alpha`.
10. Follow the repository's `AGENTS.md` and existing architecture constraints. Do not introduce unrelated refactors or dependencies as part of versioning.

## Milestone completion checklist (developer-performed)

- [ ] All fixes assigned to the milestone are implemented.
- [ ] Relevant tests pass and the app builds successfully (developer-run).
- [ ] `versionName` matches the roadmap.
- [ ] `versionCode` is higher than the last distributed APK's code.
- [ ] Changelog and version references are updated.
- [ ] Changes are committed and pushed by the developer without rewriting history, after explicit approval.
- [ ] The release APK for this version is built, the matching Git tag and GitHub Release are published with the APK attached, and the release is verified — by the developer, after explicit approval.
