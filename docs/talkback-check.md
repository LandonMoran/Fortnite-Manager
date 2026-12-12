# TalkBack check

A short listening script. One screen at a time, about a minute each.

Turn TalkBack on, then open the app. For each screen, listen for the lines
below. The last line of each section is the one thing that would be wrong.

---

## 1. Sign-in

- "Fortnite Manager", then "Sign in with your Epic account to manage your
  settings, locker, shop and party."
- Swipe to the button: "Sign in to Epic, button."
- When a saved sign-in ended: "Sign in to Epic again. Your saved key no longer
  works."

**Wrong if:** the sign-in button says only "Sign in to Epic, Sign in to Epic".

## 2. Settings, home

- "Settings. Choose where to change things. Heading."
- Swipe through: "Open Fortnite settings. Edit the game's own settings.",
  "Open app settings...", "Open your mode...", "Open account...".
- "Countdown speech, On, switch."

**Wrong if:** the countdown switch says "On" twice, or "On. On."

## 3. Settings, app settings

- "App settings. These are this app's own settings. Heading."
- A setting row: "Say the status line when the app opens. On. Choose this
  setting to change it."
- A choice row: "Search result detail. Name only. Selected."

**Wrong if:** a setting row is read as four fragments: name, then value, then
"Changed", then "Choose this setting".

## 4. Locker

- "Your locker. Items come from your Epic account. Heading."
- A slot: "Skins: Peely. Choose to open every Skins item you own."
- Open a slot, then one item: "Equip Sprite Falls now", "Change the style of
  Sprite Falls".
- A style row: "Style: Off, on" or "Style: Off, off".

**Wrong if:** a slot is read twice, once as one sentence and then again as
"Skins" and "Peely".

## 5. Shop

- "Item shop. 42 offers from your Epic account. Heading."
- A row: "Sprite Falls. 1,500 V-Bucks. Open Sprite Falls."
- Open an item: "Price. 1,500 V-Bucks.", then "Buy Sprite Falls for 1,500
  V-Bucks. Asks you to confirm first."

**Wrong if:** the price is read as a bare number with no "V-Bucks".

## 6. Progress

- "Your progress. Level and wins from your Epic account. Heading."
- Then: "Level 42", "19,175 XP", "39,398 XP to level 23. A level costs 80,000
  XP this season.", "Account level 6,026", "Season 44", "Wins this season: 7".
- "Refresh your progress, button."

**Wrong if:** any line is read twice, once as text and once as its description.
**Wrong if:** the XP-left line is announced by itself on a refresh, because it
must not be a live region.

## 7. Battle Pass, rewards

- "Your Battle Pass. Rewards from your Epic account. Heading."
- A group: "Outfits, 12 rewards. Heading."
- A row: "Sprite Falls. Outfit, free reward, not claimed.", then the button
  "Claim Sprite Falls, free reward."
- The question: "Claim Sprite Falls? Say yes.", then "Yes, claim Sprite Falls"
  and "No, keep Sprite Falls".

**Wrong if:** a row says an offer id, or a claim button says only "Claim".

## 8. Battle Pass, quests

- "Quests, 12 quests in 5 groups. Heading."
- A group: "Daily, 12 quests. Heading."
- A quest: "Quest. Damage opponents beyond 50 meters. 1351 of 2000. Not
  claimed."

**Wrong if:** a quest says a template name, such as "Quest_S44_BP_BR_C1_04".

## 9. Sprites

- On open the tab says the count once: "0 of the season's 10." Then the heading
  says the season: "Your Sprites, Infinite Season 1. Heading.", then the same
  count line, then the one control: "Show all my Sprites, including past
  seasons. Button."
- "You own 2 Sprites from other seasons.", then "210 Sprite Dust.", then "Your
  starter Sprite is the Fire Sprite."
- Press the control. The heading says "Your Sprites, all seasons. Heading.", then
  "2 Sprites in 1 group.", then the group heading "Chapter 7 Season 3, 2 Sprites.
  Heading.", then one card per Sprite: "Fire Sprite, level 1 of 5, not
  mastered.", "Water Sprite, level 1 of 5, not mastered." The control now says
  "Show only this season's Sprites. Button."
- A key the catalogue no longer lists is the last group: "Sprites Epic no longer
  lists, 1 Sprite. Heading."
- Under them, this season's free list: "This season's Sprites. Heading.", then
  "10 Sprites in Infinite Season 1.", then a card: "Nox, Legendary. All cooldown
  and recharge times are reduced. You get Nox when you first log in. Summon cost
  100 Sprite Dust."
- When Epic does not answer: "Epic did not answer for your Sprites. Try again
  later.", and the season's list stays under it.

**Wrong if:** a Sprite is called by an inventory key such as
`Water_Variant_Base`, a season is said as a code such as `Ch8S1`, or a Sprite card
is read twice, once as its one sentence and then again as its name, its level and
its mastery.

## 10. Party

- "Party. Your Fortnite party, from your Epic account. Heading."
- "3 players. You are the leader." (said once, after the tab).
- "Players in your party, 3 players. Heading."
- A member: "Peely. Member. PC.", then "Make Peely the party leader" and "Kick
  Peely from the party. Asks first."

**Wrong if:** the tab is announced twice, once as its name and once as "Party
tab".

## 11. Presence

- "Presence. Players left in your match, from your Epic account. Heading."
- "Players left. 47 players left. Heading."
- "Mode. Reload", "Match state. In a match", "Refresh players left, button."

**Wrong if:** the number is said twice when it changes.

## 12. Mode (inside Settings, "Open your mode")

- "Refresh the live mode list from Fortnite, button."
- A panel: "Battle Royale, 8 modes. Heading."
- A row: "Zero Build. 12,345 players now. Choose this mode to switch to it."

**Wrong if:** a row says a link type, such as "Link type BR:Playlist".

## 13. Account (inside Settings, "Open account")

- "Account. Your Epic sign-in, the cloud and this app's version. Heading."
- "Signed in as ...", "App version 1.0.23."
- "Forget this device. It removes the saved key and signs you out. You will
  need to sign in again."

**Wrong if:** the app version is read as a bare number with no words.

---

## What each tab should say first

| Tab | First line |
| --- | --- |
| Settings | Settings. Choose where to change things. |
| Locker | Your locker. Items come from your Epic account. |
| Shop | Item shop. 42 offers from your Epic account. |
| Progress | Your progress. Level and wins from your Epic account. |
| Battle Pass | Your Battle Pass. Rewards from your Epic account. |
| Sprites | Your Sprites, Infinite Season 1. |
| Party | Party. Your Fortnite party, from your Epic account. |
| Presence | Presence. Players left in your match, from your Epic account. |
