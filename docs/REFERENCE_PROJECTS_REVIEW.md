# Reference review: engineering rules and local knowledge graphs

Reviewed for the v4.1.19 Eta2 work:

- [dsh-infinite-gen-n-qingshui](https://github.com/zxvcbn123456/dsh-infinite-gen-n-qingshui),
  especially `03-工程代码模式-规范-清水版.md`.
- [ds7891/-](https://github.com/ds7891/-), a RikkaHub fork.
- [Graphify](https://github.com/Graphify-Labs/graphify).

## Rules carried into Eta2

The Qingshui document has useful engineering practices: inspect before editing,
keep tool claims tied to returned evidence, use focused commands, diagnose the
actual error, preserve the working tree, and distinguish a running job from a
successful result. The current maintained behavior contract is
`ETA2_REGRESSION_LEDGER.md`; the repository-root `AGENTS.md` was removed at the
user's request.

The file also contains model-policy and refusal-rewrite directives. Those are
not repository engineering rules and are not copied into Eta2. Eta2 continues
to follow its existing authorization model and protected Android-operation
boundary.

## Conversation and memory patterns

The inspected `ConversationTools.kt` in `ds7891/-` exposes recent conversation
metadata separately from focused full-text search. The useful pattern is
on-demand retrieval: do not inject every transcript into every prompt. The
repository tree did not contain a dedicated conversation knowledge-graph or
mind-map implementation, so Eta2 does not attribute its new graph UI to that
fork.

Graphify builds codebase graphs locally from parsed source and records source
locations and explicit versus inferred relationships. That extractor is
code-specific; Eta2 adapts the provenance and local-query ideas to its existing
`MEMORY.md` format instead of scanning chat bodies or calling a model to build a
graph.

## Eta2 implementation boundary

- `#` headings form topic nodes and nested headings form hierarchy edges.
- Explicit `[[Topic]]` links form reference edges; missing links are not guessed.
- Each node shows its `MEMORY.md` line range. The graph is built locally and
  capped for bounded rendering.
- Chat users can select multiple nodes. The selected excerpts are used for the
  next send only, are shown as an out-of-band marker, are not inserted into the
  draft, and are cleared when that run starts.
- Building or opening the graph makes no model/API request and reads no
  conversation transcript. The selected memory excerpt is added only when the
  user chooses it.

This is a local structured-memory graph, not Graphify's code AST graph or a
semantic embedding index.

## Qingshui app / graph visual reference (2026-12-28)

- The supplied Lanzou share page identifies the file as `清水_1.4.1.apk`
  (59.9 MB), but its download endpoint returned an expired/timeout page in this
  workspace, so the APK could not be inspected.
- The linked GitHub `dsh-infinite-gen-n-qingshui` README describes a RikkaHub
  settings/prompt adaptation package (assistant cards, injections, knowledge
  book, and build scripts); it does not publish a cloud-graph UI implementation.
- Eta2 therefore does not claim to have copied that app's graph screen. At
  v4.1.26 the conversation graph used category clouds; the later star-map
  redesign and its choices are recorded in
  `STAR_MAP_REFERENCE_REVIEW_2026-12-31.md`. It keeps Graphify's
  evidence-backed node/edge model without adding synthetic hub edges or API
  calls.

## Modern Web Guidance v1.0.5

- The upstream project is a Node 22+ CLI-backed Agent Skill corpus. Its useful
  mechanism is targeted `search → retrieve`, not injecting all 284 web guides
  into every prompt. v1.0.5 adds rating and element-shape guides and refreshes
  accessibility, security, streaming, privacy, drag, WebMCP, and passkey advice.
- Eta2 adds a compact built-in Skill for HTML/CSS/browser JavaScript and H5
  work. Its CLI use is on demand and pinned to v1.0.5; it avoids downloading the
  package for native Compose, backend, or build-only tasks.
- The upstream `legacy-scan` only covers a deterministic subset of guides. It
  is suitable for an explicitly broad modernization audit; a specific fix
  should search and retrieve only its relevant guide.

## SymHost v1.0.1

- SymHost separates a multi-host console/dispatch queue, a three-pane concurrent
  agent workbench, a local cross-agent memory engine, and a token ledger. Eta2
  is a single-device Android client; remote fleet dispatch and iOS surfaces do
  not map to the current request.
- The strongest transferable data idea is its SQLite FTS5 + CJK bigram index
  for local, citation/snippet-oriented history recall. Eta2 currently searches
  its local message streams on demand and imports external history lazily.
  A future incremental local index could speed cross-conversation and
  cross-source search without background API use; it needs a database design,
  indexing/backfill policy, source provenance, and CJK search evaluation before
  adoption.
- Eta2 has a per-conversation message queue, but that is not the same as
  SymHost's durable cross-process dispatch queue. The transferable pattern is
  to keep work locally recoverable when no external scheduler exists. If
  background-run recovery is extended later, persist only the task envelope,
  checkpoint and authorization scope; do not add multi-machine session sync or
  periodic transcript scans implicitly.

## Android Rust Skill sources

- `huiali/rust-skills` contributes problem-oriented routing (ownership,
  borrowing, async, FFI, performance) and tiered specialization.
- `saizul/rust-dev-skills` contributes deterministic offline checks,
  source-located findings, Cargo workspace/CI/error/unsafe/testing workflows,
  and evidence-first gates.
- `full-stack-skills/rust-skills` contributes progressive references and the
  dedicated UniFFI path for Kotlin/Android interoperability.
- The RustBot material was supplied as a summary; its reusable ideas are
  quality gates, Miri/sanitizer where supported, dependency audits, and a
  separate legacy-migration workflow. No upstream scripts or whole skill pack
  are copied into Eta2.
- Eta2 adds one localized Android Rust Skill with references for toolchains,
  JNI vs UniFFI, Gradle/Cargo integration, ABI packaging, and runtime evidence.
  It uses the repository's actual NDK/JDK/minSdk/ABI values rather than
  promising a Rust toolchain is already installed.
