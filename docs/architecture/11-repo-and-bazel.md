# 11 — Repository Layout and Bazel

## 1. Monorepo layout

```
HyperMind/
├── MODULE.bazel                 # Bzlmod dependencies (versions pinned, see adr/0004-bazel.md)
├── .bazelversion                # pinned Bazel version
├── .bazelrc                     # shared flags (+ user.bazelrc, git-ignored)
├── BUILD.bazel
├── package.json                 # root JS workspace, package manager: bun
├── .env.example                 # variable names only; .env is git-ignored
├── .gitignore  .gitattributes
├── AGENTS.md                    # rules for OpenCode while building HyperMind itself
├── api/
│   └── openapi.yaml             # API contract (source of truth for all clients)
├── db/
│   └── migrations/              # 0001_init.sql, 0002_….sql
├── apps/
│   ├── ios/                     # Swift, SwiftUI, Share Extension
│   ├── android/                 # Kotlin, Compose, share intent
│   └── web/                     # React + Vite + TS
├── services/
│   ├── api/                     # Rust (Axum, sqlx, rmcp)  Cargo.toml + Cargo.lock
│   └── worker/                  # Python  pyproject.toml + uv.lock + requirements.lock
├── tools/                       # scripts: migrate, seed demo data, export openapi
└── docs/                        # all documentation
    ├── architecture/            # system architecture (this folder) + LaTeX PDF + ADRs
    ├── problem-statement/       # LaTeX problem statement + PDF
    └── research/                # research PDFs that led to the idea
```

## 2. Host requirements

| Builds | macOS (M5) | Linux | Windows |
|--------|-----------|-------|---------|
| iOS app | **Yes (only here)** — needs Xcode | No | No |
| Android app | Yes | Yes | Use WSL2 |
| Rust API | Yes | Yes | Yes (Developer Mode + `BAZEL_SH`, verified) |
| Python worker | Yes | Yes | Use WSL2 |
| Web app | Yes | Yes | Use WSL2 |

Windows: Bazel's documentation lists path-length limits (259 characters), symlink
permissions and MSYS path issues. Verified on the setup PC on 2026-12-03, native Windows works
for `//services/api` when **Developer Mode** is on (symlinks; without it crate_universe fails
with os error 1314) and `BAZEL_SH` points to Git's `bash.exe` (without it test analysis fails
with "No suitable shell toolchain found"). Example: `set BAZEL_SH=C:\Program Files\Git\bin\bash.exe`. With the API's TLS crates, the `ring` build script also exceeds the 260-character path limit under the default output root (C1083, path of 262 characters); fix per machine with `startup --output_user_root=C:/bz` in the git-ignored `user.bazelrc` (verified 2026-12-03).
WSL2 remains an option.

Other required tools per machine: Bazelisk (reads `.bazelversion`), Android SDK (+
`ANDROID_HOME`) for Android builders, Xcode for iOS, Node.js (or deno/bun) on the worker host for yt-dlp's YouTube support (no system ffmpeg: PyAV bundles it), and about
2 GB of disk on the worker host for the embedding models (ADR 0008).

## 3. MODULE.bazel (structure)

Versions are **not** written here on purpose: the owner pins the latest versions from the
Bazel Central Registry (registry.bazel.build) at setup and records them in ADR 0004.
Extension names/attributes below MUST be checked against each ruleset's docs at the pinned
version [VERIFY].

```starlark
module(name = "hypermind", version = "0.1.0")

# Languages / platforms
bazel_dep(name = "rules_rust", version = "<pin>")
bazel_dep(name = "rules_python", version = "<pin>")
bazel_dep(name = "aspect_rules_js", version = "<pin>")
bazel_dep(name = "aspect_rules_ts", version = "<pin>")
bazel_dep(name = "rules_kotlin", version = "<pin>")
bazel_dep(name = "rules_android", version = "<pin>")
bazel_dep(name = "rules_jvm_external", version = "<pin>")
bazel_dep(name = "rules_apple", version = "<pin>")
bazel_dep(name = "rules_swift", version = "<pin>")
bazel_dep(name = "apple_support", version = "<pin>")
bazel_dep(name = "rules_xcodeproj", version = "<pin>", dev_dependency = True)

# Rust crates from Cargo.lock
crate = use_extension("@rules_rust//crate_universe:extensions.bzl", "crate")
crate.from_cargo(
    name = "crates",
    cargo_lockfile = "//services/api:Cargo.lock",
    manifests = ["//services/api:Cargo.toml"],
)
use_repo(crate, "crates")

# Python wheels from a lock exported by uv
pip = use_extension("@rules_python//python/extensions:pip.bzl", "pip")
pip.parse(
    hub_name = "pypi",
    python_version = "<pin>",
    requirements_lock = "//services/worker:requirements.lock",
)
use_repo(pip, "pypi")

# npm packages: rules_js reads pnpm-lock.yaml, or yarn.lock / package-lock.json (converted).
# The team uses bun; see decision D20 in docs/15-open-decisions.md. Example with bun
# writing yarn.lock (`bun install --yarn`) [VERIFY - not tested]:
npm = use_extension("@aspect_rules_js//npm:extensions.bzl", "npm")
npm.npm_translate_lock(name = "npm", yarn_lock = "//:yarn.lock")   # or pnpm_lock = "//:pnpm-lock.yaml"
use_repo(npm, "npm")

# Maven artifacts for Android (Compose, OkHttp, kotlinx.serialization, …)
maven = use_extension("@rules_jvm_external//:extensions.bzl", "maven")
maven.install(artifacts = [ "<group:artifact:version>", ... ], lock_file = "//:maven_install.json")
use_repo(maven, "maven")
```

Python lock: `uv lock` is the source of truth; `uv export --format requirements-txt >
services/worker/requirements.lock` produces the file Bazel reads. Both are committed.

## 4. Targets

| Target | What |
|--------|------|
| `//services/api:api` | Rust binary (`rust_binary`) |
| `//services/api:api_test` | Rust tests |
| `//services/worker:worker` | Python binary (`py_binary`) — job loop + embed server |
| `//services/worker:worker_test` | Python tests (`py_test`) |
| `//apps/web:build` | Production bundle (Vite via rules_js) |
| `//apps/web:dev` | Vite dev server (`js_run_devserver`) [VERIFY] |
| `//apps/android:app` | APK |
| `//apps/ios:HyperMind` | iOS app (+ extension) |
| `//apps/ios:xcodeproj` | Generated Xcode project |
| `//services/api:api_test`, `//services/worker:worker_test` | Verified 2026-12-03 (worker test skipped on native Windows, see 15 V15) |

## 5. Common commands

```bash
bazel build //services/api:api
bazel run   //services/api:api
bazel run   //services/worker:worker
bazel test  //services/...
bazel run   //apps/web:dev
bazel build //apps/android:app && adb install -r bazel-bin/apps/android/app.apk
bazel mobile-install //apps/android:app            # [VERIFY with rules_android version]
bazel run   //apps/ios:xcodeproj                   # then open in Xcode on the Mac
bun --env-file=.env tools/migrate.ts    # migrations (not a Bazel target)
```

## 6. Known risks and the fallback rule

| Risk | Mitigation |
|------|------------|
| Native Python wheels (onnxruntime for fastembed, ctranslate2 for faster-whisper, numba for UMAP) under `rules_python` on different OS/CPU | Worker host is one platform (Linux x86_64 or macOS arm64); pin the platform in `pip.parse`; test in hour 1 |
| iOS Share Extension entitlements/App Groups under Bazel | No current public example found during research; test in hour 1–2 on the Mac |
| Compose + rules_kotlin compiler plugin setup | Start from rules_kotlin's Compose example |
| Vite under rules_js | Start from rules_js `examples/vite6` |

**Fallback rule (agreed by the team):** if a Bazel problem blocks a member for more than
60 minutes, that member continues with the platform's native tool (Xcode, Gradle, cargo,
uv, bun) for the hackathon, records the problem in `docs/15-open-decisions.md`, and the
Bazel target is fixed after the demo. The demo is never blocked by the build system.

## 7. Caching

Local disk cache in `.bazelrc` (`--disk_cache=~/.cache/bazel-disk`). Remote cache
[OPEN: none for the hackathon unless the team already has one].

## 8. Environment and secrets

- `.env` files are git-ignored; a committed `.env.example` lists every variable with no
  values.
- Variables: `DATABASE_URL`, `QDRANT_URL`, `QDRANT_API_KEY`, `NEON_AUTH_JWKS_URL`, `NEON_AUTH_ISSUER`, `STORAGE_*`,
  `INTERNAL_KEY`, `WORKER_URL`, `INSTAGRAM_COOKIES_FILE`, `GITHUB_TOKEN`, `LLM_PROVIDER`,
  `LLM_API_KEY` [names final once 15-open-decisions are resolved].
