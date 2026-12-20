# The services table

`data/services.json` says which streaming service carries which TV network. No feed has this, so
Matchday keeps its own table.

- The app downloads the file from this repo's `main` branch at launch
  (`raw.githubusercontent.com/JPollack40/Matchday/main/data/services.json`). Push an edit and every
  phone picks it up next time Matchday opens. No release needed.
- The same file is built into the APK, so the app still works offline or if GitHub is down.
- **No sportsbook apps or betting content, ever.**

## Shape

| Part | What |
|---|---|
| `services` | `id`, `name`, `kind` (`app`, `bundle` for live-TV bundles, `antenna`), Android `package`, `web` fallback, `trial` (`text` and the date it was `confirmed`), `checked`, `source` |
| `networks` | `name` shown in the app, `aliases` (every spelling the feeds send; matched without case), `kind` (`broadcast`, `cable`, `streaming`, `rsn`), `carriers` (service and `plan` or tier needed; `league` when a carrier only covers one league on a shared network, such as a Kings-only package on ABTV), `checked`, `source` |
| `rsn` | regional networks only: `league` and `teams` (the league's abbreviations: NHL `PIT`, `NJD`, `TBL`; MLB `PIT`, `AZ`, `CWS`). A list of these when one network carries teams in two leagues |
| `outOfMarket` | per league, the services for games outside your market |

`verified: false` marks a row or carrier that could not be confirmed from a page read directly.
`notes` is for people; the app ignores it.

## When the app says "Unknown network: X"

Settings → Diagnostics lists every network name in the loaded games that the table doesn't know.
Add `X` to the right network's `aliases`, or add a network for it, then push.

## Checking rows

1. Find a current source (the service's own channel lineup or help page beats a news article).
2. Update the row and its `checked` date and `source`.
3. For a new package name, open `https://play.google.com/store/apps/details?id=PACKAGE` and make
   sure it's the right app. Never guess a package name.
4. Bump `updated` (YYYY-MM-DD). The app keeps whichever copy, bundled or downloaded, is newer.

Last full check: 2026-12-20 (32 services from the research pass, plus NFL Sunday Ticket; 50 networks).
