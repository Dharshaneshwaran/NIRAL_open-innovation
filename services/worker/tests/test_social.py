import httpx
import pytest

from hypermind_worker.links import FetchError
from hypermind_worker.social import extract_social, is_social

X_HTML = ('<blockquote class="twitter-tweet" data-dnt="true"><p lang="en" dir="ltr">Good UI is invisible.<br>'
          'Spacing &amp; contrast first.</p>&mdash; Jane (@jane) <a href="https://x.com/jane/status/1">April 23, 2026</a></blockquote>')
REDDIT_HTML = ('<blockquote class="reddit-embed-bq"><a href="https://www.reddit.com/r/UXDesign/comments/abc/x/">How do you '
               'review designs?</a><br> by <a href="https://www.reddit.com/user/sam/">sam</a> in '
               '<a href="https://www.reddit.com/r/UXDesign/">UXDesign</a></blockquote>')


def client(status: int, body: dict | None = None) -> httpx.Client:
    return httpx.Client(transport=httpx.MockTransport(lambda req: httpx.Response(status, json=body or {})))


def test_x_post_text_author_and_date():
    ex = extract_social("https://x.com/jane/status/1", client(200, {"html": X_HTML, "author_name": "Jane"}))
    assert ex.item_type == "social_post" and ex.extraction_status == "full"
    assert ex.parts[0].content == "Good UI is invisible.\nSpacing & contrast first."
    assert ex.title == "Good UI is invisible." and ex.author == "Jane" and ex.published_at == "April 23, 2026"


def test_x_post_that_is_only_a_link_is_partial():
    html = '<blockquote><p lang="zxx"><a href="https://t.co/abc">https://t.co/abc</a></p>&mdash; T <a href="#">May 1, 2026</a></blockquote>'
    ex = extract_social("https://x.com/t/status/2", client(200, {"html": html, "author_name": "T"}))
    assert ex.extraction_status == "partial" and ex.title == "Post by T" and ex.error


def test_reddit_title_subreddit_author_partial():
    ex = extract_social("https://www.reddit.com/r/UXDesign/comments/abc/x/",
                        client(200, {"title": "How do you review designs?", "author_name": "sam", "html": REDDIT_HTML}))
    assert ex.extraction_status == "partial" and ex.title == "How do you review designs?"
    assert "Posted in r/UXDesign" in ex.parts[0].content and "u/sam" in ex.parts[0].content


def test_deleted_reddit_post_fails_for_good():
    with pytest.raises(FetchError) as e:
        extract_social("https://www.reddit.com/r/a/comments/b/c/", client(200, {"title": "[deleted by user]", "html": ""}))
    assert not e.value.retryable


@pytest.mark.parametrize("status,retry", [(404, False), (403, False), (429, True), (503, True)])
def test_http_errors(status, retry):
    with pytest.raises(FetchError) as e:
        extract_social("https://x.com/a/status/1", client(status))
    assert e.value.retryable is retry


def test_is_social():
    assert is_social("https://x.com/a/status/1") and is_social("https://old.reddit.com/r/a/comments/b/c/")
    assert not is_social("https://instagram.com/p/abc") and not is_social("https://example.com")
