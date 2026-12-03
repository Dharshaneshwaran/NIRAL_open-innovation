# ADR 0001 — Native iOS and Android apps plus a web app

- **Status:** Accepted (2026-12-03)
- **Deciders:** HyperMind team

## Context

Team members save content mostly from their phones (Instagram, X, Threads, Reddit apps).
The app must appear in the system share sheet on both iOS and Android. A cross-platform
option (Expo / React Native) was evaluated: `expo-share-intent` cannot run in Expo Go and
needs a development build; one codebase would cover both phones.

## Decision

Build native apps: Swift + SwiftUI (with a Share Extension) for iOS, Kotlin + Jetpack
Compose (with a share intent) for Android, and a React + Vite + TypeScript web app.

## Consequences

- Positive: first-class share sheet integration on both platforms; full control of
  extension behaviour; no cross-platform framework limits.
- Negative: two mobile codebases; iOS can only be built on macOS (the team's M5
  MacBook); more work in 15 hours. Mitigation: mobile apps keep a small scope
  (share, library, item, search); the full map visualizer lives on the web.
- All clients use one API contract (`api/openapi.yaml`).
