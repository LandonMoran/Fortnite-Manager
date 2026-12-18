"""Focused tests for the Audit 25 fixes in modetest."""

import json

import pytest

from modetest import select_island as tool

ACCOUNT = "0123456789abcdef0123456789abcdef"


def _session_on_disk(tmp_path, text):
    path = tmp_path / "session.json"
    path.write_text(text, encoding="utf-8")
    return path


def test_load_session_rejects_overflow_and_non_finite_expiry(tmp_path):
    base = {"access_token": "x", "account_id": ACCOUNT}
    huge = dict(base)
    huge_text = json.dumps(huge)[:-1] + ', "expires_at": ' + "9" * 400 + "}"
    with pytest.raises(tool.ToolError, match="damaged"):
        tool.load_session(_session_on_disk(tmp_path, huge_text))
    for value in (float("inf"), float("-inf"), float("nan")):
        path = _session_on_disk(tmp_path, json.dumps({**base, "expires_at": value}))
        with pytest.raises(tool.ToolError, match="damaged"):
            tool.load_session(path)
    for value in (None, True, "1e400", "nan", 10 ** 400):
        path = _session_on_disk(tmp_path, json.dumps({**base, "expires_at": value}))
        with pytest.raises(tool.ToolError, match="damaged"):
            tool.load_session(path)


def test_load_session_accepts_a_good_future_expiry(tmp_path):
    path = _session_on_disk(
        tmp_path,
        json.dumps({"access_token": "x", "account_id": ACCOUNT, "expires_at": 9999999999}),
    )
    assert tool.load_session(path)["account_id"] == ACCOUNT


def test_present_null_member_meta_is_refused_not_absent():
    payload = {
        "current": [{
            "id": "p1",
            "revision": 1,
            "members": [{"account_id": ACCOUNT, "role": "CAPTAIN", "meta": None}],
        }]
    }
    with pytest.raises(tool.ToolError, match="member meta"):
        tool.summarise(payload, ACCOUNT)
    payload["current"][0]["members"][0].pop("meta")
    assert tool.summarise(payload, ACCOUNT)[0]["id"] == "p1"


def _rejoin_payload(meta):
    return {
        "current": [{
            "id": "p1",
            "revision": 1,
            "config": {},
            "meta": meta,
            "members": [{
                "account_id": ACCOUNT,
                "role": "CAPTAIN",
                "revision": 2,
                "meta": {tool.KEY: json.dumps({
                    "MatchmakingInfo": {
                        "islandSelection": {
                            "island": json.dumps({"LinkId": "playlist_old"}),
                            "timestamp": 1,
                            "matchmakingId": "A" * 32,
                        }
                    }
                })},
            }],
        }]
    }


class _Transport:
    def __init__(self, responses):
        self.responses = list(responses)
        self.calls = []

    def request(self, method, path, body=None):
        self.calls.append((method, path, body))
        return self.responses.pop(0)


def test_rejoin_with_present_null_party_meta_is_refused(capsys):
    payload = _rejoin_payload(None)
    readback = _rejoin_payload(None)
    transport = _Transport([
        (200, json.dumps(payload)),
        (204, ""),
        (200, json.dumps(readback)),
    ])
    code = tool.main(
        ["--link", "playlist_old", "--live", "--rejoin"],
        transport=transport,
        session={"account_id": ACCOUNT},
        now_fn=lambda: 1796967000,
        sleep_fn=lambda _: None,
    )
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out
    assert [call[0] for call in transport.calls] == ["GET", "PATCH", "GET"]
