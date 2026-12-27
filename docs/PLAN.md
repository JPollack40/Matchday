# Matchday plan

Matchday answers "where can I watch this, and do I already have it?" for sports events.
This file is the agreed plan. Keep it current as the app changes.

Written 2026-12-20, from the build prompt in the first session.

## Ground rules

- **No betting content, ever.** No odds, lines, spreads, over/unders, prediction markets, or
  sportsbook names, logos or links. The feeds carry odds (ESPN attaches a sportsbook's odds to NFL events,
  the NHL feed has `oddsPartners`): the parsers never read those fields, so they are never stored
  or shown. Sportsbook apps never appear in the services table.
- **No backend, no accounts, no sync, no LLM at runtime.** Everything lives on the phone.
- **Nothing about one person is hard-coded.** Services and local teams come from first-launch
  setup. Friends install it from the Personal App Hub.
- **No news, standings, fantasy, promotions or ads.**
- No team or league logo files in the repo: logos load from the feeds at run time.

## Data sources (checked 2026-12-20, none need a key)

| League | Source | What it gives |
|---|---|---|
| NFL | ESPN site API `football/nfl/scoreboard?seasontype=S&week=W` | Games for a week, broadcasts, team colors, logos, records, venue, live score, the season calendar (weeks) |
| NHL | `api-web.nhle.com/v1/schedule/{date}` (a week of the league) | Games, `tvBroadcasts` with network and market (H, A, N), logos (SVG), scores |
| NHL colors | ESPN site API `hockey/nhl/teams` | Team colors (the NHL feed has none). NHL and ESPN abbreviations differ for five teams (LAK/LA, NJD/NJ, SJS/SJ, TBL/TB, UTA/UTAH) |
| UFC | ESPN site API `mma/ufc/scoreboard?dates=YYYYMM` | Every event in a month with every bout, per-bout start time, broadcaster, records |
| MLB | `statsapi.mlb.com/api/v1/schedule?...&hydrate=broadcasts(all),team,linescore` | Broadcasts with name, type (TV, AM, FM), language, homeAway, isNational; English radio kept separately as a fallback. Team colors from ESPN, logos from `mlbstatic.com` |

Each feed sits behind one interface (`ScheduleSource`) and is parsed defensively with `org.json`:
a missing or renamed field drops that game or field, never crashes the app, and is counted on the
diagnostics screen. Only US broadcasts are used for now (the services table is US-only).

**Politeness:** refresh on open (at most once every 10 minutes), on pull-to-refresh, and in the
background every 6 hours on any network (WorkManager).

**Live games** (added 2026-12-27) are the exception, and only while Matchday is on screen: the open game
is fetched every 10 seconds while it's live (every 30 seconds from 10 minutes before the start), and the
list's scores once a minute, one request per league that has a game on. Failures back off to a minute.
Nothing is fetched for a game that's over or hours away.

| Live detail | Source |
|---|---|
| NFL plays, team and player stats | ESPN `football/nfl/summary?event=` (its odds and win-probability parts are never read) |
| NHL | `api-web.nhle.com/v1/gamecenter/{id}/` `play-by-play`, `boxscore`, `right-rail` |
| MLB | `statsapi.mlb.com/api/v1.1/game/{id}/feed/live` with a `fields` filter |

Plays and stats are kept in memory only. UFC and PFL cards have no play log; they update with the list.

**Cache:** every normalized game is kept in a local file per league and week, so the app opens
instantly and works offline with the last data, marked "Updated 2 h ago" / "Offline".

## The services table

`data/services.json` in this repo. The app downloads it from
`raw.githubusercontent.com/JPollack40/Matchday/main/data/services.json` on launch and keeps the
last good copy; the same file is bundled into the APK as the fallback (Gradle packs `data/` as
assets, so there is one copy to edit). Updating the table never needs a release.

- `services`: display name, Android package, web fallback, kind (`app`, `bundle` for live-TV
  bundles, `antenna`), free trial text with the date it was last confirmed.
- `networks`: every name the feeds emit (case-insensitive aliases), the services that carry it, and
  any plan or tier needed. Regional sports networks also list their league and teams, and their
  in-market services.
- `outOfMarket`: per league, the service for out-of-market games (ESPN for NHL, MLB.TV for MLB,
  NFL Sunday Ticket for NFL).
- Every row has the date it was checked and a source. Package names are checked on Google Play.

A network name with no entry shows on the game as "Unknown network: X" and is listed on the
diagnostics screen.

## Coverage rules

For each US broadcast of a game:

1. **National network** (CBS, Fox, ESPN, Prime Video ...): covered if any service you ticked
   carries it (the antenna counts for broadcast networks).
2. **Regional sports network** (SN-PIT, MSG ...): if the team it belongs to is one of your local
   teams, it is in-market and covered by its in-market services. Otherwise you are out of market:
   if the game has no national broadcast, the league's out-of-market service carries it.
3. **NFL Sunday afternoon CBS and Fox games** (Sunday, kickoff before 6 PM Eastern) are regional,
   and the feed does not say which game a station carries. They show
   "CBS, if carried locally; otherwise NFL Sunday Ticket", unless one of the teams is your local
   NFL team, in which case it is carried locally. No coverage maps in this version.
4. **Your local NFL team's games** on a streaming or cable exclusive (Prime Video, Netflix, ESPN,
   NFL Network) are also simulcast on a local station in the team's home market, so they count as
   covered if you have an antenna or a live-TV bundle.

A game is "You're covered" if any option is one of your services (naming the service), otherwise
"Not covered" with every service that carries it, free trials and the antenna where they apply.
No prices.

## Screens

| Screen | What |
|---|---|
| Setup (first launch) | 1. Services: checkboxes grouped into single apps and live-TV bundles, plus "I have an antenna". 2. Local teams per league. Both editable later in Settings. |
| Home | Pinned teams' and events' next games at the top; then the week's games: live now first, then upcoming by day (soonest first), then finished (most recent first). Swipe between weeks (NFL weeks from ESPN's calendar, 7-day blocks otherwise). Sport filter chips, "Only what I can watch" switch, search, pull to refresh. |
| Search | Find and pin any team (NFL, NHL) or a single UFC card. |
| Game detail | Teams or fighters, local start time, venue, records, live score; for fight cards the full card in bout order split into inferred segments. Coverage, "Watch on ..." per service, Add to calendar, pin, hide-scores reveal. |
| Settings | Services, antenna, local teams, hide scores (global and per team / per league), alerts and lead time, background refresh. |
| Diagnostics | Unknown networks, feed errors, last refresh per feed, services-table version. |

**Fold 8:** single pane on the cover screen; on the inner screen a two-pane list-detail layout
(list left, game right) from the Material 3 adaptive library, which keeps the selected game when
folding or unfolding and keeps panes off the hinge.

**Gestures:** swipe between weeks, pull to refresh, swipe a card to pin or unpin (with undo),
long-press for quick actions (pin, add to calendar, open service), predictive back.

**Look:** dark theme, bold type, each card accented with both teams' colors and logos. Text sits
on the dark surface, never on a team color; team colors are only stripes and logo backdrops, and
a very dark team color is swapped for its alternate so it shows on the dark background.
Loading placeholders, not spinners. Clear empty and offline states.

## UFC segments

The feed has no main card / prelim labels. Bouts are grouped by their start time: the latest
group is the Main card, the one before it the Prelims, anything earlier Early prelims. The last
bout in the main card is the main event. Shown in bout order, main event first.

## Hide scores

A global switch and per-team (or per-league for fight cards) switches, off by default. When on,
scores, results, records, winners, plays, stats and "Final" status text are hidden on cards, detail pages,
widgets and notifications. A game can be revealed with a tap (for that game only, until the app
closes). Status shows as "Started" or "Ended" instead.

## Alerts (local, no server)

- **Starting soon:** for pinned teams' and events' games, an exact alarm at start minus the lead
  time (default 15 min, adjustable; off per pin). The notification has "Watch on ..." to open the
  right app.
- **Schedule changed:** after each refresh, a pinned game's start time and networks are compared
  with the stored values. A change notifies with old and new values and moves the reminder. The
  first time a game is seen nothing is sent.

## Data model (on the phone)

- `Game`: id (`league:sourceId`), league, start, status (scheduled, live, final, postponed),
  status text, home and away (`Side`: team id, abbreviation, names, logo, colors, record, score),
  venue, US broadcasts (name, type, market), week label; fight cards also have bouts
  (order, start, weight class, two fighters with records, result).
- `Prefs` (SharedPreferences, JSON): services, antenna, local teams per league, pins (team or
  event, alerts on/off), hide-scores switches, lead time, "only what I can watch".
- `Snapshot`: last seen start and networks per pinned game, for change alerts.
- Cache files: one per league and week, plus the services table.

## Libraries

Kept short. Each is listed in THIRD_PARTY_NOTICES.md.

- AndroidX Compose (BOM), Material 3, Material 3 adaptive (list-detail, fold support),
  Activity, Lifecycle: the UI toolkit the prompt asks for.
- WorkManager: polite background refresh.
- Coil 3 (+ OkHttp network, SVG): team logos from the feeds (NHL logos are SVG).
- JUnit and org.json for unit tests only (not shipped).

## Phases

### Phase 1 (released as 1.0.0-beta.1)
NFL, NHL, UFC; services table; setup; home with pins, weeks, chips, search and "only what I can
watch"; coverage flags and options; Sunday regional rule; detail page with watch buttons and
calendar; hide scores; both alert types; diagnostics; cache and offline; Fold two-pane;
adaptive and themed launcher icon and notification icon. Then: release key, tag-driven release,
RELEASES.md, CHANGELOG.md, apps.json entry.

### Phase 2 (built, in testing)
MLB (radio fallback when not covered, MLB regional networks in the table). "What am I missing"
view (remaining scheduled games of pinned teams by service: covered, not covered, which one service
adds the most; labelled as based on the current schedule). Home screen widget: next pinned game,
service and coverage flag, one size for the cover screen and a wider one for the inner screen,
respecting hide scores.

How it was built:
- "What am I missing" downloads the rest of the season league-wide (NFL by week, NHL by week following
  the feed's `nextStartDate`, MLB a month per request with a `fields` filter, about 25 KB a month
  compressed), cached 12 hours, and picks out the pinned teams on the phone, so no request names a team.
  "Adds the most" tries each service you don't have (and the antenna) on the games you can't watch.
- Widgets are plain RemoteViews (no extra library) drawn from saved data only. They redraw after every
  refresh and settings change, and every 30 minutes so "Today 7 PM" turns into "LIVE".
- On the inner screen with nothing picked, the next game opens in the right pane; folding goes back to
  the list if that game was opened this way.

### Phase 3
Boxing and other MMA (probe ESPN; map by promoter where no broadcaster field; "check listing" when
unknown). Then the Frontier League, only if its schedule has a clean source; stop and ask if it
needs brittle scraping.

Findings (2026-12-20):
- ESPN's MMA feed (`sports/mma/<promotion>`) has upcoming PFL cards with broadcasters; added as
  League.PFL on the UFC parser. Bellator, LFA, KSW, Cage Warriors and RIZIN return no events.
- ESPN has no boxing feed. TheSportsDB's free tier returns at most 15 fights a season with no start
  times and no broadcasters. Waiting on Serena's call (see Open questions).
- Frontier League: MLB's stats API lists its 18 teams (league 442) but no games; the league's own
  site has no data feed. Only scraping would work, so it's on hold until Serena decides.
- Added at Serena's request: "Fewest services for one team" (exact set cover over the services
  table, per team, from the league-wide season download).

## Open questions

- Boxing: build on TheSportsDB's limited free data (every card "check listing"), or skip for now?
- Frontier League: scrape the league site, or skip?

- (Settled in Phase 2) Network names with a sportsbook or casino sponsor: the MLB parser cuts every
  "presented by ..." suffix, and shows a team's local TV by name only when the services table knows
  it (with a neutral name); otherwise it's "<Team> local TV". The feed's own text never reaches the
  screen for an unknown local network.
