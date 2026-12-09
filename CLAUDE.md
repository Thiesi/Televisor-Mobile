# Televisor for Android: notes for Claude

This repo is the Android app (phone and Android TV) for Televisor (called Fernseher until 2026-12-09), NETWORK XXIII's TV guide at <https://televisor.networkxxiii.de>. The owner is Thiesi. The app is built by one Claude session; the website and its API are a separate project in a separate, private repo with its own session.

**Read first:**
- `docs/plan.md`: goal, principles, decisions, architecture and milestones. You own it: keep slice status and new decisions current there.
- `CLAUDE.local.md` (private, gitignored, exists only on the owner's machine): contacts, infrastructure, test runners and their terms, and the private history of the decisions. If it is missing, ask Thiesi before you start.

## This repo is public

Anything committed here is world-readable, forever. Never commit:
- host names of servers or runners, internal URLs other than `televisor.networkxxiii.de` (and the former `fernseher.networkxxiii.de`, which redirects to it), proxy settings, session names, or anyone's email address other than the GitHub noreply address below;
- keys, tokens, `.env` files, keystores or signing configuration;
- internal notes. Those go in `CLAUDE.local.md` or in your memory.

## How work goes

- **Milestones start only on Thiesi's explicit go.** Within a started milestone, work through its slices on your own.
- Build alone, then review: at the end of each milestone (and for anything risky), get a review that isn't anchored on your reasoning, for example `/code-review` or a fresh review agent given the code, not your conclusions. Fix what holds up, then report.
- A slice is done when it is committed with tests, CI is green, and it is checked on an emulator.
- **The API is not yours to change.** If the app needs something from the server, write a precise request to the website's session (see `CLAUDE.local.md`). Never edit the website's repo.
- Ask Thiesi only what is genuinely his: product decisions, the look, signing and Play uploads, anything outward-facing that isn't already approved. Don't ask what `docs/plan.md` already answers.

## Git

- Author email: `12590404+Thiesi@users.noreply.github.com`, name `Thiesi`. Never use or publish any other address.
- Work on a branch (start with `dev`) and push it; CI must be green. `main` is fast-forwarded only when Thiesi asks.
- Stage only files you changed, by name. Never `git add -A` or `git add .`.
- End commit messages with the attribution lines the harness gives you.
- Never force-push `main`; never rewrite published history without Thiesi's OK.

## Signing

Signing material never enters the repo, CI, a runner or any agent, including you. CI builds an unsigned release AAB; Thiesi signs it locally with his upload key and uploads it to Play. Don't ask for the keystore, its password or its fingerprint's private parts. The public certificate fingerprint (needed for `assetlinks.json`) comes from Thiesi.

## Code conventions

- Kotlin + Jetpack Compose (Material 3), Compose for TV for the `tv` module. minSdk 26, target/compileSdk 36. No DI framework, no third-party SDKs that phone home, no analytics.
- All user-visible text in string resources, German and English. German is the default language.
- Test tags from day one; tests and emulators run in UTC; times shown in Europe/Berlin, 24-hour.
- TalkBack labels on every control. Check layouts at small widths.
- User-facing text never names a server; say "Televisor" (a name: the same in German and English).
- The app shows what the API returns. Genres, planning, reruns, Mediathek matching and review links are decided on the server. Where the app filters its offline cache, it follows the website's rules exactly:
  - a programme whose genre is unknown is never hidden or left out;
  - a genre is either chosen or left out, never both;
  - hidden genres (a setting) drop programmes from lists and leave a gap in the grid.

## Station design rules

The binding rules are NETWORK XXIII's `DESIGN.md` (location in `CLAUDE.local.md`). The essentials:

- Dark only. Colours (from the website's CSS):
  - background `#09090b`, `#0e0e11`, panel `#131316`, lines `#2a2a30`, field edges `#6e6e7a`;
  - text `#d4d4d8`, muted `#9696a2`;
  - **red** `#cd2127` (lit lamp `#ff4a50`) **only** for the "on air now" lamp, and for the lit power lamp in the app icon (the website's Televisor mark; owner's decision, 2026-12-07). Never for errors;
  - **amber** `#e0b04a` for warnings and conflicts;
  - **steel blue** `#9fb0c4` for controls, links and line work (ink on it: `#0a0d12`);
  - **green** `#5ad0a0` only for measured readings.
- Genre colours (only these five genres are coloured; unknown, culture, entertainment and music stay uncoloured): film `#e9609e`, sports `#3e9eef`, news `#918112`, docu `#8953ca`, children `#49e4fc`. The API's `genres` endpoint reports them; prefer its values. Changes to the palette are checked with the station's docs session, who names the colours in the manual.
- Type: Chakra Petch (headings, controls), Share Tech Mono (times, dates, durations, channel numbers), Outfit (sentences). Bundle the fonts; nothing loads from another origin.
- The network is written "NETWORK XXIII" in visible text.
- No broadcaster logos, and no ChitChat brand marks (its persimmon accent, lantern or chit-dot motifs, honey glow). The app's structure may follow ChitChat Mobile's; its look is Televisor's own. Ask Thiesi before reusing any visible ChitChat element.
