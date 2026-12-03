from fastapi.testclient import TestClient

from hypermind_worker import IMAGE_MODEL, TEXT_MODEL, app


def test_healthz_reports_models() -> None:
    res = TestClient(app).get("/healthz")
    assert res.status_code == 200
    assert res.json() == {"status": "ok", "models": {"text": TEXT_MODEL, "image_text": IMAGE_MODEL}}


def test_no_public_docs() -> None:
    assert TestClient(app).get("/docs").status_code == 404


if __name__ == "__main__":
    import sys

    import pytest

    sys.exit(pytest.main([__file__, "-q"]))
