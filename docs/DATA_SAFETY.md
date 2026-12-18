# Data Safety inputs (PRD R27)

The verified facts the Play Console **Data Safety** form (M7/R27) and the **privacy policy**
(M7/R33) are built from. Produced by M6/T14 when the crash-reporting decision was taken; keep it
in step with the code, because every claim here is pinned by a test.

## Decision

Crash reporting (PRD R34) is delivered by **Android vitals / Play Console with no third-party
SDK**. User decision, 2026-12-10, verbatim: *"Android vitals / Play Console (cero SDK)"*.
Spec: `odd/tasks/m6-polish-debt.md`, S13.

Why this satisfies "in release builds only": Android vitals is collected by the **Play Store**, not
by the app, for Play-distributed builds. There is therefore no runtime gate to get wrong — a debug
or sideloaded build reports nothing because nothing in the app reports at all. Deobfuscation of
crash stacks uses the mapping file that the minified release build produces and that Play Console
receives with the App Bundle.

## Permissions: what the app asks for, and what it does not

| Artifact | Permissions |
| --- | --- |
| `src/main/AndroidManifest.xml` (what the project declares) | **none** |
| Merged manifest (what the OS actually reads) | `ACCESS_NETWORK_STATE`, `WAKE_LOCK` (contributed by `androidx.media3:media3-exoplayer`, a transitive dependency of the Readium navigator) and `dev.carlos.ereader.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (androidx self-declared) |

**`android.permission.INTERNET` is absent from the merged manifest**, and that is the single fact
the privacy claim rests on: without it no process of ours can open a socket, so no dependency — and
no report handler — can transmit anything.

The two merged permissions do not weaken that: `ACCESS_NETWORK_STATE` only lets code *read* the
connectivity state, and `WAKE_LOCK` only keeps the CPU awake during playback of Readium's audio
tracks. Neither grants transmission.

`CrashReportingContractTest` pins this against the **merged** artifact rather than the source
manifest, because the source is only one input. That distinction was not academic: the first draft
of the test read `src/main` and was blind to the two library permissions above. A
`tools:node="remove"` directive on `INTERNET` was also tried and **discarded** — this AGP's
manifest merger reports it as `REJECTED` and the permission still merges in, so it would have been
decoration that reads like a guarantee.

## What else the app itself does

| Property | Where it is pinned |
| --- | --- |
| Ships **no crash, analytics or telemetry SDK** (Crashlytics, Sentry, Bugsnag, Datadog, New Relic, Amplitude, Mixpanel) | `CrashReportingContractTest` |
| Initialises **no reporting client** in app code | `CrashReportingContractTest` |
| Installs **no uncaught-exception handler** of its own | `CrashReportingContractTest` |
| Release build stays **minified, non-debuggable, same application id** | `CrashReportingContractTest` |

Reading data — books' SAF references, reading progress, reading-status overrides, bookmarks,
annotations, shelves (name, preset palette key and the books on each shelf with their spine/cover
mode), reader settings, app theme — lives on the device in Room and DataStore. The only way
it leaves is a backup file the user explicitly creates through the system file picker (R29).

## What leaves the device

**Nothing transmitted by the app.** This is a structural fact rather than a promise: with no
`INTERNET` permission in the merged manifest there is no path out. That is the most valuable
sentence this document produces.

## Data Safety form — answers these facts support

- Data collected by the app: **none**.
- Data shared by the app: **none**.
- Data processed ephemerally on device: **none** beyond the user's own library.
- No account, no identifier, no location, no device id, no usage analytics.

> **Open item for M7.** Crash and ANR diagnostics that **Google Play** collects on our behalf
> (Android vitals) are subject to the user's "Usage & diagnostics" setting and to Google's own
> terms, not to an app-side transmission. How the current form and its help text treat that row is
> **not asserted here from memory** — confirm it against the live form when R27 is filled in. If
> the form does require a declaration for it, declare the Play-side collection only; nothing in
> this repository changes.

## What we deliberately do not have

No breadcrumbs, no custom keys, no per-user crash timeline, no non-fatal reporting, no crash
alerting beyond the Play Console dashboard, and no in-app path for a user to send us a report.

Choosing any of those later is a **new decision, not a dependency bump**: it pulls in a dependency,
the `INTERNET` permission, Data Safety and privacy-policy changes, and an edit to the deny-list in
`CrashReportingContractTest`. The test exists so that this happens on purpose.
