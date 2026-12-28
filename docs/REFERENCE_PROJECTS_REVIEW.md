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
successful result. These are recorded in `AGENTS.md`.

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
- Eta2 therefore does not claim to have copied that app's graph screen. The
  current conversation graph keeps Graphify's evidence-backed node/edge model
  and gains category cloud lighting, smoother provenance-styled edges, larger
  labels, and more visible nodes without adding synthetic hub edges or API calls.
