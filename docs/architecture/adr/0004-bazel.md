# ADR 0004 — Bazel (Bzlmod) as the build system

- **Status:** Accepted (2026-12-03); versions pinned 2026-12-02

## Context

The monorepo has five codebases in four languages (Swift, Kotlin, TypeScript, Rust,
Python). The team has prior Bazel experience. Research notes: Bazel on native Windows has
path-length and symlink limitations; React Native/Metro had symlink conflicts with Bazel
(not relevant now that the apps are native); rules_kotlin ships a Compose example;
rules_js ships a Vite + React example; no current public example of an iOS Share
Extension with App Groups under rules_apple was found.

## Decision

Use Bazel with Bzlmod (`MODULE.bazel`) and these rulesets: `rules_apple`, `rules_swift`,
`rules_xcodeproj` (dev), `apple_support`, `rules_android`, `rules_kotlin`,
`rules_jvm_external`, `aspect_rules_js`, `aspect_rules_ts`, `rules_rust`, `rules_python`.
Language-native lock files remain the source of truth for third-party packages
(`Cargo.lock`, `uv.lock` → `requirements.lock`, `bun.lock` / `yarn.lock` for the web app (see D20), `maven_install.json`).

Builds run on macOS or Linux; Windows members use WSL2.

## Pinned versions

Taken on 2026-12-02 from the Bazel Central Registry metadata
(`modules/<name>/metadata.json` in bazelbuild/bazel-central-registry: latest version that is
not yanked) and the Bazel GitHub releases page (latest release is the 9.3.3 patch LTS,
released 2026-11-19). Bazelisk latest release: v1.31.0.

| Module | Version |
|--------|---------|
| Bazel (`.bazelversion`) | 9.3.3 |
| rules_rust | 0.75.0 |
| rules_python | 2.5.2 |
| aspect_rules_js | 3.6.1 |
| aspect_rules_ts | 3.10.1 |
| rules_kotlin | 2.4.21 |
| rules_android | 0.8.2 |
| rules_jvm_external | 7.2 |
| rules_apple | 5.4.0 |
| rules_swift | 4.3.0 |
| apple_support | 2.13.0 |
| rules_xcodeproj | 4.1.0 (dev dependency) |

Not yet verified: whether these versions resolve together under Bazel 9.3.3. No Bazel
binary exists on the machine used for setup (Windows, no WSL). First check on macOS or
Linux: `bazel mod graph` (open item V23 in `docs/15-open-decisions.md`).

## JavaScript package manager

The team uses **bun** for JavaScript/TypeScript tooling. `aspect_rules_js` 3.6.1 reads
`pnpm-lock.yaml`, or `yarn.lock` / `package-lock.json` (converted internally); it has no
`bun.lock` support (checked in the rules_js source and docs on 2026-12-02; the
rules_js issue "Support for other runtimes like Bun" #1258 is still open). Whether
`bun install --yarn` output works with `npm_translate_lock(yarn_lock = ...)` is untested;
see decision D20.

## Consequences

- Positive: one build/test entry point, hermetic and cached builds, one CI command.
- Negative: setup time in a 15-hour event; native Python wheels and iOS extensions are
  the riskiest parts.
- **Fallback rule:** a member blocked > 60 minutes by Bazel continues with the native tool
  for the hackathon (11 §6).
