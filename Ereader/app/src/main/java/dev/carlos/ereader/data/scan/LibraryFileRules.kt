package dev.carlos.ereader.data.scan

import dev.carlos.ereader.model.BookFormat
import java.security.MessageDigest

/**
 * Classification rules for a library scan (S2, S7): what counts as a book, what gets walked,
 * and which primary key a document receives.
 *
 * Why a separate object instead of private methods inside [LibraryScanner]: everything the
 * scanner *decides* is a pure function of strings, so it can be unit tested on the JVM. Only
 * the I/O (DocumentFile, ContentResolver, PdfRenderer) needs a device, and that is what the
 * emulator smoke test in T6 covers.
 */
object LibraryFileRules {

    /** Extensions the app can open, lowercase and without the dot (PRD R1: EPUB and PDF). */
    val supportedExtensions: Set<String> = setOf("epub", "pdf")

    /**
     * "Dune.EPUB" -> [BookFormat.EPUB]; "notes.txt" or a null name -> null (not a book).
     *
     * Case-insensitive on purpose: SAF hands back exactly what the file system stored, and
     * files copied from Windows/macOS are frequently named ".PDF" or ".EPUB".
     */
    fun formatOf(displayName: String?): BookFormat? = when (extensionOf(displayName)) {
        "epub" -> BookFormat.EPUB
        "pdf" -> BookFormat.PDF
        else -> null
    }

    /** "Dune.EPUB" -> "epub"; no extension, trailing dot or blank name -> null. */
    fun extensionOf(displayName: String?): String? {
        val name = displayName?.takeIf { it.isNotBlank() } ?: return null
        val dot = name.lastIndexOf('.')
        // dot == 0 means a dot-file (".epub") with no base name; the last char cannot be a dot.
        if (dot <= 0 || dot == name.lastIndex) return null
        return name.substring(dot + 1).lowercase()
    }

    /**
     * A leading dot marks a hidden document on every Android file system.
     *
     * Hidden means "the user does not want to see this": Android's own ".thumbnails" and
     * ".trashed" folders, sync leftovers and dot-prefixed book files. Listing them would
     * surface duplicates (a trashed copy of a deleted book) and files the user hid on purpose.
     */
    fun isHidden(displayName: String?): Boolean = displayName?.startsWith('.') == true

    /** A file is a book candidate when it is visible and has a supported extension. */
    fun shouldScanFile(displayName: String?): Boolean =
        !isHidden(displayName) && formatOf(displayName) != null

    /**
     * Recurse into every subfolder except hidden ones (PRD R1: "recursively").
     *
     * A null name means the provider could not tell us what the document is called; walking
     * into it blindly could loop forever, so it is ignored.
     */
    fun shouldVisitDirectory(displayName: String?): Boolean =
        displayName != null && !isHidden(displayName)

    /**
     * Primary key of a book: SHA-1 of its SAF content URI, as lowercase hex.
     *
     * Why a hash and not the URI itself:
     *  - the id doubles as a file name ("<id>.jpg" for the cached cover), so it must be short
     *    and filesystem-safe; URIs are long and full of '%' escapes;
     *  - it is stable: while the folder grant lives, the tree URI and every child document URI
     *    stay identical, so a rescan finds the same rows instead of duplicating the library;
     *  - it is opaque: nothing in the DB depends on how the provider encodes paths.
     * SHA-1 is not used here for security, only as a compact, collision-resistant-enough name,
     * and it is available in the JDK without extra dependencies (decision L3a).
     */
    fun stableId(uriString: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(uriString.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            digest.forEach { byte ->
                val value = byte.toInt() and 0xFF
                append(HEX_DIGITS[value ushr 4])
                append(HEX_DIGITS[value and 0x0F])
            }
        }
    }

    private const val HEX_DIGITS = "0123456789abcdef"
}
