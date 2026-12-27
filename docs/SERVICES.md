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

## Radio

`radio` lists free, legal ways to hear a team's own broadcast. The app shows them on the game page.

| Part | What |
|---|---|
| `teams` | per league and team: `stations` (on the air) and `options` (free streams). MLB stations come from MLB's feed instead |
| `leagues` | `both`: options that carry either team of any game. `{id}` in a `url` becomes the league's game number |
| option | `name`, `url` (https only), `region`, `exactAreaPublished`, `device` (`phone` or `computer`, when it only works on one), `note`, `checked` |

- `region` is what the source says, in plain words. **Never guess it.** If the source states no limit, leave
  it out: the app then says it may only work in the team's local area.
- `exactAreaPublished: false` means the source says "local market" but not where that ends.
- No paid options (NFL+, MLB+, SiriusXM) and no unofficial streams.
- Stations and stream rules change every season. Last check: 2026-12-27, from team and station pages.
  Nobody has played the streams from each region.
- No free stream was confirmed for BUF, CHI, LAC, LAR and MIN, or for 8 MLB teams.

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
