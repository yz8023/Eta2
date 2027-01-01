# Eta2 regression ledger and behavior contract

This file is the source of truth for behavior that must not disappear during later
feature work. Read it before editing and update the current release checklist
before handoff. The repository-root `AGENTS.md` was removed at the user's
request; this ledger is the maintained behavior contract. Older release
evidence below may mention the former file as historical context.

## Why regressions repeated

The recent problems were not one hidden Android permission switch. They came from
several concrete gaps in change control and feature wiring:

1. **The product is layered.** A UI control can exist while its callback is not
   passed through every composable; a virtual-display preference can exist while
   one tool still calls `startActivity` directly. Reviewing only the screen or the
   tool prompt misses the broken link.
2. **The shared route had an unsafe same-app exception and some callers bypassed it.**
   When the target package already occupied the physical foreground, the planner
   still returned the main display to avoid moving its existing task; that left
   the agent able to operate on the visible app. Clock intents and foreground
   handoff had separate routes too. The fix now creates an isolated virtual task
   for that same-package case and fails closed whenever the background backend is
   unavailable.
3. **Regression checks followed individual patches, not user-visible flows.**
   The skill picker forwarding chain and statistics text-sized hit targets had no
   focused guard that made the missing behavior obvious.
4. **External history used a parallel viewer.** That created a second interaction
   model instead of converting a clicked record into the normal Eta conversation
   model. Linux import copied over the active rootfs without a reversible slot or
   showing the source size.
5. **The previous release cycle stopped at source changes and a slow local
   compile.** This task is tracked through the requested GitHub Actions release;
   a local source edit or an attempted build is not a published fix.

## Reference review: Melon Code 1.1.3

`docs/MELON_CODE_1_1_3_AGENT_MODES_REVIEW.md` records the user's supplied APK
reference and the verified `assets/codex_modes/` source manifest. Its useful
lessons are explicit read-only planning, full-goal continuation, progress checks,
and evidence-based completion. These are now repository workflow requirements;
they are distinct from Eta2's existing operation-authorization setting.

At v4.1.18 these modes were not implemented. Later Eta2 releases added
runtime-enforced read-only Plan mode and persistent per-conversation Goal mode.
Any future change must preserve the tool filter, saved state, migration, and
resume behavior; copied prompt text alone is not a Plan mode.

## Permanent user-visible invariants

- Normal app/URI/device work stays on the background virtual display by default.
  No fallback may silently put an app on the physical screen.
- User-requested foreground display is explicit. A floating overlay is not a
  background application display.
- `authorize_all` does not ask again for ordinary work inside the explicit task.
  Protected system-level file/partition changes and device-wide power/reset/wipe
  actions require an explicit user decision.
- The chat token statistics remain clickable with a generous hit area and toggle
  exact/K/M output.
- Skills remain selectable from chat at any time. Selection is out-of-band from
  the draft text and affects only the current run.
- Enabled Skills can also auto-trigger from a clear task/description match;
  the runtime asks the model to read only the best one or two matching bodies.
  Manual selection remains mandatory for each selected Skill and stays out of
  the draft. Disabled Skills are not eligible for either path.
- External conversation indexes stay metadata-only. A tapped record opens as a
  normal Eta conversation; import is deduplicated, available group `agentName`
  labels stay visible, and old tool calls are inert.
- Session history offers flat and organized layouts. Organized groups are
  collapsible and derive from titles/project/source metadata, not full transcripts.
- Workspace files have a direct Home top-bar shortcut. Show and copy the actual
  path and allow switching among current conversation, project, Eta shared,
  Root/CHROOT, and a verified imported-source workspace. Preserve source
  locations; do not move imported files. Preview no more than 128 KiB of text;
  open chosen files via a read-only FileProvider grant. Copy root-only files to
  cache only when needed, prune copies older than two days on a later open, and
  retain SAF export without requiring broad storage permission. Root operations
  use the init mount namespace for other-app data; report Root failures instead
  of presenting an unreadable directory as empty. Chat `@` completion indexes
  only filenames after `@`, stays bounded/cached, and attaches the selected file
  through the existing reference flow without reading its body.
- Linux environment imports display estimated size, preserve the current Eta
  rootfs, and switch/restore through same-filesystem directory moves.
- Plan mode is read-only at both request construction and runtime tool execution.
  Goal mode is per-conversation and persists through database migration/reload;
  neither mode changes operation authorization.
- Execute means one Agent using tools in sequence. Multi-Agent reuses the
  existing Subagent tool only when enabled and when independent subtasks help;
  that may add model calls and tokens. Task Board remains a single-Agent
  checklist. None of these modes grants or removes operation authorization.
- The four engineering optimization criteria are one integrated Optimize mode,
  not four menu items or four separate requests. It combines measured
  performance work, evidence-based code reduction, regression/property tests,
  and invariant checks. Selecting it adds one concise system directive without
  changing the draft or sending a message; it remains active until another mode
  is selected.
- REA and ARTEX keep their distinct actions but use the same runtime-card
  layout, status treatment, spacing, and button sizing.
- Do not copy the upstream `already_on_main` routing exception into Eta2:
  eligible app launches stay isolated on the background virtual display, and
  unavailable virtual display execution fails instead of taking over the
  physical foreground.
- Scroll success may be verified by a real scroll event, substantial anchor
  motion, or substantial visible semantic-content turnover. A tiny opposite
  event caused by header/bounce jitter cannot override large correctly-directed
  anchor movement; ambiguous outcomes remain unverified rather than blindly
  retried.
- Official model-catalog upgrades are additive by revision: offer only newly
  added preset IDs to an existing install, preserve older presets and never
  overwrite the user's provider/model settings.
- Batch export keeps each selected conversation separate in a ZIP. The save
  location is user-selected through SAF, and repeated IDs/names do not overwrite.
- Knowledge graph construction is local and bounded. It reads `MEMORY.md`
  headings and explicit links only; it does not scan transcripts or call a model.
  A selected graph excerpt is marked outside the draft and consumed once on send.
- The chat conversation graph is separate from the `MEMORY.md` outline. It is
  per-conversation, generated from saved messages only after a Sync tap, stored
  in Room, and selectable once for the next send. The chat entry always opens
  the graph route while not editing; sync during an active run reports why it is
  paused instead of making the entry appear unresponsive.
- The chat knowledge star map is a per-conversation or long-term-memory view.
  Conversation snapshots are created locally only on Sync and stored in Room.
  The current map is rebuilt as topic islands: recurring topics form clusters,
  saved edges are the only relationships, and extracted/inferred provenance
  remains distinct. Keep category, source evidence and corrections visible.
  Never invent decorative links or make a model request to place nodes.
  Selected excerpts affect the next send once.
- One-click app slimming uses libxposed API `102.0.0`; the builder skill must not
  reintroduce API 82 examples. DexKit 2.3.1 is included by default with a
  verified-version fallback. Build, static artifact checks, and target-app
  runtime verification are reported separately; compile/install success alone
  never marks the requested hook behavior as passed.
- REA runtime archives stay out of the APK. The user-facing install/update action
  pulls a versioned GitHub Release, checks manifest/version/size/SHA-256, stages
  the new runtime and keeps the previous one until the new install is complete.
  Ordinary tool calls never check GitHub when an installed runtime is present.
- Before editing, inspect Git status. Keep user changes. Update the release
  checklist and changelog. A release is complete only after Actions and its
  published APK/ZIP assets are verified.
- The installed-app picker keeps a two-minute cache and manual refresh; opening
  it must not force another full package/label scan. Package change broadcasts
  refresh the catalog in the background. `QUERY_ALL_PACKAGES` remains declared,
  there is no arbitrary result cap, and any visibility limitation is shown.
  Rows remain compact; do not put a full-screen `TopLayer` in each lazy row.
  Long-press actions use one shared overlay, not one overlay per app.
- Diagnostic logs and Logcat results pass through `SensitiveTextRedactor`.
  Ordinary provider request content remains unchanged unless a separately
  designed privacy setting explicitly enables request transformation. Redacted
  characters do not count as clipped Logcat text.
- Debian Android build tools use pinned official ARM64 artifacts and keep the
  old runtime until the launcher and full SDK profile verify. JDK 25 is scoped
  to Android CLI commands; never add global Gradle settings or assume it is
  suitable for a project's Wrapper/AGP.
- Returning to history immediately after reaching the latest messages cancels a
  short pending page-release window; the subsequent read must preserve the
  previous page set and continue loading from its original start index.

## v4.1.35 memory, Linux, and background-work invariants

- Auto compaction uses provider input usage when available, otherwise a local
  message/tool estimate when the model context window is known. It triggers near
  75% and clears the estimate after a successful compaction. If the context
  window is unknown, the configured turn-count fallback remains active; never
  tell users that automatic compaction is disabled just because the window is
  unknown.
- Enabled memory injects a bounded snapshot and exposes `memory_get` /
  `memory_write` through the Runtime. The local fallback may save only a clear,
  durable user request after a successful main chat; it is idempotent, revision
  checked, and must reject credentials and sensitive personal data.
- Root CHROOT Linux environments may use an external rootfs directly through a
  symlink with a matching sidecar. Direct use makes package changes in the source
  environment. Preserve Eta's own rootfs in a reversible slot; never copy the
  external rootfs in direct mode. PRoot sources still use import/copy. Restore
  and import paths must detect a live symlink even if SharedPreferences was not
  persisted before process death.
- Screen-off keep-alive holds CPU and Wi-Fi only while an active run exists and
  the setting is enabled. Release both locks when the run ends or the service is
  destroyed. This raises battery use and cannot prevent vendor force-stop or
  network loss.
- App selection rows stay compact and the installed-app picker retains the full
  discoverable list; do not add a hard result cap.
- The importable Eta engineering role card uses actual Runtime Skills names and
  fetches Skill bodies on demand. Do not embed every installed Skill in the card
  or system prompt.

### v4.1.35 release checklist

- [ ] Actions Lint and full unit tests pass.
- [ ] Actions builds and verifies Debug/Release APKs and release ZIP.
- [ ] The published Release contains the matching APK and ZIP; verify asset
  checksums before handoff.

## v4.1.34 workspace, app picker, and optimization preset invariants

- FileProvider may share a file only when its canonical path is under a declared
  provider root. An app-readable file outside those roots must be staged in
  `cache/workspace_open` before opening another app; never assume “readable”
  means “shareable”.
- SAF export must copy exactly the size reported by the backend and verify the
  source revision after copying. A short read, oversized chunk, or changed source
  fails the operation and removes the incomplete destination instead of showing
  success.
- App discovery merges installed packages with visible `MAIN`/`LAUNCHER`
  activities by package name when package visibility is limited. The picker has no
  arbitrary result cap, adapts the scroll viewport to the screen, and hides system
  packages only when the user selects that filter.
- Engineering optimization presets only insert text into the current draft. They
  never auto-send, start an unbounded model loop, promise a speed multiplier
  without measurements, or remove code solely to meet a percentage.
- DSH Go, DSDiveX, skyphone, and `365b.py` findings are recorded in
  `docs/REFERENCE_PROJECTS_REVIEW_2026-12-31.md`. Eta's virtual-display path is
  distinct from a live Skydive WebRTC transport; do not claim the latter exists
  until the transport and real-device flow are implemented and verified.
- Existing retry/recovery behavior is bounded: eligible model transport failures
  retry at most eight times with delay capped at 30 seconds; still-active runtime
  runs can be reattached after the UI returns. Interrupted tool calls are never
  replayed automatically because their external side effects may already have
  occurred.

### v4.1.34 release checklist

- [x] GitHub Actions `lintDebug` and full `testDebugUnitTest` pass.
- [x] GitHub Actions builds and signs Debug/Release APKs, validates the Release
  APK, and publishes both APK and release ZIP for `v4.1.34-eta2`.
- [x] Verify the published release assets and their SHA-256 values before handoff.

### v4.1.34 formal Release evidence

- GitHub Actions run [#53024044064](https://github.com/yz8023/Eta2/actions/runs/53024044064)
  passed all jobs: lint/tests, Debug/Release build, APK signature and package
  checks, and Release creation.
- Tag `v4.1.34-eta2` points to source commit
  `d99b038572eda6db827a0e6e2a41bbfec55dcbcd`; `versionCode=2026123101` and
  `versionName=4.1.34-eta2`.
- Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.34-eta2
- Assets: `Eta2-v4.1.34-eta2.apk` (13,165,200 bytes) and
  `Eta2-v4.1.34-eta2-release.zip` (12,482,961 bytes).
- APK SHA-256:
  `3b66424b0595dfc424df894e4b62d908ada5cda675bfa860ca14f89b12afd50d`.
- ZIP SHA-256:
  `a7a987fa50aeedaf513d1a8f31b9f6b1e5256c50c866c852d379c92084511e70`.
- Local verification confirmed ZIP integrity, embedded APK checksum equality
  with both `SHA256SUMS.txt` and the downloaded APK, and V2 signing certificate
  verification.

## v4.1.33 client request compatibility

- Reviewed the supplied Agora2Responses APK as a ZIP/APK without launching it;
  its DEX contains the client group names, Claude Code 2.1.355 and SDK header
  names. Cross-checked its strings with MT threads 178893, 178794 and 178453.
- Root cause: v4.1.32 had mostly static API-key request-header presets, used
  stale profile versions, and had no Claude Code profile on the Anthropic
  Messages path. Codex Responses requests lacked the referenced session/turn
  metadata and client-specific body fields.
- Added Claude Code · Messages with versioned Anthropic/Stainless headers,
  session ID, `metadata.user_id`, system identity declaration and `beta=true`
  route. Added a persisted random installation ID used by explicit profiles.
- Updated Codex and other profiles to the values found in the supplied APK or
  thread 178893; added Codex session/thread/window/turn headers, Responses
  `client_metadata`, instructions prefix and Codex-only parameter cleanup.
- Improved client-gate errors so `client_not_allowed` points to the profile
  picker and `chat_completions_disabled` points to Responses protocol settings.
- Local targeted test invocation did not reach tests: its 4 GiB Gradle/Kotlin
  daemons exceeded this workspace's memory and Gradle reported that the daemon
  disappeared. A single-process retry was stopped before tests when the local
  memory ceiling was approached. Run the authoritative test/build on GitHub
  Actions before release. No live request was sent to a provider; server-specific
  acceptance remains unverified.

### v4.1.33 formal Release evidence

- Tag `v4.1.33-eta2` resolves to commit
  `dcd62faa00fe40715becbc26ff2286de69e97254`; `versionCode=2026123002` and
  `versionName=4.1.33-eta2`.
- GitHub Actions run
  [52659557059](https://github.com/yz8023/Eta2/actions/runs/52659557059)
  completed successfully: Lint, the full unit-test task, Debug/Release APK
  builds, APK verification, version/tag checks, and formal Release publication.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.33-eta2
- Assets: `Eta2-v4.1.33-eta2.apk` (13,158,716 bytes) and
  `Eta2-v4.1.33-eta2-release.zip` (12,480,149 bytes).
- APK SHA-256:
  `0779b90f66169e9b2bc9725ad12052522befbb2ffa5ee4d5b8c0a6c46727e5d4`
- ZIP SHA-256:
  `6cb053a09d8f5ca4c11f90e40c87b9f75ccfedb87ce802aec8ee50ba524d8fcd`
- Local download hashes match GitHub's asset digests. ZIP integrity passed and
  the embedded APK hash matches the standalone APK. The local test attempt had
  hit the workspace memory limit; the successful Actions run is authoritative.

## v4.1.32 client remediation checklist

- [x] Preserve the two authorization modes in the plus-menu Chat options and
  keep selection state connected to the active run.
- [x] Stop forcing an app-package scan on every picker open, retain manual
  refresh, and fall back from `sourceDir` to `publicSourceDir`.
- [x] Match the execution-mode action button to the plus/microphone touch style
  and remove the stale popup background reference.
- [x] Add centralized diagnostic/logcat redaction and fix clipped-line counts
  so redacted text is not presented as truncated.
- [x] Keep provider client/API gate errors separate from content-filter and
  local tool errors; make the explanation neutral.
- [x] Preserve a confirmed Root grant when a later probe command fails after
  the executor verified UID 0.
- [x] Add Debian ARM64 Android CLI/SDK installation and official ARM64 AAPT2,
  including staged activation, old-runtime backup, and readiness verification.
- [x] Debounce old-message release so a quick scroll-back cancels it before the
  visible message window is replaced.
- [x] Compare Mangi-11/Eta v4.0.4 and the supplied Melon/AiCode references;
  document adopted items, existing matches, and deferred candidates.
- [x] Preflight GitHub Actions Lint/unit tests, signed APK build, APK check, and
  release ZIP packaging passed on the untagged `eta2` branch.
- [x] Formal tag-triggered Action, tag/version check, and published APK/ZIP
  verification passed.

### v4.1.32 preflight evidence

- Action run [52640078233](https://github.com/yz8023/Eta2/actions/runs/52640078233)
  passed `:app:lintDebug`, `:app:testDebugUnitTest`, Debug/Release assembly,
  APK verification, and release ZIP packaging on commit
  `4f984b85ed155b1718c8546a66234b4acd1d63df`. It was a branch preflight, so no
  GitHub Release was created by that run. The final release date crossed UTC
  midnight; the release commit uses the next daily version-code sequence,
  `2026123001`, and receives a fresh tag-triggered Action.
- The earlier preflight attempts found and corrected invalid English Android
  string escaping, a missing Compose `Box` import, one stale Apktool wrapper
  assertion, and a quick-scroll history release race. The final tag-triggered
  Action below passed all checks and published the release.

### v4.1.32 formal Release evidence

- Tag `v4.1.32-eta2` resolves to commit
  `91cfa766aae3ac832e0be3b775d8c28894d0c1e2`; `versionCode=2026123001` and
  `versionName=4.1.32-eta2`.
- GitHub Actions run
  [52644531263](https://github.com/yz8023/Eta2/actions/runs/52644531263)
  passed Lint, the full unit-test task, Debug/Release assembly, APK signature
  verification, version/tag validation, and Release publication.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.32-eta2
- Assets: `Eta2-v4.1.32-eta2.apk` (13,156,168 bytes) and
  `Eta2-v4.1.32-eta2-release.zip` (12,476,402 bytes).
- APK SHA-256:
  `771e9cc988d50003287317f350988596d49a7366c3945de7197c0cf4495bc0cb`
- ZIP SHA-256:
  `dd12f2873f167cdf2674acdcfc0c1f1d2d5d09804779094ea9e8ef15a0eaa2ca`
- `apksigner verify` passed; certificate SHA-256 matches the existing Eta2
  release certificate (`70e649e1cc172046822e5f0317562cc058bbe78ef42a60d59e8636c8be3f5094`).
  ZIP integrity passed and its embedded APK checksum matches the standalone APK.

## v4.1.18-eta2 remediation checklist

- [x] Block unrequested foreground app launches and route ordinary app intents to
  a separate virtual-display task.
- [x] Restore reliable chat statistic value taps and visible exact/K/M feedback.
- [x] Replace the separate external-history viewer path with deduplicated import
  into the regular Eta conversation screen.
- [x] Add flat/organized history modes with collapsible, title-based outlines.
- [x] Show Linux source rootfs size and provide reversible local/imported
  environment switching without overlay-copying rootfs trees.
- [x] Keep the Skills picker visible, restore its complete state/callback chain,
  and offer a route to Skills management when none are enabled.
- [x] Add or update regression coverage and update release notes.
- [x] Review the supplied Melon Code 1.1.3 Codex-mode assets, verify their
  manifest against the APK, and record transferable workflow rules and current
  Eta2 mode boundaries.
- [x] GitHub Actions verification/build/release succeeds; verify published tag,
  signed APK, release ZIP, and checksums before handoff.

## v4.1.19 collaboration, graph memory, and batch export checklist

- [x] Plan mode is available in chat and uses an allowlist enforced before
  provider requests and again at runtime tool execution.
- [x] Goal mode stores objective, checkpoint, and status per conversation;
  migration, reload, and continuation are covered.
- [x] Multi-select export creates a SAF-selected ZIP with one safe, unique
  Markdown entry for each selected local conversation.
- [x] Knowledge graph view and chat selector use local MEMORY.md headings and
  explicit `[[Topic]]` links with source-line provenance.
- [x] Selected graph memory stays out of the draft and persistent transcript,
  is passed only to the next send, then clears; normal memory settings remain
  independent.
- [x] New behavior tests and relevant existing regression tests pass.
- [x] Reference review records adopted engineering practices and the actual
  feature boundaries found in the cited projects.
- [x] GitHub Actions lint, unit tests, signed release APK/ZIP build and publish
  succeed; verify the release tag, version, signature, assets, and ZIP checksum.

## v4.1.19 release evidence

- Release tag `v4.1.19-eta2` points to commit
  `4c75bccd2fadce708189f94c155901e71766da99`.
- GitHub Actions run: [52120673965](https://github.com/yz8023/Eta2/actions/runs/52120673965);
  lint/unit tests, signed APK/ZIP build, APK verification, and formal publish all succeeded.
- Published Release: https://github.com/yz8023/Eta2/releases/tag/v4.1.19-eta2
- Assets: `Eta2-v4.1.19-eta2.apk` (32,962,740 bytes) and
  `Eta2-v4.1.19-eta2-release.zip` (32,306,600 bytes).
- APK SHA-256:
  `cc602f59d9162702af5d7b1769c92971d6b5e3a4eaebfc161bbe495fc4404384`.
- ZIP SHA-256:
  `63b2219ea084931391fc737d7848438ee315882a2810244bb747c65ac67c6da1`.
- `apksigner verify` passed; the certificate SHA-256 matches the existing Eta2
  release certificate (`70e649e1cc172046822e5f0317562cc058bbe78ef42a60d59e8636c8be3f5094`).
  The ZIP integrity check passed, and its embedded APK hash matches both the
  standalone APK and `SHA256SUMS.txt`.

## v4.1.20 app-module builder checklist

- [x] Review the uploaded Hellobike module conversations and retain the exact
  user requirements: preserve core navigation/profile/account/orders; trim
  advertisement, recommendation, and launch-promotion UI.
- [x] Tools page offers an installed-app selector and one-click task start in a
  new conversation, with the selected app APK attached through Eta's existing
  file-reference path.
- [x] The task prompt is bounded, package-validated, requests libxposed API
  102.0.0, and refuses to report unverified runtime behavior as a pass.
- [x] Built-in `xposed-module-builder` instructions use modern API 102 metadata
  and callbacks, default to no DexKit, and require unit/build/static/runtime
  evidence as distinct test stages.
- [x] Route, prompt, localization, and UI wiring regression checks pass; update
  the changelog and preserve the attached conversation review.
- [x] Verify the GitHub Actions job, version/tag, signed APK, ZIP,
  and published assets before handoff.

## v4.1.20-eta2 release evidence

- Release tag `v4.1.20-eta2` points to commit
  `46dcf8597418f54201008b999b2bf3d40771af0e`.
- GitHub Actions run: [52137840150](https://github.com/yz8023/Eta2/actions/runs/52137840150);
  lint and full unit tests passed, Debug/Release APK builds passed, and release
  publication completed.
- Published Release: https://github.com/yz8023/Eta2/releases/tag/v4.1.20-eta2
- Assets: `Eta2-v4.1.20-eta2.apk` (32,972,560 bytes) and
  `Eta2-v4.1.20-eta2-release.zip` (32,313,633 bytes).
- APK SHA-256:
  `794a00ccd664e2597686f3eb644a7e03734b7a4bb551127c1fbcbae4edae8b47`.
- ZIP SHA-256:
  `28b4fb67ecabbfa83fa03825c9e2efb6d26bd03698a8faabd2760a05a3a60925`.
- `apksigner verify` passed; the certificate SHA-256 matches the previous Eta2
  release certificate (`70e649e1cc172046822e5f0317562cc058bbe78ef42a60d59e8636c8be3f5094`).
  The ZIP integrity check passed, and its embedded APK hash matches the
  standalone APK and `SHA256SUMS.txt`. The manifest reports version code
  `2026122703` and version name `4.1.20-eta2`.
- This release tests the one-click workflow, prompt contract, and Eta2 build.
  Actual target-app Hook behavior is intentionally only marked verified when
  the selected package's LSPosed scope is active and the UI is exercised.

## v4.1.21 conversation cloud graph and DexKit checklist

- [x] Review the Pinduoduo module conversation and identify the absent DexKit
  adaptation, manual offline build churn, and unverified LSPosed scope.
- [x] The chat cloud button opens the current conversation graph page, has a
  reliable touch target, and remains usable during streaming; sync is paused
  and selection is paused with an explanation while a run is active.
- [x] An explicit sync locally reads saved messages once, builds bounded
  memory/request/conclusion/experience nodes, and stores the snapshot per
  conversation in Room through a safe migration.
- [x] Graph UI provides the screenshot's star map style, node details, category
  legend, zoom/pan/reset, retry and empty states. Selecting nodes stays out of
  draft text and injects the chosen excerpt only into the next send.
- [x] Add regression coverage for graph categorization/limits/codec, database
  migration, route serialization and chat chip click behavior.
- [x] Xposed module task and skill default to DexKit 2.3.1 with an exact
  verified-version fallback, unique-match/signature checks, packaged ABI checks,
  API 102 enforcement and explicit runtime-test status.
- [x] GitHub Actions lint/tests/build/release succeed; verify the new APK, ZIP,
  tag, signature, checksums and published Release.

### Pinduoduo module conversation findings

- The request targets the installed Pinduoduo 8.34.0 package and asks to keep
  Home, Messages, and Mine while hiding promotional tabs.
- The delivered module hooks two fixed obfuscated method names and a fixed
  resource ID. It has no DexKit dependency, matcher, DEX-aware cache, or
  DexKit-specific tests, so it is tied to the inspected APK version.
- The conversation first stopped because its Linux workspace lacked Gradle,
  then assembled a local wrapper and copied an API AAR to work around the
  environment. The resulting release variant used a debug key. Four rule tests
  and package checks passed, but LSPosed enablement/scope and visible app
  behavior remained unverified; the handoff still described the module as
  completed/installed. Those are separate build, install, and runtime claims.
- v4.1.21 changes the reusable builder instructions to require DexKit 2.3.1 by
  default and places the minimum matching, signature, cache, safe-fallback, ABI,
  and proof-of-runtime requirements directly in the one-click task prompt.
  This improves future module tasks; it does not retrofit or runtime-verify the
  Pinduoduo artifact from that conversation.
- The first v4.1.21 Actions run built both APK variants but skipped publishing
  after one prompt-contract test failed: the prompt's runtime-success sentence
  was weaker than the test's required evidence wording. The prompt is now
  aligned to the test and explicitly states the stronger criterion.
- A local focused Gradle test attempt was killed by the container's OOM killer
  (the project requests a 4 GB Gradle heap while this workspace container has
  under 4 GB total memory). No Gradle memory settings were changed. The GitHub
  Actions runner then passed the complete lint and unit-test task.

## v4.1.21-eta2 release evidence

- Release tag `v4.1.21-eta2` points to commit
  `b4eb529e69b31a06ddf1c486869ed3a0b38573c7`.
- GitHub Actions run [52165431991](https://github.com/yz8023/Eta2/actions/runs/52165431991):
  full lint/unit tests, Debug/Release builds, APK verification, ZIP packaging,
  and formal publish all succeeded.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.21-eta2
- Assets: `Eta2-v4.1.21-eta2.apk` (32,993,740 bytes) and
  `Eta2-v4.1.21-eta2-release.zip` (32,333,290 bytes).
- APK SHA-256:
  `2d87c465bccf17935ec4bc6d68e9d4407fc87649e57bd9b7b29219e31fad4f20`.
- ZIP SHA-256:
  `8a9de83df5f3df44043619e56711be3f3660bb7f527f68443eee65c7be7e8ef3`.
- The manifest reports version code `2026122704` and version name
  `4.1.21-eta2`. `apksigner verify` passed; the certificate SHA-256 matches
  the existing Eta2 release certificate
  (`70e649e1cc172046822e5f0317562cc058bbe78ef42a60d59e8636c8be3f5094`).
  ZIP integrity passed, and its embedded APK hash matches the published APK
  and `SHA256SUMS.txt`.
- This release verifies Eta2 and the reusable generator behavior. The
  Pinduoduo module from the supplied conversation was not regenerated or
  exercised under LSPosed in this workspace; its target-app runtime remains
  unverified.

## v4.1.22 chat statistics, action rail, and relationship graph checklist

### Findings

- The stats popup had grown to a fixed 328 dp maximum width and could contain
  context, token/cache, compaction, subagent, performance, and compaction-action
  rows without its own scroll viewport. On short or split windows, content could
  extend beyond what the user could see.
- Authorization, execution mode, reasoning, graph, and Skills were all children
  of one non-scrolling `Row` beside attachment, stats, speech, and send. The
  layout had no way to wrap those controls, and most labeled chips were only
  30 dp high.
- The conversation graph builder previously linked each adjacent message in
  time order. The screen ignored those stored edges, drew every node to a
  decorative center point, and added star/orbit decoration; the picture did not
  show topic relationships. The Graphify review confirms the relevant pattern:
  named concepts, actual edges, source/inferred labels, search, and filtering.

- [x] Statistics popovers use responsive screen width, a bounded viewport and
  internal scrolling, with all detail rows and the compact-context action
  reachable.
- [x] Chat action controls wrap into a labeled mode/graph/Skills rail with
  minimum 44 dp touch targets; attachment, stats, dictation and send remain in
  a separate utility row.
- [x] The conversation graph uses local topic extraction and real topic/entity
  relationships. Explicit references/shared identifiers are tagged EXTRACTED;
  keyword-similarity edges are tagged INFERRED. Chronological adjacency is not
  used as a relationship.
- [x] Graph layout renders stored edges, separates category communities, avoids
  overlapping nodes deterministically, and supports topic search/category
  filters and relation details.
- [x] Graph codec v2 preserves v1 nodes but hides obsolete v1 sequential edges
  until the user explicitly syncs; no transcript read or model/API request is
  added on graph open.
- [x] Regression coverage includes responsive stats sizing, graph provenance,
  legacy codec behavior, deterministic layout, search/filter, click/select and
  source-context behavior.
- [x] GitHub Actions lint, tests, signed release build and formal publish pass;
  verify the version/tag, signature, APK/ZIP assets and hashes.

### Graphify reference review

- The Graphify README describes an interactive node/edge graph with clickable
  concepts, search/filter, grouped communities, and per-edge `EXTRACTED` versus
  `INFERRED` provenance. Eta2 adopts those presentation and traceability ideas.
- Eta2 keeps this graph local and bounded: it reads saved chat messages only
  after explicit Sync, derives topics and relationships deterministically, and
  makes no model or embedding request. The graph is conversation memory, not a
  codebase AST index.
- The first v4.1.22 Actions run failed compilation after the input controls were
  split into a wrapping rail: one parent container was left unclosed, making
  later composables local declarations. The graph screen also missed two
  imports, and the sealed-message mapping needed an `else` case. These compile
  errors are corrected before the replacement run.
- The replacement run compiled and built both APK variants, then found one
  brittle graph test that expected a specific short keyword in a length-capped
  evidence list. The edge itself was inferred from shared topic text; the test
  now identifies the edge by message pair and checks the included topic phrase,
  while evidence ordering prefers longer, more informative shared phrases.

## v4.1.22-eta2 release evidence

- Release tag `v4.1.22-eta2` points to commit
  `5a148e5515badd4dda7059e24c0474dc82160b8b`.
- GitHub Actions run [52174167214](https://github.com/yz8023/Eta2/actions/runs/52174167214):
  lint/unit tests, Debug/Release builds, APK verification, ZIP packaging, and
  formal publication all succeeded.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.22-eta2
- Assets: `Eta2-v4.1.22-eta2.apk` (33,011,988 bytes) and
  `Eta2-v4.1.22-eta2-release.zip` (32,351,496 bytes).
- APK SHA-256:
  `5e501cc91c090c36b6281f4f9cbd90a7164b6c35bcac756e5c792fa87b963a45`.
- ZIP SHA-256:
  `58853d22cfcd3c60742a53a616493061726df009303a884db84843b190e186fe`.
- Downloaded assets were checked: ZIP integrity passed; its embedded APK hash
  matches the standalone APK and `SHA256SUMS.txt`. The Actions APK-signature
  verification step passed.

## v4.1.18 release evidence

- Release tag: `v4.1.18-eta2` at commit `3b1f970bdb5dd61751d444010e7c044408c4bdf8`.
- GitHub Actions run: [52092121981](https://github.com/yz8023/Eta2/actions/runs/52092121981).
- Published Release: https://github.com/yz8023/Eta2/releases/tag/v4.1.18-eta2
- Assets: `Eta2-v4.1.18-eta2.apk` and `Eta2-v4.1.18-eta2-release.zip`.
- APK SHA-256: `11bc1731ce8684a60b9334e8cf41ff11f788c10b56651c34044cdbc5fc731a4d`.
- The published ZIP contains the same APK plus `README_ETA2.md`,
  `CHANGELOG_ETA2.md`, and `SHA256SUMS.txt`; the listed checksum matches the
  separately published APK.

## v4.1.23 Workspace and upstream skill-isolation checklist

### Findings and implementation

- [x] Workspace already had a private file list, import, and SAF export, but no
  direct Home top-bar link, actual path display/copy, preview, or external-open
  action. Private app storage explains why regular phone file managers do not
  show these files.
- [x] Home top bar exposes Workspace directly. The manager explains and displays
  the selected private path, supports copying it, and opens one selected file
  in a themed preview with a 128 KiB text-read limit.
- [x] Other apps receive a read-only `FileProvider` URI and a guessed MIME type.
  Eta uses the original file when its UID can read it; otherwise a privileged
  backend copies the file in bounded chunks to cache and verifies the source
  revision before sharing. SAF import/export remains available.
- [x] Upstream `269500b0` skill corruption handling is selectively integrated:
  strict UTF-8/control-character parsing, 512 KiB limit, runtime isolation,
  management deletion/replacement, disabled switch state, and built-in repair.
- [x] Upstream review records the head, shared base, commit counts, synchronized
  patch, deferred changes, and resource/regression tradeoffs. `UPSTREAM_BASE`
  remains the last full-sync point because this was a selective port.
- [x] Workspace and corrupted-Skill recovery regression coverage is included.
- [x] GitHub Actions lint, unit tests, signed Release build and formal publish
  pass; verify tag/version, signature, APK/ZIP assets and hashes.

### v4.1.23 preflight run

- The first branch preflight, Actions run
  [52177498191](https://github.com/yz8023/Eta2/actions/runs/52177498191),
  compiled and signed both APK variants successfully. Its test job ran 2,515
  tests and failed during test-class initialization: two new Workspace test
  methods returned the Boolean from `File.delete()` instead of `Unit`.
- Both test methods now clean up with `try/finally`, so the JUnit methods return
  `Unit`. No production code failure was reported by this run. A fresh full
  preflight is required before publishing.

### v4.1.23 passing preflight

- GitHub Actions run
  [52179212449](https://github.com/yz8023/Eta2/actions/runs/52179212449)
  passed lint/unit tests, Debug/Release builds, APK signature verification and
  ZIP packaging on commit `1c6912a2df0ed843aa846a8eaf4df871eb735fb5`.

## v4.1.23-eta2 release evidence

- Release tag `v4.1.23-eta2` points to commit
  `1c6912a2df0ed843aa846a8eaf4df871eb735fb5`.
- GitHub Actions run
  [52180796999](https://github.com/yz8023/Eta2/actions/runs/52180796999):
  lint/unit tests, Debug/Release builds, APK signature verification, ZIP
  packaging and formal publication all succeeded.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.23-eta2
- The app version is `4.1.23-eta2`, version code `2026122706`. The workflow
  verified the generated APK version name matches the tag.
- Assets: `Eta2-v4.1.23-eta2.apk` (33,021,512 bytes) and
  `Eta2-v4.1.23-eta2-release.zip` (32,358,575 bytes).
- APK SHA-256:
  `b2f94761053e3a6ed1159457489155295f17cc9c9f77463ada80cafef6970d54`.
- ZIP SHA-256:
  `b720d9a330860552f854250469d43f202184df81364e12bb420d97c8188cbafc`.
- Downloaded Release assets were checked: ZIP integrity passed, and its
  embedded APK hash matches the standalone APK and `SHA256SUMS.txt`. The
  Actions `apksigner verify` step succeeded.

## v4.1.24 chat input rail and context statistics checklist

### Findings

- The input actions were split into two fixed `FlowRow`s. Each chip used a
  48dp minimum height, 12dp horizontal/7dp vertical padding, and 12.5sp labels,
  so even wide layouts could not place all controls in one adaptive rail.
- Context statistics had two popup implementations: a glass-transform popup
  whenever a scene backdrop was available and a native Compose popup only as a
  fallback. The visible control itself was just a 16dp ring. This made the
  reported tap depend on the glass overlay route and gave little indication of
  a tappable target; the source state did not prove that the popup was visible
  on-device.

### Remediation

- [x] Put authorization, execution, reasoning, conversation graph, and Skills
  controls in one wrapping rail, with consistent 44dp minimum touch targets,
  compact icon/label sizing, and unified chip borders.
- [x] Give the context statistic ring an explicit 44dp clickable button target
  and accessibility description; always show the themed native Compose popup,
  bounded by available height and vertically scrollable.
- [x] Preserve exact/K/M switching, context compaction, and all existing token,
  cache, session, and performance details.
- [x] Update the changelog and release checklist.
- [x] Confirm debug Kotlin compilation, signed Release APK/ZIP build, lint, and
  unit tests on GitHub Actions.
- [x] Verify the published version, tag, APK/ZIP assets, and checksums.

### v4.1.24 preflight evidence

- GitHub Actions run
  [52188008704](https://github.com/yz8023/Eta2/actions/runs/52188008704):
  the signed Debug/Release builds, APK verification, and ZIP packaging passed.
  Its first lint/test attempt was blocked by Maven Central HTTP 429 while
  downloading `org.robolectric:nativeruntime-dist-compat:1.0.20`; rerunning only
  the failed job passed lint and the full unit-test task.
- The chat chip outline was then made consistent across execution, authorization,
  reasoning, graph, and Skills controls; the formal tag run will build and verify
  this final source revision.
- The first formal tag run,
  [52189876664](https://github.com/yz8023/Eta2/actions/runs/52189876664),
  caught a duplicate local `borderColor` declaration in the execution-chip
  styling patch. Both release and verification builds stopped at Kotlin
  compilation, and formal publication was skipped. The duplicate declaration
  was removed before the corrected tag run.

The physical-device tap could not be exercised from this workspace. The
implementation removes the conditional glass-popup route and supplies an
explicit touch target; device interaction remains distinct from compile and
publication evidence.

The local `:app:compileDebugKotlin` attempt reached the Kotlin compile task but
continued for over eight minutes while compiler processes exhausted the
container's available memory. It was stopped without a pass/fail result; use
GitHub Actions' clean runner for the authoritative build and verification.

### v4.1.24-eta2 release evidence

- Release tag `v4.1.24-eta2` points to commit
  `853962e1741e6f767aaeb3e8f41e02dd81d539ef`.
- GitHub Actions run
  [52190259636](https://github.com/yz8023/Eta2/actions/runs/52190259636):
  lint/unit tests, signed Debug/Release APK builds, `apksigner verify`, tag/name
  validation, ZIP packaging, and formal publication passed.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.24-eta2
- App version `4.1.24-eta2`, version code `2026122707`.
- Assets: `Eta2-v4.1.24-eta2.apk` (33,021,300 bytes) and
  `Eta2-v4.1.24-eta2-release.zip` (32,358,359 bytes).
- APK SHA-256:
  `116325fba5a4c291beee6b97dd6b1837813025a5acea043f525c5ec93ef4752e`.
- ZIP SHA-256:
  `bb34cf9cb159a351c064d2747679e14a5e87b12381fca1d01801f61791038268`.
- Downloaded assets were checked: ZIP integrity passed, and its embedded APK
  hash matches the standalone APK and `SHA256SUMS.txt`; the Actions signature
  verification succeeded.

## v4.1.25 Skills localization, MCP options, and statistics checklist

### Findings

- Skills already retained arbitrary YAML frontmatter, but the index/UI exposed
  only the execution name. A separate `display-name` field can be read without
  changing Skill IDs, trigger descriptions, or runtime behavior.
- The MCP exposure options were three weighted Cards with independent default
  gray fills. Unequal summary wrapping also made their measured heights differ.
- Statistics showed conversations/messages/launches, token totals, a single
  combined trend bar, and rankings, but did not report API request counts or
  average tokens/request.
- DSH Design Studio v2.12.3 is a DSH-host plugin package: it declares DSH
  client UI slot injection and a `@deepseek-ai/dsh-tools` peer, and its server
  module injects into DSH's `webServer`. Eta is a native Android app and does
  not implement that host API. A download/install button inside Eta would not
  make the plugin runnable, so no misleading installer entry was added.

### Remediation

- [x] Add optimized, distinct built-in `repo-review` and `project-evolve`
  Skills with compact workflows and on-demand platform/reference templates.
- [x] Add Chinese `display-name` frontmatter and manifest fallbacks for all 50
  built-in Skills. Show that title in management, chat selection, marked
  Skills, search results, and description dialogs; keep stable IDs and runtime
  names unchanged.
- [x] Restyle MCP exposure options as equal-width, equal-minimum-height radio
  cards with a transparent unselected state and clear selected outline.
- [x] Add model-request counts to usage totals and time buckets; show average
  tokens/request, balance overview metrics into a 2×2 grid, and chart input and
  output as separate stacked segments with request-count readouts.
- [x] Review DSH Design Studio's package and host APIs; record why it cannot be
  installed as an Eta plugin.
- [x] Confirm lint/unit tests, signed Release build, tag validation, and formal
  publication through GitHub Actions.
- [x] Verify Release APK/ZIP signatures, hashes, and embedded APK match.

### v4.1.25 preflight evidence

- GitHub Actions run
  [52194555255](https://github.com/yz8023/Eta2/actions/runs/52194555255)
  passed lint/unit tests, Debug/Release builds, APK signature verification, and
  ZIP packaging on commit `92c8699554ff377c485686bc851a696af1c5f93d`.
- The run emitted a non-blocking Gradle cache reservation warning because the
  other parallel job was creating the same cache; both jobs and the workflow
  completed successfully.

### v4.1.25-eta2 release evidence

- Release tag `v4.1.25-eta2` points to commit
  `92c8699554ff377c485686bc851a696af1c5f93d`.
- GitHub Actions run
  [52196234149](https://github.com/yz8023/Eta2/actions/runs/52196234149):
  lint/unit tests, signed Debug/Release APK builds, `apksigner verify`, tag/name
  validation, ZIP packaging, and formal publication passed.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.25-eta2
- App version `4.1.25-eta2`, version code `2026122801`.
- Assets: `Eta2-v4.1.25-eta2.apk` (33,032,944 bytes) and
  `Eta2-v4.1.25-eta2-release.zip` (32,369,864 bytes).
- APK SHA-256:
  `6c4f4848e4729360360af11ff98a38a72cca5a6c16bfa23f76dc35005cbc9eb8`.
- ZIP SHA-256:
  `5e51a4f1d2fd46f61152c37457a3ad68bbe580ab013456b55ebe75fdd92e4981`.
- Downloaded assets were checked: ZIP integrity passed, the embedded APK hash
  matches the standalone APK and `SHA256SUMS.txt`, and Actions signature
  verification succeeded.

## v4.1.26-eta2: Workspace, Skills, Rust, REA and chat refinement

### Findings

- The Workspace screen always used Eta's shared private directory. Runtime
  conversations instead write to `conversations/<id>` under the active host
  workspace; CHROOT may use `/data/local/tmp/eta`. Root file listing also ran in
  Eta's app mount namespace, which can hide other applications' private data.
- External conversation import kept only a deduplication key and local Eta ID,
  not the source application or its original workspace. DSH records the exact cwd
  in its session header; Eta-derived sources use their conversation/project
  workspace layouts. Other history formats may not record a per-chat cwd.
- The four primary chat controls were in a separate row above the plus button.
  The context statistics popup could occupy most of the phone width and used
  wider row spacing than needed.
- The supplied Qingshui APK page identified `清水_1.4.1.apk`, but its download
  endpoint timed out. The linked GitHub repository documents a RikkaHub prompt
  adaptation package, not a graph UI implementation.
- Modern Web Guidance v1.0.5 uses targeted guide search/retrieval and requires
  Node 22+ for its CLI; its full guide corpus is too large to inject into every
  web task. SymHost v1.0.1 has a local SQLite FTS5/CJK Bigram recall engine, a
  multi-host console, three-pane workbench and token ledger. The search index
  is a high-value Eta candidate; multi-host control plane does not directly map
  to the single-device Android app.
- The four Rust skill sources overlap substantially. The useful compact blend
  is error/workspace routing, tested offline checks, progressive references,
  and UniFFI/JNI boundary validation; Eta adds one Android-focused skill rather
  than importing all 100+ source skills.
- REA's 20 MiB archive was inside `app/src/main/assets`, so it inflated every
  APK even when the user never enabled REA.
- The first local Kotlin compile found unescaped Shell variable names in the
  generated Root path-check command; that source error was corrected. The next
  compile reached Kotlin warnings but the Gradle daemon disappeared under this
  workspace's 3.8 GiB memory limit, so it is not recorded as a successful build.

### Implementation checklist

- [x] Workspace file view selects the current conversation, project, Root/CHROOT,
  Eta shared workspace, or a verified original workspace for imported chats.
- [x] Root directory operations use the init mount namespace; unreadable/missing
  paths have explicit errors. External files remain in their source location.
- [x] External history imports persist source metadata and use only a verified
  source cwd. DSH cwd comes from the session header; history indexes remain
  metadata-only.
- [x] Put the plus and four common controls in one bottom action row; keep
  context statistics, dictation, and send in the next row. Thinking strength
  follows the four common controls on narrow screens.
- [x] Cap statistics popup width at half the screen, align values, and reduce
  row spacing while retaining bounded scrolling and token-format switching.
- [x] Add category cloud lighting and curved, provenance-styled edges without
  synthetic center links; keep the local/no-API graph construction boundary.
- [x] Add SDK initialization fingerprints as an on-demand `ad-removal` Skill
  reference, label candidate descriptors unverified, and require DEX/docs/call
  chain confirmation before changing an SDK path.
- [x] Add an on-demand Modern Web Guidance skill based on the v1.0.5
  search/retrieve workflow; native Compose and backend work do not trigger it.
- [x] Add a compact Android Rust development skill covering Cargo/NDK,
  `cargo-ndk`, JNI/UniFFI, Gradle integration, ABI packaging and runtime gates.
- [x] Strengthen Skill selection: each turn supplies enabled Skill metadata and
  directs the model to read at most two clear matches; manual selection adds a
  system directive requiring the marked Skills for that run. Both paths load
  Skill bodies on demand, not into draft text.
- [x] Remove the REA archive from APK assets. Install/update explicitly fetches
  versioned REA assets from Eta2 GitHub Releases and verifies manifest, version,
  archive size and SHA-256; normal calls do not query GitHub if runtime exists.
- [x] Update REA install rollback so the previous runtime stays available until
  new files and the version marker have been installed.
- [x] Record SymHost's FTS5/CJK recall as a planned local-only history-index
  improvement; defer multi-host synchronization and periodic transcript scans.
- [x] GitHub Actions lint, unit-test, signed build and release verification.

### Skill trigger behavior

- Automatic matching is model-directed: the available Skill index is included
  in the request and the model is instructed to call `skills_read` for a clear
  match. Eta2 does not currently run a local semantic classifier, so a matching
  description alone is not proof of a Skill read; verify the tool trace.
- Manual selection adds an explicit per-run system directive. The selected
  Skill IDs remain outside the input draft; the model reads their bodies through
  `skills_read` before acting. References remain on-demand.

### v4.1.26 preflight note

- GitHub Actions run [52203331360](https://github.com/yz8023/Eta2/actions/runs/52203331360)
  completed successfully after a rerun: lint/unit tests, signed Debug/Release APK
  builds and ZIP packaging all passed. It was a `workflow_dispatch` run on
  `a4bfa26`, so it did not publish a Release. This preflight predates the Modern
  Web, Rust and REA download changes and is not final release evidence.
- The focused local run for this workspace used JDK 25, one Gradle worker, and a
  2 GiB Gradle heap. It remained in `compileDebugKotlin` for more than 15 minutes
  without reporting an error, so it was interrupted before tests ran. This is
  recorded as incomplete, not passed or failed; the tagged Actions run must
  provide the final lint, unit-test, signed APK and ZIP evidence.
- First REA runtime workflow run [52216456178](https://github.com/yz8023/Eta2/actions/runs/52216456178)
  failed before publishing assets: `grep -q` closed the `tar` listing pipe early,
  and `pipefail` treated the resulting SIGPIPE as a missing entry. The archive
  does contain `scripts/rea.mjs`; the check now consumes the full listing before
  returning. No REA Release was created by the failed run.

### v4.1.26-eta2 release evidence

- Release tag `v4.1.26-eta2` points to commit
  `2ec88d3c11122ba20fe00490970da3edfbcc2a76`.
- GitHub Actions run
  [52219810168](https://github.com/yz8023/Eta2/actions/runs/52219810168):
  lint and all unit tests passed in 11m52s; signed Debug/Release APK builds,
  APK verification, REA-archive exclusion check, ZIP packaging, artifact upload,
  and formal Release publication all succeeded.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.26-eta2
- APK version code `2026122802`, version name `4.1.26-eta2`.
  APK size: 13,039,639 bytes; SHA-256:
  `f3520dd77a086efda94349b925ebeae08ad4c2a2bb6ea41db7a8dbd536330142`.
  ZIP size: 12,369,393 bytes; SHA-256:
  `fa63c53f56f104090824d2f0a80e53b76d435ffd775b6fd9d30525863294b272`.
- `apksigner verify` passed. The signer certificate SHA-256 matches prior
  Eta2 releases:
  `70e649e1cc172046822e5f0317562cc058bbe78ef42a60d59e8636c8be3f5094`.
  ZIP integrity passed; the APK inside the ZIP and `SHA256SUMS.txt` match the
  standalone APK. No REA runtime archive is present in the APK.
- APK reduction from v4.1.25 is 19,993,305 bytes (about 60.5%); the REA archive
  is distributed separately.
- REA run
  [52219699489](https://github.com/yz8023/Eta2/actions/runs/52219699489)
  successfully published
  https://github.com/yz8023/Eta2/releases/tag/rea-v6.10.1. The 20,024,248-byte
  runtime archive, manifest, SHA256SUMS and MIT license were verified after
  download. Its SHA-256 is
  `b8f9e923d82fe7e2aeb4160eb3d63ddf28474db5b02da84e2143976a02d6cbc1`.

## v4.1.27-eta2 ARTEX runtime

### ARTEX source review

- The supplied archive is ARTEX 0.3.15 source (7,535,924 bytes,
  SHA-256 `451ad33326918c034ac28816fdec51378418bd76a79f1e52a75e0fa46cf49426`).
- It is a Go 1.26.3 + Next.js 16.2.9 web platform backed by PostgreSQL. The
  project connects outward to MCP servers; it does not expose an MCP endpoint.
  Eta2 integrates it as a separate local web platform instead of claiming its
  dashboard/API is available as chat tools.
- ARTEX source is AGPL-3.0; its embedded Web UI also includes a separate MIT
  license. Both are preserved in the runtime package and release assets.

### Implementation checklist

- [x] Safely unpack only the uploaded source snapshot; reject traversal,
  symlinks, oversized archives, mismatched versions, and missing licenses.
- [x] Build a Linux ARM64 Go binary with the static Next.js Web UI embedded.
  Build executes without a Release-write token; a separate publisher job has
  the Release permission.
- [x] Keep runtime and source out of the APK. Attach a versioned runtime,
  manifest, SHA256SUMS, matching source ZIP, and both required license texts to
  the ARTEX GitHub Release.
- [x] Add install/update with source/platform/version/size/SHA validation,
  staged replacement, rollback, and persistent data outside the runtime folder.
- [x] Add local PostgreSQL setup and tracked background jobs for ARTEX and
  PostgreSQL, with explicit start/stop controls. Keep the web panel and traffic
  proxy on loopback; do not start tests or copy Eta provider secrets.
- [x] Add release-metadata, source-asset, version-ordering, installer-layout
  and loopback-bind tests.
- [x] ARTEX build/test and separate runtime GitHub Release succeed; download
  the runtime and source assets and verify both checksums and license files.
- [x] Eta2 Actions lint/unit tests, signed build, APK/ZIP checks, and formal
  `v4.1.27-eta2` Release publication succeed.

### ARTEX runtime preflight

- First runtime Action [52226846172](https://github.com/yz8023/Eta2/actions/runs/52226846172)
  passed source extraction and Web/Go toolchain setup, then stopped in ARTEX Go
  tests because several server tests require `ARTEX_PG_DSN`. No runtime Release
  was created. The build job now provisions an isolated PostgreSQL 16 service
  for those tests; the test database is not part of the phone runtime package.
- The second run [52227602645](https://github.com/yz8023/Eta2/actions/runs/52227602645)
  reached Go tests with PostgreSQL but failed `TestGraphOverviewExpandsAssociatedCompanyScope`:
  `graph_overview` omitted task scope, expanded company rules, and keywords that
  the existing test expects in the planner context. The release build now adds a
  bounded summary (40 task rows, at most 8 distinct company expansions, 12 rules
  per company, 180 code points per field and 6,000 scope-text code points total)
  and packages the matching
  Eta2-derived source alongside the binary. No runtime Release was created by
  either failed attempt.

### ARTEX runtime release evidence

- Runtime Action [52284422395](https://github.com/yz8023/Eta2/actions/runs/52284422395)
  passed source validation, Eta2 scope patch, static Web UI build, the full Go
  test suite against temporary PostgreSQL, ARM64 compilation, archive/manifest
  creation, and publishing.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/artex-v0.3.15
- Runtime `artex-runtime-0.3.15-linux-arm64.tar.xz`: 9,306,596 bytes,
  SHA-256 `a5957232913557fe0d8cb269452e6336df3ef281d6db3cf72435f4fafaae5221`.
  The extracted ELF header reports AArch64.
- Matching Eta2-derived source `artex-source-0.3.15-eta2.zip`: 11,421,784
  bytes, SHA-256
  `6ff307af8d6839cb2618f539606c02c3532002c2d5f3cc1de411aec927049fa3`.
  ZIP integrity passed; it includes the patched Go source, `ETA2-PATCHES.md`,
  compiled embedded Web UI, AGPL source license and Web UI MIT license.
- Manifest sizes and SHA-256 values match both downloaded assets and
  `SHA256SUMS.txt`. The release contains the runtime, matching source, manifest,
  checksum file and both licenses; none are stored in the APK.

### Integration limits

- The ARTEX web app uses its own login and LLM settings. It is opened in the
  Android browser at a loopback URL; it is not a chat MCP tool.
- The Linux runtime install supports Debian and Alpine PostgreSQL packages.
  Chromium/Playwright is not bundled; ARTEX's optional browser MCP needs its
  additional Node/browser setup.
- The runtime keeps upstream `start.sh` so ARTEX's staged self-update can restart
  through its documented exit-code protocol. Eta2's versioned runtime updater
  still verifies and replaces the full package through its own GitHub Release.
- This workspace has no attached Android device. Build/test evidence does not
  claim the local PostgreSQL startup and ARTEX browser flow passed on a phone.

### Input bar follow-up

- The previous row placed authorization, collaboration, graph, Skills, and
  reasoning chips together above a separate statistics/microphone/send row.
  The latest layout keeps attachment, execution mode, context statistics,
  microphone, and send/stop in one main row. Authorization, conversation-cloud
  selection, Skills, and reasoning remain available from the plus menu's
  “Chat options” panel.
- [x] Preserve the existing authorization persistence, graph route, multi-select
  Skills callback, one-shot injection, and reasoning callbacks in the secondary
  panel.
- [x] Standardize the main touch targets at 44dp, remove stale chip outlines,
  and use neutral gray versus muted green to show authorization state.
- [x] Eta Build compiles the updated input bar; Lint/unit tests pass in the
  release run.
- [ ] Device interaction/visual verification of the plus menu, Chat options
  panel, statistics popover, and microphone remains unperformed because no
  Android device is attached to this workspace.

### Eta2 app release preflight and evidence

- The first app run [52284441013](https://github.com/yz8023/Eta2/actions/runs/52284441013)
  exposed two existing ARTEX integration compile errors: the release client
  referenced an Installer-nested exception, and the Root installer omitted
  `Context`.
- The next run [52285409892](https://github.com/yz8023/Eta2/actions/runs/52285409892)
  exposed additional unfinished ARTEX manager wiring: wrong `LinuxDistribution`
  package, missing task-stop helper, treating the JSON string returned by
  `jobs.read()` as a JSONObject, unqualified runtime paths, and a nonexistent
  state-reader call. These were fixed in commit `fe5e2c8c`. The failures came
  from validating the separate ARTEX Go build without compiling Eta's Android
  installer/manager; the then-current release contract required the Eta Build
  Action for those Kotlin changes. The current checklist is maintained here.
- Eta2 run [52286447979](https://github.com/yz8023/Eta2/actions/runs/52286447979)
  passed lint/unit tests, signed Debug/Release APK builds, APK verification,
  ZIP packaging, and formal Release publication at commit
  `fe5e2c8c6ff9093fcc2eb54c49c531fc2b60a68b`.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.27-eta2
- Version code `2026122803`, version name `4.1.27-eta2`. APK:
  13,072,131 bytes, SHA-256
  `ea51f87766e171bdab419d16216d7556ee8da99262a1e6e755cb1466464e660b`.
  Release ZIP: 12,400,812 bytes, SHA-256
  `dd38d412137270eea360b56171b8fcea46888afa58091bed659b18284923a878`.
  `apksigner verify` passed; ZIP integrity passed and its embedded APK hash
  equals the standalone APK and `SHA256SUMS.txt`.

### RikkaHub-DC feature comparison

- Reviewed the upstream RikkaHub `3.4.1` tag and RikkaHub-DC
  `DCv3.5.0-beta--3.4.1` release/tag, its group-chat model/tools/prompts/task UI,
  and the source diff. The fork's changes and feature candidates are recorded in
  [RIKKAHUB_DC_REVIEW_2026-12-28.md](RIKKAHUB_DC_REVIEW_2026-12-28.md).
- Eta2 already has a persistent, resumable, bounded-parallel Subagent engine
  with read-only/tool guards, per-run usage and a live inspector. The largest
  gap is the fork's explicit group workflow, user-visible task board, role
  selection and per-role prompt/template management.

### v4.1.28 RikkaHub-DC comparison additions

- **Implementation choice:** deliver the two focused changes below. Keep the
  larger group-workflow proposal separate; the user delegated the implementation
  approach, and the existing Subagent engine is the execution foundation.
- Do not treat the complete group-chat planner/reviewer/rework pipeline as
  approved. It can multiply provider requests, while Eta2 already has resumable
  parallel Subagents and a per-run activity inspector. Keep the task-board and
  role-template work as candidates for an opt-in layer; preserve the existing
  single-Agent path for simple chats.
- **External history symptom:** DC group messages had `agentName`, but Eta2's
  RikkaHub parser projected only role and text; import therefore made all
  assistant speakers look identical. Carry the optional name through the
  read-only message model and mark it in imported assistant text. Tool calls
  remain inert historical text.
- **Workspace completion symptom:** the chat had attachments and a Workspace
  manager but no filename picker from the draft. Add `@` completion against the
  same conversation/project workspace selection. Index filenames only after
  `@`, return at most 400 files up to five levels, skip common generated
  dependency trees, reuse the index for 30 seconds, and route a selected file
  through the existing attachment controller. App-readable workspaces use a
  local walk capped at 256 directories; Root-only workspaces use one
  NUL-delimited `find` with a 1 MiB output bound. No file body or model request
  is used to build suggestions.
- **Source path:** `ExternalConversationRepository` → `AgentAppState` import
  projection for speaker metadata; `AgentHomeScreen` → `AgentChatBody` →
  `AgentChatInputBar` → `WorkspaceAreaRepository`/`WorkspaceFileStore` for
  filename suggestions.
- **Verification:** `git diff --check` passed. GitHub Actions lint, unit tests,
  signed APK build, signature validation, ZIP verification, and formal release
  results are recorded below after completion. This workspace has no attached
  Android device, so device touch behavior and actual cross-app database import
  remain unverified here.

### v4.1.28 preflight

- First preflight run
  [52353068632](https://github.com/yz8023/Eta2/actions/runs/52353068632)
  stopped in Kotlin compilation before tests or APK packaging. The log exposed
  three wiring/API mistakes: conversation/project IDs were not forwarded to
  `AgentChatBottomBar`, the picker imported `TextFieldState` from the old UI
  package, and the NIO walk omitted its `FileVisitOption` set. It also found an
  `ensureActive()` call outside a coroutine receiver. The second preflight
  [52354011284](https://github.com/yz8023/Eta2/actions/runs/52354011284)
  found two remaining wiring issues: conversation/project IDs also had to pass
  through `AgentChatScaffold`, and the picker had shadowed the editable buffer's
  `selection` property with a local immutable value. These issues were fixed in
  follow-up commits ending at `a5d7d3a2`. Neither preflight published a Release.

### v4.1.28 preflight success and release evidence

- Preflight run
  [52354844529](https://github.com/yz8023/Eta2/actions/runs/52354844529)
  on commit `a5d7d3a26c5da242104da3a9caa8fe441bdf9337` passed lint/unit tests,
  signed Debug/Release APK builds, APK verification, ZIP packaging, and artifact
  upload.
- Formal release run
  [52356375226](https://github.com/yz8023/Eta2/actions/runs/52356375226)
  passed lint/unit tests, signed Debug/Release APK builds, `apksigner verify`,
  APK/ZIP packaging, tag/version validation, and formal publication.
- Published Release: https://github.com/yz8023/Eta2/releases/tag/v4.1.28-eta2
- Release tag `v4.1.28-eta2` points to commit
  `a5d7d3a26c5da242104da3a9caa8fe441bdf9337`. Version code `2026122804`,
  version name `4.1.28-eta2`.
- APK `Eta2-v4.1.28-eta2.apk`: 13,080,671 bytes, SHA-256
  `a3a08a4024463d93bcfd4757f06e3dc901e39eb4fd695d72aae685c5548cee85`.
- Release ZIP `Eta2-v4.1.28-eta2-release.zip`: 12,408,853 bytes, SHA-256
  `2e43c445a112cffff045bf85b120ef6fe0689d34d7a398ec663399b4e14533c1`.
  Downloaded ZIP integrity passed; its embedded APK hash matches the standalone
  APK and `SHA256SUMS.txt`.
- This workspace has no attached Android device. UI touch behavior and actual
  import from an installed RikkaHub-DC database were not device-verified here.

## v4.1.29 collaboration, memory, Skill management, graph and history organization

### Findings and root causes

- The multi-Agent work had only one user-visible collaboration choice in the
  interrupted changes. A second choice needs a different runtime contract, not
  another planner/reviewer engine: Subagent mode delegates independent work;
  Task Board mode keeps one Agent and writes a resumable checklist in the
  existing conversation.
- The graph had been changed to compact category constellations, but its layout
  no longer had a collision pass. The UI capped inferred edges but accidentally
  left extracted edges unbounded, so dense memories could still look crowded.
- Memory could be enabled in settings while legacy per-tool preferences still
  hid `memory_get` or `memory_write` from request construction. The prompt could
  therefore ask the model to remember data without actually exposing the tool.
- Skill management had no managed-directory export or Markdown editor. Editing
  a built-in file in place would also allow the next asset sync to overwrite the
  user's changes, so saves must become user overrides.
- History organization was being implemented from only recent requests. A
  continuation may contain only “continue” while the original conversation
  holds the topic; use a bounded first/recent sample and resolve a local
  `@conversation` source before summarizing it.

### Implementation checklist

- [x] Add persistent Multi-Agent and Task Board choices. Multi-Agent reuses
  existing Subagents, resumability and read-only safeguards with no default
  reviewer/rework loop. Task Board filters `subagent` at runtime and tracks a
  short checklist in the normal saved transcript.
- [x] Restore collision-aware deterministic star-map node positions and cap
  both extracted and inferred edges shown while unfocused.
- [x] Make the memory master switch ensure the runtime's read/write tools are
  available, including legacy disabled-tool configurations. Use a bounded
  memory snapshot and automatically save only explicit/repeated stable
  preferences.
- [x] Add safe bounded Skill ZIP export and a `SKILL.md` editor. Preserve
  auxiliary Skill files and turn edited built-ins into user overrides.
- [x] Add long-press AI history organization with bounded first/recent samples,
  local continuation-source lookup, credential/path redaction, batches of at
  most 12, incremental persistence, cancellation and progress feedback.
- [x] Add regression tests for the mode/prompt/tool boundaries, memory tool
  activation and injection, graph layout collisions, Skill edit/export, sampled
  history order, continuation-title sanitation and persisted AI groups.
- [x] GitHub Actions preflight lint, unit tests, signed Debug/Release build,
  APK verification, ZIP packaging and artifact upload.
- [x] Formal tag Release publication and verification of published assets below.

### 2026-12-29 addendum

- **Claude Code 403:** the supplied response is an explicit upstream `client_not_allowed`
  rule (“latest Claude Code only”), not an Anthropic Messages formatting error.
  Eta2 already sends native Anthropic Messages requests. The v4.1.32 build
  classified this response and explained the gate; this records that release's
  behavior, not a permanent restriction on future client/API compatibility work.
- **ARTEX HTTP 403:** the existing updater queried the unauthenticated
  `/releases?per_page=100` API and surfaced only `GitHub HTTP 403`; no fallback
  existed. The captured error has no response headers, so the precise GitHub
  cause cannot be proved from it. Add a public Releases Atom fallback, then fetch
  the tag-specific manifest and run the same strict tag/asset/size/SHA checks.
- **Screenshot-test false refusal:** the refusal came from the model response,
  not a local Eta detector. The generic module workflow did not clearly separate
  a user's own Demo Debug build from removing third-party screenshot protections.
  Add an own-app testing Skill and a compact system rule; keep third-party,
  DRM, financial, payment and private-window restrictions intact.
- **Uploaded reverse-engineering corpus:** the ZIP contains 512 posts, including
  ordinary MT/Smali material and posts on paid-feature, signature, auth and
  anti-detection bypass. Do not package all 7.6 MiB or copy unsafe tutorials.
  Curate short original MT/Smali and module-migration references with source
  attribution; keep API 102 and DexKit 2.3.1 as Eta2's actual build contract.
  The inspected source titles and selection decisions are documented in
  [MT_TUTORIAL_CORPUS_REVIEW_2026-12-29.md](MT_TUTORIAL_CORPUS_REVIEW_2026-12-29.md).

- [x] Add specific Claude Code-only policy explanation in v4.1.32. On
  2026-12-30, the user explicitly corrected the blanket restriction against
  client identity/API compatibility work; use the supplied APK and forum posts
  as references for follow-up implementation, and verify behavior against the
  target provider before calling it compatible.
- [x] Add a GitHub Releases Atom fallback for ARTEX discovery, retaining the
  release manifest and SHA-256 validation and adding parser/manifest tests.
- [x] Add self-owned Demo screenshot/translation guidance, with Debug-only
  source changes and third-party protection boundaries.
- [x] Add curated `mt-manager-safe-analysis` Skill references and Chinese labels.
- [x] Add regression tests for the provider policy explanation and owned-app
  screenshot-scope prompt.

### v4.1.29 preflight history

- Run [52432473777](https://github.com/yz8023/Eta2/actions/runs/52432473777)
  found production compile errors in the collaboration `when` block, ZIP file
  collection, alias lookup, graph line drawing and one missing string resource.
  They were fixed before the next run.
- Run [52433063962](https://github.com/yz8023/Eta2/actions/runs/52433063962)
  compiled and built Debug/Release APKs, verified signing and ZIP packaging,
  then failed compiling a new test because `assertFalse` was missing and
  `runBlocking` needed an explicit result type. Corrected in `4fcdd016`.
- Run [52434462572](https://github.com/yz8023/Eta2/actions/runs/52434462572)
  passed Debug/Release compilation, signing and APK/ZIP packaging. Its unit
  suite completed 2,545 tests with two failures: the goal-transition test
  expected GOAL→PLAN to preserve ACTIVE status, and the history-panel test
  found row positions changed when the AI hint disappeared in multi-select.
  The original goal transition was restored and the hint row now reserves
  stable height. This run predates the current addendum and is not final
  verification.
- Run [52442454975](https://github.com/yz8023/Eta2/actions/runs/52442454975)
  passed on final feature commit `2b240153f59a63f0795761ecc1b5f66870cc94af`:
  Lint, `testDebugUnitTest`, signed Debug/Release APK compilation,
  `apksigner verify`, APK/ZIP checks and artifact upload succeeded. This was a
  branch `workflow_dispatch`, so its formal Release job was skipped.
- Run [52439145723](https://github.com/yz8023/Eta2/actions/runs/52439145723)
  built and signed Debug/Release APKs and passed ZIP checks. Its 2,551-test
  suite found two locale-specific assertions in the new Claude policy test and
  confirmed that the AI hint still reduced a history row by 19 dp when
  multi-select hid the hint. The test now accepts English/Chinese resources;
  the helper text remains composed at zero alpha with semantics cleared so the
  row keeps the same height in selection mode.

- [x] Final lint/unit tests, signed build, APK/ZIP checks, and formal tag Release
  publication completed on `v4.1.29-eta2`.

### v4.1.29 verification and release evidence

- GitHub Actions run [52443792039](https://github.com/yz8023/Eta2/actions/runs/52443792039)
  completed successfully for tag `v4.1.29-eta2` at commit
  `98e7212ed64956daa19a24cfb2df596f31b07fc3`.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.29-eta2
- Uploaded assets: `Eta2-v4.1.29-eta2.apk` (13,130,804 bytes) and
  `Eta2-v4.1.29-eta2-release.zip` (12,452,485 bytes).

## v4.1.30 model visibility, module-draft flow, and honest partial status

### Findings and root causes

- The top-bar model trigger used `!isStreaming`, so the model/provider list was
  impossible to open during a long-running request. `selectModel` also rejected
  active runs even though each run already captures its model/config before
  dispatch.
- The app-lite builder was discoverable only from Tools. Its legacy route called
  `sendCurrentMessage` immediately; the prompt said “read-only APK” and repeated
  a fixed page preservation list. That blocked authorized Workspace edits and
  generalized one app's requirements to unrelated targets.
- The supplied GodViewer conversation shows child Agents reaching `max_steps`
  while the UI and JSON still reported `completed`; the transcript's own child
  output says some Kotlin wiring and the full Gradle build were unfinished.
- Android build Skills described a fixed Alpine/PRoot `/opt/dt` environment.
  In the supplied conversation, JDK 25, Gradle 8.7, project AGP 8.5.2, an
  asynchronously started toolchain download, failed relative paths and
  `SUBAGENT_NOT_FOUND` resumes were mixed together. The conversation does not
  include a final full Gradle failure log, so the exact GodViewer compile error
  cannot be proven from it.
- Detailed evidence and limits are recorded in
  [ETA2_CONVERSATION_REVIEW_2026-12-29.md](ETA2_CONVERSATION_REVIEW_2026-12-29.md).

### Implementation checklist

- [x] Keep the top-bar model picker open during active runs; allow choosing a
  model for the next message and show the provider/model actually bound to the
  current run. Keep live context and token usage attributed to that model.
- [x] Replace the Tools-list builder entry with chat `+` → app picker → long
  press → “Prepare lightweight module task”. Attach the selected app, fill the
  current draft, focus the composer, and never auto-send.
- [x] Generate the module prompt from target evidence and the user request;
  remove the fixed feature checklist/read-only wording while retaining API 102,
  DexKit 2.3.1, test evidence and protected-flow boundaries.
- [x] Mark max-step/repeat/output/tool-recovery cutoffs as partial, return
  `task_complete=false`, show a continuation state in old and new snapshots, and
  direct the main Agent to resume or finish remaining work.
- [x] Remove environment-specific JDK/SDK/AAPT2 path assumptions from Android
  Skills; require project/architecture preflight and final async exit evidence.
- [x] Add regression coverage for prompt scope/draft preservation, active vs
  next model projection and max-step partial status.
- Local `:app:compileDebugKotlin` reached resource generation, KSP and Kotlin
  compilation, then was stopped after the 3.8 GiB workspace approached
  exhaustion with Gradle/Kotlin JVMs requesting a 4 GiB heap. This is neither a
  source failure nor a passing compile; use the GitHub Actions runner as the
  authoritative build result.
- [x] Run GitHub Actions lint/tests and signed Debug/Release build, then verify
  the version/tag and published APK/ZIP assets before marking this section done.

### v4.1.30 formal Release evidence

- Preflight run [52449379089](https://github.com/yz8023/Eta2/actions/runs/52449379089)
  passed lint, the full unit-test task, signed Debug/Release builds, APK checks
  and artifact upload for commit `f40a9e2326d73ea125b3a9b086ea502e54437fac`.
- The first formal tag attempt hit Maven Central HTTP 429 downloading
  `org.robolectric:nativeruntime-dist-compat:1.0.20`; no unit tests ran in that
  attempt. The same formal workflow was rerun as attempt 2 and passed lint,
  unit tests, signing, APK checks and publication. This was a dependency
  rate-limit response, not a failed test assertion.
- Final formal Actions run:
  [52450765404](https://github.com/yz8023/Eta2/actions/runs/52450765404)
  (attempt 2, success). Tag `v4.1.30-eta2` resolves to commit
  `f40a9e2326d73ea125b3a9b086ea502e54437fac`.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.30-eta2
- Assets uploaded: `Eta2-v4.1.30-eta2.apk` (13,137,400 bytes) and
  `Eta2-v4.1.30-eta2-release.zip` (12,458,156 bytes).
- Downloaded APK reports package `io.github.mangi.eta2`, version code
  `2026122902`, and version name `4.1.30-eta2`; `apksigner verify` passed.
  ZIP integrity passed, and the embedded `SHA256SUMS.txt` matches the APK.
- APK SHA-256:
  `c2979a5525c735d975eb3e89b18f9866ed6ebb8f657b4c173bde9ffae6dc565b`
- ZIP SHA-256:
  `082d84efd97d781eb502c20f6375a8c0091ecb48f05261a253f1077d4cbff62d`

## v4.1.31-eta2: popup crash guard, organizer idempotence, concise memory

### Findings

- The reported `900 x 2147483647` drawing size is consistent with the chat
  overlay host forwarding an unbounded Compose height. Miuix
  `GlassTransformPopup` measures its retained anchor from the host's maximum
  constraints; `fillMaxSize()` does not make an unbounded maximum finite. Skills,
  authorization, and app-row long-press all use this shared top-layer path.
- The history organizer selected every inactive local record on every invocation.
  It only persisted non-empty AI group labels, so a valid title result without a
  group had no completion marker and could be sent again.
- Matt Pocock's Skills emphasize shared domain vocabulary to avoid repeating
  explanations. Eta already has bounded persistent memory and a stable auto-save
  policy, so the useful part is concise, merged memory entries; importing a
  separate Skill body on each task would add unnecessary prompt/tool traffic.

### Changes

- [x] Bound top-layer hosts to `LocalWindowInfo.containerSize`, with a finite
  Android screen-configuration fallback for zero or extreme dimensions. Apply
  the same bound to the standalone fallback host.
- [x] Persist an explicit organizer-only sidecar marker when a successful title
  result has no group, and exclude marked records from later runs. A user rename
  clears the marker along with the old AI group.
- [x] Update the empty-state copy to say there are no unorganized local
  conversations waiting.
- [x] Merge repeated memory preferences into concise reusable rules, preserving
  exact paths/exceptions and excluding raw dialogue. Reuse the existing memory
  prompt; do not add a Skill index entry or another model request.
- [x] GitHub Actions lint/unit/build/release and published APK/ZIP inspection.
- Device interaction for the three reported popup paths is not available in
  this workspace. The released code should still be checked on-device for
  Skills selection, authorization selection, and app long-press.

### v4.1.31 formal Release evidence

- Tag `v4.1.31-eta2` resolves to commit
  `87da51682f926f115420cab314b2adaf54f3621a`; its version code is
  `2026122903`.
- Actions run [52609350403](https://github.com/yz8023/Eta2/actions/runs/52609350403)
  completed successfully on attempt 2. The first attempt's lint/test job could
  not download `org.robolectric:nativeruntime-dist-compat:1.0.20` because Maven
  Central returned HTTP 429; no test assertions failed. The retry passed lint
  and the full unit-test task. Debug/Release assembly, `apksigner verify`,
  version-name/tag validation, APK/ZIP upload and formal publication passed.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.31-eta2
- Uploaded assets: `Eta2-v4.1.31-eta2.apk` (13,139,432 bytes) and
  `Eta2-v4.1.31-eta2-release.zip` (12,460,936 bytes).
- Downloaded APK SHA-256:
  `117954b0121392b085cdffc8c8e18c7ee12e5d1b65eb2cb97935ac8883f7ae2d`
- Downloaded ZIP SHA-256:
  `4ce8dd207d5c5a71fd61a09f0f3bef7ab08c8809fedb8ad60fd30ba4b5d25b9b`
- ZIP integrity passed and the embedded APK checksum matched the downloaded
  APK. The CI build verified the release signature and that the APK version
  name matches the `v4.1.31-eta2` tag.

## v4.1.37-eta2: release evidence and collaboration UI contract

- Tag `v4.1.37-eta2` resolves to commit
  `83cfcf31e7765fff7f643bcb403ef053c1d1ca7b`, version code `2027010101`.
- Preflight Actions run
  [53065844661](https://github.com/yz8023/Eta2/actions/runs/53065844661)
  passed lint/tests and signed Debug/Release build. Formal tag run
  [53067112148](https://github.com/yz8023/Eta2/actions/runs/53067112148)
  passed lint/tests, build/signature/package checks, and Release publication.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.37-eta2
- Assets: `Eta2-v4.1.37-eta2.apk` (13,187,404 bytes), SHA-256
  `da418c4c847ddf52a981a83e37bf929e499160974e5a643ccf061e0627499014`;
  `Eta2-v4.1.37-eta2-release.zip` (12,501,322 bytes), SHA-256
  `92a22998dbb45205ed87b5230c49576f298c5392dd39abc89540eb458720619e`.
  Downloaded both assets after publication; hashes matched GitHub metadata,
  ZIP integrity passed, and the embedded APK checksum matched.
- The earlier `v4.1.35-eta2` and `v4.1.36-eta2` tags had failed verification
  workflows and no published Releases. Do not present them as installable
  versions; `v4.1.37-eta2` is the successful release.
- CI exposed real Kotlin errors in the optional NDK installer and stale test
  fixtures. The missing return, shell-dollar interpolation, and UI progress
  variable were fixed before the passing preflight. Context tests now assert
  the 75% threshold and the local estimate fallback; invalid image fixtures,
  deprecated `createTempDir`, old package-helper expectations, and stale
  memory-prompt wording were corrected rather than weakening runtime checks.
- Keep collaboration meanings visible: Execute is one Agent working in
  sequence; Multi-Agent delegates eligible independent subtasks to Subagents
  only when enabled and can add model calls/tokens; Task Board stays single
  Agent. Optimize is one integrated mode and never injects a long preset into
  the user's draft.
- REA and ARTEX retain distinct runtime actions while sharing the same card
  header, status treatment, spacing, and button sizing.

## v4.1.38-eta2: selective upstream sync and release evidence

- Tag `v4.1.38-eta2` resolves to commit
  `f29a13bb2a6e421734b85a59bf9cf75f56893465`, version code `2027010102`.
- Preflight run
  [53075702569](https://github.com/yz8023/Eta2/actions/runs/53075702569)
  and formal Release run
  [53076669392](https://github.com/yz8023/Eta2/actions/runs/53076669392)
  both passed lint/tests and signed Debug/Release APK checks. The formal run
  also published the GitHub Release.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.38-eta2
- Assets: `Eta2-v4.1.38-eta2.apk` (13,188,092 bytes), SHA-256
  `c05cf01720ad3861979f1f41ea0bc4ab65b841382bf5cfe13997ed118e7dff4c`;
  `Eta2-v4.1.38-eta2-release.zip` (12,503,312 bytes), SHA-256
  `3c68ef97552c1267133d5d2bb3b229d157355f3a344234fcaded3ab2300720ab`.
  Downloaded both assets after publication; hashes matched GitHub metadata,
  ZIP integrity passed, and the embedded APK checksum matched.
- Selective upstream sync: add revision 8 official model IDs and reasoning
  metadata without replacing earlier presets; add scroll evidence for
  substantial visible content turnover and small opposite-axis event jitter.
  These have migration, capability, and boundary regression tests. Catalog
  metadata is not a live test of every provider account or endpoint.
- Upstream `fbeb93f0` routes an already-foreground target back to the main
  screen even for virtual requests; keep that exception excluded because it
  conflicts with Eta2's background virtual-display contract.

## Workspace speed, graph evidence, and automatic compaction

- Workspace files that the app UID can read must use the local file backend
  even when Root is granted; only inaccessible areas should fall back to Root
  shell. Keep canonical-root checks and backend revision checks.
- The Workspace screen must show non-Root areas before waiting for a
  previously-granted Root retry; Root-only areas can be added after the
  asynchronous retry completes. Do not hold the first Workspace render behind
  the three-second Root probe window.
- Preview cache is keyed by resolved path and file revision, capped at four
  entries, and stores at most the existing 128 KiB text preview per file.
  External open and export must stream with bounded buffers, honor coroutine
  cancellation, and verify that the source revision did not change. Image/PDF
  previews are bounded to 24 MiB source files and 960 px decoded dimensions;
  Root-only previews stage through the existing expiring open cache.
- User-registered Workspace roots store only a bounded name, group, path and
  recent-open time. Registration never copies or recursively scans a root.
  Removing a shortcut never deletes its files.
- Automatic compaction counts raw user turns since the last successful
  compaction; archived summary turn counts must not retrigger it on every new
  turn. Main chats with missing model metadata use a 16,000-token conservative
  window and the normal 75% threshold (about 12,000 estimated tokens) on
  reducible message history; fixed system prompts and tool schemas do not trigger
  a summary they cannot shrink. Unknown-window Subagents keep the configured
  turn fallback and overflow recovery to avoid extra summary calls on short
  delegated work. Do not auto-compact a history that has no complete safe split
  or under 2,000 reducible tokens. Auto-summary failure must preserve history
  and let the chat proceed; actual provider overflow still follows overflow
  recovery. End-of-run checkpointing must not trigger a second summary after a
  successful pre-request compaction.
- Compaction progress events for one operation keep one operation ID and move
  through preparing, summarizing, and saving before a terminal success/failure.
  The UI shows stage and elapsed time, not a made-up percentage.
- Knowledge graph schema 3 keeps source role and global message order. Explicit
  correction wording may add an inferred “later correction” edge when a rare
  topic overlaps; display it as inferred. Graph sync remains local and must not
  add a model request, embedding call, or background memory injection.
- The engineer role card JSON is bundled and seeded into the visible role
  library once, including existing libraries. Never overwrite a same-name user
  card or recreate the built-in after the user deletes it.
- Long composer drafts can be explicitly saved as a UTF-8 attachment in the
  shared Workspace. Preserve the draft on save failure; on success attach the
  file and leave a short editable request. Never auto-send.
- DSH Go comparison and transfer boundaries are in
  [DSH_GO_TRANSFER_PLAN_2027-01-01.md](DSH_GO_TRANSFER_PLAN_2027-01-01.md).
  Reuse the staged Workspace/preview and host-abstraction ideas; do not bundle
  its DSH/Node/Ubuntu runtime into Eta2 or clone its cloud services by default.

## v4.1.40-eta2: rebuilt topic map, Workspace P1, and release evidence

- Tag `v4.1.40-eta2` points to source commit
  `34fadf7909c2fe434db05eeab6e5f035641cfaf6`; `versionCode=2027010104`.
- GitHub Actions run
  [#53177362458](https://github.com/yz8023/Eta2/actions/runs/53177362458)
  passed lint, the full unit-test suite, Debug/Release APK builds, APK signature
  and package checks, and Release publication.
- Published Release:
  https://github.com/yz8023/Eta2/releases/tag/v4.1.40-eta2
- Assets: `Eta2-v4.1.40-eta2.apk` (13,212,314 bytes), SHA-256
  `4b4cf54f0a38d75894f9418ea05178785f1546ef7f391d6b146a3c0b55438eb2`;
  `Eta2-v4.1.40-eta2-release.zip` (12,525,638 bytes), SHA-256
  `fafef156582613b86b0bf10cb131e21b271e2f5ed223881c8978b89247179e0b`.
  Local download verification confirmed ZIP integrity, matching standalone and
  embedded APK hashes, `SHA256SUMS.txt`, APK signature, package ID, version name
  and version code.
- Workspace P1 first batch adds named/grouped local roots with recent-use
  ordering and non-destructive removal, plus bounded first-page image/PDF
  previews. Audio/video/ZIP viewers and remote-host/ACP support remain later
  stages in the transfer plan.
- This environment has no `adb` device, so on-device visual confirmation of
  the rebuilt map, compact app rows, and composer layout remains separate from
  the passing CI evidence.

