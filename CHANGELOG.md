# Changelog

All notable changes to this project are documented in this file. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [v0.3.0] — 2026-12-18

### Added

- **Bookshelves**: a new section in a bottom bar next to the Library where you create your own
  shelves — a name plus one of **15 preset palettes** — and switch between them. The shelf header
  shows five palette swatches and a `+` that opens the full list. Each shelf is drawn as a bookcase:
  books stand on boards, some as spines and some as front covers, and you choose per book which one
  it shows. Adding books to a shelf has a search field by title or author. Removing a book from a
  shelf — or deleting a shelf — never touches the book, its progress or its notes, and a book can
  live on as many shelves as you like. Tapping a book on a shelf opens the reader exactly as the
  Library does.
- **Backup format v2**: the JSON backup now carries your shelves (names, palettes and the books on
  each, with their spine/cover choice). A v1 backup file still restores exactly as before.

### Changed

- The database grew two additive tables (Room 7 → 8); existing books, progress, bookmarks and notes
  survive the upgrade untouched.

## [v0.2.0] — 2026-12-13

### Changed

- A dark app now opens the EPUB reader at **night**. A theme you pick while reading wins until you
  close the book, and a light app keeps its stored page theme. The PDF reader is unchanged: its
  pages are bitmaps and have no page theme.

### Fixed

- Library grid cards show the **whole** cover again: the cover box takes the book's own 2:3
  proportion and the card grows taller, instead of cropping the cover's top and bottom (the list
  view was already correct).
- The anti-spoiler drag pill no longer covers the page's last lines: it now sits directly on top of
  whatever bottom chrome is on screen — the progress slider card or the page-counter pill — instead
  of a fixed distance from the bottom edge.

## [v0.1.1] — 2026-12-12

### Changed

- The app is now named **Librarian** (launcher label and user-facing docs; the package id stays
  `dev.carlos.ereader`, so it updates in place over v0.1.0).
- New launcher icon: the "Book monogram" adaptive icon (navy field, warm-paper pages, amber bookmark
  ribbon) replaces the template's default icon.

## [v0.1.0] — 2026-12-12

The first public release: a signed, optimized APK published on GitHub Releases for sideloading. The
Play Store release is planned later. Everything listed here was built and verified before this
version; nothing is announced ahead of being implemented.

### Added

**Library**

- Library built from a folder you grant access to (Storage Access Framework), scanned recursively for
  EPUB and PDF files, with covers, title, author, format badge and file size.
- Grid and list layouts, with a "Continue reading" entry point.
- Sort (recent, title, author, progress) and filter (format, reading status), plus title/author
  search.
- Reading status — to-read / reading / finished — derived from progress and overridable per book.
- Manual folder rescan; broken or unsupported files are skipped with a visible, non-blocking warning.
- "Delete book", which removes the file from your folder along with its reading data.

**EPUB reader** (Readium Kotlin Toolkit 3.4.0)

- Paginated and scroll modes, with position persisted per book.
- Table of contents, progress slider and a chapter pill showing the position inside the current
  chapter (`Chapter 12 (15/32)`).
- Reading settings: font family (including OpenDyslexic), font size, line spacing, margins, page
  theme (day / sepia / night) and brightness.
- Search inside the book.
- Bookmarks.
- Highlights and notes: select text to Copy, Highlight or Note, then browse, edit, delete, jump to
  and share them from the annotations sheet.
- Immersive chrome that hides on tap, and a "keep the screen on" option.

**PDF reader**

- Pagination with zoom and pan, resuming at your last page.
- Page slider, and a contents sheet with page thumbnails plus "go to page".
- Page bookmarks.

**Anti-spoiler filter**

- Gradient overlay anchored to the bottom of the page that hides the last lines while reading, over
  both EPUB and PDF, with a per-book height you drag from the bottom edge.
- Global opacity, gradient softness and three presets.

**Data and settings**

- Backup and restore of reading data as a JSON file through the system file picker (progress,
  reading-status overrides, bookmarks, annotations); restoring replaces the current reading data and
  never touches your book files.
- App theme: light, dark or follow system, independent of the reader's page theme.
- Settings screen with theme, backup/restore and the open-source license notices.
- Accessibility: TalkBack labels on the controls, layouts that hold up to a 2.0 system font scale,
  and WCAG AA contrast in both app themes and all three page themes.

**Release**

- Signed and R8-optimized release build, smoke-tested on an emulator including EPUB selection, PDF
  contents, and a backup export → import round trip.
- Repository release hygiene: MIT license for the app's own code, third-party license notices, a
  README with sideload instructions, and this changelog.

### Known limitations

- DRM-protected books (including Readium LCP) cannot be opened, and fixed-layout EPUBs (comics,
  manga) are not supported yet.
- PDFs have no text layer: no text search, selection or highlights inside PDFs. Those features are
  EPUB-only.
- Collections, shelves and tags are not in this version, and there is no cloud folder, download or
  OPDS support.
- Crash reports do not reach the developer for sideloaded installs (Android vitals is Play-only).
  Please report problems as GitHub Issues.

[Unreleased]: ../../compare/v0.1.1...HEAD
[v0.1.1]: ../../releases/tag/v0.1.1
[v0.1.0]: ../../releases/tag/v0.1.0
