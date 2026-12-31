# Agent speed, Skydive, and compact-policy references

Reviewed on 2026-12-31 for the requests to compare DSH Go, DSDiveX, skyphone, and `unitree/365b.py`.

## Comparison

| Project | What it does | Useful ideas for Eta | Limits before applying it |
| --- | --- | --- | --- |
| [DSH Go](https://github.com/ccch1mneyyy/dsh-Go) | Its 2.3.3 Android release describes Skydive with a selectable background display, floating preview, app search, permission controls, connection status, and an in-page preview fallback. | Keep the existing virtual-display path as the default when it is available; make the active display and selected app visible; report when launch or preview fails; keep an in-page recovery view when the overlay is unavailable. | Eta has a virtual-display controller and GUI tools, but this workspace does not contain DSH Go's Skydive transport. Adding the realtime service would be a new protocol/backend, not a small optimization to existing Android UI automation. |
| [DSDiveX](https://github.com/FangKuaiAAA/DSDiveX) | The inspected README describes a desktop GUI agent. Its reported speed comes from a short action DSL, small bounded outputs, limited context, streaming actions, and explicit `maybe_done` / `may_wait` state hints. | Measure the full action loop; keep tool responses compact; send deterministic actions directly to local tools; stop after completion and wait for UI changes instead of repeatedly acting. | The repository currently describes macOS and Windows helpers, not an Android implementation. The sub-second figures are project-reported and are not a measured Eta baseline. Disabling model reasoning or batching actions can make mistakes harder to catch. |
| [skyphone](https://github.com/qybaihe/skyphone) | Its current README advertises a standalone Android app and a Rust CLI for streaming phone media to Skydive. The documented design includes hardware video encoding, direct RTP packetization, geometry snapshots, and bounded reconnect attempts. | Treat screen geometry as one atomic snapshot across logical, encoded, and physical pixels; use bounded exponential reconnect; separate transport, capture, coordinate mapping, and input injection so each can be measured independently. | Its live Skydive endpoint, login requirements, and Android capture/control path differ from Eta's provider-configurable Agent Runtime and virtual-display commands. The published latency/CPU numbers are not a direct comparison with Eta. |
| [beating-neural-nets](https://github.com/Trinkle23897/beating-neural-nets) and [`unitree/365b.py`](https://github.com/Trinkle23897/beating-neural-nets/blob/main/unitree/365b.py) | A small policy for one Unitree hand simulation. The project reports 913 successes in 1,024 randomized drops for that controller and supplies a repeatable evaluator. | Optimize against a stated metric, use fixed workloads/seeds, compare a baseline and candidate, test a changed input distribution, and keep the smallest policy that meets the measured target. | The 365-byte program encodes a specific robot's joint poses and simulation assumptions. Its minified one-line form is not a maintainable Android/Agent coding style and cannot be transplanted into Eta. |

## Eta findings and decisions

- Eta already has `VirtualDisplayController`, virtual-display lifecycle tracking, and direct device actions. The code search found no Skydive WebRTC session or `computer.*` data-channel implementation.
- DSH Go's latest release notes and skyphone's README support borrowing operational ideas, but do not establish that their reported speed will transfer to Eta. The next useful comparison is an Eta baseline: app launch, screenshot/observation, model round trip, action dispatch, and post-action verification measured separately.
- The four composer optimization presets now insert a compact request into the draft. They ask the Agent to measure first, reduce only proven dead/duplicate code, turn the regression ledger into tests, and label proof evidence honestly. Selecting a preset does not send it.
- The project can adopt the geometry-snapshot invariant and capped reconnect policy without adopting a new Skydive endpoint. A Skydive transport should be considered separately after an Eta-owned protocol/backend boundary and a real-device latency, lifecycle, and foreground-isolation test plan exist.

## Unbounded background work

Eta already retries eligible model transport failures up to eight times with exponential delay capped at 30 seconds, and reattaches to Runtime runs that are still active when the app process returns. It records interrupted runs, but does not replay an interrupted tool call. That is deliberate: replaying a tap, delete, install, or shell command can repeat a side effect whose completion is unknown.

An Android app cannot promise an unlimited run: the OS may stop a process, the provider may throttle or deny requests, and an unbounded model loop can continue spending tokens or changing files without progress. A usable unattended mode needs a user-visible foreground notification and stop action, durable checkpoints, retry/backoff limits, a token/time/step budget, no-progress detection, and a resume path that asks the model to inspect state before acting. “No configured budget” must not silently mean an infinite loop. This review records the constraint; it does not add a background loop.

## Sources

- DSH Go release notes: https://github.com/ccch1mneyyy/dsh-Go/releases
- DSH Go source/repository overview and license: https://github.com/ccch1mneyyy/dsh-Go
- DSDiveX design and reported measurements: https://github.com/FangKuaiAAA/DSDiveX
- skyphone architecture and Android mode: https://github.com/qybaihe/skyphone
- `365b.py`: https://github.com/Trinkle23897/beating-neural-nets/blob/main/unitree/365b.py
- benchmark project and evaluator description: https://trinkle23897.github.io/beating-neural-nets/
