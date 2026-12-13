package dev.carlos.ereader.build

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the launcher icon (M7a/T5, design `design/librarian-app-icon/01-book-monogram.html`).
 *
 * The icon is the first thing a user sees, and a regression there is silent: nothing crashes when a
 * refactor points the manifest at a stale raster or drops the amber ribbon. These pins keep the
 * adaptive wiring and the chosen art direction honest — the artboard's palette is navy `#1B2440`,
 * warm paper `#F5EEE1` and a single amber accent `#E8A33D`.
 *
 * Files are read from the module directory (the unit test working directory), same convention as
 * [VersionCatalogContractTest].
 */
class IcLauncherContractTest {

    private val res = File("src/main/res")

    private fun file(path: String): File {
        val f = File(res, path)
        assertTrue("missing launcher icon resource: res/$path", f.isFile)
        return f
    }

    @Test
    fun `the launcher icons are adaptive icons with the three layers`() {
        for (name in listOf("mipmap-anydpi/ic_launcher.xml", "mipmap-anydpi/ic_launcher_round.xml")) {
            val xml = file(name).readText()
            assertTrue("res/$name is not an <adaptive-icon>", xml.contains("<adaptive-icon"))
            assertTrue("res/$name lost its background layer", xml.contains("ic_launcher_background"))
            assertTrue("res/$name lost its foreground layer", xml.contains("ic_launcher_foreground"))
        }
    }

    @Test
    fun `the foreground keeps the book monogram art direction`() {
        val fg = file("drawable/ic_launcher_foreground.xml").readText()
        assertTrue("the foreground is not a vector drawable", fg.contains("<vector"))
        assertTrue("the foreground lost the warm paper pages (#F5EEE1)", fg.contains("F5EEE1"))
        assertTrue("the foreground lost the amber ribbon accent (#E8A33D)", fg.contains("E8A33D"))
    }

    @Test
    fun `the background is the navy field of the chosen artboard`() {
        val bg = file("drawable/ic_launcher_background.xml").readText()
        assertTrue("the background lost the navy field (#1B2440)", bg.contains("1B2440"))
    }

    @Test
    fun `no template raster icon survives next to the adaptive one`() {
        val stale = res.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("mipmap-") && it.name != "mipmap-anydpi" }
            ?.flatMap { it.listFiles()?.toList() ?: emptyList() }
            ?.filter { it.name.startsWith("ic_launcher") }
            .orEmpty()
        assertTrue(
            "stale template launcher rasters found ($stale): the adaptive icon is the single source " +
                "of truth on minSdk 26, and a leftover webp/png silently shows the old art somewhere",
            stale.isEmpty(),
        )
    }

    @Test
    fun `the manifest points at the mipmap launcher icons`() {
        val manifest = file("../AndroidManifest.xml").readText()
        assertTrue("the manifest lost @mipmap/ic_launcher", manifest.contains("@mipmap/ic_launcher"))
        assertFalse("the manifest references a raster icon", manifest.contains(".webp") || manifest.contains(".png"))
    }
}
