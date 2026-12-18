"""Tests for select_island, all against a fake transport. Nothing goes to Epic."""

import http.client
import json
from pathlib import Path

import pytest

from modetest import select_island as tool

HERE = Path(__file__).resolve().parent
FIXTURES = HERE / "fixtures"
RECORD = json.loads((FIXTURES / "member_record.json").read_text())
EXPECTED = json.loads((FIXTURES / "expected_patch.json").read_text())
ACCOUNT = "0123456789abcdef0123456789abcdef"
PARTY_ID = "e1b338879c1249bf986f9014abb74d2a-60067245-default"
MID = "ABCDEF0123456789ABCDEF0123456789"
NOW = 1796967000
SETTINGS = {"BuildMode": "BR", "TeamSize": "4", "SquadFill": "Fill",
            "Ranked": "true", "Region": "NAE"}


def build(**overrides):
    kwargs = {"link_id": "playlist_defaultsquad", "settings": dict(SETTINGS),
              "now": NOW, "lead": 120, "matchmaking_id": MID}
    kwargs.update(overrides)
    return tool.build_member_record(RECORD, **kwargs)


def user_payload(record=None, revision=7):
    record = record or RECORD
    return {
        "current": [{
            "id": PARTY_ID,
            "revision": 3,
            "config": {"joinability": "OPEN"},
            "meta": {tool.PARTY_KEY: json.dumps({"PartyMatchmakingInfo": {"playlistName": None}})},
            "members": [{
                "account_id": ACCOUNT,
                "role": "CAPTAIN",
                "revision": revision,
                "meta": {tool.KEY: json.dumps(record)},
            }],
        }],
        "pending": [],
    }


class FakeTransport:
    def __init__(self, responses):
        self.responses = list(responses)
        self.calls = []

    def request(self, method, path, body=None):
        self.calls.append((method, path, body))
        if not self.responses:
            raise AssertionError(f"unexpected call {method} {path}")
        return self.responses.pop(0)


def run(args, transport):
    return tool.main(args, transport=transport, session={"account_id": ACCOUNT},
                     now_fn=lambda: NOW, sleep_fn=lambda _: None)


# 1. The exact text that goes on the wire.

def test_body_matches_recorded_expectation():
    body = tool.build_patch_body(build()["record"], EXPECTED["member_revision"])
    assert body == EXPECTED["body"]
    assert body["update"][tool.KEY] == EXPECTED["body"]["update"][tool.KEY]


def test_body_text_is_stable_and_reparses():
    body = tool.build_patch_body(build()["record"], 7)
    assert json.loads(body["update"][tool.KEY])["MatchmakingInfo"]["islandSelection"]["island"]


# 2. Timestamp is his own value plus the lead.

@pytest.mark.parametrize("lead", [0, 120, 300])
def test_timestamp_is_his_plus_lead(lead):
    built = build(lead=lead)
    sel = built["record"]["MatchmakingInfo"]["islandSelection"]
    old = RECORD["MatchmakingInfo"]["islandSelection"]["timestamp"]
    assert sel["timestamp"] == old + lead
    assert built["changed"]["islandSelection.timestamp"] == old + lead


# 3. matchmakingId is fresh, uppercase, 32 hex, and differs every time.

def test_matchmaking_id_shape_and_freshness():
    first = tool.new_matchmaking_id()
    second = tool.new_matchmaking_id()
    assert len(first) == 32
    assert first == first.upper()
    assert all(c in "0123456789ABCDEF" for c in first)
    assert first != second
    sel = build(matchmaking_id=first)["record"]["MatchmakingInfo"]["islandSelection"]
    assert sel["matchmakingId"] == first
    assert sel["matchmakingId"] != RECORD["MatchmakingInfo"]["islandSelection"]["matchmakingId"]


# 4. Nothing else in the record changed.

def test_only_requested_fields_change():
    built = build()
    new = built["record"]
    island = json.loads(new["MatchmakingInfo"]["islandSelection"]["island"])
    assert island["LinkId"] == "playlist_defaultsquad"
    assert island["playlistVersion"] == -1
    assert island["MatchmakingSettingsV2"] == {
        "BuildMode": "BR", "TeamSize": 4, "SquadFill": "Fill",
        "Ranked": True, "Region": "NAE", "bAllowJoinInProgress": True,
    }
    for key in ("readyStatus", "result", "bIsEligible", "bHasOwnerStartedMM",
                "currentIsland", "playlistVersion"):
        assert new["MatchmakingInfo"][key] == RECORD["MatchmakingInfo"][key]
    assert new["MatchmakingInfo"]["islandSelection"]["bUsingGracefulUpgrade"] is True
    assert set(built["changed"]) == {
        "island.LinkId", "island.MatchmakingSettingsV2.BuildMode",
        "island.MatchmakingSettingsV2.TeamSize", "island.MatchmakingSettingsV2.SquadFill",
        "island.MatchmakingSettingsV2.Ranked", "island.MatchmakingSettingsV2.Region",
        "islandSelection.timestamp", "islandSelection.matchmakingId",
    }
    assert built["skipped"] == []


def test_original_record_is_not_mutated():
    before = json.dumps(RECORD, sort_keys=True)
    build()
    assert json.dumps(RECORD, sort_keys=True) == before


def test_missing_settings_are_left_alone():
    slim = json.loads(json.dumps(RECORD))
    island = json.loads(slim["MatchmakingInfo"]["islandSelection"]["island"])
    del island["MatchmakingSettingsV2"]
    slim["MatchmakingInfo"]["islandSelection"]["island"] = json.dumps(island)
    built = tool.build_member_record(slim, "playlist_defaultsquad", SETTINGS, NOW, 120, MID)
    island = json.loads(built["record"]["MatchmakingInfo"]["islandSelection"]["island"])
    assert "MatchmakingSettingsV2" not in island
    assert "MatchmakingSettingsV1" not in island
    assert built["skipped"] == list(SETTINGS)
    assert built["settings_path"] is None


def test_v1_settings_are_used_when_v2_is_absent():
    old = json.loads(json.dumps(RECORD))
    island = json.loads(old["MatchmakingInfo"]["islandSelection"]["island"])
    island["MatchmakingSettingsV1"] = island.pop("MatchmakingSettingsV2")
    old["MatchmakingInfo"]["islandSelection"]["island"] = json.dumps(island)
    built = tool.build_member_record(old, "playlist_defaultsquad", SETTINGS, NOW, 120, MID)
    assert built["settings_path"] == "island.MatchmakingSettingsV1"
    island = json.loads(built["record"]["MatchmakingInfo"]["islandSelection"]["island"])
    assert island["MatchmakingSettingsV1"]["TeamSize"] == 4
    assert "MatchmakingSettingsV2" not in island


def test_types_follow_his_record():
    built = build(settings={"TeamSize": "4", "Ranked": "true", "SquadFill": "Fill"})
    island = json.loads(built["record"]["MatchmakingInfo"]["islandSelection"]["island"])
    assert island["MatchmakingSettingsV2"]["TeamSize"] == 4
    assert island["MatchmakingSettingsV2"]["Ranked"] is True
    assert island["MatchmakingSettingsV2"]["SquadFill"] == "Fill"


# 5. Dry run sends nothing.

def test_dry_run_sends_no_write():
    transport = FakeTransport([(200, json.dumps(user_payload()))])
    assert run(["--link", "playlist_defaultsquad", "--team", "4"], transport) == 0
    assert [call[0] for call in transport.calls] == ["GET"]


def test_dry_run_is_default_even_with_rejoin():
    transport = FakeTransport([(200, json.dumps(user_payload()))])
    run(["--link", "playlist_defaultsquad", "--rejoin"], transport)
    assert [call[0] for call in transport.calls] == ["GET"]


# 6. Live run: one write, one read back.

def test_live_run_sends_one_patch_then_reads_back():
    changed = build()["record"]
    transport = FakeTransport([
        (200, json.dumps(user_payload())),
        (204, ""),
        (200, json.dumps(user_payload(record=changed, revision=8))),
    ])
    assert run(["--link", "playlist_defaultsquad", "--team", "4", "--live"], transport) == 0
    assert [call[0] for call in transport.calls] == ["GET", "PATCH", "GET"]
    method, path, body = transport.calls[1]
    assert path == f"/party/api/v1/Fortnite/parties/{PARTY_ID}/members/{ACCOUNT}/meta"
    assert body["delete"] == []
    assert body["revision"] == 7
    assert set(body["update"]) == {tool.KEY}


def test_stale_revision_retries_once_with_servers_number():
    transport = FakeTransport([
        (200, json.dumps(user_payload())),
        (400, '{"errorCode":"errors.com.epicgames.social.party.stale_revision",'
              '"errorMessage":"The revision is stale, current revision 12"}'),
        (204, ""),
        (200, json.dumps(user_payload(revision=13))),
    ])
    assert run(["--link", "playlist_defaultsquad", "--live"], transport) == 0
    patches = [call for call in transport.calls if call[0] == "PATCH"]
    assert len(patches) == 2
    assert patches[0][2]["revision"] == 7
    assert patches[1][2]["revision"] == 12


def test_failed_write_stops_with_no_second_write():
    transport = FakeTransport([
        (200, json.dumps(user_payload())),
        (403, '{"errorCode":"errors.com.epicgames.common.missing_permission"}'),
    ])
    assert run(["--link", "playlist_defaultsquad", "--live"], transport) == 1
    assert [call[0] for call in transport.calls] == ["GET", "PATCH"]


def test_no_party_means_no_write():
    transport = FakeTransport([(200, json.dumps({"current": [], "pending": []}))])
    assert run(["--link", "playlist_defaultsquad", "--live"], transport) == 1
    assert [call[0] for call in transport.calls] == ["GET"]


def test_rejoin_does_party_write_one_removal_and_polls():
    changed = build()["record"]
    transport = FakeTransport([
        (200, json.dumps(user_payload())),
        (204, ""),
        (200, json.dumps(user_payload(record=changed, revision=8))),
        (204, ""),
        (204, ""),
        (200, json.dumps({"current": [], "pending": []})),
        (200, json.dumps(user_payload(record=changed, revision=1))),
    ])
    assert run(["--link", "playlist_defaultsquad", "--live", "--rejoin"], transport) == 0
    methods = [call[0] for call in transport.calls]
    assert methods == ["GET", "PATCH", "GET", "PATCH", "DELETE", "GET", "GET"]
    assert not any(call[0] == "DELETE" for call in transport.calls[5:])


# 7. The session file and the small lead.

def test_default_lead_is_five():
    args = tool.parse_args(["--link", "playlist_defaultsquad"])
    assert args.lead == 5
    built = tool.build_member_record(RECORD, args.link, {}, NOW, args.lead, MID)
    sel = built["record"]["MatchmakingInfo"]["islandSelection"]
    assert sel["timestamp"] == RECORD["MatchmakingInfo"]["islandSelection"]["timestamp"] + 5


def test_default_session_is_the_mode_launch_file():
    text = str(tool.DEFAULT_SESSION)
    assert text.endswith("mode-launch/.session/session.json")
    assert "test/.session.json" not in text


def test_env_var_moves_the_session_file(monkeypatch, tmp_path):
    target = tmp_path / "elsewhere" / "session.json"
    monkeypatch.setenv("MODE_LAUNCH_SESSION", str(target))
    assert tool.session_file() == target
    monkeypatch.delenv("MODE_LAUNCH_SESSION")
    assert tool.session_file() == tool.DEFAULT_SESSION


def test_missing_session_names_the_login_command(tmp_path):
    with pytest.raises(tool.ToolError) as found:
        tool.load_session(tmp_path / "nope.json")
    assert "python3 -m modelaunch.main login --code CODE" in str(found.value)


def test_expired_session_names_the_login_command(tmp_path):
    path = tmp_path / "session.json"
    path.write_text(json.dumps({"access_token": "x", "account_id": ACCOUNT, "expires_at": 1}))
    with pytest.raises(tool.ToolError) as found:
        tool.load_session(path)
    assert "python3 -m modelaunch.main login --code CODE" in str(found.value)


def test_missing_session_stops_cleanly_with_a_message(tmp_path, monkeypatch, capsys):
    monkeypatch.setenv("MODE_LAUNCH_SESSION", str(tmp_path / "missing.json"))
    code = tool.main(["--link", "playlist_defaultsquad"], now_fn=lambda: NOW, sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert out.startswith("stopped: ")
    assert "login --code CODE" in out


def test_good_session_loads(tmp_path):
    path = tmp_path / "session.json"
    path.write_text(json.dumps({"access_token": "x", "account_id": ACCOUNT,
                                "expires_at": 9999999999}))
    assert tool.load_session(path)["account_id"] == ACCOUNT


def test_bad_expires_at_session_is_a_tool_error(tmp_path):
    path = tmp_path / "session.json"
    path.write_text(json.dumps({"access_token": "x", "account_id": ACCOUNT,
                                "expires_at": "not-a-number"}))
    with pytest.raises(tool.ToolError):
        tool.load_session(path)


@pytest.mark.parametrize("session", [
    {"access_token": 12345, "account_id": ACCOUNT, "expires_at": 9999999999},
    {"access_token": "   ", "account_id": ACCOUNT, "expires_at": 9999999999},
    {"access_token": "x", "account_id": 12345, "expires_at": 9999999999},
    {"access_token": "x", "account_id": "  ", "expires_at": 9999999999},
])
def test_non_string_or_blank_session_fields_are_tool_errors(tmp_path, session):
    path = tmp_path / "session.json"
    path.write_text(json.dumps(session))
    with pytest.raises(tool.ToolError, match="no sign-in"):
        tool.load_session(path)


@pytest.mark.parametrize("error", [
    TimeoutError("timed out"),
    OSError("network down"),
    http.client.BadStatusLine("bad status"),
])
def test_transport_network_errors_are_tool_errors(monkeypatch, error):
    def fail(*_args, **_kwargs):
        raise error

    monkeypatch.setattr(tool.urllib.request, "urlopen", fail)
    with pytest.raises(tool.ToolError, match="network error"):
        tool.LiveTransport("token").request("GET", "/party/api/v1/Fortnite/user/x")


def test_bad_member_meta_stops_with_a_message(capsys):
    payload = user_payload()
    payload["current"][0]["members"][0]["meta"][tool.KEY] = "{not json"
    transport = FakeTransport([(200, json.dumps(payload))])
    code = tool.main(["--link", "playlist_defaultsquad"], transport=transport,
                     session={"account_id": ACCOUNT}, now_fn=lambda: NOW,
                     sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out
    assert "Traceback" not in out


def test_member_meta_without_matchmaking_info_stops(capsys):
    payload = user_payload()
    payload["current"][0]["members"][0]["meta"][tool.KEY] = json.dumps({"other": 1})
    transport = FakeTransport([(200, json.dumps(payload))])
    code = tool.main(["--link", "playlist_defaultsquad"], transport=transport,
                     session={"account_id": ACCOUNT}, now_fn=lambda: NOW,
                     sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out


def test_bad_user_json_stops_with_a_message(capsys):
    transport = FakeTransport([(200, "<html>not json")])
    code = tool.main(["--link", "playlist_defaultsquad"], transport=transport,
                     session={"account_id": ACCOUNT}, now_fn=lambda: NOW,
                     sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out


def test_missing_member_revision_stops_with_a_message(capsys):
    payload = user_payload()
    payload["current"][0]["members"][0]["revision"] = "not-a-number"
    transport = FakeTransport([(200, json.dumps(payload))])
    code = tool.main(["--link", "playlist_defaultsquad"], transport=transport,
                     session={"account_id": ACCOUNT}, now_fn=lambda: NOW,
                     sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out
    assert "revision" in out


def test_bad_team_value_stops_with_a_message(capsys):
    transport = FakeTransport([(200, json.dumps(user_payload()))])
    code = tool.main(["--link", "playlist_defaultsquad", "--team", "abc"],
                     transport=transport, session={"account_id": ACCOUNT},
                     now_fn=lambda: NOW, sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out
    assert "TeamSize" in out


def test_bad_read_back_json_stops_with_a_message(capsys):
    transport = FakeTransport([
        (200, json.dumps(user_payload())),
        (204, ""),
        (200, "not json"),
    ])
    code = tool.main(["--link", "playlist_defaultsquad", "--live"],
                     transport=transport, session={"account_id": ACCOUNT},
                     now_fn=lambda: NOW, sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out


def test_bad_rejoin_meta_stops_with_a_message(capsys):
    changed = build()["record"]
    readback = user_payload(record=changed, revision=8)
    readback["current"][0]["meta"][tool.PARTY_KEY] = "{not json"
    transport = FakeTransport([
        (200, json.dumps(user_payload())),
        (204, ""),
        (200, json.dumps(readback)),
    ])
    code = tool.main(["--link", "playlist_defaultsquad", "--live", "--rejoin"],
                     transport=transport, session={"account_id": ACCOUNT},
                     now_fn=lambda: NOW, sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out


def test_bad_poll_json_stops_with_a_message(capsys):
    changed = build()["record"]
    transport = FakeTransport([
        (200, json.dumps(user_payload())),
        (204, ""),
        (200, json.dumps(user_payload(record=changed, revision=8))),
        (204, ""),
        (204, ""),
        (200, "not json"),
    ])
    code = tool.main(["--link", "playlist_defaultsquad", "--live", "--rejoin"],
                     transport=transport, session={"account_id": ACCOUNT},
                     now_fn=lambda: NOW, sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out


@pytest.mark.parametrize("payload", [
    {"current": ""},
    {"current": {"id": PARTY_ID}},
    {"current": [{"members": ""}]},
    {"current": [{"members": {}}]},
])
def test_falsy_non_list_current_or_members_is_a_tool_error(payload):
    with pytest.raises(tool.ToolError):
        tool.summarise(payload, ACCOUNT)


@pytest.mark.parametrize("party_id", [None, "", "   ", 123])
def test_party_without_a_readable_id_is_refused(party_id):
    payload = user_payload()
    if party_id is None:
        payload["current"][0].pop("id")
    else:
        payload["current"][0]["id"] = party_id
    with pytest.raises(tool.ToolError, match="party has no readable id"):
        tool.summarise(payload, ACCOUNT)


def test_missing_party_id_stops_with_a_message(capsys):
    payload = user_payload()
    payload["current"][0].pop("id")
    transport = FakeTransport([(200, json.dumps(payload))])
    code = tool.main(["--link", "playlist_defaultsquad"], transport=transport,
                     session={"account_id": ACCOUNT}, now_fn=lambda: NOW,
                     sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out
    assert "Traceback" not in out


@pytest.mark.parametrize("revision", [None, "3", True, False, 3.5, float("nan")])
def test_member_with_a_bad_revision_is_refused(revision):
    with pytest.raises(tool.ToolError, match="member revision"):
        tool.build_patch_body(build()["record"], revision)


def test_member_with_an_integral_float_revision_is_accepted():
    body = tool.build_patch_body(build()["record"], 7.0)
    assert body["revision"] == 7
    assert isinstance(body["revision"], int)


@pytest.mark.parametrize("revision", [None, "3", True, 3.5])
def test_party_with_a_bad_revision_is_refused(revision):
    payload = user_payload()
    if revision is None:
        payload["current"][0].pop("revision")
    else:
        payload["current"][0]["revision"] = revision
    with pytest.raises(tool.ToolError, match="party revision"):
        tool.summarise(payload, ACCOUNT)


def test_rejoin_uses_the_validated_party_revision():
    changed = build()["record"]
    readback = user_payload(record=changed, revision=8)
    readback["current"][0]["revision"] = 8
    transport = FakeTransport([
        (200, json.dumps(user_payload())),
        (204, ""),
        (200, json.dumps(readback)),
        (204, ""),
        (204, ""),
        (200, json.dumps({"current": [], "pending": []})),
        (200, json.dumps(user_payload(record=changed, revision=1))),
    ])
    assert run(["--link", "playlist_defaultsquad", "--live", "--rejoin"], transport) == 0
    party_patch = [call for call in transport.calls if call[0] == "PATCH"][1]
    assert party_patch[2]["revision"] == 8


def test_rejoin_with_null_party_config_is_refused(capsys):
    payload = user_payload()
    payload["current"][0]["config"] = None
    changed = build()["record"]
    readback = user_payload(record=changed, revision=8)
    readback["current"][0]["config"] = None
    transport = FakeTransport([
        (200, json.dumps(payload)),
        (204, ""),
        (200, json.dumps(readback)),
        (204, ""),
    ])
    code = tool.main(["--link", "playlist_defaultsquad", "--live", "--rejoin"],
                     transport=transport, session={"account_id": ACCOUNT},
                     now_fn=lambda: NOW, sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out
    assert [call[0] for call in transport.calls] == ["GET", "PATCH", "GET"]


def test_rejoin_with_non_object_party_config_is_refused(capsys):
    payload = user_payload()
    payload["current"][0]["config"] = "bad"
    changed = build()["record"]
    readback = user_payload(record=changed, revision=8)
    readback["current"][0]["config"] = "bad"
    transport = FakeTransport([
        (200, json.dumps(payload)),
        (204, ""),
        (200, json.dumps(readback)),
    ])
    code = tool.main(["--link", "playlist_defaultsquad", "--live", "--rejoin"],
                     transport=transport, session={"account_id": ACCOUNT},
                     now_fn=lambda: NOW, sleep_fn=lambda _: None)
    out = capsys.readouterr().out
    assert code == 1
    assert "stopped: " in out
    assert [call[0] for call in transport.calls] == ["GET", "PATCH", "GET"]


def test_a_truncated_error_reply_is_a_tool_error(monkeypatch):
    class Truncated(tool.urllib.error.HTTPError):
        def read(self):
            raise http.client.IncompleteRead(b"partial")

    def fail(*_args, **_kwargs):
        raise Truncated("https://example.test/path", 500, "bad", {}, None)

    monkeypatch.setattr(tool.urllib.request, "urlopen", fail)
    with pytest.raises(tool.ToolError, match="network error"):
        tool.LiveTransport("token").request("GET", "/party/api/v1/Fortnite/user/x")
