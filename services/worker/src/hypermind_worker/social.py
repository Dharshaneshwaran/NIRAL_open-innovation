"""X (Twitter) and Reddit post links (docs/05-ingestion.md section 4.6).

Both sites block anonymous page fetches, so this uses their public oEmbed endpoints:
- X: publish.twitter.com/oembed returns the post text, author and date.
- Reddit: reddit.com/oembed returns the title, subreddit and author, but not the post body;
  the body needs Reddit's OAuth API (an app registered by the team), so Reddit posts are `partial`.
"""

from __future__ import annotations

import html as html_lib
import re
from urllib.parse import urlsplit

import httpx

from hypermind_worker.extract import Extracted, Part
from hypermind_worker.links import USER_AGENT, FetchError

TIMEOUT_S = 15
X_HOSTS = {"x.com", "twitter.com", "mobile.twitter.com"}
X_OEMBED = "https://publish.twitter.com/oembed"
REDDIT_OEMBED = "https://www.reddit.com/oembed"


def host_of(url: str) -> str:
    return (urlsplit(url).hostname or "").lower().removeprefix("www.")


def is_social(url: str) -> bool:
    h = host_of(url)
    return h in X_HOSTS or h == "reddit.com" or h.endswith(".reddit.com")


def _text(fragment: str) -> str:
    fragment = re.sub(r"<br\s*/?>", "\n", fragment, flags=re.I)
    return html_lib.unescape(re.sub(r"<[^>]+>", "", fragment)).strip()


def _get(client: httpx.Client, url: str, params: dict) -> dict:
    try:
        r = client.get(url, params=params, headers={"User-Agent": USER_AGENT})
    except httpx.HTTPError as e:
        raise FetchError("Could not reach the site; will retry later", retryable=True) from e
    if r.status_code == 404:
        raise FetchError("This post does not exist, was deleted or is private", retryable=False)
    if r.status_code == 429 or r.status_code >= 500:
        raise FetchError("The site is busy; will retry later", retryable=True)
    if r.status_code != 200:
        raise FetchError(f"The site answered {r.status_code}", retryable=False)
    try:
        return r.json()
    except ValueError as e:
        raise FetchError("The site sent an unreadable answer", retryable=True) from e


def extract_x(url: str, client: httpx.Client) -> Extracted:
    data = _get(client, X_OEMBED, {"url": url, "omit_script": "true", "dnt": "true"})
    block = data.get("html") or ""
    m = re.search(r"<p[^>]*>(.*?)</p>", block, re.S)
    text = _text(m.group(1)) if m else ""
    date = re.findall(r"<a [^>]*>([^<]+)</a>\s*</blockquote>", block)
    author = data.get("author_name") or None
    # A post that is only a link (t.co) carries no text of its own.
    only_link = not re.sub(r"https?://t\.co/\S+", "", text).strip()
    parts = [Part("body", text)] if text else []
    title = (text.splitlines()[0][:120] if text and not only_link else None) or (f"Post by {author}" if author else "Post on X")
    return Extracted("social_post", title, author, date[-1] if date else None, parts,
                     "partial" if only_link else "full",
                     "This post is only a link; open it to see what it points to" if only_link else None)


def extract_reddit(url: str, client: httpx.Client) -> Extracted:
    data = _get(client, REDDIT_OEMBED, {"url": url})
    title = (data.get("title") or "").strip()
    if not title or title == "[deleted by user]":
        raise FetchError("This Reddit post was deleted or is private", retryable=False)
    block = data.get("html") or ""
    sub = re.search(r"reddit\.com/(r/[A-Za-z0-9_]+)/?\"", block)
    author = (data.get("author_name") or "").strip() or None
    facts = [title] + ([f"Posted in {sub.group(1)}"] if sub else []) + ([f"by u/{author}"] if author else [])
    return Extracted("social_post", title, author, None, [Part("body", "\n".join(facts))], "partial",
                     "Reddit only shares the title without an API key; the post text was not saved")


def extract_social(url: str, client: httpx.Client | None = None) -> Extracted:
    own = client is None
    client = client or httpx.Client(timeout=TIMEOUT_S, follow_redirects=True)
    try:
        return extract_x(url, client) if host_of(url) in X_HOSTS else extract_reddit(url, client)
    finally:
        if own:
            client.close()
