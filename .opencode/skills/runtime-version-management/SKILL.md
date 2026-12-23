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
   - `0.3.0-alpha` = `8` (current verified baseline; tag `v0.3.0-alpha`, Room schema 6)
   - `0.3.1-alpha` = `9` (Fix #12)
   - `0.3.2-alpha` = `10` (Fix #13)
   - `0.3.3-alpha` = `11` (Fix #14)
   - `0.3.4-alpha` = `12` (Fix #15)
   - `0.3.5-alpha` = `13` (Fix #16)
   - `0.3.6-alpha` = `14` (Fix #17)
   - `0.4.0-alpha` = `15` (UI phase)
   If an additional APK is distributed within a milestone, assign the next unused integer and shift later milestone codes upward as needed. Never decrease or reuse a `versionCode`.
5. **Actor rule:** The developer performs manual on-device app testing, runs `.\gradlew.bat` once, and gives the green flag. After the green flag, the agent runs Gradle builds/tests/installs, bumps versions at milestone completion, commits, pushes, creates Git tags, builds release APKs and publishes GitHub Releases. A developer message of "commit" means the complete delivery sequence (commit, push, release the applicable version/APK). Never overwrite or move a release tag, rewrite Git history, or force-push. Before starting a new fix, check `git status` and commit/push any prior uncommitted work first.
6. Preserve `v0.1.0-alpha` as the initial baseline. Follow the roadmap's `0.2.x` functionality milestones, `0.3.0-alpha` integration baseline, `0.3.1-alpha`–`0.3.6-alpha` pre-UI functionality follow-ups, and `0.4.0-alpha` UI phase in order. Keep the UI phase deferred until the pre-UI functionality fixes are completed and verified.
