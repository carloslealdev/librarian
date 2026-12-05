package dev.carlos.ereader.data.epub

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * JVM tests for EPUB metadata extraction (S3: title, author, language + cover).
 *
 * The fixtures are real miniature EPUBs built on the fly: a ZIP with the mandatory
 * `mimetype` + `META-INF/container.xml`, and an OPF package document with metadata.
 */
class EpubMetadataExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val coverBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())

    private fun containerXml(opfPath: String): String = """
        <?xml version="1.0"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="$opfPath" media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
    """.trimIndent()

    private fun opfWith(
        coverManifestItem: String,
        extraMetadata: String = "",
    ): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
          <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
            <dc:identifier id="uid">test-id</dc:identifier>
            <dc:title>Test Driven Development</dc:title>
            <dc:creator>Kent Beck</dc:creator>
            <dc:language>en</dc:language>
            $extraMetadata
          </metadata>
          <manifest>
            <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
            $coverManifestItem
          </manifest>
          <spine>
            <itemref idref="ch1"/>
          </spine>
        </package>
    """.trimIndent()

    private fun writeEpub(
        file: File,
        opfPath: String = "OEBPS/content.opf",
        opfContent: String,
        coverEntry: String = "OEBPS/cover.jpg",
    ) {
        val opfDir = opfPath.substringBeforeLast('/', missingDelimiterValue = "")
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("mimetype"))
            zip.write("application/epub+zip".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("META-INF/container.xml"))
            zip.write(containerXml(opfPath).toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(opfPath))
            zip.write(opfContent.toByteArray())
            zip.closeEntry()
            val coverPath = if (opfDir.isEmpty()) coverEntry else "$opfDir/cover.jpg"
            zip.putNextEntry(ZipEntry(coverPath))
            zip.write(coverBytes)
            zip.closeEntry()
        }
    }

    @Test
    fun `extracts title author and language from the OPF metadata`() {
        val file = tempFolder.newFile("book.epub")
        writeEpub(
            file = file,
            opfContent = opfWith(
                coverManifestItem = """<item id="cover" href="cover.jpg" media-type="image/jpeg"/>""",
                extraMetadata = """<meta name="cover" content="cover"/>""",
            ),
        )

        val metadata = EpubMetadataExtractor.extract(file)

        assertEquals("Test Driven Development", metadata.title)
        assertEquals("Kent Beck", metadata.author)
        assertEquals("en", metadata.language)
    }

    @Test
    fun `extracts cover bytes using the EPUB2 cover meta`() {
        val file = tempFolder.newFile("book.epub")
        writeEpub(
            file = file,
            opfContent = opfWith(
                coverManifestItem = """<item id="cover" href="cover.jpg" media-type="image/jpeg"/>""",
                extraMetadata = """<meta name="cover" content="cover"/>""",
            ),
        )

        val metadata = EpubMetadataExtractor.extract(file)

        assertArrayEquals(coverBytes, metadata.coverImageBytes)
    }

    @Test
    fun `extracts cover bytes using the EPUB3 cover-image property`() {
        val file = tempFolder.newFile("book.epub")
        writeEpub(
            file = file,
            opfContent = opfWith(
                coverManifestItem = """<item id="cover" href="cover.jpg" media-type="image/jpeg" properties="cover-image"/>""",
            ),
        )

        val metadata = EpubMetadataExtractor.extract(file)

        assertArrayEquals(coverBytes, metadata.coverImageBytes)
    }

    @Test
    fun `book without cover has null cover bytes`() {
        val file = tempFolder.newFile("book.epub")
        writeEpub(
            file = file,
            opfContent = opfWith(
                coverManifestItem = """<item id="other" href="notes.txt" media-type="text/plain"/>""",
            ),
        )

        val metadata = EpubMetadataExtractor.extract(file)

        assertNull(metadata.coverImageBytes)
    }

    @Test
    fun `garbage file throws InvalidEpubException`() {
        val file = tempFolder.newFile("broken.epub")
        file.writeText("this is not a zip file at all")

        assertThrows(InvalidEpubException::class.java) {
            EpubMetadataExtractor.extract(file)
        }
    }

    @Test
    fun `zip without container xml throws InvalidEpubException`() {
        val file = tempFolder.newFile("no-container.epub")
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("random.txt"))
            zip.write("hello".toByteArray())
            zip.closeEntry()
        }

        assertThrows(InvalidEpubException::class.java) {
            EpubMetadataExtractor.extract(file)
        }
    }
}
