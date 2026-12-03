# ADR 0004 — Bazel (Bzlmod) as the build system

- **Status:** Accepted (2026-12-03)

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
(`Cargo.lock`, `uv.lock` → `requirements.lock`, `pnpm-lock.yaml`, `maven_install.json`).

Builds run on macOS or Linux; Windows members use WSL2.

## Pinned versions

To be filled at setup (do not guess — take them from registry.bazel.build):

| Module | Version |
|--------|---------|
| Bazel (`.bazelversion`) | |
| rules_rust | |
| rules_python | |
| aspect_rules_js | |
| aspect_rules_ts | |
| rules_kotlin | |
| rules_android | |
| rules_jvm_external | |
| rules_apple | |
| rules_swift | |
| apple_support | |
| rules_xcodeproj | |

## Consequences

- Positive: one build/test entry point, hermetic and cached builds, one CI command.
- Negative: setup time in a 15-hour event; native Python wheels and iOS extensions are
  the riskiest parts.
- **Fallback rule:** a member blocked > 60 minutes by Bazel continues with the native tool
  for the hackathon (11 §6).
