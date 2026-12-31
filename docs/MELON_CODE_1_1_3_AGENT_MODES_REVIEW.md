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
compaction, continuation support, and a separate per-conversation Plan/Goal
collaboration selector. Plan mode is enforced by the runtime tool filter; Goal
mode persists its target and checkpoints. These modes remain separate from the
operation-authorization selector.

This review is historical: v4.1.18 did not yet have the dedicated selector.
The current behavior contract is in `ETA2_REGRESSION_LEDGER.md`; the
repository-root `AGENTS.md` was removed at the user's request.
