"""Tests for the internal HTTP app. A fake embedder keeps these fast; test_models.py loads the real ones."""

import numpy as np
import pytest
from fastapi.testclient import TestClient

from hypermind_worker import MAX_CHARS, MAX_TEXTS, create_app
from hypermind_worker.embeddings import DIMS, IMAGE_MODEL, TEXT_MODEL, l2_normalize

KEY = "test-internal-key"


class FakeEmbedder:
    models = {"text": TEXT_MODEL, "image_text": IMAGE_MODEL}

    def embed_queries(self, texts, kinds):
        return {k: l2_normalize(np.ones((len(texts), DIMS[k]))).tolist() for k in kinds}


@pytest.fixture
def client():
    with TestClient(create_app(KEY, FakeEmbedder)) as c:
        yield c


def post(client, body, key=KEY):
    headers = {"X-Internal-Key": key} if key is not None else {}
    return client.post("/internal/embed", json=body, headers=headers)


def test_healthz_reports_models(client):
    res = client.get("/healthz")
    assert res.status_code == 200
    assert res.json() == {"status": "ok", "models": {"text": TEXT_MODEL, "image_text": IMAGE_MODEL}}


def test_embed_both_kinds_shape_and_models(client):
    res = post(client, {"texts": ["a", "b"], "kinds": ["text", "image_text"]})
    assert res.status_code == 200
    body = res.json()
    assert [len(v) for v in body["text"]] == [384, 384]
    assert [len(v) for v in body["image_text"]] == [768, 768]
    assert body["models"] == {"text": TEXT_MODEL, "image_text": IMAGE_MODEL}


def test_default_kind_is_text_only(client):
    body = post(client, {"texts": ["a"]}).json()
    assert set(body) == {"text", "models"}


@pytest.mark.parametrize("key", [None, "wrong", ""])
def test_rejects_missing_or_wrong_key(client, key):
    assert post(client, {"texts": ["a"]}, key=key).status_code == 401


@pytest.mark.parametrize(
    "body",
    [
        {"texts": []},
        {"texts": ["   "]},
        {"texts": ["x" * (MAX_CHARS + 1)]},
        {"texts": ["a"] * (MAX_TEXTS + 1)},
        {"texts": ["a"], "kinds": ["clip_text"]},
        {"texts": ["a"], "kinds": ["text", "text"]},
        {"texts": ["a"], "extra": 1},
    ],
)
def test_rejects_bad_input(client, body):
    assert post(client, body).status_code == 422


def test_requires_internal_key_config():
    with pytest.raises(ValueError):
        create_app("", FakeEmbedder)


def test_no_public_docs(client):
    assert client.get("/docs").status_code == 404
    assert client.get("/openapi.json").status_code == 404


def test_l2_normalize_rejects_zero_vector():
    with pytest.raises(ValueError):
        l2_normalize(np.zeros((1, 3)))


if __name__ == "__main__":
    import sys

    sys.exit(pytest.main([__file__, "-q"]))
