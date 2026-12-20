# Releases

Matchday releases are built and signed by GitHub Actions when a version tag is pushed, and the
workshop's app hub offers them as updates. Same setup as ChargeWatt.

## The signing key

Lives outside the repo, in `C:\dev\matchday-keys`:

- `matchday-release.jks`: the key store (alias `matchday`, cert SHA-256 `3b11e46a…1f696333`)
- `keystore.properties`: its path and password, read by local builds through
  `matchday.signing=C\:/dev/matchday-keys/keystore.properties` in `local.properties`
- `matchday-release.jks.base64.txt`: the same key store as one line of text, for the GitHub secret

**Back it up** outside the VM (a password manager is ideal). If it's lost, phones can't take updates
until Matchday is uninstalled and reinstalled, which deletes your services, teams and pins. Never
commit it: `*.jks` and `keystore.properties` are git-ignored.

Local builds (Android Studio, the tray tool) are signed with the same key, so a local build and a
release can replace each other without reinstalling.

## One-time: give GitHub the key (4 secrets)

github.com/JPollack40/Matchday > **Settings > Secrets and variables > Actions > New repository secret**:

| Name | Value |
|---|---|
| `MATCHDAY_KEYSTORE_BASE64` | the whole contents of `matchday-release.jks.base64.txt` |
| `MATCHDAY_KEYSTORE_PASSWORD` | `storePassword` from `keystore.properties` |
| `MATCHDAY_KEY_ALIAS` | `matchday` |
| `MATCHDAY_KEY_PASSWORD` | the same password again |

Copy the base64 text without opening it (PowerShell):

```
Get-Content C:\dev\matchday-keys\matchday-release.jks.base64.txt -Raw | Set-Clipboard
```

## Making a release

```
git tag v1.0.0-beta.1
git push origin v1.0.0-beta.1
```

`v1.0.0` is stable; `v1.0.0-beta.1` is a beta (a pre-release, never "latest"). The version code is
MAJOR × 1,000,000 + MINOR × 10,000 + PATCH × 100 + n (the beta number, or 99 for stable), the same rule
as Earshot and ChargeWatt. A local build is the latest tag's code + 1: it installs over that release,
and the next release installs over it. Before the first tag, local builds are 0.9+dev (code 1000000).

The workflow runs the unit tests, builds the release APK, checks its signature, and publishes
`matchday-<version>.apk` with a `.sha256` file beside it.

## The services table needs no release

`data/services.json` is downloaded from `main` at launch. Push a table fix and phones pick it up the
next time Matchday opens. See [docs/SERVICES.md](docs/SERVICES.md).
