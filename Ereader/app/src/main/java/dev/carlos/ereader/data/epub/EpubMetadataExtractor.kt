package dev.carlos.ereader.data.epub

import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.io.StringReader
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** Thrown when a file with an .epub extension is not a parseable EPUB (PRD R6: skip + warn). */
class InvalidEpubException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Metadata parsed from an EPUB package document.
 *
 * NOTE: `coverImageBytes` is a ByteArray — data-class equality uses reference equality
 * for arrays. Tests compare it with assertArrayEquals, never with assertEquals.
 */
data class EpubMetadata(
    val title: String?,
    val author: String?,
    val language: String?,
    val coverImageBytes: ByteArray? = null,
)

/**
 * Extracts EPUB metadata by reading the ZIP container and the OPF package document.
 *
 * Zero dependencies by design: an EPUB is just a ZIP with a well-known layout, and the
 * standard JDK/Android ZIP + XML APIs are enough for metadata. The full Readium engine
 * arrives in M4 for rendering.
 *
 * Layout recap (this is the whole "EPUB format" for metadata purposes):
 *   mimetype                     -> identifies the format
 *   META-INF/container.xml       -> points to the OPF package document
 *   <opf>                        -> XML with <metadata> (title/author/language) and
 *                                   <manifest> (files, including the cover image)
 */
object EpubMetadataExtractor {

    private const val CONTAINER_PATH = "META-INF/container.xml"
    private const val CONTAINER_NS = "urn:oasis:names:tc:opendocument:xmlns:container"
    private const val OPF_NS = "http://www.idpf.org/2007/opf"
    private const val DC_NS = "http://purl.org/dc/elements/1.1/"

    fun extract(epubFile: File): EpubMetadata {
        val zip = try {
            ZipFile(epubFile)
        } catch (e: Exception) {
            throw InvalidEpubException("Not a readable ZIP: ${epubFile.name}", e)
        }

        zip.use { archive ->
            val opfPath = readOpfPath(archive)
            val opfXml = readEntryText(archive, opfPath)
                ?: throw InvalidEpubException("Missing OPF package document: $opfPath")
            val opf = parseXml(opfXml, "OPF package document at $opfPath")

            val coverEntry = findCoverEntry(opf, opfPath)
            return EpubMetadata(
                title = firstTagText(opf, "title"),
                author = firstTagText(opf, "creator"),
                language = firstTagText(opf, "language"),
                coverImageBytes = coverEntry?.let { readEntryBytes(archive, it) },
            )
        }
    }

    /** container.xml tells us where the OPF package document lives. */
    private fun readOpfPath(zip: ZipFile): String {
        val containerXml = readEntryText(zip, CONTAINER_PATH)
            ?: throw InvalidEpubException("Missing $CONTAINER_PATH")
        val container = parseXml(containerXml, CONTAINER_PATH)
        val rootFile = container.getElementsByTagNameNS(CONTAINER_NS, "rootfile").item(0)
            ?: throw InvalidEpubException("No <rootfile> in $CONTAINER_PATH")
        val fullPath = (rootFile as Element).getAttribute("full-path")
        if (fullPath.isBlank()) {
            throw InvalidEpubException("Empty full-path in $CONTAINER_PATH")
        }
        return fullPath.trimStart('/')
    }

    /** Dublin Core metadata: <dc:title>, <dc:creator>, <dc:language>. */
    private fun firstTagText(opf: Document, localName: String): String? {
        val byNs = opf.getElementsByTagNameNS(DC_NS, localName).item(0)
        val byPrefix = opf.getElementsByTagName("dc:$localName").item(0)
        return (byNs ?: byPrefix)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Cover lookup supports both conventions:
     *  - EPUB2: <meta name="cover" content="<manifest-item-id>"/>
     *  - EPUB3: <item ... properties="cover-image"/>
     */
    private fun findCoverEntry(opf: Document, opfPath: String): String? {
        val coverId = opf.getElementsByTagName("meta").let { metas ->
            (0 until metas.length)
                .map { metas.item(it) as Element }
                .firstOrNull { it.getAttribute("name") == "cover" }
                ?.getAttribute("content")
                ?.takeIf { it.isNotEmpty() }
        }

        val items = opf.getElementsByTagName("item").let { nodes ->
            (0 until nodes.length).map { nodes.item(it) as Element }
        }

        val href = if (coverId != null) {
            items.firstOrNull { it.getAttribute("id") == coverId }?.getAttribute("href")
        } else {
            items.firstOrNull { it.getAttribute("properties").split(" ").contains("cover-image") }
                ?.getAttribute("href")
        }?.takeIf { it.isNotEmpty() } ?: return null

        return resolveHref(opfPath, href)
    }

    /** Hrefs in the manifest are relative to the OPF file's folder. */
    private fun resolveHref(opfPath: String, href: String): String {
        val clean = href.trimStart('/')
        val opfDir = opfPath.substringBeforeLast('/', missingDelimiterValue = "")
        return if (opfDir.isEmpty()) clean else "$opfDir/$clean"
    }

    private fun parseXml(xml: String, what: String): Document = try {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        factory.newDocumentBuilder().parse(org.xml.sax.InputSource(StringReader(xml)))
    } catch (e: Exception) {
        throw InvalidEpubException("Malformed XML in $what", e)
    }

    private fun readEntryText(zip: ZipFile, entryName: String): String? =
        readEntryBytes(zip, entryName)?.let { String(it, Charsets.UTF_8) }

    private fun readEntryBytes(zip: ZipFile, entryName: String): ByteArray? {
        val entry = zip.getEntry(entryName) ?: return null
        return zip.getInputStream(entry).use { it.readBytes() }
    }
}
