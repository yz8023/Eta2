# Melon Code 1.1.3 agent-mode reference review

Reference supplied by the user: [Melon Code 1.1.3](https://1058467230.lanzouw.com/ib5Wa4kod6le).
The downloaded APK in the workspace contains `assets/codex_modes/`. Its
`sources.json` identifies the prompt sources as OpenAI Codex `rust-v0.172.0`,
commit `3d86e43b075adeba2193ec5c22ac92f55afd82e6`. The `plan.md` and
`goal_continuation.md` hashes in that manifest match the files inside the
provided APK.

## Useful design lessons

- **Plan and execute have different guarantees.** A plan phase explores and
  validates without changing tracked files. A real plan mode also needs runtime
  enforcement that excludes mutating tools; a prompt sentence alone is not a
  safety boundary.
- **A long-running goal survives a chat turn.** Continuation keeps the original
  objective and acceptance criteria, inspects current state, and makes concrete
  progress instead of rewriting the task as a smaller one.
- **Completion is an evidence check.** Each requested outcome must be matched
  with the source, test, device, CI, or release evidence that can prove it.
  A successful build does not prove a phone-side interaction works.
- **No-progress and budget states are explicit.** Repeating a status summary is
  not progress. A true wait is tied to a live job; a budget stop is reported as
  incomplete rather than being called success.
- **Token savings come from tighter work.** The templates help avoid
  re-exploration, repeated approvals, and re-reading a complete transcript when
  a concise durable objective and checkpoint are enough. The APK assets alone
  do not prove a numerical “half the tokens” claim; that needs comparable usage
  measurements on the same task and model.

## Eta2 status

Eta2 has an operation-authorization selector, scheduled tasks, context
compaction, and continuation support. It does **not** currently expose a
dedicated in-app Plan/Goal collaboration-mode selector with a persisted goal
object. The authorization selector is not a substitute for those modes.

This review is recorded as a repository-level working rule in `AGENTS.md` and
`ETA2_REGRESSION_LEDGER.md`. It is not represented as a new in-app mode in
v4.1.18. A product implementation would need a persistent per-conversation goal
and checkpoint model, an explicit read-only plan capability enforced by the
runtime tool catalog, mode state carried through resume/continuation, and
focused migration and runtime tests.
