package dev.carlos.ereader.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The backup document format (M6/T11, S11 rule 2): the versioned envelope, the round trip and every
 * rejection S11 names.
 *
 * WHY these tests exist at this level: a restore wipes stored data (S11 is `Risk: item 1`), so the file
 * that authorizes the wipe has to be proven twice over — that our own export reads back to exactly the
 * same model (nothing lost, nothing reinterpreted) and that anything else is refused *before* a plan
 * exists. The refusals are the safety property: `Rejected` is the only answer that cannot lead to a
 * database write, so every foreign/damaged shape must land there and never in a half-filled model.
 *
 * Pure JVM on purpose: the codec is hand-written over Kotlin strings instead of `org.json` (a stub in
 * JVM unit tests, see `EpubLocatorJson`), which is exactly what makes the whole rule testable here.
 */
class BackupJsonTest {

    private val epubBook = BackupBookReading(
        title = "The Sea \"and\" the Wind",
        author = "Ana Pérez",
        format = "EPUB",
        progressPercent = 42,
        lastPage = 7,
        locator = """{"href":"ch1","locations":{"progression":0.5}}""",
        lastOpenedEpochDay = 20_612L,
        readingStatus = "READING",
        bookmarks = listOf(
            BackupBookmark(locator = """{"href":"ch2"}""", label = "Chapter 2", createdAtEpochDay = 20_600L),
            BackupBookmark(locator = """{"href":"ch3"}""", label = "Chapter 3", createdAtEpochDay = 20_601L),
        ),
        annotations = listOf(
            BackupAnnotation(
                locator = """{"href":"ch4"}""",
                selectedText = "the sea was calm\nand the wind rose",
                note = null,
                createdAtEpochDay = 20_602L,
            ),
            BackupAnnotation(
                locator = """{"href":"ch5"}""",
                selectedText = "quote with \"quotes\", a \\ backslash, a \t tab and a \u0001 control char",
                note = "a note",
                createdAtEpochDay = 20_603L,
            ),
        ),
    )

    private val pdfBook = BackupBookReading(
        title = "Dune",
        author = "Frank Herbert",
        format = "PDF",
        progressPercent = 0,
        lastPage = 0,
        locator = null,
        lastOpenedEpochDay = null,
        readingStatus = null,
        bookmarks = emptyList(),
        annotations = emptyList(),
    )

    private val backup = ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(epubBook, pdfBook))

    @Test
    fun `a backup survives a JSON round trip`() {
        // The whole feature rests on this: what the app writes is what the app reads, including quotes,
        // backslashes, newlines, tabs, control characters, non-ASCII authors and nulls that mean
        // "never opened" (S11 scope: progress, resume page, locator, last-opened day, status, bookmarks,
        // annotations).
        assertEquals(
            BackupDecode.Decoded(backup),
            BackupJson.decode(BackupJson.encode(backup)),
        )
    }

    @Test
    fun `an empty backup round trips`() {
        // A library with no books still exports and restores: the restore would then wipe everything and
        // load nothing, which is a legitimate (if drastic) replace-all, not a broken file.
        val empty = ReadingBackup(exportedAtEpochDay = 20_612L, books = emptyList())

        assertEquals(BackupDecode.Decoded(empty), BackupJson.decode(BackupJson.encode(empty)))
    }

    @Test
    fun `the envelope carries the documented format tag and version`() {
        val json = BackupJson.encode(backup)

        assertTrue(
            "the format tag is the envelope's identity: $json",
            json.contains("\"format\":\"ereader-backup\""),
        )
        assertTrue("the envelope is versioned (M9/T2, S7 bumped it to 2): $json", json.contains("\"version\":2"))
        assertTrue("the export day travels with the file: $json", json.contains("\"exportedAtEpochDay\":20612"))
        assertTrue("the books array is the payload: $json", json.contains("\"books\":["))
        assertTrue("the shelves array travels in v2: $json", json.contains("\"shelves\":["))
        // Compact and single-line: the file is machine-read, and a compact document leaves no room for
        // accidental whitespace rules on either side of the round trip.
        assertFalse("the encoder must not emit raw newlines: $json", json.contains("\n"))
    }

    @Test
    fun `the documented envelope decodes into the model`() {
        // Field names are a contract with every backup already written to a device's storage; this pins
        // the spelled shape instead of trusting the encoder to agree with itself.
        val json = """
            {"format":"ereader-backup","version":1,"exportedAtEpochDay":20612,"books":[
            {"title":"Dune","author":"Frank Herbert","format":"PDF","progressPercent":42,"lastPage":7,
            "locator":null,"lastOpenedEpochDay":20600,"readingStatus":"FINISHED",
            "bookmarks":[{"locator":"L1","label":"Chapter 1","createdAtEpochDay":20500}],
            "annotations":[{"locator":"L2","selectedText":"quote","note":"a note","createdAtEpochDay":20501}]}
            ]}
        """.trimIndent()

        assertEquals(
            BackupDecode.Decoded(
                ReadingBackup(
                    exportedAtEpochDay = 20_612L,
                    books = listOf(
                        BackupBookReading(
                            title = "Dune",
                            author = "Frank Herbert",
                            format = "PDF",
                            progressPercent = 42,
                            lastPage = 7,
                            locator = null,
                            lastOpenedEpochDay = 20_600L,
                            readingStatus = "FINISHED",
                            bookmarks = listOf(
                                BackupBookmark(locator = "L1", label = "Chapter 1", createdAtEpochDay = 20_500L),
                            ),
                            annotations = listOf(
                                BackupAnnotation(
                                    locator = "L2",
                                    selectedText = "quote",
                                    note = "a note",
                                    createdAtEpochDay = 20_501L,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
            BackupJson.decode(json),
        )
    }

    @Test
    fun `a document with another format tag is rejected as an unknown format`() {
        // Another app's JSON (or a renamed file) must never enter the restore path: the format tag is the
        // only thing that says "these fields mean what you think they mean".
        assertEquals(
            BackupDecode.Rejected(BackupRejection.UNKNOWN_FORMAT),
            BackupJson.decode("""{"format":"other-app-backup","version":1,"exportedAtEpochDay":1,"books":[]}"""),
        )
    }

    @Test
    fun `a backup from another version is rejected as an unknown version`() {
        // Both directions matter: a newer file may hold fields this build would silently drop, and an
        // older one may not have all the fields this build requires. Neither is a "malformed" file — the
        // message the user gets has to name the version, not the damage.
        //
        // M9/T2 (S7): versions 1 and 2 are now both readable (v1 = reading data, v2 = reading data +
        // shelves), so the "newer version" case moves to 3 and stays refused exactly as before.
        assertEquals(
            BackupDecode.Rejected(BackupRejection.UNKNOWN_VERSION),
            BackupJson.decode("""{"format":"ereader-backup","version":3,"exportedAtEpochDay":1,"books":[],"shelves":[]}"""),
        )
        assertEquals(
            BackupDecode.Rejected(BackupRejection.UNKNOWN_VERSION),
            BackupJson.decode("""{"format":"ereader-backup","version":0,"exportedAtEpochDay":1,"books":[]}"""),
        )
    }

    // ---------------------------------------------------------------------------------------------
    // M9/T2 (S7): VERSION 2 carries the user's shelves; a v1 file keeps restoring as today.
    // ---------------------------------------------------------------------------------------------

    private val shelfBackup = backup.copy(
        shelves = listOf(
            BackupShelf(
                name = "Cozy \"Classics\"",
                paletteKey = "sage",
                createdAtEpochDay = 20_590L,
                books = listOf(
                    BackupShelfBook(title = "Dune", author = "Frank Herbert", format = "PDF", displayMode = "SPINE"),
                    BackupShelfBook(
                        title = "The Sea \"and\" the Wind",
                        author = "Ana Pérez",
                        format = "EPUB",
                        displayMode = "COVER",
                    ),
                ),
            ),
            // A shelf the user created but has not put a book on yet is user data too.
            BackupShelf(name = "To read", paletteKey = "rose", createdAtEpochDay = 20_600L, books = emptyList()),
        ),
    )

    @Test
    fun `a v2 backup round trips its shelves, palette keys, links and display modes`() {
        // S7's whole point: the shelves travel. What the app writes is what the app reads back — name,
        // palette key, creation day, membership (by the same (title, author, format) identity the reading
        // data uses) and the per-link display mode.
        assertEquals(
            BackupDecode.Decoded(shelfBackup),
            BackupJson.decode(BackupJson.encode(shelfBackup)),
        )
    }

    @Test
    fun `the v2 shelf shape is the documented one`() {
        val json = BackupJson.encode(shelfBackup)

        assertTrue(
            "the shelf entry's spelled shape: $json",
            json.contains(
                "{\"name\":\"Cozy \\\"Classics\\\"\",\"paletteKey\":\"sage\",\"createdAtEpochDay\":20590," +
                    "\"books\":[{\"title\":\"Dune\",\"author\":\"Frank Herbert\",\"format\":\"PDF\"," +
                    "\"displayMode\":\"SPINE\"},",
            ),
        )
        assertFalse("the encoder must not emit raw newlines: $json", json.contains("\n"))
    }

    @Test
    fun `a hand-written v2 document decodes into shelves`() {
        // Field names are a contract with every backup written to a device's storage; this pins the shape
        // instead of trusting the encoder to agree with itself.
        val json = """{"format":"ereader-backup","version":2,"exportedAtEpochDay":20612,"books":[],
            "shelves":[{"name":"Classics","paletteKey":"walnut","createdAtEpochDay":20590,
            "books":[{"title":"Dune","author":"Frank Herbert","format":"EPUB","displayMode":"COVER"}]}]}"""

        assertEquals(
            BackupDecode.Decoded(
                ReadingBackup(
                    exportedAtEpochDay = 20_612L,
                    books = emptyList(),
                    shelves = listOf(
                        BackupShelf(
                            name = "Classics",
                            paletteKey = "walnut",
                            createdAtEpochDay = 20_590L,
                            books = listOf(
                                BackupShelfBook(
                                    title = "Dune",
                                    author = "Frank Herbert",
                                    format = "EPUB",
                                    displayMode = "COVER",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
            BackupJson.decode(json),
        )
    }

    @Test
    fun `a v1 file still decodes and yields no shelves`() {
        // S7: a VERSION = 1 file keeps restoring exactly as today (books, bookmarks, annotations, progress,
        // reading-status overrides) and simply yields no shelves. Its shape has no `shelves` key at all.
        val v1 = """{"format":"ereader-backup","version":1,"exportedAtEpochDay":20612,"books":[
            {"title":"Dune","author":"Frank Herbert","format":"PDF","progressPercent":42,"lastPage":7,
            "locator":null,"lastOpenedEpochDay":20600,"readingStatus":"FINISHED",
            "bookmarks":[{"locator":"L1","label":"Chapter 1","createdAtEpochDay":20500}],
            "annotations":[]}
            ]}"""

        val decoded = BackupJson.decode(v1)

        assertTrue("a v1 file must still be readable: $decoded", decoded is BackupDecode.Decoded)
        val backup = (decoded as BackupDecode.Decoded).backup
        assertEquals(emptyList<BackupShelf>(), backup.shelves)
        assertEquals(listOf("Dune"), backup.books.map { it.title })
        assertEquals(42, backup.books.single().progressPercent)
        assertEquals("FINISHED", backup.books.single().readingStatus)
        assertEquals(listOf("L1"), backup.books.single().bookmarks.map { it.locator })
    }

    @Test
    fun `a v2 file without its shelves array is rejected as malformed`() {
        // v2 is the version that carries shelves, so a v2 document without them was not written by this
        // app (or was edited). Accepting it would restore "all shelves" as "no shelves" — a wipe disguised
        // as a success.
        assertEquals(
            BackupDecode.Rejected(BackupRejection.MALFORMED),
            BackupJson.decode("""{"format":"ereader-backup","version":2,"exportedAtEpochDay":1,"books":[]}"""),
        )
        assertEquals(
            BackupDecode.Rejected(BackupRejection.MALFORMED),
            BackupJson.decode(
                """{"format":"ereader-backup","version":2,"exportedAtEpochDay":1,"books":[],"shelves":{}}""",
            ),
        )
    }

    @Test
    fun `a v2 shelf entry that is damaged is rejected as malformed`() {
        // Same fail-closed rule as the book entries: a field present with the wrong type, a missing field
        // or a blank name (which `ShelfNameRules` refuses to write) is damage, not something to guess at.
        val brokenShelves = listOf(
            """{"paletteKey":"sage","createdAtEpochDay":20590,"books":[]}""",
            """{"name":"Classics","createdAtEpochDay":20590,"books":[]}""",
            """{"name":"Classics","paletteKey":"sage","books":[]}""",
            """{"name":"Classics","paletteKey":"sage","createdAtEpochDay":20590}""",
            """{"name":7,"paletteKey":"sage","createdAtEpochDay":20590,"books":[]}""",
            """{"name":"Classics","paletteKey":7,"createdAtEpochDay":20590,"books":[]}""",
            """{"name":"Classics","paletteKey":"sage","createdAtEpochDay":"today","books":[]}""",
            """{"name":"Classics","paletteKey":"sage","createdAtEpochDay":20590,"books":["Dune"]}""",
            """{"name":"   ","paletteKey":"sage","createdAtEpochDay":20590,"books":[]}""",
            """{"name":"","paletteKey":"sage","createdAtEpochDay":20590,"books":[]}""",
            """{"name":"Classics","paletteKey":"sage","createdAtEpochDay":20590,"books":[
                {"author":"Frank Herbert","format":"EPUB","displayMode":"COVER"}]}""",
            """{"name":"Classics","paletteKey":"sage","createdAtEpochDay":20590,"books":[
                {"title":"Dune","format":"EPUB","displayMode":"COVER"}]}""",
            """{"name":"Classics","paletteKey":"sage","createdAtEpochDay":20590,"books":[
                {"title":"Dune","author":"Frank Herbert","displayMode":"COVER"}]}""",
            """{"name":"Classics","paletteKey":"sage","createdAtEpochDay":20590,"books":[
                {"title":"Dune","author":"Frank Herbert","format":"EPUB"}]}""",
            """{"name":"Classics","paletteKey":"sage","createdAtEpochDay":20590,"books":[
                {"title":"Dune","author":"Frank Herbert","format":"EPUB","displayMode":7}]}""",
        )

        brokenShelves.forEach { shelf ->
            val document =
                """{"format":"ereader-backup","version":2,"exportedAtEpochDay":1,"books":[],"shelves":[$shelf]}"""
            assertEquals(
                "must be rejected as malformed: <$document>",
                BackupDecode.Rejected(BackupRejection.MALFORMED),
                BackupJson.decode(document),
            )
        }
    }

    @Test
    fun `a v2 shelf with an unknown palette key or display mode still decodes`() {
        // S7/T2: the palette key and the display mode are normalised on the way into the database
        // (`ShelfPaletteRules`, `ShelfDisplayModeRules`), not refused here — a file written by a newer build
        // with one more palette must restore its shelves with the default palette, not fail to open.
        val json = """{"format":"ereader-backup","version":2,"exportedAtEpochDay":1,"books":[],"shelves":[
            {"name":"Future","paletteKey":"neon","createdAtEpochDay":20590,"books":[
            {"title":"Dune","author":"Frank Herbert","format":"EPUB","displayMode":"SIDEWAYS"}]}]}"""

        assertEquals(
            BackupDecode.Decoded(
                ReadingBackup(
                    exportedAtEpochDay = 1L,
                    books = emptyList(),
                    shelves = listOf(
                        BackupShelf(
                            name = "Future",
                            paletteKey = "neon",
                            createdAtEpochDay = 20_590L,
                            books = listOf(
                                BackupShelfBook(
                                    title = "Dune",
                                    author = "Frank Herbert",
                                    format = "EPUB",
                                    displayMode = "SIDEWAYS",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
            BackupJson.decode(json),
        )
    }

    @Test
    fun `malformed JSON is rejected and never yields a backup`() {
        // Every one of these is a file a user can pick by accident (a truncated export, a text file, a
        // PDF renamed to .json, a directory listing). None may produce a plan, because the plan is what
        // authorizes the wipe.
        val malformed = listOf(
            "",
            "   ",
            "not json at all",
            "{",
            "}",
            "[]",
            "null",
            "42",
            """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":[]} trailing""",
            """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":[]""",
            """{"format":"ereader-backup","version":"1","exportedAtEpochDay":1,"books":[]}""",
            """{"format":"ereader-backup","version":1.5,"exportedAtEpochDay":1,"books":[]}""",
            """{"format":"ereader-backup","version":1,"books":[]}""",
            """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1}""",
            """{"format":1,"version":1,"exportedAtEpochDay":1,"books":[]}""",
            """{"version":1,"exportedAtEpochDay":1,"books":[]}""",
            """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":{}}""",
            """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":["book"]}""",
        )

        malformed.forEach { text ->
            assertEquals(
                "must be rejected as malformed: <$text>",
                BackupDecode.Rejected(BackupRejection.MALFORMED),
                BackupJson.decode(text),
            )
        }
    }

    @Test
    fun `a book entry with an unknown format name is rejected as malformed`() {
        assertEquals(
            BackupDecode.Rejected(BackupRejection.MALFORMED),
            BackupJson.decode(backupWithBook(pdfBook.copy(format = "MOBI"))),
        )
    }

    @Test
    fun `a book entry with a missing or out-of-range reading value is rejected as malformed`() {
        // A hostile or hand-edited file must not be able to write a 300% progress or a negative page into
        // the library: the columns are documented 0..100 and 0.., and the writer is a whole-table reset.
        val broken = listOf(
            pdfBook.copy(progressPercent = 101),
            pdfBook.copy(progressPercent = -1),
            pdfBook.copy(lastPage = -1),
        )

        broken.forEach { book ->
            assertEquals(
                "must be rejected as malformed: $book",
                BackupDecode.Rejected(BackupRejection.MALFORMED),
                BackupJson.decode(backupWithBook(book)),
            )
        }
    }

    @Test
    fun `a book entry with an unknown reading status is rejected as malformed`() {
        assertEquals(
            BackupDecode.Rejected(BackupRejection.MALFORMED),
            BackupJson.decode(backupWithBook(pdfBook.copy(readingStatus = "SHELVED"))),
        )
    }

    @Test
    fun `a book entry without its lists is rejected as malformed`() {
        // The encoder always writes both arrays, so a file without them was not written by this app (or
        // was edited). Refusing beats silently restoring a book with no bookmarks it may have had.
        assertEquals(
            BackupDecode.Rejected(BackupRejection.MALFORMED),
            BackupJson.decode(
                """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":[
                {"title":"Dune","author":"Frank Herbert","format":"PDF","progressPercent":0,"lastPage":0,
                "locator":null,"lastOpenedEpochDay":null,"readingStatus":null,
                "annotations":[]}]}""",
            ),
        )
    }

    @Test
    fun `a bookmark or annotation with a missing field is rejected as malformed`() {
        val brokenRows = listOf(
            """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":[
            {"title":"Dune","author":"Frank Herbert","format":"PDF","progressPercent":0,"lastPage":0,
            "locator":null,"lastOpenedEpochDay":null,"readingStatus":null,
            "bookmarks":[{"label":"Chapter 1","createdAtEpochDay":1}],"annotations":[]}]}""",
            """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":[
            {"title":"Dune","author":"Frank Herbert","format":"PDF","progressPercent":0,"lastPage":0,
            "locator":null,"lastOpenedEpochDay":null,"readingStatus":null,"bookmarks":[],
            "annotations":[{"locator":"L1","note":null,"createdAtEpochDay":1}]}]}""",
            """{"format":"ereader-backup","version":1,"exportedAtEpochDay":1,"books":[
            {"title":"Dune","author":"Frank Herbert","format":"PDF","progressPercent":0,"lastPage":0,
            "locator":null,"lastOpenedEpochDay":null,"readingStatus":null,"bookmarks":[],
            "annotations":[{"locator":"L1","selectedText":"quote","note":7,"createdAtEpochDay":1}]}]}""",
        )

        brokenRows.forEach { text ->
            assertEquals(
                "must be rejected as malformed: <$text>",
                BackupDecode.Rejected(BackupRejection.MALFORMED),
                BackupJson.decode(text),
            )
        }
    }

    private fun backupWithBook(book: BackupBookReading): String =
        BackupJson.encode(ReadingBackup(exportedAtEpochDay = 20_612L, books = listOf(book)))
}
