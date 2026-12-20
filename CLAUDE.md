# Matchday: notes for Claude

Matchday is Serena's personal "where can I watch this game" app for Android. Scope and features
come from the build prompt in the first session; write the agreed plan to `docs/PLAN.md` and keep
it current.

## Settled before the first session
- **Name:** Matchday. This is final, not a working name.
- **Icon:** `docs/icon.svg` is the chosen design: an amber ticket stub (#FCA311) with a play
  triangle cut out, on navy (#14213D). Build the adaptive launcher icon from it (navy background
  layer, ticket as the foreground, kept inside the safe zone) and a single-colour version of the
  ticket for notifications and the themed icon.
- **Package ID:** `com.serena.matchday`, matching ChargeWatt, Twelve Rounds and the hub. The
  workshop's `decisions.md` lists the prefix as an open question; record this choice there.
- **This repo is public.** Never commit device IPs, keys, key stores, passwords or anything from
  the private workshop notes. Do not commit team or league logo files: load them from the data
  feeds at run time.
- **No betting content** of any kind, as the build prompt says.
- **Already here:** `LICENSE` (MIT), `.gitignore`, `.gitattributes`, `README.md` with Privacy,
  Disclaimer and License sections, and `THIRD_PARTY_NOTICES.md`. Keep the README sections and the
  notices accurate as the app takes shape. Add `RELEASES.md` and `CHANGELOG.md` when the release
  process exists, following ChargeWatt's.