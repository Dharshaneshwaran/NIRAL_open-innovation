import httpx
import pytest

from hypermind_worker.github import clean_markdown, extract_repo, parse_repo_url
from hypermind_worker.links import FetchError, classify_url

META = {
    "full_name": "lucasmarkes/hairline",
    "description": "Isometric line figures that answer the pointer.",
    "topics": ["react", "svg"],
    "language": "TypeScript",
    "license": {"spdx_id": "MIT"},
    "stargazers_count": 4405,
    "homepage": "https://hairline.lucasmarkes.com",
    "owner": {"login": "lucasmarkes"},
    "pushed_at": "2026-11-30T10:00:00Z",
}
README = """<p align="center"><img src="logo.svg"></p>

[![npm](https://img.shields.io/npm/v/x.svg)](https://npm.im/x)

# Hairline

Thirty-three isometric line figures for empty states.

## Install

```bash
bun add @lucasmarkes/hairline
```

## Usage

Import a figure and render it <b>inside</b> a card.
"""


def client(routes: dict[str, httpx.Response]) -> httpx.Client:
    seen = []

    def handler(req: httpx.Request) -> httpx.Response:
        seen.append(req)
        return routes.get(req.url.path, httpx.Response(404))

    c = httpx.Client(base_url="https://api.github.com", transport=httpx.MockTransport(handler))
    c.seen = seen  # type: ignore[attr-defined]
    return c


def test_repo_metadata_and_readme_sections():
    c = client({"/repos/lucasmarkes/hairline": httpx.Response(200, json=META),
                "/repos/lucasmarkes/hairline/readme": httpx.Response(200, text=README)})
    ex = extract_repo("https://github.com/lucasmarkes/hairline", c)
    assert ex.item_type == "repo" and ex.extraction_status == "full"
    assert ex.title == "lucasmarkes/hairline: Isometric line figures that answer the pointer."
    assert ex.author == "lucasmarkes" and ex.published_at == "2026-11-30"
    body = ex.parts[0]
    assert body.kind == "body" and "Topics: react, svg" in body.content and "Licence: MIT" in body.content
    sections = {p.heading: p.content for p in ex.parts[1:]}
    assert all(p.kind == "doc_section" for p in ex.parts[1:])
    assert any("Install" in (h or "") and "bun add @lucasmarkes/hairline" in t for h, t in sections.items())
    text = " ".join(sections.values())
    assert "shields.io" not in text and "<img" not in text and "<b>" not in text and "inside" in text
    # The raw README media type was requested.
    assert c.seen[1].headers["accept"] == "application/vnd.github.raw+json"


def test_repo_without_readme_is_partial():
    c = client({"/repos/a/b": httpx.Response(200, json={"full_name": "a/b", "description": None})})
    ex = extract_repo("https://github.com/a/b", c)
    assert ex.extraction_status == "partial" and ex.title == "a/b" and ex.error


def test_missing_repo_is_permanent_and_rate_limit_is_retryable():
    with pytest.raises(FetchError) as e:
        extract_repo("https://github.com/a/missing", client({}))
    assert not e.value.retryable
    limited = client({"/repos/a/b": httpx.Response(403, headers={"x-ratelimit-remaining": "0"})})
    with pytest.raises(FetchError) as e:
        extract_repo("https://github.com/a/b", limited)
    assert e.value.retryable


@pytest.mark.parametrize("url", ["https://gitlab.com/a/b", "https://github.com/a", "https://github.com/../x",
                                 "https://github.com/a/b%2F..", "https://github.com/-bad/x"])
def test_rejects_non_repo_urls(url):
    with pytest.raises(FetchError):
        parse_repo_url(url)


def test_parse_strips_git_suffix_and_extra_path():
    assert parse_repo_url("https://github.com/DietrichGebert/ponytail.git") == ("DietrichGebert", "ponytail")
    assert parse_repo_url("https://www.github.com/o/r/tree/main/src") == ("o", "r")


def test_classify_repo_url():
    assert classify_url("https://github.com/DietrichGebert/ponytail") == "repo"


def test_clean_markdown_keeps_code_blocks():
    md = "```html\n<div>keep</div>\n```\n<div>drop</div>"
    out = clean_markdown(md)
    assert "<div>keep</div>" in out and "drop" in out and "<div>drop" not in out


def test_clean_markdown_drops_badge_rows():
    md = "[![npm](https://img.shields.io/x.svg)](https://npmjs.com/x) [![ci](b.svg)](ci.yml)\nText [link](https://a.b) stays."
    out = clean_markdown(md)
    assert "[](" not in out and "npmjs" not in out and "Text [link](https://a.b) stays." in out


@pytest.mark.parametrize("status", [500, 502, 503])
def test_github_outage_is_retryable(status):
    with pytest.raises(FetchError) as e:
        extract_repo("https://github.com/a/b", client({"/repos/a/b": httpx.Response(status)}))
    assert e.value.retryable


def test_network_error_is_retryable():
    def boom(req):
        raise httpx.ConnectError("down")

    c = httpx.Client(base_url="https://api.github.com", transport=httpx.MockTransport(boom))
    with pytest.raises(FetchError) as e:
        extract_repo("https://github.com/a/b", c)
    assert e.value.retryable


def test_clean_markdown_decodes_html_entities_outside_code():
    out = clean_markdown("-53% code &middot; -41% time &amp; more\n```\na &amp;&amp; b\n```\n")
    assert "-53% code · -41% time & more" in out and "a &amp;&amp; b" in out
