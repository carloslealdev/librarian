package dev.carlos.ereader.build

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the vendored, patched Readium selection bundle (M6/T19; smoke finding in Log L39).
 *
 * WHY the app owns a copy of a toolkit asset at all: Readium 3.4.0's `getSelectionRect()` divides the
 * selection rect by `document.body.currentCSSZoom`, which does not exist on WebView below Chromium 128.
 * The division turns every rect field into NaN, NaN cannot travel through `evaluateJavascript`'s JSON
 * reply, and `JsonRect`'s non-nullable fields read the arriving JSON nulls as *missing* — so
 * `currentSelection()` threw `MissingFieldException` and Copy / Highlight / Note silently did nothing
 * (the host's catch turned the exception into null). Upstream report: readium/kotlin-toolkit#855.
 *
 * The patch is a `|| 1` fallback at every `currentCSSZoom` read and NOTHING else. These pins exist so
 * that (a) the fallback can never quietly disappear, and (b) a toolkit upgrade that replaces the
 * bundle has to look at this file again instead of silently resurrecting the defect.
 *
 * The bundle is read from the module directory (the unit test working directory), same convention as
 * [VersionCatalogContractTest].
 */
class PatchedReadiumBundleContractTest {

    private val bundleFile = File(
        "src/main/assets/readium/navigator/web/internals/generated/reflowable-injectable-script.js",
    )

    private val bundleText: String by lazy {
        assertTrue(
            "the patched Readium bundle is missing at ${bundleFile.absolutePath} — the selection " +
                "actions (Copy/Highlight/Note) are dead on WebView < 128 without it (see L39)",
            bundleFile.exists(),
        )
        bundleFile.readText()
    }

    @Test
    fun `the patched bundle exists at the mirrored toolkit path`() {
        assertTrue(
            "expected the patched bundle at ${bundleFile.absolutePath}: the path must mirror the " +
                "toolkit's own asset path so the app module's assets override the AAR's copy",
            bundleFile.exists(),
        )
    }

    @Test
    fun `every currentCSSZoom read carries the fallback of 1`() {
        val unguarded = UNGUARDED_ZOOM.findAll(bundleText).toList()
        assertTrue(
            "found ${unguarded.size} unguarded currentCSSZoom read(s): every read must be " +
                "`currentCSSZoom||1`, because below Chromium 128 the property is undefined and the " +
                "division yields NaN (see L39)",
            unguarded.isEmpty(),
        )
        assertTrue(
            "the bundle carries no guarded currentCSSZoom read at all — the wrong file may have been " +
                "vendored, or the patch was stripped",
            bundleText.contains(GUARDED_ZOOM),
        )
    }

    @Test
    fun `the selection pipeline is still in the vendored bundle`() {
        // The patch is one insertion; the pipeline that produced the defect must survive it. These
        // three markers are the JS side of the failing round-trip (L39): the selection read, the
        // range that feeds the rect, and the API name the Kotlin decoder calls.
        for (marker in listOf("getCurrentSelection", "getSelection()", "currentCSSZoom")) {
            assertTrue(
                "the vendored bundle does not contain `$marker` — it is not the selection pipeline " +
                    "this patch was taken from",
                bundleText.contains(marker),
            )
        }
    }

    @Test
    fun `the vendored toolkit code is acknowledged on the license surface`() {
        val license = File("src/main/java/dev/carlos/ereader/ui/settings/ReadiumLicense.kt")
        assertTrue("ReadiumLicense.kt not found at ${license.absolutePath}", license.exists())
        assertTrue(
            "ReadiumLicense.kt must acknowledge the vendored, patched Readium bundle " +
                "(reflowable-injectable-script.js): third-party code we ship a modified copy of has to " +
                "appear on the About/licenses surface (S16)",
            license.readText().contains("reflowable-injectable-script"),
        )
    }

    @Test
    fun `the toolkit version pin still names the version the patch was taken from`() {
        val catalog = File("../gradle/libs.versions.toml")
        assertTrue("version catalog not found at ${catalog.absolutePath}", catalog.exists())
        val readiumLine = catalog.readText().lines().firstOrNull { it.trim().startsWith("readium") }
        assertEquals(
            "the Readium version changed — re-take the patched bundle from the new toolkit and re-pin " +
                "these tripwires (the patch exists because of a 3.4.0 defect, readium/kotlin-toolkit#855)",
            "readium = \"3.4.0\"",
            readiumLine?.trim(),
        )
    }

    private companion object {
        /** Every `currentCSSZoom` read that is NOT immediately followed by the `||1` fallback. */
        val UNGUARDED_ZOOM = Regex("currentCSSZoom(?!\\|\\|1)")

        /** The patched form: an undefined zoom reads as 1 instead of poisoning the rect with NaN. */
        const val GUARDED_ZOOM = "currentCSSZoom||1"
    }
}
