# Third-party notices

Matchday's own code is under the [MIT License](LICENSE). The Android APK also includes the
open-source software below, each under its own license.

This list must match what the app ships. Update it whenever a library or font is added or removed.

| Component | Copyright | License |
|---|---|---|
| AndroidX Core, Activity, Lifecycle, Navigation Event | The Android Open Source Project | Apache License 2.0 |
| Jetpack Compose (UI, Foundation, Material 3, Material Icons core) | The Android Open Source Project | Apache License 2.0 |
| Material 3 Adaptive (list-detail layout, fold support) | The Android Open Source Project | Apache License 2.0 |
| WorkManager | The Android Open Source Project | Apache License 2.0 |
| Kotlin standard library and kotlinx.coroutines | JetBrains s.r.o. and Kotlin contributors | Apache License 2.0 |
| Coil 3 (compose, network-okhttp, svg) | Coil Contributors | Apache License 2.0 |
| OkHttp and Okio (used by Coil) | Square, Inc. | Apache License 2.0 |
| AndroidSVG (used by Coil SVG) | Paul LeBeau | Apache License 2.0 |

The full Apache License 2.0 text: https://www.apache.org/licenses/LICENSE-2.0

Unit tests also use JUnit 4 (Eclipse Public License 1.0) and org.json (Public Domain). They are not
in the APK.

## Services

Matchday uses these services but does not include their code. Each has its own terms.

| Service | Used for |
|---|---|
| ESPN site API (`site.api.espn.com`), unofficial | NFL and UFC schedules, scores, plays, stats, broadcasters, team colors and logos; NHL and MLB team colors |
| ESPN image CDN (`a.espncdn.com`) | Team logos and fighters' country flags, loaded at run time |
| NHL API (`api-web.nhle.com`), unofficial | NHL schedules, scores, plays, stats, broadcasters, records |
| NHL image CDN (`assets.nhle.com`) | NHL team logos, loaded at run time |
| MLB Stats API (`statsapi.mlb.com`) | MLB schedules, scores, plays, stats, records, TV and radio broadcasters |
| MLB image CDN (`www.mlbstatic.com`) | MLB team logos, loaded at run time |
| GitHub (`raw.githubusercontent.com`) | Downloading the services table from this repo |
| Google Play | "Get ..." buttons open a service's Play Store page |
