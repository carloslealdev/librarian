# M2 — Real library: SAF folder grant, scanner, metadata extraction, Room

Milestone M2 of the Android e-reader (PRD v1.0, docs/PRD.md). Replaces the M1 mock library with
real data: the user grants a folder, the app scans it recursively, extracts metadata and covers,
and persists everything in Room. Artifacts in English, conversation in Spanish. User is learning
Android as we build — every decision must be explained.

## Specs

- **S1** — One user-granted folder via Storage Access Framework; permission persists across
  restarts. Source: PRD R1 verbatim: `Library source = one user-granted folder (Storage Access
  Framework); lists EPUB/PDF files in it (recursively)`.
- **S2** — Recursive scan lists every EPUB/PDF in the granted folder (R1, same quote).
- **S3** — Metadata per book. Source: PRD R3 verbatim: `Metadata extraction: title, author,
  language, format badge, file size`.
- **S4** — Covers for all books, cached on disk. Source: PRD R2 verbatim: `Covers visible for all
  books; grid and list layouts` (grid/list already done in M1) and PRD R26 verbatim: `Performance:
  1,000+ books open smoothly; covers cached on disk`.
- **S5** — Local persistence. Source: PRD R25 verbatim: `Local database (Room) for metadata,
  progress, bookmarks, highlights` (metadata now; progress/bookmarks/highlights come with readers).
- **S6** — Rescan on app open and manual action. Source: PRD R5 verbatim: `Rescan folder (manual
  action + on app open); new files appear automatically`.
- **S7** — Broken/unsupported files skipped with a visible, non-blocking warning. Source: PRD R6
  verbatim: `Broken/unsupported files are skipped with a visible, non-blocking warning`.
- **S8** — Learning requirement (user instruction): every tool/architecture decision is explained
  as development proceeds.

## Tasks

- **T1** — Room schema + repository: entity, DAO, database, mapping to UI model (S5) — route: inline — commit: 7172b47
- **T2** — EPUB metadata extractor (ZIP + OPF parsing, zero deps) + RED/GREEN unit tests (S3, S8) — route: inline — commit: aa8142b
- **T3** — PDF metadata fallback + first-page cover thumbnails (PdfRenderer, D3) (S3, S4) — route: inline — commit: a261725
- **T4** — SAF folder picker + persisted permission + recursive scanner + classification tests (S1, S2, S7) — route: delegated (gentle-ai-worker) — commit: 9fde138
- **T5** — Wire LibraryScreen to the repository: loading/empty states, covers from cache, rescan (S4, S6) — route: inline — commit: 96c3304
- **T6** — Full build + tests green + on-emulator smoke test with a real folder (S1-S7) — route: inline — commit: 96c3304

## Log

- **L1** (2026-12-05, original request, verbatim fragment as stored):
  `Quiero desarrollar un lector de libros para android enfocado en formato epub y pdf`
  `Pero hay ciertos puntos que quiero dejar claro para el proceso de desarrollo`
  `1. Tengo conocimientos solamente de des...` (truncated in session memory). Milestones M0-M7
  agreed; M2 = "SAF + Room".
- **L2** (2026-12-05): M1 complete on `feature/m1-library-ui` (commit 4b93b83, docs bb7b374):
  navigation, library UI with mock data, 6/6 unit tests green. See odd/tasks/m1-library-ui.md.
- **L3** (2026-12-05): Architectural decisions for M2, explained to the user (S8):
  (a) EPUB metadata via ZIP+OPF parsing with zero dependencies instead of pulling Readium now —
  Readium arrives in M4 for rendering and would be a heavy dependency just for metadata;
  (b) PDF metadata falls back to filename + PdfRenderer first-page thumbnail because the framework
  PdfRenderer exposes no metadata/text (D3 constraint);
  (c) manual dependency injection (AppContainer) instead of Hilt for now — the dependency graph is
  still small; Hilt is reconsidered when readers land (M3/M4). PRD stack lists Hilt; deferred, not
  dropped.
- **L4** (2026-12-05): Build blocker hit and resolved: AGP 9 built-in Kotlin rejects KSP's
  `kotlin.sourceSets` registration. Fix: `android.disallowKotlinSourceSets=false` in
  gradle.properties (the error's documented escape hatch) until KSP supports AGP 9 natively.
- **L5** (2026-12-05): T2 TDD evidence — RED run: 5 of 6 extractor tests failed against the stub
  (12 tests total, incl. M1's 6); GREEN run after real implementation: 12/12 pass. Room schema
  export v1 committed to app/schemas/.
- **L6** (2026-12-05): T4 delegated to gentle-ai-worker (context backstop): 9 new tests, 27/27 green
  after its run; parent spot-checked BookRepository diff and re-ran the suite before commit 9fde138.
  Worker-reported follow-ups: rescan() overwrites rows wholesale (progress must merge per book once
  M3/M4 readers exist); orphan cover JPEGs are never pruned; DocumentFile.length() may report 0.
- **L7** (2026-12-05): T6 smoke evidence on Pixel 7 emulator — user granted Download/Books via SAF;
  Room DB (verified via run-as + WAL dump) contains exactly 4 books: Test Driven Development
  (Kent Beck, en), Clean Code, El Aleph (Jorge Luis Borges, es, found in nested Classics/),
  the mythical man month (PDF); damaged.epub correctly skipped with warning (R6). Cover cache holds
  2 files (EPUB cover + PDF first-page thumbnail). Manual rescan verified working by the user.
  Branch bookkeeping: M2 work units landed on `feature/m1-library-ui`; `feature/m2-saf-room` created
  at 96c3304 for subsequent work.
