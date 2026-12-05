# CLAUDE.md

**My Lists TV**: a lightweight Android TV launcher that uses Stremio-style addons, with My Lists Addon (github.com/Br0ck25/My-Lists-Addon) as its default catalog source. The owner is not a coder: run every command, test and commit yourself, and explain plainly.

The full plan lives in the "My Lists TV: Build Plan" doc the owner shares; `docs/PLAN.md` is the short version that must stay in sync with it.

## Hard rules (1 GB RAM target)
1. Plain Android Views and RecyclerView on Home. **No Compose, no WebView, no AppCompat** on Home. Framework theme only.
2. Never read or copy code from GPL-3.0 reference launchers (FLauncher, Arc Launcher, LTvLauncher, NuvioTV). Ideas only.
3. ExoPlayer (Media3) only for playback. No libmpv, no torrent engine, no on-device P2P.
4. Ship `armeabi-v7a` and `arm64-v8a`. Never assume 64-bit.
5. No analytics, no tracking, no network call that isn't for catalogs, streams, subtitles, updates or sync. Owner-approved addition: sports scores, schedules and tables from the one public sports feed named in `data/SportsData.kt` (`BASE`), plus (owner-approved 2026-12-01, widened 2026-12-05) ESPN's public site API, read only by `data/SportsEspn.kt`: league standings, scoreboards (checked every 15-20 s while the app is open and a league could have a game on), team schedules, and one game's period scores, scoring plays and highlight clips; scores may be saved in the app cache on the box. Also owner-approved 2026-12-05: team and league logos from ESPN's image server (`a.espncdn.com`) and fotmob (`images.fotmob.com`), YouTube trailers (`screens/TrailerActivity.kt`, the app's only WebView, never on Home), skip-intro times from IntroDB (`data/Segments.kt`), the tracking services Trakt, Simkl and MDBList (`data/Tracking*.kt`), and Stremio and Nuvio sign-in and sync (`data/StremioApi.kt`, `data/NuvioApi.kt`). Nothing else new.
6. Debrid keys are secrets: kept wrapped by the Android Keystore (`data/Secure.kt`: addon list, backup recovery code), never logged, never sent unencrypted. Backups are encrypted before leaving the device. Any new place that stores a link or key must use `Secure.wrap`/`unwrap`. Owner-approved exception: a signed-in profile sends its addon list to its own My Lists account over HTTPS (`data/SetupSync.kt`); the server stores them encrypted at rest and refuses to store without its key. Never log them. Owner-approved exception (2026-12-04): the network shares, with their passwords, and recordings a phone leaves for the TV (they carry the stream link) go to the same account over HTTPS (`data/ShareSync.kt`, `data/RecJobs.kt`); the server stores both encrypted at rest and refuses to store without its key. Never log them. Owner-approved exception (2026-12-05): the Live TV playlist and guide links, which carry the IPTV login, go to the same account over HTTPS (`data/SetupSync.kt`), so a new TV gets them; on the box they stay wrapped and downloaded playlists are encrypted (`Secure.writeFile`). Never log them.
7. Images decode at card size. Caches are byte-bounded. Never block the main thread with I/O.
8. Every phase ends in a gate measured on the reference 1 GB box (see docs/PLAN.md).
9. **Ask only about product decisions.** Decide technical choices yourself and say what you chose.
10. Small, root-cause changes. Don't refactor unrelated code. Never skip or loosen a test to get green.
11. Don't commit secrets, keystores or `local.properties`.
12. **No source file over 2,000 lines** (Kotlin, XML, Gradle, workflow). Split by job before it gets there. `SizeGuardTest` fails the build if one does.
13. **One look for every pop-up and menu.** Use `ui/Sheet.kt` (and `Pop.toast` for short messages); never `AlertDialog`, `Dialog`, `PopupMenu` or `Toast`. A new colour, size or radius goes in `Ui.kt` first. `DesignGuardTest` enforces both. See `docs/DESIGN.md`.
14. **Versions:** the CI run number is the build number and the Android version code. The name is 0.1.1 ... 0.1.99, then 0.2.0 ... 0.2.99, then 0.3.0 (`data/Version.kt`, `app/build.gradle.kts`, `.github/workflows/build.yml`: change all three together).

## Working rules (added at the owner's request, from the Karpathy-style guidelines)
These bias toward care over speed. For trivial work, use judgment. Where they meet the owner's rules above, ask only about product decisions and decide technical choices yourself.

1. **Think before coding.** State assumptions. If two readings would change what the user sees, say so or ask. If a simpler way exists, say so and push back. If something is unclear, stop and name what is confusing.
2. **Simplicity first.** The minimum code that solves the problem. No features that were not asked for, no abstraction for single-use code, no configurability nobody requested, no error handling for impossible cases. If 200 lines could be 50, rewrite it. Ask: would a senior engineer call this overcomplicated?
3. **Surgical changes.** Touch only what the task needs. Do not "improve" nearby code, comments or formatting, and do not refactor what is not broken. Match the existing style. Mention unrelated dead code instead of deleting it. Remove only what your own change made unused. Every changed line should trace back to the request.
4. **Goal-driven execution.** Turn each task into a check you can run: "add validation" becomes "write tests for bad input, then make them pass"; "fix the bug" becomes "write a test that reproduces it, then make it pass"; "refactor" means tests pass before and after. For multi-step work, state a short plan with a check after each step. Loop until the checks pass.

## Finding code cheaply (read this before opening source files)
- `docs/INDEX.md` (2 KB): which files to touch for which kind of change.
- `grep -n <name> docs/MAP.md`: every file, class and function with its line number. Then read only that range of that file.
- After adding, moving or renaming code run `python3 tools/gen_map.py` and commit `docs/MAP.md` (CI fails if it is stale).
- Layout: `ui/` shared views and screens, `screens/` activities, `services/` background services, `data/` logic, storage and network.

## Keep the code small (owner's rule)
- UI changes follow `docs/DESIGN.md` (tokens, components, menu rules). Read it before touching a screen.
- Fewest lines that do the job. Before writing anything, look for an existing helper: `ui/Ui.kt` (views, colors, focus), `ui/Cards.kt` (`CardAdapter` for any strip or grid), `data/Http.kt` (all network), `data/Prefs.kt` (all settings), `data/AddonStore.kt` and `data/Catalogs.kt` (addons and catalogs).
- One implementation per job. Add to a shared helper instead of copying code into a screen.
- No new library when the platform already does it. Delete code a change made unused.

## Build
- To look at screens without a TV: `SHOTS_DIR=/some/dir ./gradlew :app:testDebugUnitTest --tests '*ShotTest*'` draws Settings and Home to PNG files (ShotTest skips itself otherwise).
- CI tests, lints and builds the release APK (`:app:assembleRelease`, not debuggable) on every push to main (`.github/workflows/build.yml`), downloadable from the run's artifacts and published as a beta; Actions, "Promote a beta to production" makes a tested beta the production release.
- Locally: `./gradlew :app:assembleDebug` (needs the Android SDK).

## Changes to My Lists Addon
Allowed when the plan needs them (pairing, backup, home.json, schedule). Follow that repo's `CLAUDE.md` exactly (edit `src/` files, run `python build.py`, run `bash verify.sh -q`).
