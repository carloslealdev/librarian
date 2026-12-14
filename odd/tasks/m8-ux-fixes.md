# M8 — UX fixes: reader night theme, grid covers, anti-spoiler pill

Three small UX corrections reported by the user after the v0.1.1 release. One work unit per fix,
on the feature branch `feature/m8-ux-fixes` cut from `main` (which now holds the whole M1–M7a stack).

## Specs

**S1** — User, verbatim: "el tema oscuro deberia cambiar automaticamente el tema de los lectores a night"

Decision (user, verbatim): "Auto al entrar, tu elección gana" —
"Al abrir el lector en oscuro arranca en Night, pero si cambiás el tema a mano esa sesión se respeta hasta cerrar el libro."

- Scope (user decision): EPUB reader only — "No, solo EPUB por ahora". The PDF reader has no page
  theme (rasterized bitmap, `Color.White` by design) and stays untouched.
- Entry rule: when the app is in dark theme at reader open, the effective page theme is NIGHT.
- Session rule: once the user changes the page theme manually in this session, that choice wins
  until the book is closed (the stored global theme keeps being written as today).
- Light theme at open: the stored theme applies exactly as today (day / sepia / night).
- Layering contract must hold: no source under `ui/reader` may reference `ThemeMode` or
  `EreaderTheme`; `resolveDarkTheme` stays only in `Theme.kt` / `ThemeResolution.kt`
  (`ThemeWiringContractTest`). The reader receives the resolved dark state as a plain Boolean.

**S2** — User, verbatim: "actualmente los cards de los libros cuando se muestran en grid no muestran la portada completa de los libros (en lista si se ven completas) habria que modificar el tamaño del card quizas o del espacio donde se muestra la portada"

Decision (user): "Portada completa, card más alto" — the cover uses a 2:3 aspect box and
`ContentScale.Fit`, so the whole cover is always visible; the card grows taller (fewer rows fit).

- The grid cover box becomes aspect-ratio 2:3 with `Fit`; the card grows instead of cropping.
- The list row keeps its current 44x62 dp rendering exactly as it is (unrequested change to shared
  rendering would be a regression).
- The fallback placeholder keeps its current look.

**S3** — User, verbatim: "la pill del filtro anti spoiler actualmente tapa las ultimas lineas de la paguina, habria que moverla mas abajo para que no quede encima del texto"

Decision (user, verbatim): "podriamos ponerla justo encima de la pill del contador de paginas,
estoy evaluando en vario modelos y me parece que alli no tapa el texto"

- The anti-spoiler drag pill stacks directly above the bottom chrome that is actually on screen
  (the progress slider card, or the chapter-position page-counter pill), instead of being pinned at
  a fixed 84 dp lift computed for the slider card only.
- It must never sit over exposed page text: when the bottom chrome is smaller than the slider card,
  the pill follows it down.
- Constraints that must keep holding: the pill stays draggable and tappable, a drag starting on the
  pill is always claimed by the mask gesture (`edgeZone` reaches the pill's top), and the slider
  keeps winning hit-testing for its own thumb.
- Applies to both readers (the filter mounts in EPUB and PDF; PRD R23).

## Tasks

- **T1** Reader page theme follows app dark mode at entry (EPUB), manual choice wins for the session. S1. Route: inline (test-first where JVM-applicable). Commit: pending
- **T2** Grid card shows the full cover (2:3 + Fit), card grows taller; list row untouched. S2. Route: inline. Commit: pending
- **T3** Anti-spoiler pill stacks above the live bottom chrome instead of a fixed 84 dp lift. S3. Route: inline (geometry stays pure-JVM testable). Commit: pending
- **T4** Verification: `:app:testDebugUnitTest`, `:app:assembleDebug`, per-task evidence, close the feature. All specs. Route: inline. Commit: pending

## Log

- **L1** — User, verbatim request: "son 3 cosas y te las dejo por aca:\n\n1. el tema oscuro deberia cambiar automaticamente el tema de los lectores a night\n2. actualmente los cards de los libros cuando se muestran en grid no muestran la portada completa de los libros (en lista si se ven completas) habria que modificar el tamaño del card quizas o del espacio donde se muestra la portada\n3. la pill del filtro anti spoiler actualmente tapa las ultimas lineas de la paguina, habria que moverla mas abajo para que no quede encima del texto"
- **L2** — Exploration findings (gentle-ai-explore, path:line evidence): reader page theme is global
  `ReaderSettings.theme` (`data/ReaderPreferences.kt:51,92-94,173`), default DAY and unreadable
  names both read as DAY (`data/ReaderSettingsContract.kt:173,243`), applied through
  `EpubReadiumPreferences.kt:52-57,134`; app dark resolution is `ThemeMode.resolveDarkTheme`
  (`ui/theme/ThemeResolution.kt:15`), readers get no dark flag today
  (`navigation/EreaderNavHost.kt:119-138`). Grid cover: `BookCover(... Modifier.fillMaxWidth().height(140.dp))`
  at `ui/library/LibraryScreen.kt:554` with `ContentScale.Crop` at `:790`; list row uses 44x62 dp at
  `:610`. Anti-spoiler pill: fixed `liftDp = 84` from
  `AntiSpoilerGeometry.pillPlacement(SLIDER_CARD_HEIGHT_DP = 84, PILL_HEIGHT_DP = 28)`
  (`ui/reader/spoiler/AntiSpoilerFilter.kt:38-43`, `AntiSpoilerModel.kt:190-222`), pinned by
  `AntiSpoilerGeometryTest.kt:85-121`. Bottom chrome: `EpubProgressSlider` (84 dp card) or
  `EpubChapterPositionPill` (`EpubReaderScreen.kt:455-473`, `:626`), PDF pairs with
  `ReaderPageSlider` (`PdfReaderScreen.kt:624-634`).
- **L3** — Decisions recorded from the user's questionnaire answers (see each `## Specs` "Decision"
  line): S1 = auto at entry / manual choice wins the session, EPUB only; S2 = full cover, taller
  card; S3 = pill stacked right above the page-counter pill.
