"""Tests for the launch-link tool. No network: every opener is a fake."""

from __future__ import annotations

import http.client
import io
import json
import sys
import urllib.error
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT))

from modetest import launch_mode as lm  # noqa: E402

FIXTURE = ROOT / "app" / "src" / "test" / "resources" / "launch_request.txt"
PARITY_TOKEN = "PARITY_TOKEN"


class FakeResponse(io.BytesIO):
    def __init__(self, status: int, body: str):
        super().__init__(body.encode("utf-8"))
        self.status = status

    def __enter__(self):
        return self

    def __exit__(self, *args):
        self.close()
        return False


class Recorder:
    """A fake opener that records what was sent and answers with one body."""

    def __init__(self, status: int = 200, body: str = '{"status":"notified"}', payload: object = None):
        self.status = status
        self.body = body
        self.payload = payload
        self.requests: list = []

    def __call__(self, request, timeout=None):
        self.requests.append(request)
        if self.payload is not None:
            return FakeResponse(200, json.dumps(self.payload))
        return FakeResponse(self.status, self.body)


def args(**kwargs):
    base = {"mode": None, "team": None, "island": None, "session": None, "dry": False, "list": False}
    base.update(kwargs)
    return type("Args", (), base)()


# The table -------------------------------------------------------------------


def test_the_table_has_every_required_mode_and_code():
    codes = {mode.key: mode.codes for mode in lm.MODES}
    assert codes["br"] == {
        "solo": "experience_br",
        "duo": "experience_br",
        "squad": "experience_br",
    }
    assert codes["zero-build"] == {
        "solo": "playlist_nobuildbr_solo",
        "duo": "playlist_nobuildbr_duo",
        "squad": "playlist_nobuildbr_squad",
    }
    assert codes["reload"] == {"solo": "experience_reload"}
    assert codes["blitz"] == {
        "solo": "playlist_forbiddenfruitnobuildbrsolo",
        "duo": "playlist_forbiddenfruitnobuildbrduo",
        "squad": "playlist_forbiddenfruitnobuildbrsquad",
    }


def test_resolve_picks_the_code_for_the_mode_and_team():
    assert lm.resolve("zero-build", "squad", None) == (
        "playlist_nobuildbr_squad",
        "Zero Build",
        "squad",
    )
    assert lm.resolve("blitz", "duo", None) == (
        "playlist_forbiddenfruitnobuildbrduo",
        "Blitz Royale",
        "duo",
    )
    # Solo is the default when --team is left out.
    assert lm.resolve("br", None, None) == ("experience_br", "Battle Royale", "solo")


def test_island_code_is_passed_through_as_given():
    assert lm.resolve(None, None, "4059-2791-0712") == ("4059-2791-0712", "island", "")
    assert lm.resolve(None, None, "experience_brotherbouquet") == (
        "experience_brotherbouquet",
        "island",
        "",
    )


def test_island_cannot_be_mixed_with_mode_or_team():
    with pytest.raises(lm.ToolError, match="cannot be used with"):
        lm.resolve("br", None, "4059-2791-0712")
    with pytest.raises(lm.ToolError, match="cannot be used with"):
        lm.resolve(None, "duo", "4059-2791-0712")


def test_unknown_mode_and_team_are_refused():
    with pytest.raises(lm.ToolError, match="unknown mode 'creative'"):
        lm.resolve("creative", None, None)
    with pytest.raises(lm.ToolError, match="unknown team 'trio'"):
        lm.resolve("br", "trio", None)


def test_no_mode_and_no_island_is_refused():
    with pytest.raises(lm.ToolError, match="give --mode"):
        lm.resolve(None, None, None)


# The team-size refusal -------------------------------------------------------


def test_a_team_the_mode_does_not_offer_is_refused_by_the_live_maximum():
    # Blitz solo reports maxTeamSize 1: duo and squad must be refused.
    with pytest.raises(lm.ToolError, match="offers teams up to 1, and duo needs 2"):
        lm.check_team("duo", 1, "Blitz Royale")
    with pytest.raises(lm.ToolError, match="offers teams up to 1, and squad needs 4"):
        lm.check_team("squad", 1, "Blitz Royale")
    # Nothing to check without a team, and a team within the maximum is fine.
    lm.check_team("", 1, "island")
    lm.check_team("squad", 4, "Battle Royale")


def test_live_maximum_team_size_is_read_from_the_links_reply():
    recorder = Recorder(payload={"metadata": {"matchmakingV2": {"maxTeamSize": 2}}})
    assert lm.fetch_max_team_size("playlist_nobuildbr_duo", "TOKEN", recorder) == 2
    assert recorder.requests[0].full_url == (
        "https://links-public-service-live.ol.epicgames.com/links/api/fn/mnemonic/playlist_nobuildbr_duo"
    )
    assert recorder.requests[0].get_header("Authorization") == "bearer TOKEN"


def test_a_missing_maximum_is_refused_instead_of_guessed():
    recorder = Recorder(payload={"metadata": {"matchmaking": {"override_playlist": "x"}}})
    with pytest.raises(lm.ToolError, match="did not report matchmakingV2.maxTeamSize"):
        lm.fetch_max_team_size("playlist_unknown", "TOKEN", recorder)


# The request ----------------------------------------------------------------


def test_the_request_line_headers_and_body_are_exact():
    request = lm.LaunchRequest("playlist_forbiddenfruitnobuildbrsolo", "TOKEN")
    assert request.path == "/api/content/v2/launch/link/playlist_forbiddenfruitnobuildbrsolo"
    assert request.headers() == [
        ("Authorization", "bearer TOKEN"),
        ("Content-Type", "application/json"),
        ("User-Agent", "python-requests/2.34.2"),
        ("Accept", "*/*"),
        ("Accept-Encoding", "gzip, deflate"),
        ("Connection", "keep-alive"),
        ("Content-Length", "2"),
    ]
    assert request.render().split("\n\n")[-1] == "{}"


def test_the_body_is_the_same_two_bytes_on_every_run():
    first = lm.LaunchRequest("experience_br", "TOKEN")
    second = lm.LaunchRequest("playlist_nobuildbr_squad", "TOKEN")
    assert first.render().endswith("\n\n{}")
    assert second.render().endswith("\n\n{}")
    assert lm.BODY.encode("utf-8") == b"{}"


def test_the_rendered_request_matches_the_app_fixture_character_for_character():
    rendered = lm.LaunchRequest("playlist_nobuildbr_solo", PARITY_TOKEN).render()
    assert FIXTURE.read_text(encoding="utf-8") == rendered


def test_the_code_is_percent_encoded_in_the_path():
    request = lm.LaunchRequest("weird code/with?chars", "TOKEN")
    assert request.path == "/api/content/v2/launch/link/weird%20code%2Fwith%3Fchars"


# The command ----------------------------------------------------------------


def write_session(tmp_path: Path) -> Path:
    file = tmp_path / "session.json"
    file.write_text(json.dumps({"access_token": "TOKEN"}), encoding="utf-8")
    return file


def test_an_island_run_skips_the_team_size_lookup(tmp_path, monkeypatch, capsys):
    session = write_session(tmp_path)

    def boom(*_args, **_kwargs):
        raise AssertionError("an island code must not need a links lookup")

    monkeypatch.setattr(lm, "fetch_max_team_size", boom)
    monkeypatch.setattr(lm, "send", lambda _request: (200, '{"status":"notified"}'))
    code = lm.main(["--island", "4059-2791-0712", "--session", str(session)])
    out = capsys.readouterr().out
    assert code == 0
    assert "link code: 4059-2791-0712" in out
    assert "maximum team size" not in out
    assert "Epic told the game to switch" in out


def test_dry_run_prints_the_request_and_sends_nothing(tmp_path, monkeypatch, capsys):
    session = write_session(tmp_path)

    def boom(*_args, **_kwargs):
        raise AssertionError("a dry run must not send anything")

    monkeypatch.setattr(lm, "send", boom)
    monkeypatch.setattr(lm, "fetch_max_team_size", boom)
    code = lm.main(["--mode", "blitz", "--team", "solo", "--dry", "--session", str(session)])
    out = capsys.readouterr().out
    assert code == 0
    assert "would send, byte for byte:" in out
    assert "POST /api/content/v2/launch/link/playlist_forbiddenfruitnobuildbrsolo HTTP/1.1" in out
    assert "dry run: nothing was sent." in out


def test_dry_run_hides_the_bearer_token(tmp_path, monkeypatch, capsys):
    session = write_session(tmp_path)

    def boom(*_args, **_kwargs):
        raise AssertionError("a dry run must not send anything")

    monkeypatch.setattr(lm, "send", boom)
    monkeypatch.setattr(lm, "fetch_max_team_size", boom)
    code = lm.main(["--mode", "blitz", "--team", "solo", "--dry", "--session", str(session)])
    out = capsys.readouterr().out
    assert code == 0
    assert "Authorization: bearer <redacted>" in out
    assert "TOKEN" not in out
    # The real request text stays byte-exact for sending and parity tests.
    assert "Authorization: bearer TOKEN" in lm.LaunchRequest("experience_br", "TOKEN").render()


def test_a_non_object_session_file_is_refused_cleanly(tmp_path, capsys):
    session = tmp_path / "session.json"
    session.write_text(json.dumps(["not", "an", "object"]), encoding="utf-8")
    code = lm.main(["--mode", "br", "--dry", "--session", str(session)])
    out, err = capsys.readouterr()
    assert code == 2
    assert "JSON object" in err
    assert "Traceback" not in out + err


def test_a_refused_team_sends_nothing(tmp_path, monkeypatch, capsys):
    session = write_session(tmp_path)
    monkeypatch.setattr(lm, "fetch_max_team_size", lambda *_a, **_k: 1)

    def boom(*_args, **_kwargs):
        raise AssertionError("a refused team must not send anything")

    monkeypatch.setattr(lm, "send", boom)
    code = lm.main(["--mode", "blitz", "--team", "squad", "--session", str(session)])
    assert code == 2
    assert "Nothing was sent" in capsys.readouterr().err


def test_a_notified_reply_is_reported_in_words():
    assert lm.spoken(200, '{"status":"notified"}') == (
        "Epic told the game to switch. The lobby should change now."
    )
    assert "next time it starts" in lm.spoken(200, '{"status":"queued"}')
    assert "did not change" in lm.spoken(403, '{"errorMessage":"missing permission"}')


def test_a_boolean_or_zero_maximum_is_not_a_team_size():
    assert lm.max_team_size_from({"metadata": {"matchmakingV2": {"maxTeamSize": True}}}) is None
    assert lm.max_team_size_from({"matchmakingV2": {"maxTeamSize": 0}}) is None
    assert lm.max_team_size_from({"maxTeamSize": -4}) is None
    assert lm.max_team_size_from({"maxTeamSize": 1}) == 1
    recorder = Recorder(payload={"metadata": {"matchmakingV2": {"maxTeamSize": True}}})
    with pytest.raises(lm.ToolError, match="did not report matchmakingV2.maxTeamSize"):
        lm.fetch_max_team_size("playlist_unknown", "TOKEN", recorder)


def test_a_timeout_is_a_tool_error_with_no_traceback():
    def slow(*_args, **_kwargs):
        raise TimeoutError("timed out")

    with pytest.raises(lm.ToolError, match="did not answer in time"):
        lm.fetch_max_team_size("experience_br", "TOKEN", slow)
    with pytest.raises(lm.ToolError, match="did not answer in time"):
        lm.send(lm.LaunchRequest("experience_br", "TOKEN"), slow)


def test_success_needs_a_known_status_word(tmp_path, monkeypatch, capsys):
    session = write_session(tmp_path)
    monkeypatch.setattr(lm, "fetch_max_team_size", lambda *_a, **_k: 4)
    monkeypatch.setattr(lm, "send", lambda _request: (200, '{"status":"unknown"}'))
    code = lm.main(["--mode", "br", "--session", str(session)])
    assert code == 1
    assert "did not change" in capsys.readouterr().out

    monkeypatch.setattr(lm, "send", lambda _request: (200, '{"status":"queued"}'))
    code = lm.main(["--mode", "br", "--session", str(session)])
    assert code == 0
    assert "next time it starts" in capsys.readouterr().out


def test_a_non_json_200_is_a_failure(tmp_path, monkeypatch, capsys):
    session = write_session(tmp_path)
    monkeypatch.setattr(lm, "fetch_max_team_size", lambda *_a, **_k: 4)
    monkeypatch.setattr(lm, "send", lambda _request: (200, "OK"))
    code = lm.main(["--mode", "br", "--session", str(session)])
    assert code == 1
    assert "did not change" in capsys.readouterr().out


def test_a_truncated_error_reply_is_a_tool_error():
    class Truncated(urllib.error.HTTPError):
        def read(self):
            raise http.client.IncompleteRead(b"partial")

    def opener(*_args, **_kwargs):
        raise Truncated("https://example.test/path", 500, "bad", {}, None)

    with pytest.raises(lm.ToolError, match="cannot reach the content service"):
        lm.send(lm.LaunchRequest("experience_br", "TOKEN"), opener)


def test_a_truncated_success_reply_is_a_tool_error():
    class Reply(io.BytesIO):
        status = 200

        def read(self):
            raise http.client.IncompleteRead(b"partial")

    with pytest.raises(lm.ToolError, match="cannot reach the content service"):
        lm.send(lm.LaunchRequest("experience_br", "TOKEN"), lambda *_a, **_k: Reply())
