"""GitHub repository links (docs/05-ingestion.md section 4.8).

Uses the GitHub REST API: repository metadata (description, topics, stars, language, licence)
and the default-branch README as raw markdown, split by headings like docs.
`GITHUB_TOKEN` is optional (D15); without it GitHub allows 60 requests per hour per IP.
"""

from __future__ import annotations

import html
import os
import re
from urllib.parse import quote, urlsplit

import httpx

from hypermind_worker.extract import Extracted, Part, split_paragraphs, split_sections
from hypermind_worker.links import USER_AGENT, FetchError

API = "https://api.github.com"
TIMEOUT_S = 15
MAX_README_BYTES = 1_000_000
# GitHub's own rules for owner and repository names.
NAME = re.compile(r"^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$")
REPO = re.compile(r"^[A-Za-z0-9._-]{1,100}$")


def parse_repo_url(url: str) -> tuple[str, str]:
    parts = urlsplit(url)
    segs = [s for s in parts.path.split("/") if s]
    if (parts.hostname or "").lower().removeprefix("www.") != "github.com" or len(segs) < 2:
        raise FetchError("This is not a GitHub repository link", retryable=False)
    owner, repo = segs[0], segs[1].removesuffix(".git")
    if not NAME.match(owner) or not REPO.match(repo) or repo in (".", ".."):
        raise FetchError("This is not a GitHub repository link", retryable=False)
    return owner, repo


def _headers(accept: str) -> dict[str, str]:
    h = {"User-Agent": USER_AGENT, "Accept": accept, "X-GitHub-Api-Version": "2022-11-28"}
    token = os.environ.get("GITHUB_TOKEN", "").strip()
    if token:
        h["Authorization"] = f"Bearer {token}"
    return h


def _check(r: httpx.Response, what: str) -> None:
    if r.status_code == 404:
        raise FetchError(f"GitHub says this {what} does not exist or is private", retryable=False)
    if r.status_code in (403, 429) and (r.headers.get("x-ratelimit-remaining") == "0" or r.status_code == 429):
        raise FetchError("GitHub rate limit reached; will retry later", retryable=True)
    if r.status_code >= 500:
        raise FetchError("GitHub is not responding; will retry later", retryable=True)
    if r.status_code != 200:
        raise FetchError(f"GitHub answered {r.status_code}", retryable=False)


IMAGE = re.compile(r"!\[[^\]]*\]\([^)]*\)")
TAG = re.compile(r"<[^>]+>")
EMPTY_LINK = re.compile(r"\[\s*\]\([^)]*\)")  # what is left of a badge link once its image is gone


def clean_markdown(md: str) -> str:
    """Drop badge rows, images and HTML tags; they carry no searchable meaning."""
    out = []
    in_code = False
    for line in md.splitlines():
        if line.lstrip().startswith("```"):
            in_code = not in_code
            out.append(line)
            continue
        if in_code:
            out.append(line)
            continue
        text = html.unescape(EMPTY_LINK.sub("", TAG.sub("", IMAGE.sub("", line))))  # &middot; -> ·
        if not text.strip() and line.strip():  # badge rows, image-only lines, layout HTML
            continue
        out.append(text)
    return re.sub(r"\n{3,}", "\n\n", "\n".join(out)).strip()


def extract_repo(url: str, client: httpx.Client | None = None) -> Extracted:
    owner, repo = parse_repo_url(url)
    path = f"/repos/{quote(owner)}/{quote(repo)}"
    own = client is None
    client = client or httpx.Client(base_url=API, timeout=TIMEOUT_S, follow_redirects=True)
    try:
        try:
            r = client.get(path, headers=_headers("application/vnd.github+json"))
            _check(r, "repository")
            meta = r.json()
            rr = client.get(path + "/readme", headers=_headers("application/vnd.github.raw+json"))
        except httpx.HTTPError as e:
            raise FetchError("Could not reach GitHub; will retry later", retryable=True) from e
        readme = ""
        if rr.status_code == 200:
            readme = rr.content[:MAX_README_BYTES].decode("utf-8", errors="replace")
        elif rr.status_code != 404:  # 404 = repository has no README
            _check(rr, "README")
    finally:
        if own:
            client.close()

    full_name = meta.get("full_name") or f"{owner}/{repo}"
    facts = [f"GitHub repository {full_name}"]
    if meta.get("description"):
        facts.append(meta["description"])
    if meta.get("topics"):
        facts.append("Topics: " + ", ".join(meta["topics"]))
    extra = [f"{k}: {v}" for k, v in (("Language", meta.get("language")),
                                       ("Licence", (meta.get("license") or {}).get("spdx_id")),
                                       ("Stars", meta.get("stargazers_count")),
                                       ("Homepage", meta.get("homepage"))) if v not in (None, "", "NOASSERTION")]
    if meta.get("archived"):
        extra.append("Archived (read-only)")
    parts = [Part("body", "\n".join(facts + extra))]
    text = clean_markdown(readme)
    for heading, body in split_sections(text):
        parts += [Part("doc_section", piece, heading) for piece in split_paragraphs(body)]
    has_readme = len(parts) > 1
    published = (meta.get("pushed_at") or "")[:10] or None
    return Extracted(
        "repo",
        f"{full_name}: {meta['description']}" if meta.get("description") else full_name,
        (meta.get("owner") or {}).get("login") or owner,
        published,
        parts,
        "full" if has_readme else "partial",
        None if has_readme else "This repository has no README; saved its description and topics",
    )
