# ARTEX 0.3.15 runtime integration

## Source inspection

- Input: user-provided `ARTEX-main.zip.txt`, an actual ZIP archive (7,535,924
  bytes, SHA-256 `451ad33326918c034ac28816fdec51378418bd76a79f1e52a75e0fa46cf49426`).
- Source identifies itself as ARTEX 0.3.15, Go 1.26.3 backend, Next.js 16.2.9
  Web UI, and PostgreSQL storage. The root license is GNU AGPL version 3.
- `server/mcpdiscover.go` implements an **outbound MCP client**. `server/server.go`
  registers `/api/mcp` to configure external MCP servers; it does not expose an
  ARTEX MCP endpoint. Eta2 therefore manages ARTEX as its own local web platform,
  rather than claiming ARTEX is a chat-callable MCP server.
- The upstream `install.sh` offers Docker Compose or an interactive local build.
  Docker is not a reliable Android PRoot prerequisite, and building Next/Go on a
  phone would repeat large downloads. Eta2's release build embeds the static Web
  UI in a Linux ARM64 Go binary and distributes the matching AGPL source archive.
- The source contains a regression test for `graph_overview`'s associated-company
  scope, but the 0.3.15 implementation omitted those rows from the planner
  snapshot. The runtime build now adds bounded task-scope and company-rule
  details (40 task rows, at most 8 distinct company expansions, 12 rules per
  company, 180 code points per field, 6,000 code points total).
  The derived AGPL source ZIP is built from that patched tree and the exact
  embedded Web UI; the original uploaded archive remains the unmodified build
  input.

## Eta2 integration boundary

- The MCP settings page downloads and verifies a versioned ARM64 runtime, then
  installs it into the selected Linux environment. The runtime is not an APK
  asset. A Debian or Alpine setup step installs PostgreSQL and common
  command-line tools in that rootfs.
- ARTEX and PostgreSQL use Eta's tracked background jobs and foreground
  notification controls. Their data/config live under `/opt/eta-artex` outside
  the replaceable runtime directory, so binary updates preserve the database.
- The HTTP panel and traffic proxy bind to loopback. ARTEX keeps its
  own account setup, LLM configuration, scope controls and intercept workflow.
  Eta2 does not copy provider credentials, enable a scan, or expose the server
  to the LAN automatically.
- The runtime keeps upstream `start.sh`: ARTEX self-update stages a binary and
  exits with a restart code, so the supervisor must relaunch it. Eta2's
  versioned runtime updater remains available for full package/source updates.
- The optional ARTEX browser MCP / Chromium stack is not installed by default;
  Node is prepared through Eta's managed Linux tool when missing. Users can add
  heavier browser components only if they enable that ARTEX capability.

## Release-source checks

The extraction script rejects path traversal and symlinks, bounds archive
expansion, checks the upstream module/changelog version, and requires the
AGPL-3.0 license. The derived-source packager excludes downloaded dependency and
build-cache directories, rejects environment files other than documented
examples, and includes the built embedded Web UI. The build job executes the
supplied source without a `contents:write` token; a separate publisher job
uploads only the built runtime, manifest, checksum file, matching source ZIP
and both license texts.
