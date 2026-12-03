"""HyperMind Python worker (docs/05-ingestion.md).

Skeleton only: the internal HTTP app has `GET /healthz`. The job loop, extractors,
embeddings and `POST /internal/embed` are not implemented yet.
"""

import os

from fastapi import FastAPI

# Embedding models chosen in docs/architecture/adr/0008-embedding-models.md.
TEXT_MODEL = "ibm-granite/granite-embedding-small-english-r2"
IMAGE_MODEL = "google/siglip2-base-patch16-224"

app = FastAPI(title="hypermind-worker", docs_url=None, redoc_url=None, openapi_url=None)


@app.get("/healthz")
def healthz() -> dict[str, object]:
    """Process is up. Reports the configured model ids (no models are loaded yet)."""
    return {"status": "ok", "models": {"text": TEXT_MODEL, "image_text": IMAGE_MODEL}}


def main() -> None:
    import uvicorn

    # Internal service: bind to localhost by default (docs/architecture/04-api-spec.md section 4).
    host = os.environ.get("WORKER_HOST", "127.0.0.1")
    port = int(os.environ.get("WORKER_PORT", "8081"))
    uvicorn.run(app, host=host, port=port)
