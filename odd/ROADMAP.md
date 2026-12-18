# Roadmap & Pending — e-reader Android (v1)

Session-close snapshot after **M8 / v0.2.0**, for resuming work in future sessions without losing
continuity. Source of truth for scope: docs/PRD.md (v1.0, closed for development).
Update this file as milestones complete.

## ✅ Done (M0–M7a)

- **M0** — Setup: JDK, Android Studio, SDK, SVM/WHPX, Pixel 7 AVD, Hello Android
- **M1** — Library UI: Navigation Compose, grid/list, mock data, state tests
- **M2** — Real library: SAF folder grant, recursive scanner, ZIP+OPF EPUB metadata, PDF covers,
  Room v1, rescan with warnings
- **M3** — PDF reader: PdfRenderer pagination, zoom/pan, resume (lastPage), slider, immersive,
  Room v2 migration
- **M4** — EPUB reader: Readium 3.4.0 (Kotlin 2.4.20 / KSP 2.3.15 / desugaring), paginated+scroll,
  Locator resume (Room v3), TOC drawer, slider, settings panel (S3), in-book search (S5),
  bookmarks (Room v4). Unit-mapping bug fixed (640606c). 224/224 tests
- **M5** — Anti-spoiler filter (R21–R24): bottom gradient mask (pure, JVM-tested geometry), edge-drag
  pill with gesture arbitration (the only hit-testable node), height persisted per book (Room v5 +
  MIGRATION_4_5, independently verified PASS), global opacity/softness/presets (DataStore) with a
  sheet on pill tap. 255/255 tests, device smoke passed by the user on the Pixel 7
- **M6** — Polish + tech debt: T1–T17 all ✅ (EPUB chrome tap-to-toggle, EPUB chapter-position pill,
  PDF bookmarks UI, PDF contents R15, keep screen on R17, title clipping + overflow menu S20,
  library sort/filter R7 + search R8, reading status R9 with Room v6, highlights/notes R19,
  backup/restore JSON R29, app theme light/dark/system S19, accessibility R28, crash reporting R34
  via **Android vitals only** — no third-party SDK, privacy posture pinned by contract tests,
  `docs/DATA_SAFETY.md` feeds M7/R27+R33 —, data cleanup R26 with cascade on rescan and on the
  user-facing **"Delete book"**, 1.200-book benchmark, About/licenses + `saveSpoilerHeight` NaN
  guard). 671/671 JVM tests, every unit independently verified; commits and evidence per task in
  `odd/tasks/m6-polish-debt.md` Log L1–L36. The **automated half of T18 is green** on the `Pixel_7`
  AVD (5/5, `2d7662d`, after SVM was enabled in the BIOS); the real-phone checklist
  (`odd/tasks/t18-smoke.md`) is pending below.
- **M7a** — Open-source release on GitHub: public repo **https://github.com/carloslealdev/librarian**,
  releases **v0.1.0** and **v0.1.1**, LICENSE MIT, README, THIRD_PARTY_LICENSES, PRIVACY, CHANGELOG,
  release signing (keystore + validated backup, no secrets in the repo), R8 release build
  smoke-verified on the AVD, "Book monogram" launcher icon (alternatives in
  `design/librarian-app-icon/`). Evidence: `odd/tasks/m7a-github-release.md` Log L1–L8.

## ✅ M8 — UX fixes (published as v0.2.0)

Three fixes reported by the user after v0.1.1, merged to `main` via PR **#2** (`b209cf3`) and
released as **v0.2.0** (`librarian-0.2.0.apk`; issue #1 closed by the PR):

1. A dark app opens the EPUB reader at **NIGHT**; a theme picked while reading wins until the book
   closes. PDF untouched (rasterized pages have no page theme).
2. Library grid cards show the **whole cover** — 2:3 aspect box + `ContentScale.Fit`, taller card.
   The list row is unchanged.
3. The anti-spoiler pill **stacks on the measured bottom chrome** instead of a fixed 84 dp lift, so
   it never covers exposed page text (both readers).

691 JVM tests green, `assembleRelease` green, verified on the Pixel 7 emulator by the owner.
Evidence: `odd/tasks/m8-ux-fixes.md` Log L1–L5.
**Release hygiene:** `Ereader/app/build.gradle.kts` now carries versionName `0.2.0` / versionCode 3 —
the first published v0.2.0 APK had been built with `0.1.1` / 2 by mistake and its assets were
replaced. The "bump before the release build" rule bit again.

## ✅ M9 — Bookshelves (published as **v0.3.0**)

A bottom bar (Library | Bookshelves) and a new Bookshelves section where the user creates named
shelves with one of five preset palettes (terracotta, forest, honey, plum, cedar), switches between
them, and sees each shelf as a cozy bookcase: shelf boards in the palette, books as spines or front
covers chosen per book per shelf, books added/removed without ever touching the book itself, and a
book tap that opens the same reader the Library does. Room 7 → 8 (two additive tables) and backup
JSON v2 carrying shelves, with v1 files still restoring exactly as before.

Tasks T1–T6, one commit per task (`b7b2f3a` T1 data layer, `ba00730` T2 backup v2, `e5f2fbb` T3
navigation shell, `19437b6` T4 section, `b64cf8d` T5 bookcase, plus the docs commits); T1 and T2
independently verified PASS 7/7 each. 796 JVM tests green, `assembleDebug` green.
Evidence: `odd/tasks/m9-bookshelves.md` Log L1–L26.

**Published as v0.3.0 (2026-12-18)**: `main` fast-forwarded to the release commit (`59224d7`), tag
`v0.3.0`, release assets `librarian-0.3.0.apk` (SHA-256 `918af6a764174c24dcc052d4f5aa07deb4d28f04c3f949d310a3938d8df2ec04`,
versionCode 4 / versionName 0.3.0 verified in the artifact, single signer = the release cert) +
`SHA256SUMS.txt`. README carries the new Bookshelves screenshot and the corrected sideload asset names.
After the first device pass the owner asked for two follow-ups, both landed before the release: 15
palette presets with a 5-dot header strip and a `+` submenu listing all of them, and a search field in
the add-books picker. The native review (RDD) refused the whole branch as one candidate
(`lens_context_budget_exceeded`) and, reviewed per work-unit slice, the one due candidate — the T1 data
layer — came back **approved** with three non-blocking advisories (`R3-RescanCascade` WARNING,
`R3-SqliteDriver` WARNING, `R3-PhantomJoinCopy` SUGGESTION); every other slice assessed
`nativeRisk: medium` / `reviewDue: false`.
**Not verified on a device:** the bookcase rendering (spine text rotation, board proportions,
contrast in dark dynamic colour, fontScale 2.0, TalkBack) and the 7 → 8 migration over a real
library. The palette keys were renamed to the Stitch reference's presets before any release, so no
stored row or backup file can carry the old `oak/walnut/sage/slate/rose` keys (they fall back to the
default if one ever shows up).

## ⬜ Pending — resume order

1. **M9 on a real phone**: the AVD pass and the owner's manual checklist are done on v0.3.0; what
   remains is installing the release APK over a real library on the owner's Pixel 7 and confirming the
   7 → 8 upgrade and the bookcase rendering at physical DPI. Follow-up work (non-blocking), from the
   native review's advisories: `R3-RescanCascade` (cascade on a rescan delete),
   `R3-SqliteDriver` (the probe test loads a JDBC driver), `R3-PhantomJoinCopy` (test copy).
2. **T18 real-phone smoke** on the owner's Pixel 7, over the published `librarian-0.3.0.apk`
   (checklist `odd/tasks/t18-smoke.md`): the anti-spoiler pill's 1dp ring at physical DPI, haptics,
   perceived brightness, real storage latency (`DocumentsContract.deleteDocument`, cover caching,
   big-folder rescan) and the v5→…→v8 upgrade over a real library. R26 "opens smoothly" is only
   proven with 1,000+ **REAL** files (fixtures: `odd/tools/MakeSmokeFixtures.java`). The parent
   guides the user item by item; the suite wipes books/bookmarks/annotations, so never run it on a
   phone with a real library.
3. **M7b Play track** (below): Play App Signing R32, listing R33, Data Safety R27.
4. **M6 boundary**: install the API 26 system image
   (`sdkmanager "system-images;android-26;google_apis;x86_64"`) — the only place the 999-variable
   SQLite ceiling reproduces; Apache-2.0 notice inventory → M7/R33; Play-side Android vitals row of
   Data Safety → M7/R27.
5. **Open product decisions**: crash reporting for sideloaded installs (vitals is Play-only) and the
   missing UI route to change the library folder once books exist (`LibraryScreen.kt:927`).
6. **Optional**: delete the already-merged `feature/m8-ux-fixes` and `feature/bookshelves` branches
   (local + remote); one independent verifier pass on T19.

## ⬜ M7b — Play Store (after M7a)

- Signed release build for Play: R8 + **Play App Signing** (R32) — the signature story for users
  migrating from GitHub: different signatures cannot update over each other, and M6/T11
  backup/restore is the migration path (say so in the README)
- Play Store listing: description, screenshots, privacy policy (R33)
- Play Data Safety form matching reality — trivially accurate (local-only, D1/D2) (R27)
- Run the full PRD Definition of Done (docs/PRD.md §6)
- CI (unit tests + lint + debug build per PR, R31) — still not adopted, optional

## v2+ (explicitly out of v1)

- Tags and saved collections (R10 — user-made **shelves** landed after v1 as M9), text selection +
  dictionary (R20), home-screen shortcut (R30)
- DRM/LCP support (OQ5: currently shown as unsupported), fixed-layout comics UX, OPDS/cloud (D4)

## Cross-cutting notes

- **Branch/release state:** `main` holds the whole history — M1–M7a were absorbed into `main`
  (fast-forward), M8 merged via PR #2 (`b209cf3`) and M9 fast-forwarded in (`59224d7`);
  `origin/main` is the published **v0.3.0**, and each release carries the signed APK +
  `SHA256SUMS.txt`. The old milestone feature branches
  (`feature/m1..m7a`) still exist locally and on the remote but are fully merged, so they are
  harmless; the `feature/m1..m6` branches are **not** an outstanding delivery decision any more.
- Hard-won lessons live in each odd/tasks/*.md Log: smoke fixtures must be rich enough to exercise
  the real paths; library field semantics/units must be verified against sources (Readium fontSize
  is a multiplier, minMargins a factor); KSP/AGP pairing needs `android.disallowKotlinSourceSets=false`.
- Bump `versionName`/`versionCode` **before** `assembleRelease`/`bundleRelease`, every time.
- **Local ignore list**: `.git/info/exclude` (not committed) keeps `design/bookshelves/` (the owner's
  Stitch reference `code.html`) and `docs/screenshots/_icon-check.png` out of the untracked inventory so
  the gentle-ai review gate can derive a candidate. A fresh clone has neither file; nothing tracked is
  affected. If the design reference should be versioned, drop it from that list and commit it.
- **Full-suite trap**: always `--no-configuration-cache` when running `:app:testDebugUnitTest` — a
  cached `--tests` filter is reused and silently runs only that subset (found in M9).
- Resume protocol: mem_context → mem_search (project-scoped) → feature doc `odd/tasks/*.md` →
  reconcile tasks → continue at the next unfinished work (the M9 real-phone check, then the T18
  real-phone smoke, then M7b).
