## [1.0.35] - 2026-12-12

### Added — seven filters on the Quests screen
- **The Quests section opens on Closest to done.** One control holds all seven
  values and reads the chosen one: Closest to done, Most XP first, By group,
  Only started, Not started, Where you play, Resets soon. The choice is kept
  between visits.
- **Every quest stays in the list.** The heading says the whole count, for
  example `Quests, 298 quests`, and the line under the filter says what the
  filter shows. A filter only shortens or reorders the rows; nothing is
  dropped.
- **A row says the count and the percent**, for example
  `4 of 5 done, 80 percent`, and the XP only when a quest pays XP.
- **By group** draws only the groups this account has: Battle Pass (Aria and
  the other character quests), Story, Map Mastery, Reload map mastery, Weekly,
  Creative weekly, Mobile app, Sprite and mastery, Events, Other.
- **Where you play** names Battle Royale, Reload, Blitz, and the island when
  the data names it: Surf City, Squid Grounds, Springfield.
- **Resets soon** shows the weekly and daily quests that reset inside two days,
  soonest first.
- **An empty filter says so**, for example `No quests match Not started.`

### Added — the numbers stay live
- **The profile is read again once a minute while the Quests section is open**,
  and at once when the section opens or the app comes back to the front.
- **Nothing is read when the section is closed or the app is behind another
  app**, and there is never more than one profile read in a minute.
- **`Updated 1 minute ago.`** says how old the numbers are; after two minutes it
  says `This list is old.`
- **A finished quest is said once**, for example
  `Damage opponents beyond 50 meters is complete.` No other number is spoken.

### Changed — the quest text and the XP join
- **The whole quest text list is one call**, `GET https://prod.fn-api.cc/v1/quests`:
  the target is `data.quests["quest:<id lower case>"].objectives[<id>].count`.
- **An objective with a count above 1 adds up; a count of 1 is a step**, done or
  not done, so `3 of 1` can never be said.
- **The XP join removes the `Quest:` prefix**, which the profile carries and the
  XP service does not.
- **The one row he checked still reads** `Damage opponents beyond 50 meters.
  1,358 of 2,000 done, 68 percent. 10,000 XP. Not claimed.`

### Tests
- Each filter with real rows, an empty result, a quest with no target, a quest
  with no XP, the seven spoken names, the sixty-second rule, the no-read rules
  while the app is behind another app or the section is closed, and one test on
  the real reply shape with 298 active quests.

