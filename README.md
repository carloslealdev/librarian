# Librarian

An offline reader for **EPUB** and **PDF** books on Android. Point it at a folder on your phone or
tablet and it builds your library from the files already there — covers, metadata, reading progress,
bookmarks and notes.

No account, no cloud, no tracking: the app is not granted network access at all, so nothing it does
can leave your device.

| | |
| --- | --- |
| **Application id** | `dev.carlos.ereader` |
| **Requires** | Android 8.0 or newer (API 26) |
| **Status** | v0.3.0 — distributed as a signed APK on GitHub Releases |
| **License** | MIT for the app's own code — see [License](#license) |

A Play Store release is planned later. The GitHub APK and the future store build can coexist on
different devices, but read [Signature and migrations](#signature-and-migrations) before you switch
from one to the other.

## Features

### Library

- **Built from a folder you choose.** Pick one folder with the system folder picker (Storage Access
  Framework); EPUB and PDF files inside it are found recursively. Nothing is uploaded or indexed
  anywhere else.
- **Covers and metadata** for every book: title, author, format badge, file size, with a grid or a
  list layout.
- **Sort and filter**: recent, title, author and progress, filtered by format (EPUB / PDF) and by
  reading status.
- **Search** by title or author across the library.
- **Reading status** — to-read, reading, finished — derived from your progress, and overridable by
  hand per book.
- **Continue reading** jumps straight back into the book you last opened.
- **Rescan** the folder manually or on app open; new files show up, and broken files are skipped
  with a visible, non-blocking warning.
- **Delete a book** from the app, which also removes the file itself from the chosen folder.

### Bookshelves

- **Your own shelves**, created with a name and one of five preset palettes (terracotta, forest,
  honey, plum, cedar). Rename them, delete them, and switch between them from the Bookshelves tab
  in the bottom bar.
- **A real bookcase view**: books stand on shelf boards in the shelf's palette, some showing the
  spine and some the front cover. Any book can be flipped between spine and cover, per shelf.
- **Add and remove books** from a shelf. A book can be on as many shelves as you like; removing it
  from a shelf (or deleting the shelf) never deletes the book, its progress, its bookmarks or its
  notes.
- **Reading works exactly as in the Library**: tapping a book on a shelf opens the EPUB or PDF
  reader on the same position, with the same status, bookmarks and annotations.

### EPUB reader

- Paginated and scroll modes, with your position persisted per book (reopen a book and you are back
  where you left off).
- Table of contents, reading progress slider and a chapter pill showing where you are inside the
  current chapter (for example `Chapter 12 (15/32)`).
- Reading settings: font family (including OpenDyslexic), font size, line spacing, margins, page
  theme (day, sepia, night) and brightness.
- Search inside the book.
- Bookmarks, plus **highlights and notes**: select text and choose Copy, Highlight or Note. The
  annotations sheet lists them, jumps to the page, edits the note, deletes, and shares a plain-text
  export of the book's annotations.
- Immersive chrome that hides on tap, and a "keep the screen on" option.

### PDF reader

- Pagination with zoom and pan, and your last page restored on reopen.
- Page slider, plus a contents sheet with page thumbnails and a "go to page" jump.
- Bookmarks for pages.
- Immersive chrome and "keep the screen on".

### Anti-spoiler filter

The signature feature for re-readers: an opaque-to-transparent overlay anchored to the bottom of the
screen covers the last lines of the page while you read. Drag the pill at the bottom edge to raise or
lower it; each book keeps its own height. Opacity, gradient softness and three presets (light,
balanced, full) are configurable globally. It works over both EPUB and PDF.

### Backup, themes and accessibility

- **Backup / restore** of reading data and shelves as a JSON file through the system file picker:
  reading progress, reading-status overrides, bookmarks, annotations and your shelves (names, preset
  palettes and the books on each with their spine/cover mode). Restoring replaces the current reading
  data and shelves; your book files are never touched.
- **App theme**: light, dark, or follow system. The reader keeps its own page theme (day, sepia,
  night): a dark app opens the EPUB reader at night, and a theme you pick while reading wins until
  you close the book.
- **Accessibility**: TalkBack labels on the controls, layouts that survive large system font sizes
  (up to 2.0), and WCAG AA contrast in both app themes and all three page themes.

## Install (sideload)

The app is distributed as a signed APK attached to a GitHub release.

1. On your Android device, open the [Releases](../../releases) page and download the latest
   `librarian-<version>.apk` (for example `librarian-0.3.0.apk`).
2. Allow your browser (or file manager) to install apps: **Settings → Apps → Special app access →
   Install unknown apps**, then pick the app you are downloading with and enable it. The exact menu
   path varies slightly between Android versions and manufacturers.
3. Open the downloaded file and confirm the install. Android will warn you that the app comes from
   outside the Play Store — that is expected for a sideloaded build.
4. Launch **Librarian** and choose the folder that holds your EPUB and PDF files.

Each release publishes a `SHA256SUMS.txt` next to the APK; you can verify the download before
installing it (`sha256sum librarian-0.3.0.apk`, or `certutil -hashfile librarian-0.3.0.apk SHA256` on
Windows).

**Requirements:** Android 8.0 (API 26) or newer. The app targets API 37.

## Privacy

Librarian is a local-only reader:

- **Your reading data stays on your device.** Books are read from the folder you granted. Reading
  progress, reading status, bookmarks, annotations, shelves, reader settings and the app theme are
  stored in local databases inside the app's private storage.
- **Nothing is collected and nothing is transmitted.** There is no account, no sign-in, no
  advertising, no analytics, no telemetry SDK and no crash-reporting SDK. The app is not granted the
  `INTERNET` permission, so no code inside it can open a network connection.
- **Backup files are yours.** The JSON backup is written wherever you choose with the system file
  picker, and only when you ask for it.

**Crashes and feedback.** For sideloaded installs, crash reports do **not** reach the developer:
Android vitals is collected by the Play Store for Play-distributed builds only, and this app ships no
crash SDK of its own. So if the app misbehaves, please open a GitHub Issue with your device model,
Android version and the steps that led to the problem — that report is the only signal that arrives.

The user-facing privacy note, with the same facts in full prose, is [`docs/PRIVACY.md`](docs/PRIVACY.md).
The engineering document behind both — permissions, what is pinned by tests — is
[`docs/DATA_SAFETY.md`](docs/DATA_SAFETY.md).

## Signature and migrations

Android identifies an installed app by its signing key, and it refuses to update an app whose new
version is signed with a different one. The GitHub APK is signed with this project's release key.

If a future Play Store build is signed with a different key (for example under Play App Signing), it
**cannot be installed over the GitHub APK** — the install fails with "App not installed". The
migration path is the app's own backup:

1. In the GitHub build: **Settings → Backup / restore → Export backup** (a JSON file).
2. Uninstall the GitHub build.
3. Install the Play build, then **Settings → Backup / restore → Restore backup** and pick that file.

Your book files are never part of the backup and are never touched: they stay in your folder, and the
new build picks them up on the next scan.

## Screenshots

| Library | Bookshelves | EPUB reader | PDF contents |
| --- | --- | --- | --- |
| ![Library grid with reading status](docs/screenshots/01-library.png) | ![A cozy bookshelf with spines and covers on wooden boards](docs/screenshots/04-bookshelves.png) | ![EPUB reader with the chapter position pill](docs/screenshots/02-epub-reader.png) | ![PDF contents sheet with page thumbnails](docs/screenshots/03-pdf-reader.png) |

## License

The app's own code is released under the [MIT License](LICENSE).

It bundles third-party libraries that keep their own licenses — the Readium Kotlin Toolkit under
BSD-3-Clause, and AndroidX, media3 and the Kotlin/kotlinx artifacts under Apache-2.0. The full
notices, including the license texts themselves, are in
[`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md), and the attribution is also readable inside the
app (**Settings → About → Open-source licenses**).

## Development

Requirements:

- **Android Studio** (latest stable; this project is built with AGP 9.5.3 / Gradle 9.6.0 and
  `compileSdk` 37).
- **A JDK 17 or newer.** Android Studio's bundled JDK is enough — no separate JDK install is needed.
  (This project is built with the bundled JBR 25.)
- Android SDK with API 37 installed. `Ereader/local.properties` points at it and is gitignored.

Common commands, from the `Ereader/` directory (the Gradle wrapper is checked in):

```bash
cd Ereader

./gradlew :app:testDebugUnitTest   # JVM unit + contract tests (no device needed)
./gradlew :app:assembleDebug       # debug APK
./gradlew :app:assembleRelease     # signed release APK (needs the release keystore, below)
```

Module layout: `Ereader/app` is the single Android module (`dev.carlos.ereader`), with Room for
reading data, DataStore for preferences, Jetpack Compose for the UI, and Readium for EPUB rendering.

**Release signing.** `Ereader/keystore.properties` and the release keystore are deliberately
gitignored, so a fresh clone builds and tests fine but cannot produce a release APK: `assembleRelease`
fails with a message naming `keystore.properties` instead of silently packaging an unsigned APK.
Without the key you can still build and test everything; to cut your own release, generate your own
keystore and a `keystore.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

### Project documentation

The project is developed with numbered specs and per-milestone feature documents rather than ad-hoc
notes:

- [`odd/ROADMAP.md`](odd/ROADMAP.md) — milestones, decisions, pending work.
- [`odd/tasks/`](odd/tasks) — one feature document per milestone, with the specs each task
  implements and a log of what was verified; `odd/tasks/m7a-github-release.md` covers the public
  release work.
- [`docs/PRD.md`](docs/PRD.md) — product requirements.
- [`docs/DATA_SAFETY.md`](docs/DATA_SAFETY.md) — the privacy facts, and how they are pinned by tests.
- [`docs/PRIVACY.md`](docs/PRIVACY.md) — the user-facing privacy note.
- [`CHANGELOG.md`](CHANGELOG.md) — what each release ships.
