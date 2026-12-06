package dev.carlos.ereader.build

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the dependency contract the EPUB reader depends on (M4/T2, verifier probe from the
 * T1 verification).
 *
 * T1 proved that Readium 3.4.0 compiles under Kotlin 2.4.20 and that the four Readium modules are
 * the whole engine. Those are not preferences, they are load-bearing facts:
 *
 * - `readium-lcp` must never appear (S7): it is a private binary that needs an LCP account, so
 *   adding it would turn "DRM books are reported as unsupported" into "DRM books open for some
 *   users" and break the S7 wording the reader shows.
 * - `pdfium` must never appear (decision D3): PDF stays on the platform PdfRenderer, and a second
 *   PDF rasterizer would double the APK for a feature v1 already ships.
 * - The four pinned modules at one version: Readium publishes no BOM, so a single bumped version
 *   entry would mix navigator/streamer/shared versions that are only tested together at 3.4.0.
 * - The toolchain versions are the ones the T1 verification proved (KGP 2.4.20 = what Readium was
 *   compiled with, KSP 2.3.15 = the newest line that runs Room's codegen against that compiler,
 *   desugar_jdk_libs on for Readium's java.time usage).
 *
 * The catalog lives outside the module, so it is read from the module directory (the unit test
 * working directory) as `../gradle/libs.versions.toml`.
 */
class VersionCatalogContractTest {

    private val catalogFile = File("../gradle/libs.versions.toml")

    private val catalogText: String by lazy {
        assertTrue("version catalog not found at ${catalogFile.absolutePath}", catalogFile.exists())
        catalogFile.readText()
    }

    private val catalogLines: List<String> get() = catalogText.lines()

    /** The value of a `name = "value"` entry of the `[versions]` block. */
    private fun version(name: String): String? = catalogLines
        .map { it.trim() }
        .firstOrNull { it.startsWith("$name = ") }
        ?.substringAfter("\"")
        ?.substringBefore("\"")

    @Test
    fun `no DRM module is declared`() {
        // S7 invariant: the reader detects protected books, it never decrypts them.
        assertFalse(
            "readium-lcp (or any LCP dependency) must never be added: " +
                "it is a private binary that requires an account",
            catalogText.contains("lcp", ignoreCase = true),
        )
    }

    @Test
    fun `no third-party PDF engine is declared`() {
        // PRD decision D3: one PDF rasterizer (the platform one). Readium's adapter would be a
        // second engine for a format v1 already renders.
        assertFalse(
            "pdfium must never be added: PDF stays on the platform PdfRenderer (decision D3)",
            catalogText.contains("pdfium", ignoreCase = true),
        )
    }

    @Test
    fun `exactly the four Readium modules are declared, all on the pinned version`() {
        val readiumLines = catalogLines.filter { it.contains("org.readium.kotlin-toolkit") }

        assertEquals(
            "the EPUB engine is shared + streamer + navigator + navigator-web-reflowable",
            4,
            readiumLines.size,
        )
        readiumLines.forEach { line ->
            assertTrue(
                "every Readium module must use version.ref = \"readium\" (no BOM exists): $line",
                line.contains("version.ref = \"readium\""),
            )
        }
        assertEquals("3.4.0", version("readium"))
    }

    @Test
    fun `the toolchain versions are the ones the Readium integration was verified with`() {
        assertEquals("Readium 3.4.0 is compiled with Kotlin 2.4.20", "2.4.20", version("kotlin"))
        assertEquals("KSP must not lag that compiler", "2.3.15", version("ksp"))
        assertEquals("Readium needs core library desugaring", "2.1.5", version("desugarJdkLibs"))
    }
}
