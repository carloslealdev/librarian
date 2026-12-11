package dev.carlos.ereader.data

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwire for the PRODUCTION transaction boundary of book deletion (M6/T15, S14; verifier advisory A1).
 *
 * The T15 verification found a gap the behaviour tests cannot close: every repository test injects its OWN
 * `runInTransaction` seam, so they prove the order and the "exactly one transaction" claim against a fake
 * boundary. Replacing the production wiring with a pass-through — `runInTransaction = { block -> block() }` —
 * left the whole suite GREEN, which means the one thing that makes the cascade atomic on a real device was
 * pinned by nothing.
 *
 * This is a source tripwire on purpose: the property is "the graph hands the repository the database's real
 * transaction", and there is no JVM value to assert it on without an Android Room instance. It is the same
 * shape as the other build/wiring contracts in this repository.
 *
 * The needle is the exact assignment, not the word `withTransaction`: the surrounding KDoc quotes
 * `RoomDatabase.withTransaction` as prose, and a substring check would match the documentation instead of the
 * code (a trap this repository has already been bitten by).
 */
class DeleteTransactionWiringContractTest {

    private val containerFile =
        File("src/main/java/dev/carlos/ereader/data/AppContainer.kt")
    private val repositoryFile =
        File("src/main/java/dev/carlos/ereader/data/BookRepository.kt")

    /** Comments carry prose that quotes the very code this test pins, so they are removed first. */
    private fun code(file: File): String {
        assertTrue("not found: ${file.absolutePath}", file.isFile)
        return file.readLines()
            .joinToString("\n") { it.substringBefore("//") }
            .replace(Regex("\\s+"), "")
    }

    @Test
    fun `the repository gets the database's own transaction, not a pass-through`() {
        val code = code(repositoryFile)
        assertTrue(
            "BookRepository's production constructor no longer wires runInTransaction to " +
                "database.withTransaction. A pass-through would compile, keep every test green and " +
                "silently drop the atomicity of the delete cascade (S14/T15). Expected the exact " +
                "assignment `runInTransaction = { block -> database.withTransaction { block() } }`.",
            code.contains("runInTransaction={block->database.withTransaction{block()}}"),
        )
    }

    @Test
    fun `the graph builds the repository from the database, not from bare DAOs`() {
        val code = code(containerFile)
        assertTrue(
            "AppContainer no longer passes the database to BookRepository: only the database owner can " +
                "open a transaction spanning books, bookmarks and annotations (S14/T15).",
            code.contains("BookRepository(database=database"),
        )
        assertTrue(
            "AppContainer no longer supplies the real document deleter: the default seam REFUSES every " +
                "delete, so book deletion would be dead on device while looking wired (S14/T15).",
            code.contains("documentDeleter=SafeDocumentDeleter(appContext)"),
        )
    }
}
