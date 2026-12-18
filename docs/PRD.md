# E-Reader Android — PRD (Draft v0.1)

Status: **v1.0 — closed for development** (2026-12-05). Decisions D1-D4 applied; remaining items are active default proposals unless the product owner objects.
Priorities: **Must** = v1 release blocker · **Should** = v1 if time allows · **Could** = v2+ · **Out** = explicitly not v1.

## 1. Product summary

A production-grade Android e-reader for EPUB and PDF files. The library is built
from a user-selected folder on the device, showing covers for every book in it.
Signature feature: an anti-spoiler reading overlay. Offline-first, no account for v1.
Target: Google Play Store.

## 2. Users & context (assumptions to confirm)

- Heavy readers with an existing personal collection of EPUB/PDF files already on
  the device (or kept in sync by Drive/Dropbox/own tooling).
- Long single-handed reading sessions; phone-first. Tablets must not break, but are
  not the design focus.
- The user expects the app to stay out of the way: fast open, resume where I left off.

## 3. Requirements

### 3.1 Library

| ID | Requirement | Priority |
|----|-------------|----------|
| R1 | Library source = one user-granted folder (Storage Access Framework); lists EPUB/PDF files in it (recursively) | Must |
| R2 | Covers visible for all books; grid and list layouts | Must |
| R3 | Metadata extraction: title, author, language, format badge, file size | Must |
| R4 | Per-book reading progress; "Continue reading" entry point | Must |
| R5 | Rescan folder (manual action + on app open); new files appear automatically | Must |
| R6 | Broken/unsupported files are skipped with a visible, non-blocking warning | Must |
| R7 | Sort: recent, title, author, progress. Filter: format, status | Should |
| R8 | Search by title/author in library | Should |
| R9 | Reading status: to-read / reading / finished | Should |
| R10 | Collections / shelves / tags | Could |

### 3.2 Reader core

| ID | Requirement | Priority |
|----|-------------|----------|
| R11 | EPUB (reflowable) rendering: paginated mode and scroll mode | Must |
| R12 | PDF rendering: zoom, pan, page navigation | Must |
| R13 | Reading position persisted per book (reopen = resume exactly) | Must |
| R14 | Reading settings: font family/size, line spacing, margins, theme (day / sepia / night), brightness | Must |
| R15 | Table of contents navigation + progress slider | Must |
| R16 | Bookmarks | Must |
| R17 | Full-screen immersive mode; option "keep screen on" | Must |
| R18 | Text search inside the book (EPUB only; PDF has no text layer in v1 — D3) | Should |
| R19 | Highlights + notes, exportable (EPUB only) | Should |
| R20 | Text selection + copy / dictionary lookup (EPUB only) | Could |

### 3.3 Anti-spoiler filter (signature feature)

| ID | Requirement | Priority |
|----|-------------|----------|
| R21 | Opaque/gradient overlay anchored to the bottom of the screen, covering the last lines while reading | Must |
| R22 | Gesture: drag from the bottom edge to raise/lower the filter smoothly | Must |
| R23 | Works over both EPUB and PDF readers; height persisted per book | Must |
| R24 | Configurable opacity, gradient softness, and quick presets | Should |

### 3.4 Data & system

| ID | Requirement | Priority |
|----|-------------|----------|
| R25 | Local database (Room) for metadata, progress, bookmarks, highlights | Must |
| R26 | Performance: 1,000+ books open smoothly; covers cached on disk | Must |
| R27 | Privacy: no account, no tracking in v1; Play Data Safety form matches reality | Must |
| R28 | Accessibility: TalkBack labels, large fonts, contrast in both themes | Should |
| R29 | Backup/restore of reading data and shelves (export/import JSON) | Should |
| R30 | Home-screen shortcut / resume last book | Could |

### 3.5 Release & engineering

| ID | Requirement | Priority |
|----|-------------|----------|
| R31 | CI: unit tests + lint + debug build on every PR | Must |
| R32 | Signed release build (R8 optimized, Play App Signing) | Must |
| R33 | Play Store listing: description, screenshots, privacy policy | Must |
| R34 | Crash reporting in release builds only (e.g. Sentry/Crashlytics) | Should |

## 4. Out of scope for v1

- Accounts, backend, and multi-device sync — **confirmed out (D1)**
- Any monetization: no ads, no purchases, no subscriptions — **confirmed out (D2)**
- PDF text layer: search, selection, reflow inside PDFs — **confirmed out (D3)**
- Cloud folders, downloads, OPDS catalogs — **confirmed out (D4)**
- DRM / Readium LCP protected books (default: DRM files open as unsupported with a clear warning)
- Collections/shelves/tags (R10) — user-made **shelves** (name + preset palette) were delivered after
  v1 as M9 (`odd/tasks/m9-bookshelves.md`); tags and saved collections remain out
- Text-to-speech / audiobooks
- Fixed-layout comics/manga reader (basic open is acceptable, optimized UX is not v1)
- Widgets, Wear OS, tablet-first layouts

## 5. Decisions (2026-12-05)

| ID | Question | Decision | Consequence |
|----|----------|----------|-------------|
| D1 | Sync/accounts | **Local-only** | No backend, no auth. All data in Room on device. Simplifies everything. |
| D2 | Monetization | **Free** | No billing SDK, no ads SDK. Play listing: free app, Data Safety trivially accurate. |
| D3 | PDF text layer | **Render + zoom only** | PDF engine = `android.graphics.pdf.PdfRenderer` (framework, zero third-party deps) or render-only PDFium. No text extraction, no search in PDF (R18/R19/R20 are EPUB-only). |
| D4 | Book source | **Local folder only** | Library = SAF-granted folder. No downloads, no cloud, no OPDS. |

### Open items (default proposals active unless objected)

- **OQ5 — DRM:** default = DRM-protected files are detected and shown as unsupported with a clear message. LCP support is a future decision.
- **OQ6 — minSdk:** default = Android 8.0 (API 26).
- **OQ7 — Annotations:** default = Should (v1 if time allows, EPUB only).
- **OQ8 — Anti-spoiler shape:** default = screen-height-based mask for v1 (robust across EPUB/PDF); line-count-based mask is a v2 improvement.

## 6. Definition of done (v1)

1. User grants a folder and sees covers of every EPUB/PDF in it within seconds.
2. Opening any book resumes at the last position; settings apply live.
3. Anti-spoiler filter works in both readers with the edge gesture.
4. Test suite green in CI; crash-free rate tracked after release.
5. App passes Play review: signed, privacy policy published, Data Safety accurate.
