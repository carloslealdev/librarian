# M1 — Library UI: app shell, navigation, library screen (mock data)

Milestone M1 of the Android e-reader (PRD v1.0, docs/PRD.md). UI layer only, with mock data;
SAF/Room arrive in M2. Artifacts in English, conversation in Spanish. User is learning Android
as we build (web frontend background: TypeScript/React) — every decision must be explained.

## Specs

- **S1** — App shell with Navigation Compose: Library screen as start destination, Reader screen
  reachable from a book ("Continue reading" entry). Source: PRD R4 verbatim:
  `Per-book reading progress; "Continue reading" entry point`.
- **S2** — Library shows covers in two switchable layouts. Source: PRD R2 verbatim:
  `Covers visible for all books; grid and list layouts`.
- **S3** — Book entry shows metadata. Source: PRD R3 verbatim:
  `Metadata extraction: title, author, language, format badge, file size`.
  In M1 the metadata is mock data; extraction is M2.
- **S4** — Empty state and broken-file handling are visible and non-blocking. Source: PRD R6
  verbatim: `Broken/unsupported files are skipped with a visible, non-blocking warning`.
  In M1 only the warning/empty UI states, fed by mock data.
- **S5** — Learning requirement (user instruction): every tool/architecture decision is explained
  as development proceeds.

## Tasks

- **T1** — Navigation scaffold + app shell (S1, S5) — route: inline — commit: 4b93b83
- **T2** — Library screen: mock books, grid/list toggle, metadata display (S2, S3, S5) — route: inline — commit: 4b93b83
- **T3** — Reader stub screen + continue-reading entry + empty/warning states (S1, S4) — route: inline — commit: 4b93b83
- **T4** — Unit tests for library state logic + full build/test run (S1-S4) — route: inline — commit: 4b93b83

## Log

- **L1** (2026-12-05, original request, verbatim fragment as stored):
  `Quiero desarrollar un lector de libros para android enfocado en formato epub y pdf`
  `Pero hay ciertos puntos que quiero dejar claro para el proceso de desarrollo`
  `1. Tengo conocimientos solamente de des...` (truncated in session memory; full text is in
  the 2026-12-05 session). User decisions captured that session: D1 local-only, D2 free,
  D3 PDF render+zoom only, D4 local folder only. Milestones M0-M7 agreed.
- **L2** (2026-12-05): M0 completed — JDK, Android Studio, SDK (platform 37, build-tools 36),
  SVM enabled in BIOS, WHPX enabled, Pixel 7 AVD booting, Hello Android app built and running.
- **L3** (2026-12-05): Repo initialized (branch `main`, initial scaffold commit). M1 starts on
  feature branch `feature/m1-library-ui`.
- **L4** (2026-12-05): First test run — 6 tests, 1 failed (`unsupported books are visible but never
  offered for continue reading`, AssertionError at LibraryViewModelTest.kt:51). Root cause: mock
  data had the broken-file warning but no unsupported (DRM) book entry. Fix: added `drm-example`
  book with `supported = false` (models OQ5: DRM files shown as unsupported with a clear message;
  broken files remain skipped per R6). Test renamed to mention DRM.
- **L5** (2026-12-05): Rerun green — 6/6 unit tests pass, `assembleDebug` OK. Work unit committed as
  `4b93b83` on `feature/m1-library-ui` (Risk: none).
