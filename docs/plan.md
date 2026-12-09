# Televisor for Android: build plan

**Status:** version 1.3, 2026-12-09. M0 done on 2026-12-09 (started 2026-12-07 on the owner's go). M2 started on 2026-12-09 (owner's go). The server side (the JSON API, milestone M1) is built and live.
**Approval:** each milestone starts only when Thiesi, the owner, says so.
**Ownership:** this file belongs to the app's developer and is kept up to date with each slice. Server-side work (the API) is done in the Televisor website's repo and requested from its developer.

## 1. Goal

A native Android app for phones and Android TV, backed by Televisor. The aim: "probably the first *really* useful Android EPG app". German EPG apps today are mostly ad-funded magazine apps. Televisor already has what they lack:

- no ads, no tracking, no third-party SDKs;
- your own line-up, regional variants and hidden genres;
- a planner that resolves overlaps with reruns and the Mediathek;
- direct Mediathek streams, with all languages for arte and ZDF;
- review links where they are reliable.

The app adds what a website does poorly:

- reminders before picked programmes;
- one tap from a programme to the stream in VLC or another player;
- a home-screen widget;
- working offline;
- the guide on the TV itself.

## 2. Principles

These carry over from the website and the station. They are not up for trade-off.

1. **Works without an account**, like the website. Signing in only adds sync.
2. **Built so other people *could* use it**, even if no one ever does. That includes Android TV, which is tested on emulators.
3. **Only reliable data gets a colour or a link**, as on the website.
4. **No tracking and no third-party SDKs.** No Firebase, no analytics, no crash reporters that phone home. Reminders are local alarms, so no push is needed.
5. **No live TV through Televisor.** Passing on DVB reception would be rebroadcasting. The broadcasters' own public live streams may be *linked*, like the Mediathek.
6. **No broadcaster logos or names in the app's branding.** Nothing should look like an official ARD or ZDF app. Channel names as plain text in the guide are fine, as on the website.
7. **Station design rules** (NETWORK XXIII's DESIGN.md):
   - dark only ("Raza");
   - red only for the "on air" lamp;
   - amber for warnings and conflicts;
   - steel blue for controls;
   - green only for measured readings;
   - the genre palette from the website.
8. **One source of truth.** Planning, Mediathek matching, genres, reruns and review links stay on the server. The app shows what the API returns and does not re-implement them. Where the app must apply a rule itself (genre and text filters on its offline cache), it follows the website's rules exactly, and tests check that it lists the same programmes as the website.

## 3. Decisions

| Topic | Decision | Date |
|---|---|---|
| Android TV | In scope | 2026-12-05 |
| Account | Optional; the app works without one | 2026-12-05 |
| Stack | Native Kotlin + Jetpack Compose (Material 3); Compose for TV (`androidx.tv`) for TV. minSdk 26, target/compileSdk 36. OkHttp, kotlinx.serialization, coroutines/Flow, DataStore, Keystore-backed vault, Room for the offline cache. No DI framework. | 2026-12-05 |
| Sign-in | The station's existing login in a Custom Tab, code + PKCE. Televisor's server exchanges the code and issues its **own** revocable app token. TV: Televisor's own pairing, final (owner's decision, 2026-12-08), not the login service's device flow: the experience is the same, it is less work, Televisor's app tokens outlive the login service's refresh tokens, and after pairing nothing depends on the login service. Revisit only if a second station app needs TV sign-in. If the browser is already signed in, the Custom Tab may finish without showing a login page. | 2026-12-05, updated 2026-12-08 |
| Reminders | Local alarms (AlarmManager / WorkManager), no push. Off until turned on; before the airings the server's plan puts on TV | 2026-12-05, detailed 2026-12-09 |
| Exact alarms | Explained in the reminder section, with a button to the system setting, while the permission is missing (no dialog of its own); without it, reminders come up to ten minutes early (an alarm window that ends at the reminder time) | 2026-12-05, detailed 2026-12-09 |
| Release flow | CI builds an unsigned AAB; the owner signs it locally with the upload key; Play App Signing holds the app key. Signing material never enters the repo, CI or any agent. | 2026-12-05 |
| Repository | This public repo, `Thiesi/Televisor-Mobile` (`Thiesi/Fernseher-Mobile` until 2026-12-09; GitHub redirects the old name), BSD 2-Clause. The API stays in the website's repo. | 2026-12-07 |
| Name and ID | App name "Televisor" (in both languages; a name, not translated), application ID `de.networkxxiii.televisor`, host `televisor.networkxxiii.de`. Until 2026-12-09 the service was "Fernseher" and the app `de.networkxxiii.fernseher`, which went to internal testing in M0.5 and M2.10; the owner chose a new Play app over keeping the old ID (only he had installed it), so the new app has its own app-signing key and the old one is retired. The old host redirects (301/308) to the new one and does not serve App Links. The Kotlin packages and the namespace stay `de.networkxxiii.fernseher` (invisible, independent of the ID). Icon designed in M0 within the station rules. | 2026-12-05, renamed 2026-12-09 |
| Play account | Personal developer account. Google's closed-test rule (12 testers, 14 continuous days before the first production release) applies if the account was created after 13 November 2023; to be checked in M0, and M7 planned around it. | 2026-12-05 |
| Toolchain | The one ChitChat Mobile runs in CI: Gradle 8.13, AGP 8.13.2, Kotlin 2.3.21, Compose BOM 2026.06.01, JDK 17. AGP 8.13 supports SDK 36 at most, so SDK, AGP and Kotlin move together. | 2026-12-07 |
| Module layout | `app`, `tv`, `core:api`, `core:data`, `core:ui`. Features are packages inside `app` and `tv`, not modules of their own: the phone and the TV share data and tokens, not screens. A module is created when its first code arrives. | 2026-12-07 |
| Tests | JVM: JUnit, Robolectric and Roborazzi screenshot tests (reference images in the repo, compared in CI). Robolectric runs SDK 34, because SDK 35+ under Robolectric needs Java 21; emulator journeys cover API 35 and 36. | 2026-12-07 |
| Backup | Only the settings file (`settings.xml`: line-up, hidden genres, picks, the planning preference and the reminder time). The cache is refilled by sync; the sign-in token is never backed up. On since M2.8. | 2026-12-09 |
| Offline cache | Whole broadcast days in Room, stored as the API delivers them. It is a cache: a schema change drops it and the next sync refills it. Sync when the app comes to the front if the last complete sync is older than 30 minutes, on pull-to-refresh, and daily in the background (WorkManager, network required). The stale notice follows the website: the last EPG grab known to the device is more than 6 hours old. | 2026-12-09 |
| Planner | The plan is the server's (`POST plan`); the app stores only the picks (the website's selection code) and the preference, and keeps the last plan as a cache outside the backup. | 2026-12-09 |
| App icon | The website's Televisor mark: a TV set in steel blue with its power lamp lit red, on the panel colour, as an adaptive icon with a themed one-colour variant. The lit lamp is the station's red lamp ("on, usable now"): one red dot, no glow. Checked with the station's docs. | 2026-12-07 |

## 4. Open questions

None at the moment. New questions for the owner go here.

## 5. Architecture

### 5.1 The API (server side, built)

Base URL `https://televisor.networkxxiii.de/api/v1/`. The former `fernseher.networkxxiii.de` redirects to it (301, and 308 for POST), so 0.2.0 still works. The OpenAPI schema is at `/api/v1/openapi.json`; contract tests check it in both repos.

- Endpoints: `GET /api/v1/` (index: days available, `archive_first`), `channels`, `genres?lang=`, `days/{date}`, `events/{id}`, `media/{id}/stream[?q=]`, `search?q=&g=[&when=past]`, `POST plan`.
- Answers set no cookie, carry `X-Fernseher-API: 1`, and errors (429 included) are JSON.
- **Daily bundles:** the app syncs whole broadcast days (all channels), not cells. The EPG reaches about 30 days ahead; the first 8–9 days carry descriptions (about 150 KB gzipped each), later ones only titles and times (about 27 KB each). A full sync is about 30 requests and 2 MB; afterwards most days answer 304 thanks to `ETag` / `If-None-Match`. Sync the days the index lists, nearest first, and spread the requests so the app stays well below the API's per-IP rate limit.
- **Anonymous use sends nothing personal.** The app downloads all channels and applies line-up, variants and hidden genres on the device. The one exception is the plan: computing it sends the picked programme ids, which the server does not store.
- **Genre-only searches over the whole range are slow on the server** (1–2 s). With a cache, the app filters genres locally.
- **Still to build on the server:** app tokens and `/api/v1/me/…` sync (M4), TV pairing (M6).

### 5.2 App

- **Modules:**
  - `app` (phone; features as packages: guide, programme, planner, settings, widget);
  - `tv` (Android TV, M6);
  - `core:api` (client + DTOs, M2.2);
  - `core:data` (repository, offline cache, sync, M2.2);
  - `core:ui` (station tokens, fonts, components).
- **Checks:** `tools/check.sh` is the one gate script, run by CI and by the heavy test runner: unit tests, screenshot comparison, debug and R8 release builds, lint (warnings are errors), unsigned release bundle, licence check, test APK. Emulator journeys run in CI on pinned API 35 and 36 images (`.github/scripts/pin_emulator_image.py`), in UTC.
- **Offline cache:** Room, about 10,000 programmes per week.
- **Streams:** an `ACTION_VIEW` intent with the stream URL and its video MIME type, so the user's player opens it (VLC, mpv, the system player). For arte and ZDF the API returns the all-language HLS master; for others, the best MP4.
- **Links:** App Links for `https://televisor.networkxxiii.de/event/…` and `/channel/…` open in the app when it is installed (M3).

## 6. Milestones

Each slice is one reviewable piece. A slice is done when it is committed with tests, CI is green, and it is checked on an emulator (or on the owner's phone where stated).

### M0: Foundations

| Slice | Content | Done when |
|---|---|---|
| 0.1 | ~~Repo, name/ID and account type decided~~ | Done 2026-12-05/07; Play account creation date still to check |
| 0.2 | Gradle wrapper, version catalog, modules, `.debug` suffix, R8 for release, licence check. Strings in resources and test tags from day one. | `tools/check.sh build` green. *Done 2026-12-07.* |
| 0.3 | CI (GitHub Actions): unit tests, lint, debug + unsigned release AAB, mapping.txt artifact. Emulator journeys on pinned API 35/36 images, UTC timezone. | CI green on an empty "hello" screen. *Done 2026-12-07* (build gate, journeys on API 35 and 36; the gate also green on the test runner). |
| 0.4 | `core:ui`: station tokens (colours, type, spacing), components (lamp, chip, genre edge, card), dark theme, German and English. App icon designed, checked with the station's docs, decided by the owner. | Screenshot test of a component sheet. *Done 2026-12-07*, icon decided the same day. M0's code reviewed afresh the same day; the findings that held up are fixed. |
| 0.5 | Release dry run: the owner signs the AAB locally and uploads it to Play internal testing | Installs from Play. *Done 2026-12-09:* versionCode 1 (CI run 47928516609) signed locally, in internal testing with Play App Signing, installed on the owner's phone. Play's automatic protection (installer check) is off. The next upload needs versionCode 2. |

### M2: Phone app, read-only and without an account

| Slice | Content | Done when |
|---|---|---|
| 2.1 | App shell: navigation (Now · Guide · Search · Planner · Settings), edge-to-edge, German and English, TalkBack labels | Journey test runs through all tabs. *Done 2026-12-09:* bottom bar like the website's `nav.main` (rail from 600 dp); the Settings tab is "Optionen" in German, which fits a 64 dp tab at 320 dp. |
| 2.2 | API client, Room cache, sync: on start, on pull-to-refresh, and daily in the background. ETag-aware. Stale-data banner like the website's. | Works in flight mode after one sync. *Done 2026-12-09:* `core:api` and `core:data`; a full first sync is about a minute on an emulator, then mostly 304s; checked on an emulator against production, then in flight mode. |
| 2.3 | **Now:** now and next on your channels, with the red on-air lamp | Screenshot tests. *Done 2026-12-09:* one row per channel of the line-up (the default line-up until 2.8): time, lamp, minutes left, title, genre edge and tag, then the next programme; a gap says so; no data shows the test card. |
| 2.4 | **Guide:** grid (time × channels, horizontal scroll, "now" line, genre edge) and list view; days back and forward | Smooth on a mid-range emulator profile. *Done 2026-12-09:* the grid is the broadcast day (05:00 to 05:00) at the website's day-view scale (4 dp a minute), opening half an hour before now; the now line is steel (red stays the lamp's); cells are composed only near the visible hours, and their text stays in view when a cell starts off-screen; TalkBack hears each cell in full and can scroll the grid, and the list view is the accessible alternative. The list leaves out what has ended today. Measured on the Medium Phone profile (API 37, software GPU), release build: grid flings 12 to 16 % janky frames against 5 % for the plain Now list, the gap almost all GPU time; to recheck on a real phone in 2.10. |
| 2.5 | **Channel page:** one channel's day with the genre and text filters | Same programmes as the website. *Done 2026-12-09:* opened from a channel in the guide (grid or list); regional variants, days back and forward, the text filter, chosen and left-out genres, gaps of half an hour or more without a filter, the count, and "show all". The rules are the website's code, quirks included (the title is normalised, the episode title only lower-cased; an unknown genre matches no chosen genre and is never left out). Checked against the website on the emulator: ZDF with "Nachrichten", 14 of 34 on 9 December and 14 of 30 on 10 December, on both. Hidden genres plug in with 2.8. |
| 2.6 | **Programme page:** details, other airings, Mediathek links. "Play" hands the stream to a player; "Open in the Mediathek" opens it in the browser. Review links. | Opens VLC with an arte master on an emulator. *Done 2026-12-09:* opened from Now, the grid, the list and the channel page, on the current tab. The stored programme shows at once; the details (description, flags, age rating, parallel channels, removed or unconfirmed notices, Mediathek entries, reviews, other airings) load from the API, and without a connection the page says so and offers a retry. "Play" asks the API for the stream and hands it to a player in the app's task (HLS as `application/vnd.apple.mpegurl`); without a player it says so. Checked on the emulator: arte "360° Reportage", the system offered VLC 3.7.1, and VLC played the all-language master. On VLC's very first start its own setup swallows the stream; after that it plays directly. Also fixed: a guide restored on a later day showed yesterday; it now keeps only a day the user chose. |
| 2.7 | **Search** and genre chips (chosen and left-out genres, as on the website) | Same hits as the website. *Done 2026-12-09:* the website's search is its guide list "everything", so the app runs that over the cache, offline: every variant of the line-up's channels (as the website's `shown_ids`), from now to the end of the data, by start and grouped by day, with the channel page's text and genre filters, the count and the first 300 rows. Ties at the same start follow the line-up's order (the website's internal channel id is not in the API). The search reads the cache without descriptions. Checked on the emulator against the website in the same minute: "tatort" 100, "sportschau" 42, "heute journal" 55, "fussball" with sport chosen 9 and with sport left out 6, on both. |
| 2.8 | **Settings:** line-up (order, hide, regional variant) and hidden genres, stored on the device | Changes show at once in all views. *Done 2026-12-09:* the website's "Channels and genres" page in the Settings tab, applied as you tap (no save button). The line-up is stored as the website's spec string (`das-erste.zdf.ndr-fs-nds.!kika`; empty is the default), so M4 can sync it as it is; its rules are the website's (`epg.lineup`, tests ported): new channels follow, shown, at least one channel stays shown, shown channels are numbered from 01. Hidden genres drop out of Now ("hidden genre" in place of what runs), the list, the channel page and search (with the website's "N programmes of hidden genres … are left out" note and a link to the settings), leave a dashed gap in the grid, and can no longer be chosen or left out in a filter. Backup is on for the settings file only (`settings.xml`); the cache is not backed up. Checked on the emulator: ZDF moved up and news hidden show at once in Now and the grid. |
| 2.9 | **Archive:** past days on demand (`days/{date}` since `archive_first`), archive search (`search?when=past`), earlier airings and "last confirmed" / "removed" | Same as the website's archive. *Done 2026-12-09:* the Guide's and the channel page's day arrows go back to `archive_first`; a day before the synced ones is fetched when shown, is never stored, and the last seven are kept in memory (a "loading" line, or a notice and "Try again" when offline or failing). The Search tab has the website's "Everything" / "Archive" choice; the archive asks `search?when=past` with the words and chosen genres a moment after typing stops, and leaves out on the device what the website leaves out (channels outside the line-up, left-out and hidden genres). The API has no parameter for left-out genres, so when it sends only its newest 300 the app's list can be shorter than the website's; noted, no request made for now. Earlier airings and "removed" / "last confirmed" came with 2.6 and work for archive programmes, which are read from the API. Checked on the emulator against the real API: Sun 6 Dec in the grid, "tatort" in the archive gives the API's 26. |
| 2.10 | Internal testing release; the owner uses it | Feedback recorded. *Done 2026-12-09:* 0.2.0 (versionCode 2, CI run 48352971224) signed by the owner and on his phone. Feedback: it works, and the grid scrolls "buttery smooth" (the smoothness check left open since M2.4). |

*M2 review (2026-12-09, a fresh review agent over `main..dev`), fixed:* the channel page's number is the person's line-up number (none for a hidden channel); dates on the programme page are calendar days in Berlin, as the website's (00:30 on Thursday says Thursday); Now, the grid and the list name the channel ("NDR"), not the regional variant; regional variant chips are a selectable group with 48 dp targets; Now no longer flashes the test card while the cache is read; syncs started from the screens run for the whole process, and a cut-off sync keeps the index's days and the archive's start; the Guide shows the hidden-genres note; on the archive's first day the channel page's gaps start where the data starts; earlier airings show the newest ten with the website's note; a malformed date from the server is a server error, not a crash; missing test tags added. *Left as they are:* in the archive search the hidden-genres count covers the API's hits, which are already narrowed to the chosen genres, so with a genre chosen the note can be missing where the website shows it (one extra request would fix it; not worth it now); search re-reads the upcoming programmes on each write during a sync (fast enough on the owner's phone so far; revisit if it stutters); the current tab is set during composition (works; tidy later).

### M3: Planner, reminders and links

| Slice | Content | Done when |
|---|---|---|
| 3.1 | Picks stored on the device; plan from `POST plan`; conflict view like the website's | Same plan as the website. *Done 2026-12-09:* picks are the website's selection code (`ct4.ct5!`, base-36 ids, `!` for important, at most 60) in `settings.xml`, so they are backed up and M4 can sync them as they are; the planning preference sits beside them. The Planner tab asks `POST plan` with the picks, the preference and every variant of the hidden line-up entries as `skip_channels` (as the website), a moment after the last change, and again when the programme data changes; the last plan is kept in `no_backup/plan.json` and shown, marked with its time, when offline. The page is the website's planner: count, preference (stacked below 560 dp), the amber overlap notice, "Watch on TV" by time, "Watch in the Mediathek", "Can't be planned", the reason chips in the website's tones, the why lines with links, ✕ per pick, the share card with the `?p=` link and the system share sheet, the not-optimal note, "Remove all picks" (asked once more; steel, not red), and the empty test card. Picking: a "+" / "✓" toggle on the list rows of the Guide, the channel page and search while a programme has not ended; on the programme page "+ Plan" / "✓ In the planner", the ☆/★ important toggle and "To the planner". The grid marks picked cells with a ✓ and has no picking corner (far below a 48 dp target). Checked on the emulator: four picks with one overlap gave the same assignments, reasons, certainties and conflict as `POST plan` for the same picks. |
| 3.2 | Reminders: a notification N minutes before, with the notification channel and permission flow; exact-alarm request with fallback; rescheduled after reboot and after an EPG change | Emulator test across reboot and time shift. *Done 2026-12-09:* the reminder time (off, 5, 10, 15 or 30 minutes; off by default) is a setting in the backed-up settings, chosen in Settings and on the Planner page. A reminder comes before each pick the plan puts on TV, at the airing the plan chose (a rerun included); Mediathek picks and those that cannot be planned get none (the Mediathek follows in 3.3). A worker sets the alarms from the plan: from the stored plan if it was made for the same picks and the same programme data, else from a new `POST plan`, and offline from the stored plan for the same picks; it runs when the picks, the preference, the hidden channels, the reminder time or the programme data change, after the background sync, and after a restart, an update, a clock or time-zone change and a change of the exact-alarm permission. Turning reminders on asks for notifications (Android 13+); while they are off, or the exact-alarm permission is missing, the section says so with a way to the system setting. Without exact alarms a reminder comes in the ten minutes before its time. The notification channel is "Erinnerungen" / "Reminders"; a reminder whose programme has ended is dropped. Checked on the emulator (API 37): the Tagesschau picked with 30 minutes, the alarm first in the window (no exact permission), exact after granting it; after `adb reboot` set again within seconds; with the clock moved to 20 seconds before, the notification came on time. |
| 3.3 | Reminder actions: "Open", "Play in the Mediathek", "Snooze" | Journey test. *Done 2026-12-09:* a TV reminder opens the planned airing's page (tap or "Open") and offers "Remind me later" (ten minutes, while that is before the end; exact when allowed). A pick the plan expects in the Mediathek (not there yet) now gets a reminder when its own airing ends, "Probably in the Mediathek now", with "Play in the Mediathek": the app opens the programme page and hands the stream to a player as soon as the entries are in (the page's own Play: an entry with streams, the one matched to this airing first), shown for a day. Picks already in the Mediathek get none. The activity is single-top and opens pages asked for from outside on top of the current tab (the path App Links use in 3.4). Journey tests: opening and playing from the notification's intents. Checked on the emulator: "Remind me later" set the alarm ten minutes on and the reminder came again; "Open" showed the Tagesschau page; "Play" for "Westend Girl (1/6)" handed the WDR stream to the system's player. |
| 3.4 | App Links: website links open in the app; planner share links (`?p=`, as the website) import picks | `adb` App Link verification passes. *Built 2026-12-09:* links to `televisor.networkxxiii.de` open the app for the pages it has, read as the website reads them: the start page (guide), `/event/<id>`, `/channel/<slug>?d=<date>` and `/planner`; the rest of the site (sign-in, account and the rest) stays in the browser, as do the old host and plain http. A shared selection (`/planner?p=…`) opens as the website shows it: its plan with this device's mode, the notice "This is a shared selection…", and "Use this selection", which replaces the own picks; until then the own picks and the stored plan stay untouched, and a link holding the own selection opens the own planner. Tests for the link reading, a programme link and the shared selection. Checked on the emulator with the host selected by hand for the debug app: a shared link of two real programmes, taking it over, a channel day, a cold start from a programme link, the start page, and `/account` going to the browser. `assetlinks.json` is live on the host (2026-12-09) for `de.networkxxiii.televisor` with Play's app-signing key and the owner's upload key, so builds from Play and builds he signs himself both verify; Google's Digital Asset Links API reports both as linked. *Done 2026-12-09:* on the owner's phone, with 0.3.0 from Play, a website link opens the app. |
| Review | Fresh review at the end of M3 | *Done 2026-12-09:* no crash or security hole; fixed what held up: a reminder that came early (window alarm) is no longer set again when the reminders are recomputed before its time, and a reposted notification no longer alerts twice; "Remind me later" is kept with the reminders, dropped when the pick or reminders go and set again after a restart; a shared link with no readable picks opens the own planner, and the shared page offers no "Use" for an empty selection (it would clear the own picks); "Play in the Mediathek" with no stream yet says so; the reminders' intents carry a per-install secret (the activity is exported); a start from Recents doesn't replay a handled reminder; the plan file has one writer at a time. |

### M4: Account and sync

| Slice | Content | Done when |
|---|---|---|
| 4.1 | Server (website repo): app tokens, `/app/callback`, `POST /api/v1/auth/token`, token list on the account page | Server tests. *Done 2026-12-09* (by the website's session, on the app's request): `GET /app/login` (the app's PKCE challenge, state and nonce; the server builds the login service's address, so this repo never names it), `/app/callback` (an App Link; in a browser a page with "Back to Televisor"), `POST`/`DELETE /api/v1/auth/token`, `GET /api/v1/me` and whole-value `PUT /api/v1/me/lineup`, `/me/hidden-genres`, `/me/plan` with `If-Match` etags (412 `stale` with the current value). Errors keep the API's envelope and add a `code`. Tokens: random, stored hashed, revocable on the account page, expire after 180 days unused. Checked from outside against production. |
| 4.2 | App sign-in: Custom Tab with PKCE; App Link back; token in the Keystore vault; sign out | Works against production. *Built 2026-12-09:* "Account" at the top of the settings: "Sign in" opens Televisor's `/app/login` in a Custom Tab (dark, the browser's own saved sign-in, so it may finish without a page); `/app/callback` comes back to a small activity that hands the answer to the app (CLEAR_TOP closes the tab). It only counts for the state this app started, within 15 minutes, once. The server exchanges the code, applies the website's first sign-in rules to the device's settings sent along (picks join, line-up and hidden genres move in unless the account has its own) and returns the app's token and the account's settings, which then replace the device's. The token is encrypted with a Keystore key and, like the account's name, kept outside backups. Signing out revokes the token (or leaves it to the account page when offline) and keeps the settings on the device. Problems shown in the section: cancelled, too late, no access (the server's text), disabled, offline, failed. Tests: PKCE, the exchange, the state checks, errors, sign-out, and the journey from "Sign in" back through the return activity. *Checked 2026-12-09* on the owner's phone with 0.4.0 from internal testing: the sign-in went through silently (the browser was already signed in) and came back into the app; on the emulator the sign-in page opens in the Custom Tab. |
| 4.3 | Sync of line-up, hidden genres and picks via `/api/v1/me/…`, following the website's first-sign-in rules | Change on the phone shows on the website, and the reverse. *Built 2026-12-09:* for each of line-up, hidden genres and plan the app keeps the last value it agreed on with the account and its etag. A setting the device changed since then is written (`PUT` with `If-Match`) a moment after the change (1.5 s, one write for a burst); one it didn't change takes the account's value. The account is read when the app comes to the front, on refresh, and its settings arrive with the sign-in. When both sides changed: the picks are merged against the agreement (removals, additions and stars from both sides), and the device's line-up, hidden genres and preference win (the newer change, as the website's last write wins). A stale write (412) takes the current value in and tries again; a refused value (400) goes back to the agreed one; offline or server trouble keeps the difference for next time; a refused token (401) signs out and keeps the settings. Tests against a fake of the account endpoints. *Checked 2026-12-09* on the owner's phone: the website's picks arrived at sign-in, and a pick changed in the app showed on the website almost at once (the token gets through to the API), and a change on the website arrived in the app. |
| 4.4 | Privacy page and manual updated | Texts live. *2026-12-09:* the app-side facts went to the station's docs session; the server side was confirmed by the website's session. The app is internal only, so the texts are prepared now and published when it becomes installable for others (M7). The privacy wording needs the owner's approval. The account section links the privacy page only once the page covers the app. |
| Review | Fresh review of 4.2 and 4.3 | *Done 2026-12-09.* Fixed: a Keystore failure at sign-in no longer crashes the app (the token goes back to the server, the device's settings stay); answers to requests sent before a sign-out or a new sign-in are dropped (a count of sessions); the watcher writes from the main thread, where the settings change; a callback that isn't the one under way leaves the notice alone; only a token that can't be decrypted is cleared, and it is read from the Keystore once per process; the expiry test now moves the clock on the same sign-in. Left as is: changes made in the seconds between the browser's return and the server's answer give way to the account's settings. |

### M5: Home-screen widget

| Slice | Content | Done when |
|---|---|---|
| 5.1 | Glance widget: now and next on chosen channels, tap opens the programme | Updates at programme boundaries without draining the battery |
| 5.2 | Second widget, "my next picks" | Screenshot tests at three sizes |

### M6: Android TV

| Slice | Content | Done when |
|---|---|---|
| 6.1 | `tv` module: Compose for TV shell, D-pad focus everywhere, Leanback launcher entry, banner art | Runs on the Android TV and Google TV emulators |
| 6.2 | TV guide: grid with focus-driven scrolling, programme page, Play hands off to an installed player | Remote-only journey test |
| 6.3 | TV pairing (server part in the website repo): short code on the TV, confirmed at `/pair` on the website, the TV polls for its own app token; codes expire after 10 minutes and work once. Next to the typed code, the TV shows a QR code that opens `https://televisor.networkxxiii.de/pair?code=…` with the code filled in, so a scan and one tap on the phone sign the TV in. The code only pre-fills the form: the page names the device and the signed-in user confirms, so a planted QR code can't pair silently. Codes: 8 characters without look-alikes (no 0/O, 1/I/L), shown as two groups of four; matching ignores case, spaces and dashes | Pairing test against production, by typed code and by QR code |
| 6.4 | TV reminders as an overlay or notification, if the TV allows it | Emulator check |

### M7: Public release

| Slice | Content | Done when |
|---|---|---|
| 7.1 | Store listing de/en, screenshots (phone, TV), content rating, Data safety form, privacy policy link | Listing complete |
| 7.2 | Closed test, if the account requires it (12 testers, 14 days) | Requirement met |
| 7.3 | Production release, phone and TV | Live on Play |
| 7.4 | Optional: F-Droid (no Google dependencies anyway) | Owner decides |

Play's product requirements from 15 February 2027 (developer update, 2026-12-09): memory (anonymous RSS plus swap, and bitmap memory) below the documented P90 thresholds on phones and tablets, read from Android vitals once there are users; and at least 25 % DEX optimisation for apps with more than 10 MB of DEX. The release build already runs R8 with optimisation and resource shrinking, and its DEX is 3.3 MB (0.3.0), so the DEX rule doesn't apply. Before 7.3: profile the guide grid's memory and check Android vitals' memory figures.

## 7. Later, maybe

- **Short programmes in the grid** (follow-up after M3, from the website's grid change of 2026-12-09): a row with programmes of 10 minutes or less in the visible window gets "+n" over its channel cell; it, or a narrow cell, opens a sheet listing them (time range, title, genre edge, each opening its page), so programmes too short to draw stay reachable. Programmes that began before the left edge get "◂" before their start time. Computed on the device from the days data; no API change.
- A notice when a picked programme is moved or cancelled, done locally after each sync.
- Tablet layouts.
- Casting, if a player hand-off doesn't cover it.
