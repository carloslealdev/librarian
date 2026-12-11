package dev.carlos.ereader.ui.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the BSD-3-Clause notice the app reproduces (M6/T17, S16).
 *
 * A license notice is the one artifact in this repository where "close enough" is a defect: it is a legal text, and
 * the failure mode is silent — the screen renders, the tests pass, and the notice is wrong. So the exact lines that
 * carry legal weight are pinned, starting with the copyright line, which is **2017, Readium** and not the release
 * year of the version we ship (3.4.0). That is the detail a re-typed notice gets wrong, and the reason the text was
 * copied from the license file the published POM points at instead of written from memory.
 *
 * These assertions deliberately test the STRINGS, not the screen: what must never drift is the wording.
 */
class ReadiumLicenseContractTest {

    private val lines: List<String> = READIUM_LICENSE_TEXT.lines()

    @Test
    fun `the notice keeps the copyright line the license actually states`() {
        assertTrue(
            "the notice no longer carries `Copyright (c) 2017, Readium` exactly. The year is 2017 in Readium's " +
                "LICENSE (it is not the 3.4.0 release year); a plausible-looking year is a wrong notice (S16/T17).",
            READIUM_LICENSE_TEXT.contains("Copyright (c) 2017, Readium"),
        )
    }

    @Test
    fun `the notice is the three-clause BSD text, unstripped and unparaphrased`() {
        assertEquals("the notice must open with its own title", "BSD 3-Clause License", lines.first())
        assertTrue(
            "the source-code clause is missing or reworded",
            READIUM_LICENSE_TEXT.contains(
                "Redistributions of source code must retain the above copyright notice, this",
            ),
        )
        assertTrue(
            "the binary-form clause is missing or reworded",
            READIUM_LICENSE_TEXT.contains(
                "Redistributions in binary form must reproduce the above copyright notice,",
            ),
        )
        assertTrue(
            "the endorsement clause is missing or reworded",
            READIUM_LICENSE_TEXT.contains(
                "Neither the name of the copyright holder nor the names of its",
            ),
        )
        assertTrue(
            "the disclaimer is truncated: BSD-3 requires the whole warranty paragraph",
            READIUM_LICENSE_TEXT.contains(
                "THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS \"AS IS\"",
            ) && READIUM_LICENSE_TEXT.contains("POSSIBILITY OF SUCH DAMAGE."),
        )
    }

    @Test
    fun `the rendering keeps the text verbatim, with no indentation leaked into it`() {
        // trimIndent must remove exactly the shared indentation: a line that still starts with the four source
        // spaces would mean the constant was written without it and the notice would render shifted.
        assertFalse(
            "a line still starts with four spaces: trimIndent did not strip the shared indentation (S16/T17).",
            lines.any { it.startsWith("    ") },
        )
        // The bullet continuation lines keep their own two spaces — that is the original text, not an artefact.
        assertTrue(
            "the bullet continuation indentation of the original text was lost",
            lines.any { it.startsWith("  list of conditions and the following disclaimer.") },
        )
        assertTrue("no bullet clauses rendered", lines.any { it.startsWith("* Redistributions") })
    }

    @Test
    fun `the attribution names what the notice covers`() {
        assertTrue(
            "the attribution no longer names the pinned version",
            READIUM_LICENSE_ATTRIBUTION.contains("3.4.0"),
        )
        listOf(
            "readium-shared",
            "readium-streamer",
            "readium-navigator",
            "readium-navigator-web-reflowable",
        ).forEach { module ->
            assertTrue(
                "the attribution does not name `$module`: the notice would cover an unnamed set of artifacts (S16).",
                READIUM_LICENSE_ATTRIBUTION.contains(module),
            )
        }
    }

    @Test
    fun `the settings screen renders the whole notice in place`() {
        val screen = File("src/main/java/dev/carlos/ereader/ui/settings/SettingsScreen.kt")
        assertTrue("not found: ${screen.absolutePath}", screen.isFile)
        val source = screen.readText()
        assertTrue(
            "the Settings screen no longer renders READIUM_LICENSE_TEXT. A notice that is not reachable in-app " +
                "does not meet the attribution requirement (S16/T17).",
            source.contains("READIUM_LICENSE_TEXT"),
        )
        assertTrue(
            "the Settings screen no longer renders the attribution line next to the notice (S16/T17).",
            source.contains("READIUM_LICENSE_ATTRIBUTION"),
        )
        assertTrue(
            "the About section lost its title string (S16/T17).",
            source.contains("R.string.settings_about_title"),
        )
    }
}
