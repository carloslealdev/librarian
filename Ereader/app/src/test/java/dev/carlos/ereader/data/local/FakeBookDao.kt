package dev.carlos.ereader.data.local

/**
 * Base class for the JVM test fakes of [BookDao] (M6/T15, S14).
 *
 * WHY it exists: Room only generates SQL for **abstract** query functions (verified against
 * room-compiler 2.8.5: a concrete `@Query` function produces no override at all), so the two delete
 * primitives are `abstract` in [BookDao] — and every fake that extends the DAO would otherwise have to
 * implement a delete it never performs. This class supplies that default **once**, and the default
 * throws rather than doing nothing: a fake that silently no-ops a delete would turn "the cascade
 * deletes the child rows" into a green test over a fake that never deletes, which is exactly the bug a
 * cascade test exists to catch. A fake that *does* exercise a delete overrides the member it needs
 * (see `BookDaoDeleteMissingTest.ChunkRecordingBookDao`,
 * `BookRepositoryDeleteBookTest.InMemoryBookDao`).
 */
internal abstract class FakeBookDao : BookDao() {

    override suspend fun deleteByIds(ids: List<String>) {
        throwUnimplemented("deleteByIds($ids)")
    }

    override suspend fun deleteById(id: String) {
        throwUnimplemented("deleteById($id)")
    }

    private fun throwUnimplemented(call: String): Nothing = throw NotImplementedError(
        "FakeBookDao.$call: this fake does not delete books; override the member it needs to exercise",
    )
}
