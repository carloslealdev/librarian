# M3 — PDF reader: pagination, zoom/pan, resume, immersive

Milestone M3 of the Android e-reader (PRD v1.0, docs/PRD.md). Turns the reader stub into a real
PDF reader using the framework PdfRenderer (decision D3). Artifacts in English, conversation in
Spanish. User is learning Android as we build — every decision must be explained.

## Specs

- **S1** — PDF rendering with zoom and page navigation. Source: PRD R12 verbatim: `PDF rendering:
  zoom, pan, page navigation`.
- **S2** — Exact resume. Source: PRD R13 verbatim: `Reading position persisted per book (reopen =
  resume exactly)`. For PDF that means the last page (and scroll/zoom position within a page is
  out of scope for v1 — page granularity is "exact enough" for a paged format; recorded in Log).
- **S3** — Immersive reading. Source: PRD R17 verbatim: `Full-screen immersive mode; option "keep
  screen on"` — v1 scope for M3: immersive full-screen while reading. The user-facing "keep screen
  on" toggle lands with reading settings in M6 (Log L4).
- **S4** — Reading state survives rescans. Source: M2 follow-up (odd/tasks/m2-saf-room.md Log L6)
  verbatim: `rescan() replaces rows wholesale, so progressPercent/lastOpenedEpochDay/addedAtEpochDay
  are reset per rescan ... must be merged per book once reading state exists`. That state now
  exists (S2), so the merge is part of this milestone.
- **S5** — Learning requirement (user instruction): every tool/architecture decision is explained
  as development proceeds.

## Tasks

- **T1** — Room v2: `lastPage` column + real migration (schema export v2) + rescan merge that
  preserves reading state (S2, S4) — route: worker — commit: 59f2889 — **Risk: item 1 (DB
  migration) → independent verification required**
- **T2** — PdfReaderScreen: paged rendering with PdfRenderer + bitmap cache (S1) — route: worker — commit: 960e5b6
- **T3** — Zoom + pan gestures on the rendered page (S1) — route: worker — commit: 034e4e3
- **T4** — Resume on open + page-jump slider + immersive mode (S2, S3) — route: worker — commit: 0ac3804
- **T5** — Unit tests green + emulator smoke: migration preserves the existing 4-book DB (S1-S4) — route: inline — commit: 801b02a (tests) + interactive smoke — **done**

## Log

- **L1** (2026-12-05, original request, verbatim fragment as stored):
  `Quiero desarrollar un lector de libros para android enfocado en formato epub y pdf`
  `Pero hay ciertos puntos que quiero dejar claro para el proceso de desarrollo`
  `1. Tengo conocimientos solamente de des...` (truncated in session memory). Milestones M0-M7
  agreed; M3 = "PDF reader".
- **L2** (2026-12-05): M2 complete (see odd/tasks/m2-saf-room.md): real library from SAF folder,
  Room persistence, covers, 27/27 tests, smoke-verified with 4 real books on the Pixel 7 emulator.
- **L3** (2026-12-05): Architectural decisions for M3 (S5): (a) page-granular resume for PDF — a
  paged format resumes naturally at page level; pixel-precise resume is reflow-EPUB thinking (R13
  is re-checked in M4 for EPUB); (b) rendered page bitmaps are cached in-memory (LruCache-like)
  because PdfRenderer pages are expensive to rasterize and R26 demands smoothness at 1,000+ books;
  (c) the Room v1→v2 migration is a plain `ALTER TABLE ... ADD COLUMN` — additive, no data rewrite,
  schema export v2 committed for review.
- **L4** (2026-12-05): Scope split note: the `keep screen on` option of R17 lands in M6 with the
  reading settings (font/theme/brightness, R14), not in M3. Immersive full-screen is M3 (S3).
- **L5** (2026-12-05): T1 done (worker) + independent verification PASS (5/5 items: exact SQL,
  schema export vs entity, merge contract pinned by tests, Room bytecode migrate-path, no runtime
  failure vectors). Evidence: SQL probe kept 4/4 rows byte-identical through the ALTER. 35/35 JVM
  tests green (3 migration-contract tripwires added by parent — one initially failed on a wrong
  assumption: `@Database` is not RUNTIME-retained, so the test records execSQL via Proxy instead).
  Known gap left to T5: no instrumented MigrationTestHelper run; T5 smoke opens the real v1 DB.
  New follow-up (from verifier): `deleteMissing` uses `id NOT IN (:ids)` — 999-variable SQLite
  limit at 1,000+ books (R26); fix with a chunked delete or a join.
- **L6** (2026-12-05): T2-T4 delivered by worker (960e5b6, 034e4e3, 0ac3804) + probe tests (801b02a):
  paged PdfRenderer reader, LRU page cache, zoom/pan with gesture arbitration, resume at lastPage,
  page slider, immersive mode, stable book snapshot. 111/111 JVM tests green. Two independent
  verifications PASS: T1 migration (5/5 items) and T4 concurrency (6/6 items). TDD real finds:
  @Database is not RUNTIME-retained (contract test rewritten with Proxy), NaN slider input crashed
  pageFromSlider, locale-dependent file-size formatting in tests. T5 runtime evidence: app opened
  over the v1 DB without crash, schema shows lastPage, all 4 books preserved (migration proven on
  device). Pending: interactive gesture/resume/slider/immersive smoke by the user.
- **L7** (2026-12-05): First smoke fixture flaw found by the user: the generated test PDF had a
  single page (`1 / 1`), which made resume/slider untestable. Replaced with a 20-page generated PDF
  (same URI → same book id → row updated by rescan, reading state preserved). User then completed
  the full interactive checklist on the Pixel 7: resume (incl. cold restart), slider both ways,
  zoom/pan with gesture arbitration, immersive mode, progress + lastPage surviving a rescan. **M3
  COMPLETE.**
