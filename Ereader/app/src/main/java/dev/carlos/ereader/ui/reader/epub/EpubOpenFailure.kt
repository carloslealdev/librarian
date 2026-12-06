package dev.carlos.ereader.ui.reader.epub

import androidx.annotation.StringRes
import dev.carlos.ereader.R

/**
 * Why an EPUB could not be shown, one case per situation the user can actually be in
 * (M4/T2, spec S7: "DRM-protected files are detected and shown as unsupported with a clear
 * message").
 *
 * WHY an enum with a string resource instead of a `String` carried around: the message is part of
 * the contract of the failure, not of the place that renders it. Keeping it here means the opener
 * decides *what happened* (a decision it can make, it has the Readium result) and the composable
 * decides *how it looks* — and no user-facing text ever leaks into the opener, which is exactly how
 * the T1 spike ended up with seven hardcoded literals.
 *
 * The DRM case is deliberately separate from [UNSUPPORTED]: Readium does not throw on LCP files, it
 * flags the publication as restricted, and "this book is protected" is a different answer from
 * "this file is broken" (the first one the user can act on only by getting another copy).
 */
internal enum class EpubOpenFailure(@StringRes val messageId: Int) {
    /** The Book row has no file URI: the library found the book but not its file. */
    MISSING_URI(R.string.epub_reader_error_missing_file),

    /** SAF could not hand us the bytes: moved file, revoked folder grant, unreadable container. */
    UNREADABLE(R.string.epub_reader_error_unreadable),

    /** Readium refused to parse it as an EPUB (not a ZIP, no OPF, encrypted container, ...). */
    UNSUPPORTED(R.string.epub_reader_error_unsupported),

    /** Parsed fine, but the publication is DRM-restricted (S7): we stop before rendering it. */
    DRM_RESTRICTED(R.string.epub_reader_error_drm),

    /** A valid EPUB the reflowable navigator cannot lay out (fixed layout, empty spine). */
    RENDITION_UNAVAILABLE(R.string.epub_reader_error_rendition),

    /** The screen went away while the book was opening; reported, never shown for a visible screen. */
    CANCELLED(R.string.epub_reader_error_cancelled),
}
