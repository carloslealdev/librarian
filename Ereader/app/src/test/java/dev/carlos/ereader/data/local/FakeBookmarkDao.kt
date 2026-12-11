package dev.carlos.ereader.data.local

/**
 * Base class for the JVM test fakes of [BookmarkDao] (M6/T16, FIX 1).
 *
 * WHY it exists: Room only generates SQL for **abstract** query functions (verified against room-compiler
 * 2.8.5: a concrete `@Query` function produces no override at all), so the chunked `DELETE ... WHERE
 * bookId IN (...)` primitive is `abstract` in [BookmarkDao] — and every fake that extends the DAO would
 * otherwise have to implement a delete it never performs. This class supplies that default **once**, and the
 * default throws rather than doing nothing: a fake that silently no-ops a delete would turn "the cascade
 * deletes the child rows" into a green test over a fake that never deletes, which is exactly the bug a
 * cascade test exists to catch. A fake that *does* exercise the cascade overrides the member it needs (see
 * `BookRepositoryRescanCleanupTest.RescanCleanupBookmarkDao`,
 * `ChildCascadeChunkTest.ChunkRecordingBookmarkDao`,
 * `LibraryScaleRealSqliteProbeTest.SqliteBookmarkDao`).
 *
 * The chunking wrapper ([BookmarkDao.deleteForBooks]) is inherited unchanged: the rule under test is the
 * production one, so only the statement primitive is faked — the same shape as [FakeBookDao].
 */
internal abstract class FakeBookmarkDao : BookmarkDao() {

    override suspend fun deleteForBookIds(bookIds: List<String>) {
        throw NotImplementedError(
            "FakeBookmarkDao.deleteForBookIds($bookIds): this fake does not cascade bookmarks; override the " +
                "member it needs to exercise",
        )
    }
}
