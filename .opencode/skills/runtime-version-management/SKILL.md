---
name: runtime-version-management
description: "RunTime version roadmap, milestone-to-versionCode mapping, when to bump versionName/versionCode, baseline preservation, and Git tag/release rules. Use when bumping versions, closing milestones, or preparing releases."
---

# RunTime Version Management

1. Read and follow the root-level `versioning_instructions.md` before starting any fix, milestone, or new development session.
2. Follow its fix-to-version roadmap exactly. Do not skip, combine, or prematurely advance milestones.
3. Do not bump the version for every commit or individual prompt. Keep the active version while completing the fixes assigned to that milestone. Advance only when the entire milestone is implemented, tested, and ready to close.
4. Keep Gradle `versionName` and `versionCode` aligned with the roadmap and the last distributed APK. Milestone mapping:
   - `0.1.0-alpha` = `1`
   - `0.2.0-alpha` = `2`
   - `0.2.1-alpha` = `3`
   - `0.2.2-alpha` = `4`
   - `0.2.3-alpha` = `5`
   - `0.2.4-alpha` = `6`
   - `0.2.5-alpha` = `7`
   - `0.3.0-alpha` = `8`
   - `0.4.0-alpha` = `9`
   If an additional APK is distributed within a milestone, assign the next unused integer and shift later milestone codes upward as needed. Never decrease or reuse a `versionCode`.
5. Do not create or move Git tags, publish GitHub Releases, or upload APKs unless explicitly instructed. Never overwrite a release tag, rewrite Git history, or force-push.
6. Preserve `v0.1.0-alpha` as the initial baseline. Follow the roadmap's `0.2.x` functionality milestones, `0.3.0-alpha` integration milestone, and `0.4.0-alpha` UI phase in order.
