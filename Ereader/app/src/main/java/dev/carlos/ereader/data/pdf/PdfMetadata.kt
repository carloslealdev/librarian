package dev.carlos.ereader.data.pdf

/**
 * PDF metadata fallbacks (S3).
 *
 * The framework PdfRenderer (decision D3) exposes no metadata and no text layer:
 * it only rasterizes pages. So the only honest source for a PDF title is the file name.
 */
object PdfMetadata {

    /** "clean-code.pdf" -> "clean code". Never throws; falls back to "Untitled". */
    fun titleFromFileName(fileName: String): String {
        val baseName = fileName
            .substringAfterLast('/')
            .substringBeforeLast(".")
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(WHITESPACE, " ")
            .trim()
        return baseName.ifEmpty { "Untitled" }
    }

    private val WHITESPACE = Regex("\\s+")
}
