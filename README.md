# Matchday

Matchday answers "where can I watch this, and do I already have it?" for sports events. It is a
personal Android app for one person and a few friends: sideloaded, no store listing.

Status: 1.0.0, the first stable release: NFL, NHL, MLB, UFC and PFL, live plays and stats, free radio,
"What am I missing" and widgets. The plan is in [docs/PLAN.md](docs/PLAN.md); building
and releases are in [RELEASES.md](RELEASES.md); the services table is explained in
[docs/SERVICES.md](docs/SERVICES.md).

## Privacy

Matchday has no accounts, ads or analytics, and no server of its own. The services you tick, your
local teams and your pinned teams are stored only in the app's private storage on the phone.

To show schedules it downloads public schedule data from sports data providers, and it downloads
its services table from this GitHub repo. Those servers see your IP address, as any website does.
Nothing about your choices is sent to them: Matchday always downloads whole-league schedules
(also for "What am I missing") and picks out your teams on the phone. While a game is open on screen, Matchday asks that
game's feed for new plays every 10 seconds, so the league or ESPN can see which game you have open. Team
logos load from the leagues' image servers. Radio buttons open the station's or team's own page, which
may ask for your location; Matchday itself never does. The home screen widgets only show what's already saved on the phone.

To label the "Watch on ..." buttons, Matchday checks on the phone which services' apps are
installed. That check never leaves the phone. "Add to calendar" opens your calendar app with the
event filled in; Matchday never reads your calendar. Alerts are scheduled on the phone.

## Disclaimer

Matchday is an unofficial personal project, provided as is. It is not affiliated with or endorsed
by any league, team, fighter, promotion, broadcaster, streaming service or data provider. Team and
league names and logos belong to their owners and are shown only to identify games.

Listings come from public schedule data and a hand-kept table of which service carries which
network and where each radio stream works. They can be wrong or out of date, and what you can watch depends on your location and
your plan. Check with the service before relying on a listing or paying for anything.

Matchday does not stream games, link to unauthorised streams, or show betting content.

Android is a trademark of Google LLC. Release APKs are installed from outside the Play Store, at
your own risk.

## License

Matchday's code is under the [MIT License](LICENSE), provided "as is", without warranty of any
kind. The app includes open-source libraries under their own licenses; see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).