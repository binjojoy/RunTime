---
name: runtime-version-management
description: "RunTime version roadmap, milestone-to-versionCode mapping, when to bump versionName/versionCode, baseline preservation, and Git tag/release rules. Use when bumping versions, closing milestones, or preparing releases."
---

# RunTime Version Management

1. Read and follow the root-level `versioning_instructions.md` before starting any fix, milestone, or new development session.
2. Follow its fix-to-version roadmap exactly. Do not skip, combine, or prematurely advance milestones.
3. Do not bump the version for every commit or individual prompt. Keep the active version while completing the fixes assigned to that milestone. Advance only when the entire milestone is implemented, tested by the developer, and ready to close.
4. Keep Gradle `versionName` and `versionCode` aligned with the roadmap and the last distributed APK. Milestone mapping:
   - `0.1.0-alpha` = `1`
   - `0.2.0-alpha` = `2`
   - `0.2.1-alpha` = `3`
   - `0.2.2-alpha` = `4`
   - `0.2.3-alpha` = `5`
   - `0.2.4-alpha` = `6`
   - `0.2.5-alpha` = `7`
   - `0.3.0-alpha` = `8` (tag `v0.3.0-alpha`, Room schema 6; historical baseline, preserve)
   - `0.3.1-alpha` = `9` (Fix #12, Room schema 6)
   - `0.3.2-alpha` = `10` (Fix #13, Room schema 6)
   - `0.3.3-alpha` = `11` (Fix #14, Room schema 7)
   - `0.3.4-alpha` = `12` (Fix #15, Room schema 7)
   - `0.3.5-alpha` = `13` (Fix #16, Room schema 8)
   - `0.3.6-alpha` = `14` (Fix #17, tag `v0.3.6-alpha`, Room schema 8)
   - `0.3.7-alpha` = `15` (Fix #18, tag `v0.3.7-alpha`, Room schema 8)
   - `0.3.8-alpha` = `16` (Fix #19, tag `v0.3.8-alpha`, Room schema 8)
   - `0.3.9-alpha` = `17` (Fix #20, tag `v0.3.9-alpha`, Room schema 8)
   - `0.3.10-alpha` = `18` (Fix #21, tag `v0.3.10-alpha`, Room schema 8; verified baseline at UI-00 setup)
   - `0.4.0-alpha` = `19` (UI phase; completed, developer-approved and released as tag `v0.4.0-alpha`, Room schema 8; published APK is debug-signed alpha, not production-signed)
   Always re-check the current branch/HEAD, `app/build.gradle.kts`, exported Room schemas and the latest release/tag instead of hardcoding a baseline. If an additional APK is distributed within a milestone, assign the next unused integer and shift later milestone codes upward as needed. Never decrease or reuse a `versionCode`.
5. **Actor rule:** The developer performs manual on-device app testing, runs `.\gradlew.bat` once, and gives the green flag. After the green flag, the agent runs Gradle builds/tests/installs, bumps versions at milestone completion, commits, pushes, creates Git tags, builds release APKs and publishes GitHub Releases. A developer message of "commit" means the complete delivery sequence (commit, push, release the applicable version/APK). Never overwrite or move a release tag, rewrite Git history, or force-push. Before starting a new fix, check `git status` and commit/push any prior uncommitted work first.
6. Preserve `v0.1.0-alpha` as the initial baseline. Follow the roadmap's `0.2.x` functionality milestones, `0.3.0-alpha` integration baseline, `0.3.1-alpha`–`0.3.10-alpha` pre-UI functionality follow-ups (complete), and the `0.4.0-alpha` UI phase (complete, developer-approved and released as tag `v0.4.0-alpha`; versionCode 19; Room schema 8; debug-signed alpha APK) in order. `UI_IMPLEMENTATION_PLAN.md` records the completed UI prompt sequence; no future version is pre-assigned, and any future milestone bumps only after implementation, tests, visual review where applicable and developer approval under the green-flag workflow.
7. **Beta/Stable gates:** All releases remain `-alpha` until the Beta entry gate in `versioning_instructions.md` is fully met and the developer explicitly authorizes a beta milestone (suggested `0.9.0-beta.1`; assign next unused `versionCode` at release, never pre-assign final codes). `1.0.0` stable requires the separate Stable gate, including a full beta cycle, a production-signed release APK (alpha artifacts are debug APKs) and honest known-limitation release notes. A version number or passing unit-test count alone does not justify leaving `-alpha`.
