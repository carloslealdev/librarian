# M4 — EPUB reader: Readium integration, reflowable rendering, resume, TOC

Milestone M4 of the Android e-reader (PRD v1.0, docs/PRD.md). The biggest milestone: first
third-party engine (Readium Kotlin Toolkit) and the reflowable reader. Artifacts in English,
conversation in Spanish. User is learning Android as we build — every decision must be explained.

## Specs

- **S1** — Reflowable EPUB rendering with both reading modes. Source: PRD R11 verbatim: `EPUB
  (reflowable) rendering: paginated mode and scroll mode`.
- **S2** — Exact resume. Source: PRD R13 verbatim: `Reading position persisted per book (reopen =
  resume exactly)`. For EPUB that means a Readium `Locator` (text position, survives reflow),
  serialized as JSON — page numbers are meaningless in reflowable text.
- **S3** — Reading settings. Source: PRD R14 verbatim: `Reading settings: font family/size, line
  spacing, margins, theme (day / sepia / night), brightness`.
- **S4** — Navigation aids. Source: PRD R15 verbatim: `Table of contents navigation + progress
  slider`.
- **S5** — In-book search. Source: PRD R18 verbatim: `Text search inside the book (EPUB only; PDF
  has no text layer in v1 — D3)`.
- **S6** — Bookmarks. Source: PRD R16 verbatim: `Bookmarks` (Must). Backed by Room (R25 names
  bookmarks explicitly).
- **S7** — DRM handling. Source: OQ5 default proposal verbatim: `DRM-protected files are detected
  and shown as unsupported with a clear message`. Readium does NOT throw on LCP: we must check
  `publication.isRestricted` ourselves. Never add `readium-lcp` (private binary + account).
- **S8** — Learning requirement (user instruction): every tool/architecture decision is explained
  as development proceeds.

## Tasks

- **T1** — Toolchain + Readium integration spike: Kotlin/KGP alignment (see L3), core library
  desugaring, Readium 3.4.0 deps, minimal publication-open + render proof (S1 baseline)
  — route: worker — commit: e38a923 — **Risk: item 5 (dependencies/toolchain) → independent
  verification**. The named uncertainty: whether Readium 3.4.0 (built with Kotlin 2.4.20)
  compiles under our toolchain; the spike decides AGP/KGP bump vs pinning Readium 3.1.2.
- **T2** — EpubReaderScreen: ReflowableWebRendition (Compose alpha) with legacy EpubNavigatorFragment
  fallback budget, paginated/scroll toggle (S1), DRM unsupported message (S7) — route: worker — commit: pending
- **T3** — Locator persistence: Room `locator` column (migration v2→v3) + save/restore wiring (S2)
  — route: worker — commit: d357f00 — **Risk: item 1 (migration) → independent verification**
- **T4** — TOC drawer + progress slider (S4) — route: worker — commit: pending
- **T5** — Reading settings panel: font size/family, line spacing, margins, day/sepia/night themes,
  brightness (S3) — route: worker — commit: pending
- **T6** — In-book search (S5) + bookmarks table + UI (S6) — route: worker — commit: pending
- **T7** — Tests + emulator smoke with real EPUBs: both modes, exact resume across cold restart,
  TOC, settings, search, bookmarks (S1-S7) — route: inline + user — commit: pending

## Log

- **L1** (2026-12-05, original request, verbatim fragment as stored):
  `Quiero desarrollar un lector de libros para android enfocado en formato epub y pdf`
  `Pero hay ciertos puntos que quiero dejar claro para el proceso de desarrollo`
  `1. Tengo conocimientos solamente de des...` (truncated in session memory). Milestones M0-M7
  agreed; M4 = "EPUB reader".
- **L2** (2026-12-05): M3 complete (odd/tasks/m3-pdf-reader.md): PDF reader with zoom/pan, resume,
  slider, immersive; 111/111 tests; migration + concurrency independently verified; user smoke pass.
- **L3** (2026-12-05): Readium research (gentle-ai-explore, evidence-backed) — CONDITIONAL GO on
  `org.readium.kotlin-toolkit:*:3.4.0` (Maven Central; release 2026-09-11; repo active, 73 open
  issues/PRs). Findings: (a) mandatory core library desugaring; (b) **Kotlin mismatch**: Readium
  3.4.0 is built with KGP 2.4.20, we are on AGP 9.5.3 / Kotlin 2.2.10 — resolve via AGP ≥9.6
  (defaults KGP 2.4.20) or explicit KGP 2.4.20, else fall back to Readium 3.1.2 (Kotlin 2.1.21,
  legacy navigator only); (c) Compose navigator (`readium-navigator-web-reflowable`) is officially
  **alpha** ("not battle tested") — budget legacy `EpubNavigatorFragment` fallback; (d) LCP DRM does
  not throw — detect via `publication.isRestricted` (S7); (e) no Gradle BOM — pin versions; (f)
  BSD-3-Clause, keep the notice for the about/licenses screen (M6).
- **L4** (2026-12-05): Architectural decisions (S8): (a) Locator JSON in a Room column — R25 says
  progress lives in Room; a separate DataStore would split reading state across two stores; (b) the
  two delivery slices: T1-T3 (engine + resume) then T4-T6 (navigation aids + settings + search) to
  keep each PR reviewable (~400 lines/slice); (c) PDF reader stays on PdfRenderer — Readium's
  pdfium adapter is not needed (decision D3: zero third-party PDF deps).
- **L5** (2026-12-05): T1 spike done (e38a923) — the named uncertainty RESOLVED: Readium 3.4.0
  compiles under Kotlin 2.4.20 (catalog `kotlin` ref bump; conflict resolution lifts AGP 9.5.3's
  bundled KGP; no AGP 9.6 exists on Google Maven). KSP had to move to 2.3.15 (its versioning
  decoupled from Kotlin after 2.2.21). Independent verification PASS (5/5): versions exist,
  compiler proven 2.4.20 three ways, Room schemas byte-identical after the KSP bump, no
  readium-lcp, close-once lifecycle paths correct. Advisories folded into T2: A2 cancellation
  leak window (needs try/finally), verifier probes (version-catalog contract test + reader
  destination test), and the spike's hardcoded strings move to strings.xml. Known unverified:
  runtime Compose mix (Readium forces ui/foundation 1.12.0 over BOM), S7 DRM classification on a
  real LCP file — both in T7.
- **L6** (2026-12-05): T2 (c057ed3) + T3 (d357f00) done by worker, both independently reviewed:
  T2 = real EpubReaderScreen (paginated/scroll toggle via PreferencesController, S7 failure
  taxonomy in strings.xml, A2 leak windows closed, ReaderDestination + VersionCatalog probes).
  T3 = Room v3 `locator` column + MIGRATION_2_3 (additive), merge preserves locator, sealed
  PositionWrite queue keeps the PDF path byte-identical, debounce+flush mirrors the PDF reader.
  145/145 tests. Independent verification PASS (7/7) incl. real-SQLite row-preservation probes for
  the chained v1→v2→v3 migration. Worker findings for T7: Locator JSON round trip is device-only
  (Locator wraps android.net.Uri + org.json — unmockable on JVM); stale-locator behavior (file
  replaced at same URI) unknown; T7 checklist expanded to 10 device checks in T3's handoff.
- **L7** (2026-12-06): T4 (46ab22a TOC drawer + progression slider), T5 (f2bb195 settings panel +
  persisted preferences; worker surface addition `data/ReaderSettingsContract.kt` approved), T6
  (1c7f041 search + bookmarks, Room v4 MIGRATION_3_4; independently verified 7/7). 216/216 tests.
- **L8** (2026-12-06): T7 device smoke found the T5 unit bug: EPUBs rendered one giant glyph per
  page (`fontSize` fed as CSS px but Readium expects a MULTIPLIER; `minMargins` is a FACTOR over
  30dp base, not dp). Fix 640606c: single conversion point `toReflowableStyleValues()` (sp/16,
  dp/30), ground-truth table documented from Readium sources, 8 contract tests (224/224). Swipe
  failure was a symptom (identical one-glyph pages). Migration v3→v4 proven on device; user then
  passed the FULL T7 checklist: both modes, TOC with nesting, slider, exact resume (cold restart),
  settings incl. position stability across font changes, search ("crimson" exact hit), bookmarks,
  PDF regression. **M4 COMPLETE.**
