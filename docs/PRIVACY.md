# Privacy note

**Short version: Librarian keeps your reading on your device. It collects nothing, sends nothing, and
has no account.**

This note applies to the builds published on GitHub Releases (sideloaded signed APKs) and to the Play
Store build if one is published later. It describes what the app actually does, version by version.

## What the app stores

Everything below is written to the app's private storage on your device, and stays there:

- **Your books** — the list of EPUB and PDF files found in the folder you chose with the system
  folder picker, together with the metadata read from them (title, author, size, cover image) and the
  reference to that folder. The files themselves are never copied: the app reads them in place from
  the folder you granted, and cover thumbnails are cached inside the app's storage.
- **Reading progress** — where you stopped in each book, when you last opened it, and how far through
  it you are.
- **Bookmarks** and **annotations** — the places you saved, the text you highlighted, and the notes
  you wrote, together with the location they belong to.
- **Reading status** — the to-read / reading / finished marker for each book, when you set one by hand.
- **Shelves** — the shelves you created (each with its name and its preset colour palette) and which
  books are on each shelf, together with your spine-or-cover choice for a book on a shelf.
- **Preferences** — reader settings (font, size, spacing, margins, page theme, brightness), the
  anti-spoiler filter settings (including the height you left it at in each book), the app theme, the
  "keep the screen on" choice and the library's sort, filter and layout options.

There is nothing else: no profile, no usage history, no identifiers.

## What the app does not do

- **No collection.** There is no analytics, no telemetry, no crash-reporting SDK, no advertising SDK
  and no third-party library that reports anything. The app initialises no reporting client.
- **No transmission.** The app is not granted the `INTERNET` permission, which means no code inside
  it — ours or a dependency's — can open a network connection. This is a structural fact, not a
  promise: the permission is absent from the manifest that Android actually installs.
- **No accounts.** There is no sign-in, no registration, no cloud backup and no sync. No backend
  exists to talk to.
- **No identifiers.** No device id, no advertising id, no location, no contacts, no files outside the
  folder you chose.
- **No sharing with third parties.** Nothing is shared, because nothing is gathered.

The one permission pair that appears in the installed app comes from a bundled library
(`androidx.media3`, pulled in by the EPUB engine) and grants only reading the connectivity state and
keeping the CPU awake during audio playback of a book — neither can transmit anything.

## Backup files are yours

**Settings → Backup / restore → Export backup** writes a JSON file through the system file picker.
You choose the destination — a local folder, a download directory, an SD card — and the file contains
your reading progress, reading-status overrides, bookmarks, annotations and your shelves (names,
palette keys, and which book is on each shelf with its spine/cover mode). It does not contain your
books.

That file is yours to keep, copy or delete. The app never uploads it anywhere and reads it back only
when you pick it in **Restore backup** on purpose. Note that a backup file you place in a
cloud-synced folder will be uploaded by whatever app syncs that folder — that is your choice and your
provider, not this app.

## Crash reports and diagnostics

This app ships no crash-reporting SDK. For builds installed from **Google Play**, crash and ANR
diagnostics are collected by Google through Android vitals, under Google's own terms and the device's
"Usage & diagnostics" setting; the developer sees anonymised aggregate reports in the Play Console.

For the **GitHub (sideloaded) build**, no crash information reaches the developer at all — Android
vitals is a Play Store feature and the app reports nothing itself. If the app crashes or misbehaves,
please open a GitHub Issue describing your device, your Android version, what you were doing and what
you expected. That is the only channel through which a sideloaded install's problems become visible,
and it is a public one, so include only what you are comfortable posting publicly.

## Children

The app has no accounts, no ads and no data collection, so there is nothing to configure for children.
What a child can read is limited only by the folder you grant access to.

## Changes to this note

If a future version ever adds a network feature, a crash-reporting service or any other data flow,
this note and the Data Safety answers will be updated in the same change, and the change will appear
in [`CHANGELOG.md`](../CHANGELOG.md). The technical document behind this one —
[`docs/DATA_SAFETY.md`](DATA_SAFETY.md) — lists the specific permissions and behaviours that are
pinned by automated tests, so a divergence between this note and the app fails the build instead of
shipping quietly.

## Contact

Questions or corrections: open an issue on this repository.
