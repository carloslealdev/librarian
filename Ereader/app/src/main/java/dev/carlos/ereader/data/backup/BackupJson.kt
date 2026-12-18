package dev.carlos.ereader.data.backup

import dev.carlos.ereader.data.ReadingStatus
import dev.carlos.ereader.model.BookFormat
import dev.carlos.ereader.model.ShelfNameRules

/**
 * Why a backup can be refused (S11 rule 2). Three reasons, three messages: "this is not a backup", "this
 * backup is from another version of the app" and "this file is damaged" ask the user for different things,
 * so they must never collapse into one "invalid file".
 */
enum class BackupRejection {
    /** The `format` tag is missing or is not `ereader-backup`: another app's JSON, or a renamed file. */
    UNKNOWN_FORMAT,

    /** The `format` tag is ours but the `version` is not the one this build writes/reads. */
    UNKNOWN_VERSION,

    /** Not JSON, or JSON that is not this document: missing fields, wrong types, out-of-range values. */
    MALFORMED,
}

/** The result of reading a backup file: either the document, or why there is none. */
sealed interface BackupDecode {
    data class Decoded(val backup: ReadingBackup) : BackupDecode

    data class Rejected(val reason: BackupRejection) : BackupDecode
}

/**
 * The backup file format (S11 rule 2; shelves added in M9/T2, S7):
 *
 * ```
 * {"format":"ereader-backup","version":2,"exportedAtEpochDay":N,"books":[...],
 *  "shelves":[{"name":"...","paletteKey":"sage","createdAtEpochDay":N,
 *              "books":[{"title":"...","author":"...","format":"EPUB","displayMode":"SPINE"}]}]}
 * ```
 *
 * WHY two readable versions: `VERSION = 1` files (reading data only) keep restoring exactly as they did
 * before shelves existed and simply yield no shelves, so a backup a user already keeps does not become
 * unreadable in the release that adds shelves. `VERSION = 2` is what this build writes; any other version
 * is refused (`UNKNOWN_VERSION`), never guessed at.
 *
 * WHY hand-written over Kotlin strings instead of `org.json`: `org.json` is a stubbed Android class in JVM
 * unit tests (see `EpubLocatorJson`), so a codec built on it could only be proven on a device — and this is
 * the file that authorizes wiping the user's reading data. A small, strict reader/writer keeps the whole
 * contract (round trip, escaping, every rejection) testable in `BackupJsonTest`, which is exactly what S11's
 * "pure-JVM core" asks for.
 *
 * WHY strict: every field is required, every value is validated against what the database can hold (a
 * progress of 101, a format name no reader knows, a status this build does not recognise are all
 * `MALFORMED`). The alternative — importing what we understand and dropping the rest — would restore a book
 * with missing pieces and report success. Fail closed: a file this strict cannot write a value the app's own
 * writers would refuse.
 *
 * WHY compact: the file is machine-read; one line keeps the writer free of indentation rules, and the
 * round-trip test pins every byte-level concern that matters (escaping, no raw control characters).
 */
object BackupJson {

    /** The envelope's identity tag. A file that does not carry it is not ours (S11 rule 2). */
    const val FORMAT: String = "ereader-backup"

    /** The envelope's version. A future shape bumps it; an unknown one is refused, never guessed. */
    const val VERSION: Int = 2

    /**
     * The older, pre-shelves shape (M6/T11) that is still read: `books` only, no `shelves` key at all.
     *
     * WHY it is a named constant instead of a magic `1`: the compatibility promise is part of the contract
     * (S7), and `decode` has to name both dialects it speaks in one place.
     */
    const val VERSION_1: Long = 1L

    /** The document as the JSON this app writes (S11 rule 2). */
    fun encode(backup: ReadingBackup): String = buildString {
        append("{\"format\":\"").append(FORMAT).append('"')
        append(",\"version\":").append(VERSION)
        append(",\"exportedAtEpochDay\":").append(backup.exportedAtEpochDay)
        append(",\"books\":[")
        backup.books.forEachIndexed { index, book ->
            if (index > 0) append(',')
            appendBook(book)
        }
        append("],\"shelves\":[")
        backup.shelves.forEachIndexed { index, shelf ->
            if (index > 0) append(',')
            appendShelf(shelf)
        }
        append("]}")
    }

    /**
     * The document in [text], or the reason it cannot be used (S11 rule 2).
     *
     * The order of the checks is the order of the messages: identity first (is this our file at all?), then
     * version (do we speak this dialect?), then the fields. It never throws: a file the user picked by
     * accident must produce a message, not a crash.
     */
    fun decode(text: String): BackupDecode {
        val document = try {
            JsonReader(text).readDocument()
        } catch (_: Exception) {
            return BackupDecode.Rejected(BackupRejection.MALFORMED)
        }
        val fields = (document as? JsonValue.Obj)?.fields
            ?: return BackupDecode.Rejected(BackupRejection.MALFORMED)
        val format = (fields["format"] as? JsonValue.Str)?.value
            ?: return BackupDecode.Rejected(BackupRejection.MALFORMED)
        if (format != FORMAT) return BackupDecode.Rejected(BackupRejection.UNKNOWN_FORMAT)
        val version = (fields["version"] as? JsonValue.Num)?.let { integerOrNull(it.raw) }
            ?: return BackupDecode.Rejected(BackupRejection.MALFORMED)
        if (version != VERSION.toLong() && version != VERSION_1) return BackupDecode.Rejected(BackupRejection.UNKNOWN_VERSION)

        val backup = try {
            readDocument(fields, version)
        } catch (_: MalformedBackup) {
            return BackupDecode.Rejected(BackupRejection.MALFORMED)
        }
        return BackupDecode.Decoded(backup)
    }

    /**
     * Maps the document to the model (S7).
     *
     * The version decides one thing only: a `VERSION = 1` file has no `shelves` key, so it yields no
     * shelves; a v2 file must carry the array. Everything else in the two shapes is identical, so the books
     * half keeps reading v1 files byte for byte as before.
     */
    private fun readDocument(fields: Map<String, JsonValue>, version: Long): ReadingBackup = ReadingBackup(
        exportedAtEpochDay = fields.longAt("exportedAtEpochDay"),
        books = fields.arrayAt("books").map { item -> readBook(item) },
        shelves = if (version == VERSION_1) {
            emptyList()
        } else {
            fields.arrayAt("shelves").map { item -> readShelf(item) }
        },
    )

    /**
     * One shelf entry (M9/T2, S7).
     *
     * WHY the name is the one shelf value this codec refuses instead of normalising: `ShelfNameRules` has no
     * fallback — a blank name is refused when the user types it — so a blank name in a file is damage, and
     * the strict-codec rule is that a file this build writes can never carry one. The palette key and the
     * display mode are different: they *do* have a documented fallback (`ShelfPaletteRules.fromStored`,
     * `ShelfDisplayModeRules.fromStored`), so they are decoded as written and resolved on restore.
     */
    private fun readShelf(item: JsonValue): BackupShelf {
        val fields = item.asObject()
        val name = ShelfNameRules.validated(fields.stringAt("name")) ?: throw MalformedBackup()
        return BackupShelf(
            name = name,
            paletteKey = fields.stringAt("paletteKey"),
            createdAtEpochDay = fields.longAt("createdAtEpochDay"),
            books = fields.arrayAt("books").map { link -> readShelfBook(link) },
        )
    }

    /**
     * One shelf–book link (S7): the book by the same (title, author, format) identity the reading data uses,
     * plus the link's stored display mode.
     *
     * WHY the format is not checked against [BookFormat] like a book entry's is: a link with a format no
     * reader here knows simply matches no book and is skipped on restore (`ReadingBackupService`), which is
     * kinder than refusing the whole file for a shelf entry that could never become a row anyway.
     */
    private fun readShelfBook(item: JsonValue): BackupShelfBook {
        val fields = item.asObject()
        return BackupShelfBook(
            title = fields.stringAt("title"),
            author = fields.stringAt("author"),
            format = fields.stringAt("format"),
            displayMode = fields.stringAt("displayMode"),
        )
    }

    private fun readBook(item: JsonValue): BackupBookReading {
        val fields = item.asObject()
        val format = fields.stringAt("format")
        // The format names are the ones the app's own readers accept: a backup may not introduce a reader
        // this build does not have, or the entry could never match a book anyway.
        if (BookFormat.entries.none { it.name == format }) throw MalformedBackup()
        val readingStatus = fields.nullableStringAt("readingStatus")
        if (readingStatus != null && ReadingStatus.entries.none { it.name == readingStatus }) {
            throw MalformedBackup()
        }
        val progressPercent = fields.longAt("progressPercent")
        if (progressPercent !in 0..100) throw MalformedBackup()
        val lastPage = fields.longAt("lastPage")
        if (lastPage !in 0..Int.MAX_VALUE.toLong()) throw MalformedBackup()

        return BackupBookReading(
            title = fields.stringAt("title"),
            author = fields.stringAt("author"),
            format = format,
            progressPercent = progressPercent.toInt(),
            lastPage = lastPage.toInt(),
            locator = fields.nullableStringAt("locator"),
            lastOpenedEpochDay = fields.nullableLongAt("lastOpenedEpochDay"),
            readingStatus = readingStatus,
            bookmarks = fields.arrayAt("bookmarks").map { bookmark ->
                val bookmarkFields = bookmark.asObject()
                BackupBookmark(
                    locator = bookmarkFields.requiredLocator(),
                    label = bookmarkFields.stringAt("label"),
                    createdAtEpochDay = bookmarkFields.longAt("createdAtEpochDay"),
                )
            },
            annotations = fields.arrayAt("annotations").map { annotation ->
                val annotationFields = annotation.asObject()
                BackupAnnotation(
                    locator = annotationFields.requiredLocator(),
                    selectedText = annotationFields.stringAt("selectedText"),
                    note = annotationFields.nullableStringAt("note"),
                    createdAtEpochDay = annotationFields.longAt("createdAtEpochDay"),
                )
            },
        )
    }

    private fun StringBuilder.appendBook(book: BackupBookReading) {
        append("{\"title\":\"").appendString(book.title).append('"')
        append(",\"author\":\"").appendString(book.author).append('"')
        append(",\"format\":\"").appendString(book.format).append('"')
        append(",\"progressPercent\":").append(book.progressPercent)
        append(",\"lastPage\":").append(book.lastPage)
        append(",\"locator\":").appendNullableString(book.locator)
        append(",\"lastOpenedEpochDay\":").appendNullableLong(book.lastOpenedEpochDay)
        append(",\"readingStatus\":").appendNullableString(book.readingStatus)
        append(",\"bookmarks\":[")
        book.bookmarks.forEachIndexed { index, bookmark ->
            if (index > 0) append(',')
            append("{\"locator\":\"").appendString(bookmark.locator).append('"')
            append(",\"label\":\"").appendString(bookmark.label).append('"')
            append(",\"createdAtEpochDay\":").append(bookmark.createdAtEpochDay)
            append('}')
        }
        append("],\"annotations\":[")
        book.annotations.forEachIndexed { index, annotation ->
            if (index > 0) append(',')
            append("{\"locator\":\"").appendString(annotation.locator).append('"')
            append(",\"selectedText\":\"").appendString(annotation.selectedText).append('"')
            append(",\"note\":").appendNullableString(annotation.note)
            append(",\"createdAtEpochDay\":").append(annotation.createdAtEpochDay)
            append('}')
        }
        append("]}")
    }

    private fun StringBuilder.appendShelf(shelf: BackupShelf) {
        append("{\"name\":\"").appendString(shelf.name).append('"')
        append(",\"paletteKey\":\"").appendString(shelf.paletteKey).append('"')
        append(",\"createdAtEpochDay\":").append(shelf.createdAtEpochDay)
        append(",\"books\":[")
        shelf.books.forEachIndexed { index, link ->
            if (index > 0) append(',')
            append("{\"title\":\"").appendString(link.title).append('"')
            append(",\"author\":\"").appendString(link.author).append('"')
            append(",\"format\":\"").appendString(link.format).append('"')
            append(",\"displayMode\":\"").appendString(link.displayMode).append('"')
            append('}')
        }
        append("]}")
    }

    /**
     * Writes [value] inside the quotes the caller already opened.
     *
     * Every JSON escape the writer can produce is here, and control characters become `\uXXXX`: a raw
     * newline inside a string would make the document unreadable by any other JSON parser, and the quotes
     * of a title would end the string early.
     */
    private fun StringBuilder.appendString(value: String): StringBuilder {
        value.forEach { character ->
            when {
                character == '"' -> append("\\\"")
                character == '\\' -> append("\\\\")
                character == '\n' -> append("\\n")
                character == '\r' -> append("\\r")
                character == '\t' -> append("\\t")
                character == '\b' -> append("\\b")
                character == '\u000C' -> append("\\f")
                character < ' ' -> append("\\u").append(character.code.toString(16).padStart(4, '0'))
                else -> append(character)
            }
        }
        return this
    }

    private fun StringBuilder.appendNullableString(value: String?) {
        if (value == null) append("null") else append('"').appendString(value).append('"')
    }

    private fun StringBuilder.appendNullableLong(value: Long?) {
        if (value == null) append("null") else append(value)
    }

    private fun Map<String, JsonValue>.arrayAt(key: String): List<JsonValue> =
        (this[key] as? JsonValue.Arr)?.items ?: throw MalformedBackup()

    private fun Map<String, JsonValue>.stringAt(key: String): String =
        (this[key] as? JsonValue.Str)?.value ?: throw MalformedBackup()

    private fun Map<String, JsonValue>.nullableStringAt(key: String): String? = when (val value = this[key]) {
        is JsonValue.Str -> value.value
        JsonValue.Null -> null
        else -> throw MalformedBackup()
    }

    private fun Map<String, JsonValue>.longAt(key: String): Long = integerOrNull(
        (this[key] as? JsonValue.Num)?.raw ?: throw MalformedBackup(),
    ) ?: throw MalformedBackup()

    private fun Map<String, JsonValue>.nullableLongAt(key: String): Long? = when (val value = this[key]) {
        is JsonValue.Num -> integerOrNull(value.raw) ?: throw MalformedBackup()
        JsonValue.Null -> null
        else -> throw MalformedBackup()
    }

    /**
     * A bookmark's or annotation's locator must be a non-blank string.
     *
     * WHY: the row's whole purpose is the position it points at (the reader decodes it to jump or to draw
     * the highlight). A blank locator would restore a row that can never be used and can never be reached
     * from the list either.
     */
    private fun Map<String, JsonValue>.requiredLocator(): String =
        stringAt("locator").also { if (it.isBlank()) throw MalformedBackup() }

    /**
     * A JSON number as a whole number, or null when it is a string, a fraction or out of range.
     *
     * Every value this document stores is a count, a day or a percentage, so a fraction is a malformed
     * field, not a value to round: silently truncating `42.9` would import a number the app never wrote.
     */
    private fun integerOrNull(raw: String): Long? =
        if (INTEGER_PATTERN.matches(raw)) raw.toLongOrNull() else null

    private val INTEGER_PATTERN = Regex("-?(0|[1-9][0-9]*)")

    private fun JsonValue.asObject(): Map<String, JsonValue> =
        (this as? JsonValue.Obj)?.fields ?: throw MalformedBackup()

    /** Thrown while mapping the document; every occurrence means `MALFORMED` (see [decode]). */
    private class MalformedBackup : Exception()
}

/** The JSON values this document needs and nothing more. */
private sealed interface JsonValue {
    data class Obj(val fields: Map<String, JsonValue>) : JsonValue
    data class Arr(val items: List<JsonValue>) : JsonValue
    data class Str(val value: String) : JsonValue
    data class Num(val raw: String) : JsonValue
    data class Bool(val value: Boolean) : JsonValue
    data object Null : JsonValue
}

/**
 * A strict, minimal JSON reader: objects, arrays, strings, numbers, `true`/`false`/`null`.
 *
 * WHY strict: the input is a file the user picked. Tolerating trailing garbage or an unquoted key would
 * mean guessing what a damaged file meant, and this file authorizes a wipe — the answer to "I am not sure
 * what this says" has to be a rejection. Trailing content, unescaped control characters, a fraction where
 * an integer belongs and nesting beyond [MAX_DEPTH] are all refused.
 */
private class JsonReader(private val text: String) {

    private var index = 0

    fun readDocument(): JsonValue {
        skipWhitespace()
        val value = readValue(depth = 0)
        skipWhitespace()
        // Anything after the document ("{...} trailing") is not a backup with a comment: it is a file this
        // build did not write.
        if (index != text.length) throw MalformedJson()
        return value
    }

    private fun readValue(depth: Int): JsonValue {
        if (depth > MAX_DEPTH) throw MalformedJson()
        if (index >= text.length) throw MalformedJson()
        return when (val character = text[index]) {
            '{' -> readObject(depth)
            '[' -> readArray(depth)
            '"' -> JsonValue.Str(readString())
            't' -> readLiteral("true").let { JsonValue.Bool(true) }
            'f' -> readLiteral("false").let { JsonValue.Bool(false) }
            'n' -> readLiteral("null").let { JsonValue.Null }
            else -> if (character == '-' || character in '0'..'9') {
                readNumber()
            } else {
                throw MalformedJson()
            }
        }
    }

    private fun readObject(depth: Int): JsonValue.Obj {
        expect('{')
        val fields = LinkedHashMap<String, JsonValue>()
        skipWhitespace()
        if (peek() == '}') {
            index++
            return JsonValue.Obj(fields)
        }
        while (true) {
            skipWhitespace()
            val key = readString()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            fields[key] = readValue(depth + 1)
            skipWhitespace()
            when (peek()) {
                ',' -> index++
                '}' -> {
                    index++
                    return JsonValue.Obj(fields)
                }
                else -> throw MalformedJson()
            }
        }
    }

    private fun readArray(depth: Int): JsonValue.Arr {
        expect('[')
        val items = mutableListOf<JsonValue>()
        skipWhitespace()
        if (peek() == ']') {
            index++
            return JsonValue.Arr(items)
        }
        while (true) {
            skipWhitespace()
            items += readValue(depth + 1)
            skipWhitespace()
            when (peek()) {
                ',' -> index++
                ']' -> {
                    index++
                    return JsonValue.Arr(items)
                }
                else -> throw MalformedJson()
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val out = StringBuilder()
        while (true) {
            if (index >= text.length) throw MalformedJson()
            when (val character = text[index++]) {
                '"' -> return out.toString()
                '\\' -> out.append(readEscape())
                else -> {
                    // A raw control character inside a string is invalid JSON and a sign of a file that was
                    // not written by a JSON encoder.
                    if (character < ' ') throw MalformedJson()
                    out.append(character)
                }
            }
        }
    }

    private fun readEscape(): Char = when (val escape = next()) {
        '"' -> '"'
        '\\' -> '\\'
        '/' -> '/'
        'b' -> '\b'
        'f' -> '\u000C'
        'n' -> '\n'
        'r' -> '\r'
        't' -> '\t'
        'u' -> readUnicodeEscape()
        else -> throw MalformedJson()
    }

    /** `\uXXXX`: four hex digits, one UTF-16 code unit (surrogate pairs arrive as two escapes). */
    private fun readUnicodeEscape(): Char {
        if (index + 4 > text.length) throw MalformedJson()
        val hex = text.substring(index, index + 4)
        index += 4
        return hex.toIntOrNull(radix = 16)?.toChar() ?: throw MalformedJson()
    }

    private fun readNumber(): JsonValue.Num {
        val start = index
        if (peek() == '-') index++
        while (index < text.length && text[index] in NUMBER_CHARACTERS) index++
        val raw = text.substring(start, index)
        if (!NUMBER_PATTERN.matches(raw)) throw MalformedJson()
        return JsonValue.Num(raw)
    }

    private fun readLiteral(literal: String): Unit {
        if (!text.startsWith(literal, startIndex = index)) throw MalformedJson()
        index += literal.length
    }

    private fun skipWhitespace() {
        while (index < text.length && text[index] in WHITESPACE) index++
    }

    private fun peek(): Char = if (index < text.length) text[index] else throw MalformedJson()

    private fun next(): Char = if (index < text.length) text[index++] else throw MalformedJson()

    private fun expect(character: Char) {
        if (next() != character) throw MalformedJson()
    }

    private class MalformedJson : Exception()

    private companion object {
        /**
         * Deepest nesting the reader accepts.
         *
         * This document is three levels deep (envelope -> book -> bookmark). The limit exists so a hostile
         * file of a million `[` cannot overflow the stack: a crash while opening a picked file would be
         * worse than a rejection, and a rejection is what the user can act on.
         */
        const val MAX_DEPTH = 32
        val WHITESPACE = charArrayOf(' ', '\t', '\n', '\r').toSet()
        val NUMBER_CHARACTERS = setOf('-', '+', '.', 'e', 'E', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9')

        /**
         * RFC 8259's number grammar. Stricter than "characters that look numeric": `01`, `1.` and `.5` are
         * not JSON numbers, and accepting them would make this reader's output differ from every other one.
         */
        val NUMBER_PATTERN = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")
    }
}
