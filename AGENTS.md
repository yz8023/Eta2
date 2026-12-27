# Eta2 repository change rules

Before changing this repository, read `docs/ETA2_REGRESSION_LEDGER.md` and inspect
`git status --short --branch`. Preserve every existing working-tree change; never
reset, clean, or overwrite work that is not part of the current task.

## Required workflow

1. Map each user-reported symptom to the code path that produces it. Trace the
   entire route from UI state through runtime/tool execution and back to UI.
2. Prefer the existing feature path and upstream implementation when one exists.
   Do not add a parallel implementation until the current path has been checked.
3. Keep changes within the requested behavior. Record each issue, root cause,
   files changed, and verification result in the regression ledger and changelog.
4. Preserve the invariants below. Any intentional change needs an explicit
   product decision in the ledger; do not silently weaken them.
5. Before release, verify version code/name, release notes, signing configuration,
   Actions success, APK signature, APK/ZIP assets, and published tag/version match.
   Never report a release until the release assets exist.

## Multi-turn task discipline

- Keep the user's full objective and acceptance criteria intact across turns.
  On resume, inspect the current worktree and external job state before repeating
  any action; do not shrink a large task to whichever subtask is easiest.
- For a plan/review phase, inspect first and keep it read-only. During execution,
  choose routine technical paths autonomously within the granted scope.
- Every continuation must produce a code change, authoritative new evidence, or
  a verified wait on a live job. Repeating status summaries is not progress.
- Mark a task complete only after checking each requested outcome against the
  relevant source, test, runtime, or published artifact. A green build alone does
  not prove device behavior.
- Ask only when a required product choice cannot be derived from the request or
  the environment; do not turn a technical route choice into a user approval.

## Protected behavior invariants

- **Foreground safety:** opening another app or URI defaults to the trusted
  background virtual display when enabled. If the backend is unavailable, return
  an actionable error; never fall back to the physical display. Main-display
  launch/handoff requires an explicit user request, except a clearly identified
  system/service flow that requires the user to take over.
- **Virtual display prerequisites:** overlay permission only draws Eta's floating
  controls. It does not isolate another app. Background app isolation requires a
  working Root or LSPosed virtual-display backend and its verified display flags.
- **Authorization:** `authorize_all` executes ordinary actions within the stated
  task and lets the Agent choose routine technical paths. Only protected Android
  system-file/partition/boot/firmware mutations and device-wide power/reset/wipe
  actions pause for explicit confirmation. Android/Root platform dialogs and
  payment/account-security flows remain user controlled.
- **Chat statistics:** token counts in the chat popover toggle between exact and
  compact K/M formats; their touch target must be large enough to use reliably.
- **Skill selection:** the selection control stays available even when no skills
  are currently enabled. Selection must flow through Home → ChatBody → Scaffold →
  BottomBar → InputBar, remain a visible marker (never draft text), and only inject
  selected skills into the current run.
- **External history:** scanning reads index metadata only. Opening one record may
  read its messages, imports it once into Eta's native conversation store, and
  opens the regular Eta chat surface. Historical tool calls remain inert text.
- **History organization:** flat and organized modes both remain available.
  Organized groups use titles, source/app labels, and project metadata only; do
  not scan every message body to build the outline.
- **Linux environment import:** show an estimated source size, preserve the
  existing Eta environment, and provide reversible switches between the saved
  Eta environment and the imported environment. Never overlay two rootfs trees.

