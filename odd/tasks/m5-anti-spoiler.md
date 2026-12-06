# M5 — Anti-spoiler filter (signature feature)

Bottom-edge spoiler mask for both readers: an opaque/gradient overlay that hides the last
lines while reading, raised/lowered with an edge-drag gesture, persisted per book, with
configurable opacity, gradient softness and quick presets (R21–R24). Branch
`feature/m5-anti-spoiler` branched off `feature/m3-pdf-reader` (holds M0–M4).

## Specs

- **S1** (PRD R21, Must) — "Opaque/gradient overlay anchored to the bottom of the screen, covering the last lines while reading"
- **S2** (PRD R22, Must) — "Gesture: drag from the bottom edge to raise/lower the filter smoothly"
- **S3** (PRD R23, Must) — "Works over both EPUB and PDF readers; height persisted per book"
- **S4** (PRD R24, Should) — "Configurable opacity, gradient softness, and quick presets"
- **S5** (process) — Test-first by default: one RED test per rule S1–S4 before its implementation; every test asserts every observable effect of the rule it covers (rendered state, gesture deltas, persistence writes and reads) through the public interface; run the focused tests and the full suite before closing a task.
- **S6** (learning path) — Explain every tool, architecture and library decision to the user as work proceeds (the user is learning Android development; this has been the standing instruction since the project brief).

## Tasks

- T1 · S1 · AntiSpoilerOverlay composable: opaque/gradient mask anchored to the bottom, covering the last lines, with RED tests first · route: inline · commit: 08ebf40
- T2 · S2 · Bottom-edge drag gesture to raise/lower the filter smoothly, with gesture arbitration against EPUB page swipe and PDF zoom/pan · route: inline · commit: 0395860
- T3 · S3 · Per-book height persistence (Room schema change + migration, independently verified) and wiring into both readers · route: inline + gentle-ai-verify · commit: —
- T4 · S4 · Settings: configurable opacity, gradient softness and quick presets (Should) · route: inline · commit: —
- T5 · S1–S4 · Device smoke checklist on the Pixel 7 with rich fixtures (both readers), docs and help text updated · route: inline · commit: —

## Log

- **L1** (session resume, verbatim): "retomamos" — continuing from the session-close plan, saved verbatim by the user: "Ok guarda esa lista tal cual en una lista de pendientes para no perder la continuidad que llevamos y poder retomar en proximas sesiones sin problemas a partir de esa lista y continuamos mañana". The saved plan (odd/ROADMAP.md) states: "Próxima sesión: arrancar M5."
- **L2** (T1 evidence): commit 08ebf40. RED observed first (UNRESOLVED_REFERENCE on AntiSpoilerGeometry), then GREEN: 228/228 JVM tests (224 previous + 4 new AntiSpoilerGeometryTest). JAVA_HOME must be exported for Gradle in this shell (Android Studio JBR at "C:/Program Files/Android/Android Studio/jbr"); the first run silently "passed" because a pipe to tail masked Gradle's exit code — always use `set -o pipefail`. Delivery note: the ~400-line slice counter reports 12k+ lines "since main" because milestone branches m1..m4 were never merged to main (owner's delivery decision); M5's own work units stay ~200 lines each.
- **L3** (T2 evidence): commit 0395860. RED observed (UNRESOLVED_REFERENCE on AntiSpoilerDrag), then GREEN: 233/233 JVM tests (5 new AntiSpoilerDragTest). Arbitration design: the drag handle is a small bottom-centered pill — the only hit-testable anti-spoiler node — claiming only vertical drags whose START is inside the bottom edge zone (latched at gesture start via positionInWindow). Why not a full-width strip: a Compose node with pointer input intercepts events for its whole area even when it consumes nothing, so a strip would have stolen bottom-edge page swipes (the M4 lesson: the user reported "no puedo hacer swipe para pasar pagina"). Edge zone defaults to 48dp (must cover the 28dp pill).
