package dev.carlos.ereader.build

import dev.carlos.ereader.ui.settings.READIUM_LICENSE_ATTRIBUTION
import dev.carlos.ereader.ui.settings.READIUM_LICENSE_TEXT
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the repository-level license surface a public release needs (M7a/T3, S2).
 *
 * The app shipped its third-party notice in-app since M6/T17, but a GitHub release is distributed as
 * an APK *outside* any store listing, so the notices have to live in the repository too: `LICENSE`
 * for our own code (MIT, the owner's S2 decision) and `THIRD_PARTY_LICENSES.md` for everything we
 * bundle. A license file is the one artifact where "close enough" is a defect and the failure is
 * silent — nobody notices a paraphrased BSD-3 clause until it matters.
 *
 * What the pins encode:
 *
 * - **The Readium notice is copied, not re-typed.** The single source of truth is
 *   [READIUM_LICENSE_TEXT] (M6/T17), whose copyright line is `Copyright (c) 2017, Readium` — not the
 *   release year of the version we ship. Comparing the markdown against the constant byte-for-byte
 *   is the only check that catches an edit of either side; a substring check on the copyright line
 *   alone would pass while the clauses drifted.
 * - **`LICENSE` is MIT.** The owner chose MIT for the app's own code (S2). The first line identifies
 *   the license and the body markers prove the full MIT grant/disclaimer came with it, so a
 *   truncated placeholder cannot pass. The copyright holder is NOT pinned: it is provisional and
 *   the owner may rename it without breaking the test.
 * - **The Apache-2.0 side of the inventory is present.** androidx.*, media3 and the Kotlin/kotlinx
 *   artifacts ship under Apache-2.0 (M7/R33's inventory). The full text must be there, not a link:
 *   a release APK distributed outside a store carries no other notice file.
 * - **The Readium attribution keeps covering what we actually ship**, including the vendored,
 *   patched `reflowable-injectable-script.js` (M6/T19) — modified third-party code has to be named
 *   on the license surface, not only in a commit message.
 *
 * The files are read from the repo root, two levels above the module directory (the unit test
 * working directory is `Ereader/app`), the same convention as [VersionCatalogContractTest]. Line
 * endings are normalised to `\n` because this clone has `core.autocrlf=true`: the Kotlin constant
 * holds `\n`, while a checked-out markdown file may hold CRLF. Nothing else is normalised — the
 * comparison stays byte-for-byte on the notice.
 */
class ThirdPartyNoticesContractTest {

    private val repoRoot = File("../..")
    private val licenseFile = File(repoRoot, "LICENSE")
    private val thirdPartyFile = File(repoRoot, "THIRD_PARTY_LICENSES.md")

    private fun read(file: File): String {
        assertTrue("not found: ${file.absolutePath}", file.isFile)
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `the Readium BSD-3 notice is reproduced verbatim from the license constant`() {
        val thirdPartyText = read(thirdPartyFile)
        assertTrue(
            "THIRD_PARTY_LICENSES.md does not contain READIUM_LICENSE_TEXT verbatim ($thirdPartyFile). " +
                "Readium is BSD-3-Clause: the notice must be COPIED from " +
                "ui/settings/ReadiumLicense.kt, never re-typed — a re-typed notice gets details like " +
                "the `Copyright (c) 2017, Readium` year wrong, and that is a silent legal defect (T3/S2).",
            thirdPartyText.contains(READIUM_LICENSE_TEXT),
        )
        assertTrue(
            "THIRD_PARTY_LICENSES.md lost the Readium copyright line the license actually states " +
                "(it is 2017, not the release year of the toolkit version we ship).",
            thirdPartyText.contains("Copyright (c) 2017, Readium"),
        )
    }

    @Test
    fun `the Readium attribution names the modules and the patched copy we ship`() {
        val thirdPartyText = read(thirdPartyFile)
        // Module ids are derived from the in-app attribution constant, so adding a Readium module
        // there fails this test until the repository notice lists it too.
        val modules = READIUM_MODULE_ID.findAll(READIUM_LICENSE_ATTRIBUTION).map { it.value }.toList()
        assertEquals(
            "READIUM_LICENSE_ATTRIBUTION no longer lists Readium module ids — the derivation used by " +
                "this test is stale, fix the test rather than the notice.",
            listOf(
                "readium-shared",
                "readium-streamer",
                "readium-navigator",
                "readium-navigator-web-reflowable",
            ),
            modules,
        )
        for (module in modules) {
            assertTrue(
                "THIRD_PARTY_LICENSES.md no longer names `$module`. The attribution must match what " +
                    "the APK actually bundles (READIUM_LICENSE_ATTRIBUTION, M6/T17 + M6/T19).",
                thirdPartyText.contains(module),
            )
        }
        assertTrue(
            "THIRD_PARTY_LICENSES.md does not mention the vendored, patched " +
                "`reflowable-injectable-script.js`: a modified third-party file must be acknowledged " +
                "on the license surface (M6/T19, readium/kotlin-toolkit#855).",
            thirdPartyText.contains("reflowable-injectable-script.js"),
        )
        assertTrue(
            "THIRD_PARTY_LICENSES.md does not point at the upstream issue behind the patch " +
                "(readium/kotlin-toolkit#855).",
            thirdPartyText.contains("readium/kotlin-toolkit#855"),
        )
    }

    @Test
    fun `the root LICENSE is the MIT license`() {
        val licenseText = read(licenseFile)
        assertEquals(
            "the first line of LICENSE must be `MIT License` — the owner chose MIT for the app's own " +
                "code (S2), and the first line is what tooling and humans read first.",
            "MIT License",
            licenseText.lines().first().trim(),
        )
        val mitMarkers = listOf(
            "Permission is hereby granted, free of charge",
            "to deal in the Software without restriction",
            "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND",
            "IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE",
        )
        for (marker in mitMarkers) {
            assertTrue(
                "LICENSE is missing `$marker`: it must be the full MIT text (grant + warranty " +
                    "disclaimer), not a title with a placeholder body (T3/S2).",
                licenseText.replace("\n", " ").contains(marker),
            )
        }
    }

    @Test
    fun `third-party licenses name the Apache License and reproduce its full text`() {
        val thirdPartyText = read(thirdPartyFile)
        assertTrue(
            "THIRD_PARTY_LICENSES.md does not name the Apache License: androidx.*, media3 and the " +
                "Kotlin/kotlinx artifacts ship under Apache-2.0 and must be attributed (M7/R33).",
            thirdPartyText.contains("Apache License"),
        )
        assertTrue(
            "THIRD_PARTY_LICENSES.md does not identify the Apache License version (`Version 2.0`).",
            thirdPartyText.contains("Version 2.0"),
        )
        assertTrue(
            "THIRD_PARTY_LICENSES.md does not reproduce the Apache-2.0 terms in full: a release APK " +
                "downloaded from GitHub carries no other notice file, so the text (not a link) has " +
                "to be in the repository.",
            thirdPartyText.contains("END OF TERMS AND CONDITIONS"),
        )
        for (component in listOf("androidx", "media3", "kotlinx")) {
            assertTrue(
                "THIRD_PARTY_LICENSES.md does not name `$component` in the Apache-2.0 inventory " +
                    "(M7/R33).",
                thirdPartyText.contains(component),
            )
        }
    }

    private companion object {
        /** Readium artifact ids as they appear in `READIUM_LICENSE_ATTRIBUTION`. */
        val READIUM_MODULE_ID = Regex("readium-[a-z-]+")
    }
}
