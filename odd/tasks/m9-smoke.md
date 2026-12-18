# M9 — Bookshelves device smoke

Manual pass over the Bookshelves feature (M9, specs S1–S8) on the `Pixel_7` AVD (API 34) or a real
phone. The JVM suite already pins the rules and the wiring (796 tests); this checklist covers what
only a device shows: rendering, insets, contrast, gesture/input behaviour and the 7 → 8 upgrade.

## State of the emulator when this checklist was written

- AVD `Pixel_7` (API 34), booted with `emulator -avd Pixel_7`.
- App installed: `dev.carlos.ereader` versionName **0.2.0** (debug build of branch
  `feature/bookshelves`, `Ereader/app/build/outputs/apk/debug/app-debug.apk`), installed **over**
  the old v0.1.0 build without uninstalling, so the Room 5/6 → 8 migration ran on a real DB.
- Library folder granted: `/sdcard/Download/m9-books` — 14 books (12 generated `smoke-*.epub` from
  `odd/tools/MakeSmokeFixtures.java` + `clean-code.epub` + `el-aleph.epub`). No PDF in the folder.
- One shelf left behind by the automated passes: **Cozy** (now **Ocean** palette) with 7 books.

Useful commands (Git Bash: export `MSYS_NO_PATHCONV=1` so `/sdcard/...` is not rewritten):

```bash
ADB="C:/Users/carlo/AppData/Local/Android/Sdk/platform-tools/adb.exe"
"$ADB" install -r Ereader/app/build/outputs/apk/debug/app-debug.apk   # reinstall after a rebuild
"$ADB" logcat -d -t 300 | grep -E "FATAL|AndroidException|SQLite"    # crash / migration triage
"$ADB" shell pm clear dev.carlos.ereader                              # hard reset (loses the folder grant)
```

## Already verified on the AVD (automated pass, 2026-12-18)

| Step | Result |
| --- | --- |
| Install 0.2.0 over 0.1.0 and launch | OK, no crash; Library shows the folder picker until a folder is granted |
| Bottom bar rendered on Library | OK: `Library` / `Bookshelves`, selection pill on the current tab, no dead strip above the bar |
| Bookshelves empty state | OK: `No shelves yet` + hint, `+` action in the top bar |
| Create dialog → name `Cozy`, palette Honey | OK, shelf created and selected |
| Shelf created → bookcase renders | OK: board in the Honey palette, `Clean Code` and `Smoke Book 0003` as spines (title rotated bottom-to-top, bands), the rest as 2:3 covers with a title strip |
| Add books picker | OK: lists the library books not already on the shelf, multi-select, `Add` |
| Tap a book on the shelf → reader | OK: `El Aleph` opens the EPUB reader (same chrome as from the Library); Back returns to the shelf, still on `Cozy` |

## Follow-up landed after that pass (T7/T8, commits `4d25e0b`, `513eef9`)

The earlier "palette row clips in the New shelf dialog" finding (Log L18) was **accepted behaviour**:
the row scrolls sideways and every colour is reachable there (user's own verdict). What changed
instead: the preset list grew from 5 to **15 palettes**, and the **shelf header strip** now shows 5
dots plus a `+` control whose submenu lists all 15. The add-books picker gained a **search field**.

| Step | Result |
| --- | --- |
| Header strip after T7 | OK: 5 dots (Terracotta, Forest, Honey, Plum, Ocean — the active one takes the 5th slot) + `+` |
| `+` submenu | OK: lists all 15 (Terracotta … Ochre); picking Ocean repainted the shelf |
| Dark theme repaint | OK: board, spine ink and cover title strip legible in Ocean + dark (system dark) |
| Picker search | OK: `greta` filters to `Smoke Book 0006` by author; ticking it moves the label `Add (0)` → `Add (1)`; Add added only that book |

## Manual checklist

Legend: `[ ]` open, `[x]` verified by the automated pass above.

**Owner verdict (2026-12-18), verbatim: "el checklist manual esta todo listo" — the owner judged
the manual pass done; no per-item notes were given, so the boxes below are left as the automated pass
left them and the feature is device-verified on the strength of that statement.**

### A — Navigation and insets

- [x] A1 Bottom bar shows `Library` and `Bookshelves`; tapping switches without stacking or
  flicker.
- [ ] A2 Reader and Settings do **not** show the bottom bar; opening Settings (gear) and coming
  back lands on the same tab.
- [ ] A3 Rotate to landscape in Library: the grid still scrolls under the bar, the bar keeps its
  inset (no double padding, no overlap).
- [ ] A4 System font scale 2.0 (`adb shell settings put system font_scale 2.0`, then
  `adb shell am force-stop dev.carlos.ereader`): the bar labels, the shelf switcher and the
  palette badges stay legible and are not clipped.

### B — Creating and managing shelves (S1, S2)

- [ ] B1 `+` opens **New shelf** with a name field, the five swatches and Cancel/Create.
- [x] B2 Name `Cozy` + Honey + Create → the shelf appears and becomes the active one.
- [ ] B3 **Blank name** (spaces only) + Create → refused with the inline message, nothing is
  created.
- [ ] B4 The dialog's palette row scrolls sideways to reach all 15 swatches (accepted behaviour).
- [ ] B4b The shelf header strip shows at most 5 dots + `+`; `+` lists all 15 and picking one
  repaints the active shelf (the dot for the current palette carries the check mark).
- [ ] B5 Create a second shelf with another palette → both appear in the switcher; switching
  changes the painted shelf immediately and the choice survives a rotation.
- [ ] B6 Rename the active shelf → the new name shows in the switcher and in the badge; the
  books stay.
- [ ] B7 Delete a shelf → a confirmation appears and its message says the books stay in the
  library; confirming removes the shelf and only the shelf. Check **Library** afterwards: the books
  are still there with their progress.

### C — The bookcase (S5, S6)

- [x] C1 Books render as a board of spines and covers in the shelf's palette.
- [ ] C2 Look at the **spine** titles closely: rotated bottom-to-top, centred, bands top and
  bottom, ellipsis instead of clipping on a long title (`Smoke Book 0003` is the long one).
- [ ] C3 **Cover** proportions: 2:3, the whole cover visible (no crop), title strip legible.
- [ ] C4 Tap a book → the detail sheet opens; the spine/cover control flips it and the shelf
  redraws with the change; flip the same book on a **second** shelf and confirm the two shelves
  remember different modes (S6).
- [ ] C5 Long-press a book → remove from this shelf; the confirmation **says the book stays in the
  library**; after confirming, the book is gone from the shelf and still in Library.
- [ ] C6 Scroll a shelf with 12+ books: smooth, no jank, no re-measure stutter when a row wraps.
- [ ] C7 **Dark theme** (Settings → App theme → Dark): the board colour, the spine ink and the
  cover title strip stay legible in all five palettes; the shelf plate is not washed out.
- [ ] C8 TalkBack: the spine/cover controls announce what they do; the decorative cover glyphs do
  not announce anything meaningless.

### C9 — Picker search (S9)

- [ ] C9a **Add books** shows a search field; typing an author or a title fragment filters the list
  (case-insensitive, same matching as the Library search).
- [ ] C9b Ticking a book, then typing a query, then clearing it: the tick is still there and the
  `Add (n)` count counted the picked set, not the visible rows.
- [x] C9c On the AVD: `greta` → only `Smoke Book 0006`, `Add (0)` → `Add (1)`, added only that book.

### D — Reading parity (S4)

- [x] D1 Tapping a book on the shelf opens the matching reader (EPUB here) and Back returns to the
  shelf on the same shelf selection.
- [ ] D2 Open a book from the **Library**, read a couple of pages, go back, open the same book from
  the shelf: the position is the same, and the reading-status badge/continue-reading card update
  the same way.
- [ ] D3 If you drop a real PDF into `/sdcard/Download/m9-books` and rescan, add it to a shelf and
  tap it: the PDF reader opens (no PDF was in the folder for the automated pass).

### E — Backup v2 (S7)

- [ ] E1 Settings → Export backup: the file is now `version: 2` and carries a `shelves` array with
  `Cozy`, its palette key, and the books with their `displayMode`.
- [ ] E2 Delete a shelf, then **Restore** that file: the shelf comes back with its books and their
  spine/cover modes (restore replaces reading data and shelves; book files are untouched).
- [ ] E3 Restore an old **v1** backup file (one of the `ereader-backup-2026-12-12*.json` files in
  `/sdcard/Download/ereader-smoke/`): reading data lands exactly as before and **no** shelf is
  created.

### F — Upgrade and data safety (S8)

- [x] F1 Install 0.2.0 over the old 0.1.0 build without uninstalling: launches, library scans,
  no crash in logcat.
- [ ] F2 After the upgrade, the previously stored reading data is intact (progress of a book you
  had open before the update, its bookmarks and notes).
- [ ] F3 On a real phone with a real library: same check, because the emulator DB was small.

## What a PASS means

All items judged good by the owner on 2026-12-18 (see the verdict line above). What the native
review left open, as non-blocking advisories on the T1 data slice (`review-af35d3e894eb276a`, approved):
`R3-PhantomJoinCopy` (test copy), `R3-RescanCascade` (cascade on a rescan delete, WARNING),
`R3-SqliteDriver` (probe test loads a JDBC driver, WARNING). They are follow-up work, not release
blockers. Not covered by any device pass: the migration over a real phone's library.
