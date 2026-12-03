# services/worker

Python worker: job loop, extractors, embeddings (ADR 0008), writes to Neon and Qdrant (ADR 0007), map job and the internal embed server (role D). Spec: [docs/05-ingestion.md](../../docs/05-ingestion.md). Needs pyproject.toml, uv.lock and equirements.lock before the pip block in MODULE.bazel is enabled. Python version is decision D17.
