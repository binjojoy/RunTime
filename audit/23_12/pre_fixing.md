# RunTime — Pre-UI Functionality Follow-up Prompts

**Target repository:** https://github.com/binjojoy/RunTime  
**Source baseline:** `main` at `2634690dfc39284ab587352586378cb93c1a2314` (`0.3.0-alpha`, version code 8, Room schema 6).  
**Purpose:** Correct functional gaps found after Fix #11 before opening the UI phase. These prompts preserve the current Java/XML architecture and UI styling. They do not authorise performance optimisation or a visual redesign.

# PROMPT 0 — Reconcile project instructions before any application-code fix

**Priority: Mandatory pre-step. Do not edit application source code in this prompt.**

Repository: `https://github.com/binjojoy/RunTime`

Before making any app-code change, inspect the current `main` HEAD and update the project instruction files so the next Fix #12–#17 prompts are governed by one consistent set of rules.

## 0.1 Establish the current repository state

1. Check `git status`, `git branch --show-current`, `git log --oneline -5`, current `app/build.gradle.kts`, and the latest GitHub release/tag. Do not change branches, merge, rebase, reset, force-push, commit, tag or publish.
2. The current verified baseline for this prompt is `main` / commit `2634690dfc39284ab587352586378cb93c1a2314`, version `0.3.0-alpha` / code 8, Room schema 6. Re-read the actual checkout before relying on these values.
3. `feat/fix-2-edit` has already been merged into `main`; remove stale instructions that tell future agents to use it as the default working branch. Do not force the checkout onto `main` if the developer intentionally opened a different branch; report and stay on the checked-out branch.
4. Keep the existing filename `genral_fix_instructions.md` (including its current spelling). Do not rename files unless the developer explicitly asks.

## 0.2 Files that must be reconciled

Inspect and update only where required:

- `AGENTS.md`
- `versioning_instructions.md`
- `genral_fix_instructions.md`
- `.agents/rules/fix-workflow.md`
- `.agents/rules/agents_concise.md`
- `.agents/rules/java-xml-guard.md` (only if its technical baseline is stale)
- `.opencode/skills/runtime-version-management/SKILL.md`
- `.opencode/skills/runtime-verification-workflow/SKILL.md`
- `.agents/skills/runtime-verify-deploy/SKILL.md` and other version/workflow skill files if they contain the same stale branch, version or actor rules
- root `not_fixed.md` as a status register only; do not silently mark unverified behaviour fixed

Search all instruction files for stale `feat/fix-2-edit`, the old `0.4.0-alpha = versionCode 9` mapping, instructions telling the agent to run Gradle, and contradictory commit/tag/release rules.

## 0.3 Canonical workflow rules to apply consistently

1. **Agent responsibilities:** The agent inspects the repository, implements only the assigned code scope, updates tests and `not_fixed.md`, and reports. The agent does not run Gradle, install APKs, claim phone tests, commit, push, create tags, create GitHub releases, or upload APKs.
2. **Developer responsibilities:** The developer runs `.\gradlew.bat assembleDebug`, `.\gradlew.bat testDebugUnitTest`, and required `.\gradlew.bat connectedDebugAndroidTest` / manual phone checks, reports failures, reviews the changes, and explicitly approves commits/releases.
3. **No auto-publishing:** Versioning rules may require a milestone release after verification, but only the developer performs that release after explicit approval. This resolves the current conflict between `AGENTS.md`, `versioning_instructions.md`, and `.opencode/skills/runtime-version-management/SKILL.md`.
4. **Branch rules:** Start by inspecting the checked-out branch and HEAD. `main` is the default post-Fix #11 baseline. Do not instruct agents to switch to the obsolete `feat/fix-2-edit` branch. Do not rewrite Git history.
5. **Build/device evidence:** Never claim a build, test, APK install, live OSM response, real GPS journey, SAF export open, or MIUI settings test unless the developer or agent actually performed that test and has evidence. The developer owns local Gradle/phone verification.
6. **Scope:** The current work is functional correctness and data integrity only. Do not change layouts, typography, colours, spacing, navigation appearance, animations, component shapes or visual hierarchy. Functional wiring and minimal text/state corrections are allowed only when required by the assigned fix. UI redesign stays deferred until `0.4.0-alpha`.
7. **Alpha constraints:** Pure Java 17, XML Views, ViewBinding, Room 2.8.5 `annotationProcessor`, current SDK settings, local-first persistence, no Kotlin/Compose/WebView/cloud/auth/analytics/third-party telemetry. Preserve non-destructive Room migrations, current route-seed opt-in behaviour, synthetic-trip exclusion and all original route/user data.
8. **No optimisation project:** Do not add broad performance tuning, battery profiling campaigns, speculative caching, large refactors or telemetry retention policies as part of these follow-ups. Only fix correctness problems required by the prompt.
9. **Issue register:** `not_fixed.md` is a checkpoint, not an implementation backlog. After each numbered fix, update it with what was verified and what remains open. Do not remove known issues simply because code was added.
10. **No automatic work:** The agent must stop after completing the assigned fix and reporting. It must not move to the next fix or commit without the developer's instruction/approval.

## 0.4 Updated version roadmap

Use this roadmap after checking the last actually distributed APK and current `app/build.gradle.kts`. The latest release currently identified is `v0.3.0-alpha`, version code 8. The following mapping assumes one release APK per milestone and no additional APK distributed inside a milestone:

| Version | Fixes | Version code | Scope |
|---|---|---:|---|
| `0.3.0-alpha` | Fix #11 | 8 | Completed integration baseline; preserve. |
| `0.3.1-alpha` | Fix #12 | 9 | Developer GPS simulation correctness. |
| `0.3.2-alpha` | Fix #13 | 10 | Live remaining-route ETA and per-stop propagation. |
| `0.3.3-alpha` | Fix #14 | 11 | Partial journey / intermediate alighting. |
| `0.3.4-alpha` | Fix #15 | 12 | Process-death recovery and unfinished-session reconciliation. |
| `0.3.5-alpha` | Fix #16 | 13 | Route/history stop data isolation and active-edit guards. |
| `0.3.6-alpha` | Fix #17 | 14 | Permission/OEM settings handoff correctness. |
| `0.4.0-alpha` | UI phase | 15 | UI/UX redesign only after all functionality fixes above are verified. |

If the developer distributes an additional APK, allocate the next unused integer and shift every later code upward. Never reuse/decrease a `versionCode`. Do not bump for every commit or prompt; bump only after the full milestone is implemented and verified. Do not publish a release without explicit developer approval.

## 0.5 Required document cleanup

- Remove duplicated/conflicting statements inside `AGENTS.md` that say both “the agent never runs Gradle” and “the agent runs build/test commands”. Keep one canonical rule: the developer runs local Gradle/device checks.
- Remove any instruction that tells the agent to build/publish a release APK itself. The milestone checklist can still require a developer-approved release.
- Update the version mapping in `AGENTS.md`, `.agents/rules/agents_concise.md` and the version-management skill to match the roadmap above.
- Update `genral_fix_instructions.md` Rule 1 to describe the current checked-out-branch policy, not the stale Fix #2 branch.
- Ensure `.opencode/skills/runtime-verification-workflow/SKILL.md` does not tell the agent to run tests after also saying the developer runs them.
- Preserve current domain rules, six service classes and their factors, Room schema/migration history, `saved_routes.json` opt-in behaviour, and no-UI scope.
- Add a short “Pre-UI functionality follow-up” note describing Fix #12–#17 and the fact that the UI phase remains deferred.

## 0.6 Output

Return a concise diff summary and the complete changed instruction files. Do not edit `app/src/**`, `app/build.gradle.kts`, Room schemas or runtime assets in this prompt. Do not commit/push. Stop and wait for developer review before Fix #12.

## Final sequencing rule for Fix #12–#17

- Complete Prompt 0 first and have the developer review the instruction-file diff.
- Implement Fixes #12–#17 sequentially; do not combine unrelated scopes or start the next fix without developer instruction.
- Keep the current release's UI styling. No broad performance optimisation, visual redesign, cloud service, real-time traffic feed, or speculative bus identity detection is included.
- Preserve the existing ETA service-class model and the original baseline values.
- For each fix, the agent updates `not_fixed.md`, produces a concise non-technical summary, lists changed files/migrations/tests it actually authored, and provides the developer's manual verification checklist.
- The developer runs Gradle and device checks and explicitly approves commit/release operations. The agent does not run those commands or publish.
