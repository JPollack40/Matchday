# Changelog

## 1.0.0 (2026-12-27)

The first stable release: everything in the betas, plus the changes below. Tested on an emulator with live NFL
games; live NHL and MLB games not yet tested in the app.

### Live games
- The game you have open updates every 10 seconds while it's on: score, clock, and the current down or
  count. Scores on the list update every minute. Both stop when Matchday leaves the screen.
- Play log, team stats and player stats on the game page, for NFL, NHL and MLB. Hidden with the score
  when scores are hidden.

### Listen
- "Listen free on the radio": each team's own broadcast, home team first, with its stations, free ways to
  stream it, the region each one works in, and whether it needs a phone or a computer. All 32 NFL teams are
  listed (5 have no confirmed free stream); NHL by TuneIn; MLB where a free stream is known.
- Shown for every NFL, NHL and MLB game that isn't over, not only MLB games you can't watch.

### Fixes
- The sports you pick on Home are remembered.
- The very first launch opens on this week, not a few weeks back.
- NFL games pinned from another week load again (ESPN stopped accepting date ranges for the NFL).
- A services table from GitHub that's older than the built-in one no longer replaces it.

## 1.0.0-beta.3 (2026-12-20)

### Leagues
- PFL fight cards, from the same ESPN feed as the UFC (search, pins, hide scores, alerts).

### Where to watch
- "Fewest services for one team" on the What am I missing screen: pick any team and see the smallest
  set of services that, with what you already have, shows every game that has a network. It searches
  every combination, so the answer is the true minimum. Games no service covers for you, and games
  with no network yet, are listed separately. No prices.

### Fixes
- Services you don't have say "Get", not "Watch on", even when their app is installed (NFL Sunday
  Ticket lives in the YouTube app).
- Home's header is shorter, so the cover screen shows more games: "Only what I can watch" is now the
  "Can watch" chip at the start of the sports row.

## 1.0.0-beta.2 (2026-12-20)

Phase 2, tested on a Samsung Galaxy Z Fold 8 (widgets and live MLB games not yet tested on the phone).

### Leagues
- MLB, from MLB's own schedule feed (statsapi.mlb.com). Team networks, local over-the-air stations and
  national games (FOX, FS1, NBC and Peacock, TBS and HBO Max, ESPN, Apple TV, Netflix, MLB Network).
- Sponsor names are cut from network names ("X.TV presented by ..."). A team network the services
  table doesn't know shows as "<Team> local TV", so a betting sponsor's name can never appear.
- One regional network can now carry teams in two leagues (SportsNet Pittsburgh: Penguins and Pirates).

### Where to watch
- MLB games you can't watch list the teams' radio stations.
- "What am I missing": your pinned teams' remaining games, sorted into covered, if carried locally,
  not covered and no network yet, plus the one service (or the antenna) that would add the most.
  Open it from the Pinned section on Home or from Settings.

### Widgets
- "Next game" (2 x 2, for the cover screen) and "Next game, wide" (4 x 2, for the inner screen): your next
  pinned game, when, and whether you can watch it. The wide one adds the network and the game after.
  Scores only for live games, and never when scores are hidden.

### Fixes
- Phones older than Android 14 could close on start or never load NHL games: one date call only
  exists from Android 14. Replaced with one that works from Android 8.
- The coverage label on cards no longer cuts off early in the narrow two-pane list.
- The inner screen no longer leaves the right half empty before you pick a game: it shows your next
  game, and goes back to the list if you fold the phone.
- Home starts on the sports of your local and pinned teams instead of always NFL.

## 1.0.0-beta.1 (2026-12-20)

Phase 1, tested on a Samsung Galaxy Z Fold 8 (One UI, Android 17).

### Leagues
- NFL (ESPN), NHL (NHL), UFC (ESPN). Odds and other betting data in the feeds are never read.

### Where to watch
- Services table (`data/services.json`), downloaded at launch with a built-in copy as fallback:
  33 services (single apps, live-TV bundles, an over-the-air antenna) and 50 networks, including the
  NHL regional networks and their teams. Each row has a source and the date it was checked.
- "You're covered" or "Not covered" on every card and game page. Not covered lists every service
  that carries the game, with free trials and the antenna where they apply. No prices.
- Local teams decide in-market vs out-of-market: NHL regional networks for local teams, the NHL
  out-of-market package for the rest.
- Sunday afternoon CBS and FOX NFL games: "CBS, if carried locally; otherwise NFL Sunday Ticket",
  unless your local team is playing.
- Any network the table doesn't know shows as "Unknown network: X" and on the Diagnostics screen.

### Screens
- First-launch setup: your services, then your local teams. Both editable in Settings.
- Home: pinned teams' and events' next games, then the week's games; swipe between weeks, sport chips,
  "Only what I can watch", pull to refresh, swipe a card to pin or unpin (with undo), long-press for
  quick actions.
- Search: find and pin any NFL or NHL team or a UFC card.
- Game page: teams or fighters, local time, venue, records, live score; UFC cards in bout order split
  into main card and prelims (worked out from start times). "Watch on ..." opens the app, or its Play
  Store page or website. Add to calendar.
- Fold: one pane on the cover screen, list and game side by side on the inner screen.

### Hide scores
- Global and per team (per league for UFC cards). Hides scores, results, records and winners on cards,
  game pages and notifications. Tap Reveal on one game.

### Alerts
- Starting soon for pinned teams and events, with "Watch on ..." (lead time 5–60 min; off per pin).
- Schedule changed: a pinned game's time or network changed, with old and new values.
- Background refresh every 6 hours.
