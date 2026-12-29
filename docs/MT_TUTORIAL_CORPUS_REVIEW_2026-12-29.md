# MT / Android reverse-engineering tutorial corpus review

Inspected the user-supplied archive index and selected MT/Smali/Xposed tutorial samples in `mt精华帖（MT论坛全量400 看雪100共50.zip.txt`.

## Archive and coverage

- ZIP is 3,584,892 bytes; SHA-256 `0468b7e3e43b90deb0e81c3ab538637cd6b672c68f405d79624fa8ce0de87d96`.
- It contains 512 Markdown posts plus a readme (7,646,690 uncompressed bytes): 409 MT forum posts and 103 other-forum posts.
- The supplied readme marks 447 posts as having usable steps or technical explanation, 30 as tool/product introductions, 27 as video/link-only records, 6 as incomplete, and 2 as reusable code/configuration snippets.
- Topics range from MT Manager basics, regex, APK/Manifest/resources, Dalvik/Smali, Xposed, DexKit and Frida through payment/paid-feature bypasses, signature/auth checks, anti-detection, kernel/root escalation, malware and game cheating.

## What Eta2 adopts

Eta2 already has `mt-mcp-apk-analyzer`, `android-reverse-engineering`,
`smali-repack`, and `xposed-module-builder`. The corpus review updates their
handoff boundaries instead of copying a second reverse-engineering engine:

- Added `mt-manager-safe-analysis`, with original short references for APK
  triage, MT Manager/DEX search, Smali reading, and migrating legacy module
  examples to Eta2's API 102 and DexKit 2.3.1 workflow.
- Added `android-own-app-screen-capture-test`, which treats a self-owned Demo as
  a normal Debug-build compatibility test and leaves the Release
  `FLAG_SECURE` behavior intact.
- Updated the Xposed builder to route self-owned capture tests to the dedicated
  Skill and keep generated module scope on the selected self-owned or authorized
  package.
- Kept source titles and URLs as attribution. The new references are summaries
  written for Eta2, not copies of forum posts.

## Content left out

The source archive's “official highlight” label is not itself an authorization
or quality check. Eta2 does not bundle the full corpus: that would add a large
unfiltered post collection to the app and expose every future task to unrelated
instructions. Skills specifically omit tutorials for paid-feature/inner
purchase, DRM, account or signature-control bypass, credential extraction,
anti-detection evasion, malware operation, and third-party privacy protection.
Posts marked video/link-only or incomplete remain leads, not verified
step-by-step guidance.

New Skills load their references on demand; unrelated post text is not injected
into model requests.
