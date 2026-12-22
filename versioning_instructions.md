# RunTime — Versioning Instructions

## Version roadmap

| Version | Fixes / milestone | Scope |
|---|---|---|
| `0.1.0-alpha` | Existing baseline | Current implementation; preserve as the first GitHub release. |
| `0.2.0-alpha` | Development baseline | Starting point for the next development cycle. |
| `0.2.1-alpha` | Fixes 1–3 | Data models and trip lifecycle, route/stop data handling, manual stop editing. |
| `0.2.2-alpha` | Fix 4 | Realistic bus ETA and journey-time estimation. |
| `0.2.3-alpha` | Fixes 5–6 | Boarding detection, route progress, live tracking and tracking-state logic. |
| `0.2.4-alpha` | Fixes 7–8 | Routes/bus discovery and optional automatic bus detection. |
| `0.2.5-alpha` | Fixes 9–10 | Trip history and summaries, permissions, onboarding, settings and reliability. |
| `0.3.0-alpha` | Fix 11 | Integration, regression testing and end-to-end validation of the core functionality. |
| `0.4.0-alpha` | UI phase | UI/UX redesign and visual refinement, only after the core functionality is stable. |

## Rules to follow

1. **Do not bump the version for every commit.** Keep the current version while implementing a milestone. Move to the next version only after all fixes assigned to that milestone are complete and tested. Every version on this roadmap must be released on GitHub after all fixes assigned to it are complete, built, and tested.
2. Set Gradle `versionName` to the exact version in the roadmap. Keep the `-alpha` suffix until a later release decision changes it.
3. `versionCode` must always increase for every APK distributed or published. Never reuse or decrease a code. The baseline `0.1.0-alpha` uses code `1`; start `0.2.0-alpha` at code `2`, then use the next available integer for each subsequent distributed build.
4. Before marking a milestone complete, run the relevant unit tests and build checks. Do not bump the version or claim completion when required checks fail; report blockers instead.
5. For each completed milestone, update the changelog/version references, commit the work, and push it to the development branch. Keep each milestone traceable to its commit.
6. Whenever all fixes assigned to a new version/milestone are implemented and the milestone build and tests pass, publish that version: set Gradle `versionName`/`versionCode` per this roadmap and the last distributed APK, build the release APK for that version, create the matching Git tag (for example `v0.2.4-alpha`), publish a GitHub Release, and attach the APK. Do not publish from a failing or unverified build.
7. Never overwrite or move an existing release tag, rewrite Git history, force-push, or reuse/decrease a `versionCode`. Preserve the `v0.1.0-alpha` baseline permanently.
8. Keep the `0.2.x` phase focused on functionality. Do not start the UI/UX redesign until the core functionality milestone `0.3.0-alpha` is integrated and validated. The planned UI phase starts at `0.4.0-alpha`.
9. Follow the repository's `AGENTS.md` and existing architecture constraints. Do not introduce unrelated refactors or dependencies as part of versioning.

## Milestone completion checklist

- [ ] All fixes assigned to the milestone are implemented.
- [ ] Relevant tests pass and the app builds successfully.
- [ ] `versionName` matches the roadmap.
- [ ] `versionCode` is higher than the last distributed APK's code.
- [ ] Changelog and version references are updated.
- [ ] Changes are committed and pushed without rewriting history.
- [ ] The release APK for this version is built, the matching Git tag and GitHub Release are published with the APK attached, and the release is verified.
