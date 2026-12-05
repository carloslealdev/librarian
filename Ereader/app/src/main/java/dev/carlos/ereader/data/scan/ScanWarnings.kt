package dev.carlos.ereader.data.scan

import dev.carlos.ereader.model.BookFormat

/**
 * The texts shown when the scan skips something (S7 / PRD R6: "Broken/unsupported files are
 * skipped with a visible, non-blocking warning").
 *
 * Why one string per skipped item instead of one summary: the library screen renders them as
 * banners, and the user needs to know *which* file to fix. Keeping the wording here (not in the
 * UI) means the exact text is unit tested and stays identical across screens.
 *
 * Wording follows the M1 mock library so the UI looks the same before and after real data lands.
 */
object ScanWarnings {

    /** A file with a supported extension that could not be parsed, e.g. a truncated EPUB. */
    fun brokenFile(displayName: String, format: BookFormat): String =
        """Skipped "$displayName" (unreadable ${format.name} structure)"""

    /**
     * A folder the provider refused to list — typically a revoked SAF grant or a folder that
     * disappeared (deleted, ejected SD card). The scan continues with the remaining folders.
     */
    fun unreadableFolder(folderName: String): String =
        """Skipped folder "$folderName" (it could not be read)"""
}
