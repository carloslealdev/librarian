# Roadmap & Pending — e-reader Android (v1)

Session-close snapshot (2026-12-06), for resuming work in future sessions without losing
continuity. Source of truth for scope: docs/PRD.md (v1.0, closed for development).
Update this file as milestones complete.

## ✅ Done (M0–M5)

- **M0** — Setup: JDK, Android Studio, SDK, SVM/WHPX, Pixel 7 AVD, Hello Android
- **M1** — Library UI: Navigation Compose, grid/list, mock data, state tests (branch `feature/m1-library-ui`)
- **M2** — Real library: SAF folder grant, recursive scanner, ZIP+OPF EPUB metadata, PDF covers,
  Room v1, rescan with warnings (branch `feature/m2-saf-room`)
- **M3** — PDF reader: PdfRenderer pagination, zoom/pan, resume (lastPage), slider, immersive,
  Room v2 migration (branch `feature/m3-pdf-reader`)
- **M4** — EPUB reader: Readium 3.4.0 (Kotlin 2.4.20 / KSP 2.3.15 / desugaring), paginated+scroll,
  Locator resume (Room v3), TOC drawer, slider, settings panel (S3), in-book search (S5),
  bookmarks (Room v4). Unit-mapping bug fixed (640606c). 224/224 tests (branch `feature/m4-epub-reader`)
- **M5** — Anti-spoiler filter (R21–R24): bottom gradient mask (pure, JVM-tested geometry), edge-drag
  pill with gesture arbitration (the only hit-testable node; lifts 84dp to clear the slider card),
  height persisted per book (Room v5 + MIGRATION_4_5, independently verified PASS), global
  opacity/softness/presets (DataStore) with a sheet on pill tap. 255/255 tests, device smoke passed
  by the user on the Pixel 7 (branch `feature/m5-anti-spoiler`)

## ⬜ M6 — Polish + tech debt

**In progress** on `feature/m6-polish` (checkpoint 2026-12-11, session closed by the user's explicit stop: "actualiza y guarda la lista de pendientes y en la proxima sesion lo primero que hacemos es el smoke test y me vas guiando"): T1 EPUB chrome tap-to-toggle ✅ (0590c3f + d88398a) · T2 EPUB chapter pill "Chapter 12 (15/32)" ✅ (8465150 + dff0ea5) · T3 PDF bookmarks UI ✅ (1588821 + 7f7dd23 + 189aaca) · T4 PDF contents (R15) ✅ (a467a1d + 8e04fe4 + 2b28f81 + 8b118e5) · T5 keep screen on (R17) ✅ (ae8a4d4 + 62b3f2b + 044d0a6 + binding probes) · T6 EPUB top-bar title clipping ✅ (4f4a4a3) · T9 reading status híbrido (R9, Room v6) ✅ (76f2c29 + 3f4a857 + 04685ec + real-SQLite probes) · T6b EPUB overflow menu (S20, user-decided) ✅ (4b4e42e + 294d01a) · T7 library sort + filter (R7) ✅ (9897c1b + cd1da58 + tripwire) · T8 library search (R8) ✅ (4c33108 + d75c5e1) · T10 highlights + notes, exportable, EPUB only (R19, S10)  (1591614 + 1e5aa67 + b3c508f + 903e3b8 + 5788369 + 35d7ba2) · T11 backup/restore JSON, replace-all restore (R29, S11, user-decided semantics) ✅ (3bbc5f0 + 6af1b12 + ff4827a) · T12 app theme light/dark/system (R-none, S19, user request) ✅ (d1d464c + 3a94380 + 1927ab9) · T13 accessibility pass (R28, S12) ✅ (ea0577d + 7aa9367 + 011a90f + 772ee11 — one blocker found by the verifier (pill contrast model) corrected and re-verified PASS) · T14 crash reporting (R34, S13) ✅ (6c9ed5f — mechanism decided by the user: **Android vitals / Play Console, no third-party SDK**; the privacy posture is PINNED by contract tests, not asserted; `docs/DATA_SAFETY.md` holds the facts M7/R27 + R33 consume; the self-verification found and closed a real gap — the merged manifest already carries `ACCESS_NETWORK_STATE`+`WAKE_LOCK` from `media3-exoplayer`, so the pin moved to the merged artifact, and a `tools:node="remove"` fix was tried and discarded because this AGP's merger rejects it) · T15 data cleanup (R26/S14) ✅ (60241d0 + 921e605 + 01025cc — chunked `deleteMissing` (positive-set chunks of 900), cascade of bookmarks/annotations on rescan AND on the NEW user-facing **"Delete book"** that also removes the SAF document (the user's T15-Ask choice), cover pruning with live covers protected; independent verify PASS 6/6 zero blockers under `Risk: item 1`, three advisories closed and mutation-proven; labels say "Delete book", never "Remove from shelf", because the file really dies) · T16 benchmark 1.200 libros (R26/S15) ✅ (a939d2f + b8a0bb2 — deterministic counts asserted, timings only printed; fixes: cascada chunked [vaciado 2.403 → 7 statements], `deleteStale` sin la segunda lectura completa, `pruneCovers` en IO; Room `@Upsert` queda como costo aceptado y nombrado; verify PASS 6/6 zero blockers) · T17 About/licenses + guard NaN (S16) ✅ (3a083a8 — el texto BSD-3 se copió VERBATIM del LICENSE que nombra el POM; el copyright es "2017, Readium", NO el año de la release 3.4.0; `saveSpoilerHeight` rechaza valores no finitos porque `coerceIn` deja pasar NaN; mutaciones probadas). 671/671 JVM tests + assembleDebug green; every unit independently verified (probe/mutation evidence kept; T14 y T17 verificados inline — ningún `Risk: item N` aplica). Commits + evidence per task in `odd/tasks/m6-polish-debt.md` Log L1-L36. **T18 AUTOMATED HALF GREEN 2026-12-11 (2d7662d): los 4 tests instrumentados corrieron por primera vez en el Pixel_7 → 5/5 PASS** (5 casos con `useAppContext`). El bloqueo real era **SVM off en la BIOS** (lo activó el usuario; `emulator -accel-check` → WHPX usable). Una corrección real en el camino: `initializationError` de JUnit4 porque los `@Before`/`@After` heredaban `List<Book>` de `= resetLibraryState()` (JUnit exige void). Residual: la checklist de manos del usuario (`odd/tasks/t18-smoke.md`). HISTÓRICO (ab4c544): los 4 tests existían y empaquetaban, pero NUNCA corrieron — `emulator -accel-check` dice que falta el driver de hipervisor y el AVD muere al arrancar (`x86_64 emulation currently requires hardware acceleration`). Para desbloquear hace falta **administrador**: instalar AEHD o activar Windows Hypervisor Platform + reboot; después `cd Ereader && ./gradlew :app:connectedDebugAndroidTest --console=plain`. Checklist completa en `odd/tasks/t18-smoke.md` (incluye upgrade de Room instalando encima y la receta de la imagen API 26, que es el ÚNICO lugar donde se reproduce el techo de 999 variables). ⚠️ la suite vacía books/bookmarks/annotations: correrla en el AVD, nunca en un teléfono con biblioteca real. R26 "abre suave" sigue sin probar y es device-only. **REANUDACIÓN EXACTA (reboot hecho por el usuario para aplicar el cambio de hipervisor):** (1) levantar el AVD `Pixel_7` (ya existe) en Android Studio; (2) `cd Ereader && ./gradlew :app:connectedDebugAndroidTest --console=plain` — primera ejecución real de los 4 tests; (3) si pasa, la checklist residual de `odd/tasks/t18-smoke.md` (incluye `odd/tools/MakeSmokeFixtures.java` para generar 1.200 EPUBs válidos en ~3 s, el upgrade de Room instalando encima y la receta de la imagen API 26, que sigue sin instalarse). **Pendiente al cerrar M6:** inventario de avisos Apache-2.0 → M7/R33; fila de Android vitals del Data Safety → confirmar contra el formulario real en M7/R27. T18 device smoke — **FIRST TASK OF THE NEXT SESSION (user's decision 2026-12-11): the parent guides the user item by item** (needs the user's hands: PDF bar back+4 actions, Room v6 upgrade, search at 360dp, keep-screen-on, backup SAF round trip, Settings gear + theme repaint + picker contrast, anti-spoiler pill ring at real DPI + TalkBack, font_scale 2.0 look; the loss of Share / Select-all / Web-search in the EPUB text-selection menu is ACCEPTED by the user — Copy is kept).**

**New scope (user request 2026-12-07):** app theme **light / dark / system** (persisted in DataStore, picked in a new Settings screen from the library top bar) — scheduled as **M6/T12**, right before the accessibility pass (R28 "contrast in both themes" needs a user-facing switch). Feature doc: `odd/tasks/m6-polish-debt.md` S19/T12.

Decided at the M5 close:
- EPUB reader chrome: tap-to-toggle like the PDF reader (R17 interpretation — today the EPUB top
  bar never hides because Readium's WebView consumes taps; the user chose to mirror the PDF toggle)
- Evaluate: replace the EPUB progress slider with a compact page-position pill like PDF's (e.g.
  2/20). Caveat: reflowable text has no fixed pages — use Readium logical positions (stable across
  settings) or a percentage. The PDF keeps its slider until its own TOC (R15) exists.

Gaps found during reviews:
- ✅ Bookmarks UI for the PDF reader (today EPUB-only) — done in M6/T3 (stored as `{"page":N}` in the existing bookmarks table, no Room migration)
- ✅ Define what "table of contents" means for PDF (R15 interpretation) — DECIDED and DONE in M6/T4: thumbnails grid + go-to-page (commits a467a1d + 8e04fe4 + 2b28f81 + 8b118e5)
- "Keep screen on" toggle (R17 remainder) — DONE in M6/T5 (ae8a4d4 + 62b3f2b + 044d0a6)
- ✅ EPUB top-bar title clipping — DONE in M6/T6 (ellipsized title) + M6/T6b (the user chose an **overflow menu (⋮)**: back + 3 visible actions (TOC, bookmark add/remove, Aa) + the rest behind the menu — the title keeps a readable slot even at 360dp)

Shoulds from the PRD:
- Library sort/filter (R7) and search (R8) — DONE in M6/T7 + T8 (sort + format/status chips over the effective status; title/author substring search composing in the same pipeline)
- Reading status: to-read / reading / finished (R9) — DONE in M6/T9 (hybrid semantics decided by the user: nullable override wins, else derived never-opened→to-read / ≥95%→finished / else reading; Room v6 + real-SQLite migration probe). Follow-up noted: `continueReading` (progress 1..99) can still offer a 95-99% book whose badge reads Finished — align in T7.
- Highlights + notes, exportable, EPUB only (R19 / OQ7)
- Backup/restore of reading data as JSON (R29)
- Accessibility: TalkBack labels, large fonts, contrast (R28)
- Crash reporting in release builds only (R34)

Tech debt (tracked in Engram: e-reader-android-tech-debt-followups):
- Prune orphan cover JPEGs in filesDir/covers
- `deleteMissing` hits SQLite's 999-variable limit at 1,000+ books (R26) — chunked delete or join
- Cascade-delete bookmarks when a book is deleted (TODO(M6) markers in code; the new `annotations` table follows the same rule — `deleteForBook` exists but is uncalled)
- Benchmark 1,000+ books (R26)
- About/licenses screen (BSD-3 notice for Readium)
- `saveSpoilerHeight` clamps with `coerceIn(0f, 1f)`, which passes NaN through unchanged (advisory
  from the M5 migration verification) — guard non-finite input

## ✅ M7a — Open-source release on GitHub (user decision 2026-12-12)

**COMPLETE AND PUBLISHED 2026-12-12/13** (session closed by the user's explicit stop: "actualiza y guarda la lista de pendientes y retomamos luego"). Public: **https://github.com/carloslealdev/librarian** — releases **v0.1.0** and **v0.1.1** (`librarian-0.1.x.apk` + `SHA256SUMS.txt` each; v0.1.1 SHA-256 `6a1946f2…ac25b8`), all branches pushed (m1..m6 + m7a + main). Done: T1 release signing (keystore + gitignored credentials + release-only signingConfig + fail-loud guard; owner has the backup; verify PASS 5/5), T2 release smoke with R8 green on the AVD, T3 repo hygiene (LICENSE MIT, README, THIRD_PARTY_LICENSES, PRIVACY, CHANGELOG; 688/688 with the icon pins), T4 publishing, T5 the "Book monogram" launcher icon (chosen at the design canvas; the two alternative directions live in `design/librarian-app-icon/`). Full evidence: `odd/tasks/m7a-github-release.md` Log L1–L8. **RESUME POINT for the next session (in order):** (1) the T18 REAL-PHONE remainder on the owner's Pixel 7, best run over the published `librarian-0.1.1.apk`: the anti-spoiler pill's 1dp ring at physical DPI (T13/S12), haptics, perceived brightness, real storage latency, and the v5→v6→v7 upgrade over a real library; (2) then M7b below; open product decisions: crash reporting for sideloaded installs (vitals is Play-only) and the library-folder change gap (no UI route once books exist, `LibraryScreen.kt:927`).

**DECIDED 2026-12-12** (user request, evaluated and endorsed): publish the app **open source on
GitHub FIRST** — people download the APK from GitHub Releases and sideload it — with the **Play
Store LATER**. Feasibility verdict: VIABLE and advisable as an intermediate step. GitHub APK
distribution does not block Play later (both coexist), it validates the app on real phones before a
store listing (exactly the T18 remainder), and M6/T11's backup/restore JSON already covers data
migration if a GitHub user later installs the Play build under a different signature. TWO HONEST
COSTS named up front: (1) **Android vitals (T14/R34) reports NOTHING for sideloaded APKs** — GitHub
users' crashes stay invisible unless they file Issues (crash reporting for sideload builds is an
OPEN PRODUCT DECISION below); (2) the repo needs LICENSE + third-party attribution IN THE REPO,
not only in-app.

**BLOCKING DECISIONS (the owner's):** the LICENSE for the app's own code (MIT or Apache-2.0
recommended for the Android ecosystem; GPL-3.0 is the copyleft option), and the repository
name/visibility/account.

**TASKS (in order):**

- M7a-T1 · Release signing: generate the release keystore, a **validated backup of keystore +
  password** (losing it means NO update path over installed copies — irreversible, so backup is
  tested, not assumed), Gradle `signingConfig` with no secrets in the repo, and a release-signed APK
  that installs over the debug one. `Risk: item 1/5` → independent verification.
- M7a-T2 · Release build hardening: R8/minify ON (**never exercised — every smoke ran debug**), keep
  rules proven against Readium/Room/kotlinx-serialization, then the T18 real-phone remainder run
  **on the release build** (pill ring at real DPI, haptics, brightness, storage latency, v5→v6→v7
  upgrade over a real library).
- M7a-T3 · Repository hygiene: LICENSE file, README (what it is, screenshots, sideload instructions
  incl. Android's "install unknown apps", minSdk 26 = Android 8+), THIRD_PARTY_LICENSES/NOTICE
  (Readium BSD-3 **verbatim** from `ui/settings/ReadiumLicense.kt` + the Apache-2.0 inventory of
  androidx/media3/Kotlin — that inventory IS M7/R33), a user-facing privacy note adapted from
  `docs/DATA_SAFETY.md`, and a changelog.
- M7a-T4 · GitHub Release: create the repo (owner's action/authorization — publishing), decide the
  branch delivery (the m1..m6 branches are unmerged — owner's call), tag **v0.1.0**, publish the
  signed APK + SHA-256 checksum + release notes; optionally GitHub Actions building the APK per tag
  (which folds R31 CI in).
- **OPEN PRODUCT DECISION** (not blocking v0.1): crash reporting for sideloaded users — keep
  Issues-only (zero SDK, the T14 decision stands) or revisit a crash SDK for GitHub builds only.

## ⬜ M7b — Play Store (after M7a)

- CI: unit tests + lint + debug build on every PR (R31) — folds into M7a-T4 if Actions is adopted
- Signed release build for Play: R8 + **Play App Signing** (R32) — NOTE the signature story for
  users migrating from GitHub: different signatures cannot update over each other, and
  M6/T11 backup/restore is the migration path (say so in the README)
- Play Store listing: description, screenshots, privacy policy (R33)
- Play Data Safety form matching reality — trivially accurate (local-only, D1/D2) (R27)
- Run the full PRD Definition of Done (docs/PRD.md §6)

## v2+ (explicitly out of v1)

- Collections/shelves/tags (R10), text selection + dictionary (R20), home-screen shortcut (R30)
- DRM/LCP support (OQ5: currently shown as unsupported), fixed-layout comics UX, OPDS/cloud (D4)

## Cross-cutting notes

- Branches `feature/m1-library-ui` … `feature/m4-epub-reader` are NOT merged to `main` yet;
  merging/PRs are the owner's delivery decision (work-unit commits already exist per milestone).
- Hard-won lessons live in each odd/tasks/*.md Log: smoke fixtures must be rich enough to exercise
  the real paths; library field semantics/units must be verified against sources (Readium fontSize
  is a multiplier, minMargins a factor); KSP/AGP pairing needs `android.disallowKotlinSourceSets=false`.
- Resume protocol: mem_context → mem_search (project-scoped) → feature doc `odd/tasks/*.md` →
  reconcile tasks → continue at the next unfinished work (the T18 real-phone smoke, then M7b).
