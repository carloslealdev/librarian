# M6 — Polish + tech debt

Reader chrome/UX polish decided at the M5 close, review gaps, PRD Shoulds and tracked tech debt.
Branch `feature/m6-polish` branched off `feature/m5-anti-spoiler` (holds M0–M5).

## Specs

- **S1** (PRD R17 gap, user decision at M5 close) — PRD R17: "Full-screen immersive mode; option "keep screen on"" (Must). Roadmap decision, verbatim: "EPUB reader chrome: tap-to-toggle like the PDF reader (R17 interpretation — today the EPUB top bar never hides because Readium's WebView consumes taps; the user chose to mirror the PDF toggle)"
- **S2** (user decision at M5 close) — Roadmap, verbatim: "Evaluate: replace the EPUB progress slider with a compact page-position pill like PDF's (e.g. 2/20). Caveat: reflowable text has no fixed pages — use Readium logical positions (stable across settings) or a percentage. The PDF keeps its slider until its own TOC (R15) exists."
- **S3** (review gap) — Roadmap, verbatim: "Bookmarks UI for the PDF reader (today EPUB-only)"
- **S4** (PRD R15) — "Table of contents navigation + progress slider" (Must). Roadmap, verbatim: "Define what "table of contents" means for PDF (R15 interpretation)"
- **S5** (PRD R17 remainder) — PRD R17: "Full-screen immersive mode; option "keep screen on"" (Must). Roadmap, verbatim: ""Keep screen on" toggle (R17 remainder)"
- **S6** (review gap) — Roadmap, verbatim: "EPUB top-bar title clipping (5 actions on a narrow phone)"
- **S7** (PRD R7) — "Sort: recent, title, author, progress. Filter: format, status" (Should)
- **S8** (PRD R8) — "Search by title/author in library" (Should)
- **S9** (PRD R9) — "Reading status: to-read / reading / finished" (Should)
- **S10** (PRD R19, OQ7) — "Highlights + notes, exportable (EPUB only)" (Should). OQ7: "Annotations: default = Should (v1 if time allows, EPUB only)."
- **S11** (PRD R29) — "Backup/restore of reading data (export/import JSON)" (Should)
- **S12** (PRD R28) — "Accessibility: TalkBack labels, large fonts, contrast in both themes" (Should)
- **S13** (PRD R34) — "Crash reporting in release builds only (e.g. Sentry/Crashlytics)" (Should)
- **S14** (tech debt, data cleanup) — Roadmap, verbatim: "Prune orphan cover JPEGs in filesDir/covers"; "`deleteMissing` hits SQLite's 999-variable limit at 1,000+ books (R26) — chunked delete or join"; "Cascade-delete bookmarks when a book is deleted (TODO(M6) markers in code)"
- **S15** (PRD R26, tech debt) — "Performance: 1,000+ books open smoothly; covers cached on disk" (Must). Roadmap, verbatim: "Benchmark 1,000+ books (R26)"
- **S16** (tech debt, legal + advisory) — Roadmap, verbatim: "About/licenses screen (BSD-3 notice for Readium)"; "`saveSpoilerHeight` clamps with `coerceIn(0f, 1f)`, which passes NaN through unchanged (advisory from the M5 migration verification) — guard non-finite input"
- **S17** (process) — Test-first by default: one RED test per rule before its implementation; every test asserts every observable effect of the rule it covers through the public interface; run the focused tests and the full suite before closing a task. High-risk items (data migrations, stored-data writes, privacy) get independent verification with a supported `Risk: item N` declaration.
- **S18** (learning path) — Explain every tool, architecture and library decision to the user as work proceeds (standing instruction since the project brief).

## Tasks

- T1 · S1 · EPUB chrome tap-to-toggle mirroring the PDF reader, without stealing page swipes/zoom from Readium · route: inline + explore · commit: 0590c3f
- T2 · S2 · Evaluate the EPUB position pill (Readium logical positions vs %) with a concrete proposal, then implement on the user's choice · route: inline + Ask · commit: pending
- T3 · S3 · Bookmarks UI for the PDF reader (reuse the EPUB bookmark model/Room table) · route: inline + worker · commit: pending
- T4 · S4 · Define PDF "table of contents" (Ask) and implement TOC navigation + progress slider for PDF · route: Ask + inline/worker · commit: pending
- T5 · S5 · "Keep screen on" toggle (both readers, persisted) · route: inline · commit: pending
- T6 · S6 · Fix EPUB top-bar title clipping (5 actions on a narrow phone) · route: inline · commit: pending
- T7 · S7 · Library sort (recent, title, author, progress) and filter (format, status) · route: inline + worker · commit: pending
- T8 · S8 · Library search by title/author · route: inline · commit: pending
- T9 · S9 · Reading status: to-read / reading / finished (Room schema change + migration, independently verified) · route: inline + gentle-ai-verify · commit: pending
- T10 · S10 · Highlights + notes, exportable, EPUB only (Room schema change + migration, independently verified) · route: worker + gentle-ai-verify · commit: pending
- T11 · S11 · Backup/restore of reading data as JSON export/import (Risk: item 1 — stored data) · route: inline + gentle-ai-verify · commit: pending
- T12 · S12 · Accessibility pass: TalkBack labels, large fonts, contrast in both themes · route: worker · commit: pending
- T13 · S13 · Crash reporting in release builds only (dependency + privacy review; feeds M7 Data Safety R27) · route: inline + gentle-ai-verify · commit: pending
- T14 · S14 · Data cleanup debt: prune orphan covers, chunk `deleteMissing` (999-var limit), cascade-delete bookmarks · route: inline · commit: pending
- T15 · S15 · Benchmark with 1,000+ books (R26) and fix whatever it exposes · route: inline + worker · commit: pending
- T16 · S16 · About/licenses screen (BSD-3 Readium notice) + NaN guard in `saveSpoilerHeight` · route: inline · commit: pending
- T17 · S1–S16 · Device smoke on the Pixel 7 with rich fixtures, docs/help text updated, ROADMAP + PRD status at close (S17/S18 apply to every task) · route: inline · commit: pending

## Log

- **L3** (T1 evidence): RED observed first (UNRESOLVED_REFERENCE on `EpubChrome`/`EpubChromeTapListener`), then GREEN: focused 6/6 (`EpubChromeTest` 4 + `EpubChromeTapListenerTest` 2) and 261/261 JVM tests (255 previous + 6 new), `assembleDebug` green. Wiring (API verified with `javap` against the real 3.4.0 AARs, see L2): `defaultInputListener(renditionState.controller, fallbackListener = EpubChromeTapListener { ... })` passed to `ReflowableWebRendition` as `inputListener`; chrome state is `rememberSaveable` starting visible (PDF parity) and gates both the top bar and the progress slider (`EpubChrome.sliderValue`). The stale "the rendition consumes taps" comment was replaced with the real contract. The test file needed `@file:OptIn(ExperimentalReadiumApi::class)` like the main sources (Readium's `TapEvent`/`TapContext` are experimental). Risk: item 6 (the fallback routing is engine-side and device-only). Delivery note: the slice counter reports ~14.5k authored lines "since main" because milestone branches m1..m5 were never merged to main (the owner's delivery decision, same note as M5's L2); M6's own work units stay within the ~400-line slice (T1 = 298 insertions + 60 deletions).
- **L4** (T1 independent verification): gentle-ai-verify on commit 0590c3f — **PASS on all 5 points, S1 MET, S17 MET (run clause), zero blockers**. Evidence: (P1) fallback wiring confirmed at `EpubReaderHost.kt:407-410` + `javap -c` of `DefaultInputListener.onTap` (`if (!handleTap(...)) fallbackListener?.onTap(...)`; edge taps return handled and spawn the page-turn coroutines) — the hook only ever sees dropped taps; (P2) one `chromeVisible` (`EpubReaderScreen.kt:177`) gates the bar (`:219`) and the slider (`:350-352`), `EpubProgress` untouched (previous behavior holds); (P3) zero new gesture nodes in the diff — the M5 pill stays the only hit-testable overlay; (P4) no `ui/reader/pdf/*` or `spoiler/*` file in the commit; (P5) full suite in an isolated scratch copy: 261/261, 0 failures, repo untouched (`git status` identical before/after). One env-only advisory (the scratch run warmed Gradle caches under `~/.gradle` — harmless). Verifier probe ADOPTED in this slice: `EpubChromeWiringContractTest.kt`, source-text contract tripwires (same pattern as `VersionCatalogContractTest`) pinning fallback-vs-primary wiring, the single chrome state and the no-overlay rule — the gap `Risk: item 6` leaves open by construction. No RED possible for a contract over existing wiring; stated per S17.
- **L2** (T1 design, before code): the tap hook goes through Readium's own input pipeline instead of a Compose overlay. Verified against the real 3.4.0 AARs with `javap` (not intuition): `ReflowableWebRendition(state, modifier, windowInsets, inputListener: InputListener, hyperlinkListener, decorationListener, textSelectionActionModeCallback)` and `defaultInputListener(overflowController, fallbackListener, tapEdges, handleTapsWhileScrolling, ...)` (a `@Composable` factory in `org.readium.navigator.common.InputListenerKt`). The default listener keeps every gesture it handles (edge taps turn pages, links navigate) and forwards only the taps it drops to `fallbackListener` — today those taps are silently dropped (`NullInputListener`-equivalent fallback = null). So `EpubChromeTapListener` installs as the FALLBACK and toggles chrome on exactly the taps the PDF reader would use; no Compose `pointerInput` over the rendition (the M5/L3 rule: such a node intercepts its whole area even when it consumes nothing, which would steal swipes from `RenditionPager`). Pure rules in `EpubChrome` (start visible, toggle, slider gated by chrome + position) are JVM-tested; the fallback-vs-primary routing is Readium's documented contract and device smoke (T17) — declared `Risk: item 6` for the wiring.
- **L1** (session start, verbatim): "arrancamos con m6" — accepting the session-open proposal, verbatim: "¿Arrancamos con M6? Lo natural sería empezar por los dos items que decidiste al cerrar M5 (chrome tap-to-toggle del EPUB y la pill de posición), que además son los más chicos para entrar en calor." Scope source: odd/ROADMAP.md "## ⬜ M6 — Polish + tech debt" (committed at 057cf51), specs S1–S16 quote its items and the PRD rows verbatim.
