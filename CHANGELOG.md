# Changelog

## Unreleased: 1.0.0-beta.1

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
