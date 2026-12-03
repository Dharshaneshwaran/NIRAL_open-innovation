"""Loads the real models (downloads about 1.7 GB on first run). Skipped unless HYPERMIND_MODEL_TESTS=1."""

import os

import numpy as np
import pytest

pytestmark = pytest.mark.skipif(os.environ.get("HYPERMIND_MODEL_TESTS") != "1", reason="set HYPERMIND_MODEL_TESTS=1")


@pytest.fixture(scope="module")
def embedder():
    from hypermind_worker.embeddings import FastEmbedEmbedder

    return FastEmbedEmbedder()


def test_real_vectors_have_right_size_and_unit_length(embedder):
    out = embedder.embed_queries(["dark pricing cards", "install nextjs"], ["text", "image_text"])
    for kind, dim in (("text", 384), ("image_text", 768)):
        v = np.array(out[kind])
        assert v.shape == (2, dim)
        assert np.allclose(np.linalg.norm(v, axis=1), 1.0, atol=1e-5)


def test_similar_meaning_scores_higher(embedder):
    q, near, far = embedder.embed_queries(
        ["how do I start a next.js project", "Install Next.js with create-next-app", "high ponytail hairstyle steps"],
        ["text"],
    )["text"]
    assert np.dot(q, near) > np.dot(q, far)
