# Changelog

All notable changes to this project are documented here.

## [1.0.19] - 2026-12-12

### Added — a device key keeps him signed in
- **One key, made right after the first sign-in.** The app asks Epic for a
  `deviceAuth` key with the new login token and stores the device id, the account
  id and the secret. A stored key is never made a second time.
- **The key is encrypted.** The secret is written with AES-GCM, and the AES key
  lives in the Android keystore. It is never written in plain preferences, never
  logged and never spoken.
- **The renewal order is fixed.** A live access token is used as it is. When it
  has run out, the saved key is tried first; if Epic refuses it, the saved refresh
  token is tried next. If both fail, the sign-in screen says "Sign in to Epic
  again. Your saved key no longer works."
- **The key grant uses the Android game client.** Epic refuses that grant for the
  PC client with 400 `unauthorized_client`, so the Android client is used for this
  step only. Every other call keeps the client it uses today.
- **The key token is a normal login token.** The presence and party steps mint
  from it through the same exchange call, so nothing else changed.
- **One line when the key is used, once.** "Signed in with your saved key." A
  normal launch, where the saved token still lives, says nothing extra.
- **Forget this device.** A button in the Account area clears the key and the
  sign-in, and says "Device key removed. You will need to sign in again."

## [1.0.18] - 2026-12-12

### Added — the quests now live inside the Battle Pass
- **One quest list, in the Battle Pass.** The tab lists his level and stars, then a
  `Quests` heading, then his quests. The separate Quests tab is gone: there is one
  quest list, and it is here.
- **The groups come from the quest's own data.** The `bucket` is read first, then
  the template id of its `ChallengeBundle:` item, and only then the words of the
  quest's template id. The groups, in screen order: Battle Pass, Weekly, Story,
  Milestone, Event, Daily, Creative, Other. A group with no quest is not drawn.
  `weeklycreative` is Creative, not Weekly. A daily bonus goal is Event, not Daily.
- **One sentence per quest.** For example "Quest. Damage opponents beyond 50
  meters. 1351 of 2000. Not claimed." The description comes from the quest text
  service, the numbers from the profile and that service, and the state from
  `quest_state`. A quest with no target says "Progress not available". A claimed
  quest says "Done. Claimed." A name that is a template name is not read as words.
- **Each row is one node for TalkBack**, and each group heading is a heading with
  its count. No row is a live region, so a long list does not talk over itself.
- **The text is read four quests at a time.** Rows appear first, saying "Reading
  quest text", then each batch fills in its words. The text is cached for the
  session. A failed text call never blocks the list: that row says "progress not
  available" and one sentence says the text did not load.
- **The requests did not change.** The Battle Pass calls and the quest text call
  keep their method, URL, headers and body.
