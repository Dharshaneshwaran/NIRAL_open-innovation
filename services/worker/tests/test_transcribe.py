from pathlib import Path

import httpx
import pytest

from hypermind_worker import media
from hypermind_worker.media import words_to_cues


def w(text, start, end, kind="word"):
    return {"text": text, "start": start, "end": end, "type": kind}


def sp():
    return {"text": " ", "type": "spacing"}


def test_words_split_into_sentence_cues_with_ms_times():
    words = [w("Hello", 0.0, 0.4), sp(), w("there.", 0.5, 0.9), sp(), w("Next", 1.0, 1.3), sp(), w("one?", 1.4, 1.8)]
    cues = words_to_cues(words)
    assert [(c.start_ms, c.end_ms, c.text) for c in cues] == [(0, 900, "Hello there."), (1000, 1800, "Next one?")]


def test_long_pause_starts_a_new_cue_and_audio_events_are_skipped():
    words = [w("one", 0.0, 0.3), sp(), w("(music)", 0.4, 3.0, "audio_event"), sp(), w("two", 3.0, 3.2)]
    assert [c.text for c in words_to_cues(words)] == ["one", "two"]


def test_tamil_text_is_kept_as_is():
    cues = words_to_cues([w("கோச்சை.", 0.0, 0.6)])
    assert cues[0].text == "கோச்சை."


def test_provider_falls_back_to_whisper_when_elevenlabs_fails(monkeypatch, tmp_path: Path):
    f = tmp_path / "a.mp4"
    f.write_bytes(b"x")
    monkeypatch.setenv("TRANSCRIBE_PROVIDER", "elevenlabs")
    monkeypatch.setenv("ELEVENLABS_API_KEY", "test")

    def boom(path, client=None):
        raise RuntimeError("ElevenLabs speech-to-text answered 401: missing permission")

    monkeypatch.setattr(media, "transcribe_elevenlabs", boom)
    monkeypatch.setattr(media, "transcribe_whisper", lambda path: [media.Cue(0, 1000, "from whisper")])
    cues, engine = media.transcribe(f)
    assert engine == "whisper" and cues[0].text == "from whisper"


def test_elevenlabs_request_and_error(monkeypatch, tmp_path: Path):
    f = tmp_path / "a.mp4"
    f.write_bytes(b"x")
    monkeypatch.setenv("ELEVENLABS_API_KEY", "k")
    seen = {}

    def handler(req: httpx.Request):
        seen["key"], seen["body"] = req.headers["xi-api-key"], req.content
        return httpx.Response(200, json={"words": [w("Hi.", 0.0, 0.2)]})

    cues = media.transcribe_elevenlabs(f, httpx.Client(transport=httpx.MockTransport(handler)))
    assert seen["key"] == "k" and b"scribe_v2" in seen["body"] and cues[0].text == "Hi."
    with pytest.raises(RuntimeError):
        media.transcribe_elevenlabs(f, httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(401, text="no"))))


def test_default_provider_is_whisper(monkeypatch, tmp_path: Path):
    monkeypatch.delenv("TRANSCRIBE_PROVIDER", raising=False)
    monkeypatch.setattr(media, "transcribe_whisper", lambda path: [])
    assert media.transcribe(tmp_path / "a.mp4") == ([], "whisper")


def test_has_audio_on_a_file_without_sound(tmp_path: Path):
    import av
    p = tmp_path / "silent.mp4"
    with av.open(str(p), "w") as out:  # 1 video frame, no audio stream
        s = out.add_stream("mpeg4", rate=1)
        s.width = s.height = 16
        import numpy as np
        frame = av.VideoFrame.from_ndarray(np.zeros((16, 16, 3), dtype=np.uint8), format="rgb24")
        for packet in s.encode(frame):
            out.mux(packet)
        for packet in s.encode():
            out.mux(packet)
    assert media.has_audio(p) is False


def test_has_video_finds_formats_in_carousel_entries():
    assert media._has_video({"formats": [{"url": "x"}]})
    assert media._has_video({"_type": "playlist", "entries": [{"formats": []}, {"url": "v.mp4"}]})
    assert not media._has_video({"_type": "playlist", "entries": [{"formats": []}]})  # photos only
    assert not media._has_video({})
