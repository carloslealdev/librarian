package dev.carlos.ereader.data.local

/**
 * Base class for the JVM test fakes of [AnnotationDao] (M6/T16, FIX 1).
 *
 * The exact twin of [FakeBookmarkDao], for the same reason: the chunked `DELETE ... WHERE bookId IN (...)`
 * primitive is `abstract` in [AnnotationDao] because Room generates no SQL for a concrete `@Query` function,
 * so the loud default lives here instead of being copied into every fake. A fake that *does* exercise the
 * cascade overrides it (see `BookRepositoryRescanCleanupTest.RescanCleanupAnnotationDao`,
 * `ChildCascadeChunkTest.ChunkRecordingAnnotationDao`,
 * `LibraryScaleRealSqliteProbeTest.SqliteAnnotationDao`).
 */
internal abstract class FakeAnnotationDao : AnnotationDao() {

    override suspend fun deleteForBookIds(bookIds: List<String>) {
        throw NotImplementedError(
            "FakeAnnotationDao.deleteForBookIds($bookIds): this fake does not cascade annotations; override " +
                "the member it needs to exercise",
        )
    }
}
