"""Focused tests for the Audit 23 fixes in voice-read parsing."""

import unittest

from voiceread import parse
from voiceread.errors import VoiceReadError


class PresenceNullTest(unittest.TestCase):
    def test_present_null_per_ns_is_malformed(self):
        payload = [{"accountId": "a", "perNs": None}]
        with self.assertRaises(VoiceReadError):
            parse.presence(payload)

    def test_missing_per_ns_is_absent(self):
        result = parse.presence([{"accountId": "a"}])
        self.assertEqual(result["count"], 1)

    def test_present_null_namespace_props_is_malformed(self):
        payload = [{
            "accountId": "a",
            "perNs": [{"ns": parse.FORTNITE_NAMESPACE, "props": None}],
        }]
        with self.assertRaises(VoiceReadError):
            parse.presence(payload)

    def test_missing_namespace_props_is_absent(self):
        payload = [{
            "accountId": "a",
            "perNs": [{"ns": parse.FORTNITE_NAMESPACE}],
        }]
        self.assertEqual(parse.presence(payload)["count"], 1)


class PartyNullTest(unittest.TestCase):
    def _party(self, **fields):
        party = {"id": "party1"}
        party.update(fields)
        return {"current": [party]}

    def test_present_null_config_is_malformed(self):
        with self.assertRaises(VoiceReadError):
            parse.party(self._party(config=None))

    def test_present_null_members_is_malformed(self):
        with self.assertRaises(VoiceReadError):
            parse.party(self._party(members=None))

    def test_missing_config_and_members_are_absent(self):
        result = parse.party(self._party())
        self.assertTrue(result["in_party"])
        self.assertEqual(result["size"], 0)


class ShopNullTest(unittest.TestCase):
    def test_present_null_catalog_entries_is_malformed(self):
        with self.assertRaises(VoiceReadError):
            parse.shop({"storefronts": [{"catalogEntries": None}]})

    def test_missing_catalog_entries_is_absent(self):
        result = parse.shop({"storefronts": [{}]})
        self.assertEqual(result["items"], 0)


if __name__ == "__main__":
    unittest.main()
