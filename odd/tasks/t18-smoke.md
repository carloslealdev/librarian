# T18 — Device smoke

T18 is the physical-device pass. It has two halves: the **automated** half (repeats on every change, needs an
emulator or device) and the **residual** half a human has to judge. This document is the checklist for both, and it
records exactly what is and is not proven today.

## Status: the automated suite EXISTS but has NEVER RUN

Written and packaged, not executed. The instrumented test APK builds (`:app:assembleDebugAndroidTest`, 1.16 MB) and
the sources compile, but no run has happened, so their behaviour is unverified.

Why: this machine cannot start the AVD.

```
$ emulator -accel-check
accel:
6
Android Emulator hypervisor driver is not installed on this machine
```

`x86_64 emulation currently requires hardware acceleration`, so the AVD (Pixel_7, API 37) dies at boot.

**RESOLVED 2026-12-11**: the root cause was **SVM (AMD-V) disabled in the BIOS** (the Windows feature was already on).
The user enabled it, rebooted, and `emulator -accel-check` now reports `WHPX is installed and usable`. The automated
half below has since run: **5/5 PASS on the Pixel_7 AVD** (first run ever), after fixing one `initializationError` —
JUnit4 needs `@Before`/`@After` to return `void`, and the expression-bodied `= resetLibraryState()` helpers inherited
a `List<Book>` return type (see Log L36 of the feature doc). What remains open is the human checklist below.

<details>
<summary>Historical blocker record (kept for provenance)</summary>

Checking the
Windows features needs elevation. **This is an environment blocker, not a code one** — and it is why no T18 item is
marked verified below.

To unblock (either one, both need an administrator):

* Install the Android Emulator hypervisor driver (AEHD) from the SDK manager, **or**
* Enable **Windows Hypervisor Platform** in *Turn Windows features on or off*, then reboot.

</details>

Then, from a shell where the emulator is up:

```bash
cd Ereader && ./gradlew :app:connectedDebugAndroidTest --console=plain
```

Do **not** add `--offline` on the first run (the androidTest runtime dependencies may still need resolving). If a
stale test filter is suspected, add `--no-configuration-cache`.

## WARNING: the suite destroys library data

Every test empties `books`, `bookmarks` and `annotations` before and after itself (that is what order-independence
costs). Run it on the **AVD**, never against a phone that holds a library you care about.

## The automated half — what it asserts

| Test | What it proves | Fails if |
| --- | --- | --- |
| `LibraryDeleteFlowDeviceTest.deleteFlowAsksFirstCancellingKeepsEverythingAndARefusedDeleteDeletesNothing` | The whole S14 delete flow on a real `ContentResolver`: long-press → "Delete book" → dialog names the book, says the file leaves the device and cannot be undone → Cancel keeps row + bookmark + annotation → confirm on an undeletable URI shows the failure snackbar and deletes NOTHING | the menu entry disappears, the copy loses the book name or either promise, cancel leaves a pending delete, rows are deleted before the file, or the failure is not reported |
| `LibraryDeleteFlowDeviceTest.openingTheConfirmationChangesNothingAndCancellingLeavesNoPendingAction` | The confirmation is the only way in: opening it mutates not one column; cancelling leaves no pending action | choosing the entry touches the repository, or cancel leaves a request that can still act |
| `LibrarySortDeviceSmokeTest.libraryRendersEverySeededBookAndBothOrdersComeFromTheRealDatabase` | Three real Room rows render and sort: RECENT (Zebra, Alpha, Mango) differs from the DB's title order, and the bar's "Title A–Z" re-sorts the same rows | rows stop flowing from Room, `visibleBooks` stops sorting, or the sort control stops reaching the screen |
| `SettingsAboutDeviceTest.settingsScreenRendersReadiumAttributionAndLicenseBody` | S16's notice is reachable in-app: gear → Settings → About, attribution names 3.4.0, and a line read off `READIUM_LICENSE_TEXT` itself is rendered | the gear disappears, About is removed, the notice becomes a link or a paraphrase, or the version drifts |

Note for future test authors: **instrumented test method names cannot contain spaces** below DEX 040, so the
backticked JVM naming style is illegal in `androidTest` at minSdk 26. It fails at packaging with a D8 error.

## The residual half — a human's eyes and hands

Status legend below: `[PASSED ...]` marks the items a human already judged this milestone, with the Log entry that
records the evidence; every unmarked item is still open (most need the real phone, per each item's own text).

- **Perceived smoothness with 1,000+ real files (R26/S15).** T16 measured statement counts on real SQLite (an emptied
  library went from 2,403 statements to 7; three full-table scans per rescan), but no frame timing and no real SAF
  scan cost was ever measured. **[PASSED 2026-12-12 on the Pixel_7 AVD, API 34 — see Log L37]** rescan ~35 s for 1,200
  EPUBs; the human judged the scroll smooth and the full pass (long scroll, all four sorts, status/format filters,
  partial search) free of perceptible jank. `dumpsys gfxinfo` over the pass: 5,462 frames, 20.25% janky, p50 29 ms /
  p90 61 ms / p95 73 ms — emulator virtual GPU, so those numbers bound the AVD path, not Pixel 7 silicon. Fixture generator: `odd/tools/MakeSmokeFixtures.java` (1,200 valid EPUBs in ~3 s,
  5.2 MB — the `mimetype` entry is STORED and FIRST, which is what makes them real OCF containers rather than zips
  of the right files).

```bash
cd Ereader
"$JAVA_HOME/bin/java" ../odd/tools/MakeSmokeFixtures.java 1200 build/smoke-fixtures
adb push build/smoke-fixtures/. /sdcard/Download/ereader-smoke/
adb shell am start -n dev.carlos.ereader/.MainActivity
# grant /sdcard/Download/ereader-smoke as the library folder, let the rescan finish, then scroll, sort all four
# ways, filter by status and format, and search -- watching for jank rather than correctness (correctness is the
# JVM suite's job). A PDF fixtures is NOT generated: a PDF needs a byte-correct xref, and a broken one would
# exercise the corrupt-file path; drop one real PDF in by hand if the PDF half matters.
```
- **Physical-DPI legibility of the anti-spoiler pill's 1dp ring (T13/S12).** The contrast is proven mathematically at
  the pill's real gradient position (worst row 3.45:1). Whether one physical pixel of black survives the panel's
  subpixel rendering, especially over a heavy mask, is a hardware question.
- **Haptics** — long-press on a card, the anti-spoiler drag pill, bookmark and annotation taps.
- **Perceived brightness** — the EPUB brightness override and the day/sepia/night page tones.
- **Real storage latency** — `DocumentsContract.deleteDocument` against a real provider, first-time cover caching,
  a rescan of a large folder on real flash.
- **The Pixel 7's own upgrade path** — installing this build over the one already on the phone and finding the real
  library, progress, bookmarks, annotations and theme intact. This is the only place the v5→v6→v7 upgrade meets data
  a human created.
- **Also from the accumulated device lists (L23–L33)** — **[PASSED 2026-12-12, Pixel_7 AVD, Log L41]**: EPUB selection toolbar
  (3 rows; Copy kept, Share/Select-all/Web-search intentionally absent per L25) — **this is where the smoke found the
  T19 defect: all three actions were dead on WebView < 128; fixed and re-proven, see L39/L40**; decoration tap →
  detail sheet; sheet-over-pager sequencing; the EPUB ⋮ popup (4 entries incl. Annotations) at 360dp; annotation
  tint legibility over day/sepia/night; the PDF bar (back + 4 actions); the PDF TOC sheet **with a MEASURED memory
  footprint: +8.7 MB (PSS 261 vs 252 MB), inside the 7.8–10.2 MB window T4 predicted for its 16-entry thumbnail
  cache**; "keep screen on" — proven by a system-flag differential (toggle ON → `fl=KEEP_SCREEN_ON` on the reader
  window, toggle OFF → gone; the AVD's own screen timeout is "never", so watching for the screen going dark is not
  evidence here; the PDF side of the same global preference not separately confirmed); the search field inside the
  64dp bar with the IME up (covered in the 360dp pass); backup sheet → SAF picker sequencing; theme repaint and
  picker contrast in both themes; and the PDF slider/zoom hit areas.

## Emulator-runnable items that are NOT automated — exact commands

### Large fonts (`font_scale` 2.0) — [PASSED 2026-12-12, Pixel_7 AVD, Log L38]

```bash
adb shell settings put system font_scale 2.0
adb shell am force-stop dev.carlos.ereader
adb shell am start -n dev.carlos.ereader/.MainActivity
# Look at: the library top bar (Material3 TopAppBar is a fixed 64dp and the search field wants ~76dp at 2.0 --
# the residual L28 recorded), card titles (they ellipsize), the long-press menu, the delete dialog, Settings
# rows, the reader pill and the PDF page indicator, the EPUB overflow menu.
adb shell settings put system font_scale 1.0
```

### 360dp width (the most common Android width)

Pixel 7 is 1080x2400 @ 420dpi ≈ 411dp wide; `density 480` turns 1080 px into 360dp. **[PASSED 2026-12-12, Pixel_7 AVD, Log L38]**

```bash
adb shell wm density 480
adb shell am force-stop dev.carlos.ereader && adb shell am start -n dev.carlos.ereader/.MainActivity
# The library bar carries FIVE actions (search, filter, rescan, layout, gear): check none is clipped.
# EPUB bar: back + 3 visible actions + the overflow; the popup's 4 entries must not clip.
# PDF bar: back + 4 actions. The search field with the IME up must stay readable.
adb shell wm density reset
```

### TalkBack

```bash
adb shell pm list packages | grep -i talkback   # if absent, install TalkBack from the Play Store on the AVD
adb shell settings put secure enabled_accessibility_services \
  com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService
adb shell settings put secure accessibility_enabled 1
# Two-finger swipe to move focus. Check: every icon-only control announces a name; the anti-spoiler pill is
# focusable and activatable (T13's semantics onClick); the theme group announces "one of three"; the delete
# dialog's buttons; sheet rows announce their role.
adb shell settings put secure accessibility_enabled 0
adb shell settings delete secure enabled_accessibility_services
```

### SAF backup / restore round trip

```bash
adb shell mkdir -p /sdcard/Download/ereader-smoke
adb push ./book.epub /sdcard/Download/ereader-smoke/book.epub
adb shell am start -n dev.carlos.ereader/.MainActivity
# In the app: grant /sdcard/Download/ereader-smoke as the library folder (SAF picker -- manual),
# then gear -> Settings -> Backup / restore -> Export, save to Downloads.
adb shell ls -l /sdcard/Download
adb pull /sdcard/Download/ereader-backup.json    # inspect it; change one progressPercent
# then Restore that file: picker -> confirmation dialog counts (wiped / loaded / skipped) -> snackbar.
```

The picker is system UI: no `adb` command can complete it, which is why this stays manual.

### Room upgrade — an older build installed first, the current one over it

```bash
# 1. install an OLDER build first and create the data that must survive:
adb install -r <older-build.apk>
adb shell am start -n dev.carlos.ereader/.MainActivity
#    open a book, set progress, add a bookmark and a highlight

# 2. install the CURRENT build over it -- no uninstall, no -d; the data must survive:
adb install -r Ereader/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n dev.carlos.ereader/.MainActivity
adb logcat -b crash -d | tail -40      # expect NO "Room cannot verify the data integrity"

# 3. optional DB inspection (debuggable builds allow run-as):
adb shell run-as dev.carlos.ereader sqlite3 databases/ereader.db 'PRAGMA user_version; SELECT count(*) FROM books;'
```

The reverse direction is not an upgrade: an older build over a newer database is expected to crash, because the app
registers no `fallbackToDestructiveMigration` on purpose (`AppContainer`).

### API 26 (Android 8.0) and the 999-variable SQLite ceiling

The ceiling is an Android 8.0 property; the app chunks positive id lists at 900
(`BookDao.DELETE_CHUNK_SIZE`) to stay under it. What exists as proof: the 900 / 901 / 1,800 boundary and the "the
empty set never issues `IN ()`" rule against a real SQLite engine on the JVM — which cannot reproduce the ceiling,
because sqlite-jdbc allows 32,766 variables. What does not exist: an on-device run at API 26. **No API 26 system
image is installed here** (only API 34 and API 37, both `google_apis_playstore`).

```bash
sdkmanager "system-images;android-26;google_apis;x86_64"
avdmanager create avd -n api26 -k "system-images;android-26;google_apis;x86_64"
emulator -avd api26 &
# then: grant a folder with 1,000+ books, rescan, delete several books, and delete files outside the app and
# rescan again -- no SQLiteException("too many SQL variables").
```

## Reset the device after the pass

```bash
adb shell wm size reset
adb shell wm density reset
adb shell settings put system font_scale 1.0
adb shell settings delete secure enabled_accessibility_services
adb shell settings put secure accessibility_enabled 0
```
