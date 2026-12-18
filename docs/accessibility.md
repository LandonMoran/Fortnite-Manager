# Accessibility

Fortnite Manager is made for TalkBack use first. Touch and sight also work, but
every screen is written to be heard.

## Speech rules

- One idea per sentence. Use the active voice.
- Say the thing first, then its state. For example: "Countdown speech, on."
- Say whose data it is and where it came from. For example: "Your locker. Items
  come from your Epic account."
- A missing value says it is not known. A failed read says it failed. A failed
  read is never shown as an empty list or a guess.
- A refusal says what happened and what to do next.
- A failure names the action it stopped, not only a code.
- No raw ids, link types, template names, enum values or byte counts in speech.
  Sizes use words such as "24.1 kilobytes". Dates use words such as
  "12 December 2026".
- No sentence relies on colour, position or sight.
- A button names its item or action. "Equip Sprite Falls", not "Equip".

## Focus and nodes

- Each row is one TalkBack node with one sentence. The child text is cleared so
  the row is not read twice.
- A tab control says its plain name, role and selected state once. Tab names do
  not end in "tab".
- Opening a tab puts focus on the first heading. The tab name is not repeated by
  the screen.
- Every wizard step has a Back row. The system back gesture goes up one step and
  closes an open dialog before it leaves the screen.
- Controls are at least 48 dp high.

## Announcements

- A notice, error or refusal is announced once. It is not also announced as a
  live region in a dialog title.
- The status line is a heading, not a live region. Party refreshes do not change
  it under the reader while a list is open.
- A tab says its own state once when it opens. The opening status line is added
  only when the app setting is on.
- A countdown is announced through the phone's announcement queue and once per
  count. It can be heard on any tab. The countdown switch is in Settings and is
  on by default.
- Party changes are announced once when the party watch sees them. The watch
  stops when the app goes to the background.

## Screen reading by tab

The app builds most sentences in pure Kotlin helpers. This makes the exact words
testable without a device. Compose semantics tests run under Robolectric and read
nodes the way TalkBack does.

| Screen | What it says first | Wrong if |
| --- | --- | --- |
| Sign-in | "Fortnite Manager" and "Sign in with your Epic account..." | The sign-in button repeats its name |
| Home | "Home. Your level, your mode and your party..." | Level or XP has no age when the read is old |
| Quests | "Your Quests. Quests from your Epic account." | A quest uses a template name |
| Battle Pass | "Your Passes. Rewards from your Epic account." | A row uses an offer id |
| Locker | "Your locker. Items come from your Epic account." | A slot is read as a card and again as text |
| Party | "Party. Your Fortnite party..." and the party line | A failed read is said as an empty party |
| Shop | "Item shop..." and the offer count | A price is read without "V-Bucks" |
| Sprites | "Your Sprites." and the season heading | A Sprite uses an inventory key |
| Settings | "Settings. Choose where to change things." and the sign-in line | A setting row says its description and "Choose this setting" |
| Mode | The live list and the branch name | A row says a link type |
| Account | "Account. Your Epic sign-in, the cloud and this app's version." | The version is a bare number with no words |
| Log | "Log. Every line from this session, in words." | A line holds a token, key or account id |

## Manual listening check

This is a short check for a person with TalkBack on. Open each screen and listen.

1. **Sign-in:** the app name, one sentence of what it does, one state line and
   one button. After a failed saved sign-in, the error says what to do.
2. **Home:** the five lines in order, then notices, Fill (when shown), Change the
   mode, Shop and refresh. Open Settings from the tab row: the tab says its name
   once.
3. **Quests and Battle Pass:** the heading, the count line and one row at a time.
   A claim asks before it sends.
4. **Locker:** slots first, then presets. Open a slot: items are one row each.
   An equip result says what Epic kept.
5. **Party:** party line, connection, friends, invitations, players left, party
   link switch, who can join, who can invite, members and chat. A failed read
   says it failed.
6. **Shop:** Daily, Featured and Purchases are separate full-width controls. A
   buy asks for confirmation.
7. **Sprites:** season heading and count. The all-seasons control says what it
   will show.
8. **Settings:** sign-in line, countdown switch, then the five buttons. In the
   settings editor, a row says its name and value. In App settings, each row
   changes one setting.
9. **Mode:** open Change the mode. The list nests game, play type and team size.
   Each step has Back. Ranked is one switch.
10. **Account and Log:** account shows the signed-in name, cloud status, app
    version and the three buttons. The Log screen shows live lines and the copy
    button names the log.

## Limits

- The app uses TalkBack for voice and speech rate. It does not have its own voice
  settings.
- The app cannot confirm what your game screen shows. It reports what Epic
  holds.
- Haptic confirmation is optional and off by default.
