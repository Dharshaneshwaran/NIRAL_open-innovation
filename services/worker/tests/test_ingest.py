import pytest

from hypermind_worker.jobs import extract_skill, note_title
from hypermind_worker.extract import classify_html, split_paragraphs, split_sections
from hypermind_worker.links import FetchError, assert_public_host, classify_url, normalize_url, url_hash


@pytest.mark.parametrize(
    "raw, expected",
    [
        ("https://WWW.Example.com/a/b/?utm_source=x&id=3#frag", "https://example.com/a/b?id=3"),
        ("https://www.instagram.com/reel/ABC123/?igsh=xyz", "https://instagram.com/reel/ABC123"),
        ("http://example.com:80/", "http://example.com/"),
        ("https://example.com:8443/x", "https://example.com:8443/x"),
        ("  https://x.com/u/status/1?s=20&t=abc  ", "https://x.com/u/status/1"),
    ],
)
def test_normalize_url(raw, expected):
    assert normalize_url(raw) == expected


def test_normalize_rejects_non_http():
    with pytest.raises(ValueError):
        normalize_url("ftp://example.com/file")


def test_url_hash_is_sha256_hex():
    assert len(url_hash("https://example.com/")) == 64


@pytest.mark.parametrize(
    "url, expected",
    [
        ("https://instagram.com/reel/ABC", "reel"),
        ("https://instagram.com/instagram/reel/DgdXP7MBPFz", "reel"),
        ("https://youtube.com/watch?v=1", "video"),
        ("https://youtu.be/1", "video"),
        ("https://x.com/u/status/1", "social_post"),
        ("https://github.com/owner/repo", "repo"),
        ("https://github.com/owner/repo/issues", None),
        ("https://dev.to/user/my-post", "article"),
        ("https://example.com/paper.pdf", "document"),
        ("https://nextjs.org/docs/app/getting-started", "docs"),
        ("https://react.dev/learn", "docs"),
        ("https://docs.python.org/3/", "docs"),
        ("https://example.com/blog/post", None),
    ],
)
def test_classify_url(url, expected):
    assert classify_url(url) == expected


@pytest.mark.parametrize("host", ["localhost", "127.0.0.1", "10.0.0.5", "192.168.1.1", "169.254.169.254", "::1"])
def test_blocks_private_hosts(host):
    with pytest.raises(FetchError):
        assert_public_host(host)


def test_split_paragraphs_limits_and_overlap():
    paras = [f"Paragraph {i} " + "word " * 60 for i in range(10)]
    chunks = split_paragraphs("\n\n".join(paras), limit=800)
    assert len(chunks) > 1
    assert all(len(c) <= 800 for c in chunks)
    first_last = chunks[0].split("\n\n")[-1]
    assert chunks[1].startswith(first_last)  # one-paragraph overlap


def test_split_paragraphs_cuts_long_paragraph():
    chunks = split_paragraphs("Sentence one is here. " * 200, limit=500)
    assert all(len(c) <= 500 for c in chunks)


def test_split_sections_keeps_heading_path_and_code():
    md = "# Install\nintro\n## Manual\nrun:\n```\n# not a heading\nnpm i\n```\n# Next\nmore"
    secs = split_sections(md)
    assert secs[0] == ("Install", "intro")
    assert secs[1][0] == "Install > Manual" and "# not a heading" in secs[1][1]
    assert secs[2] == ("Next", "more")


def test_classify_html():
    assert classify_html('<meta property="og:type" content="article">', "") == "article"
    assert classify_html('<meta property="og:type" content="video.other">', "") == "video"
    assert classify_html("<html></html>", "word " * 300) == "article"
    assert classify_html("<html></html>", "short page") == "page"


def test_note_title():
    assert note_title("\n  Team rule: dark pages\nmore") == "Team rule: dark pages"
    long = note_title("word " * 40)
    assert long.endswith("…") and len(long) <= 81
    assert note_title("   ") is None


def test_extract_skill_sections():
    ex = extract_skill("# Ponytail\nUse for coming-soon pages.\n## Layout\nCentered hero.\n## Colors\nDark background.")
    assert ex.item_type == "skill" and ex.title == "Ponytail"
    assert [p.heading for p in ex.parts] == ["Ponytail", "Ponytail > Layout", "Ponytail > Colors"]
    assert all(p.kind == "skill_section" for p in ex.parts)
