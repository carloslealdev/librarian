package dev.carlos.ereader.build

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for release signing (M7a/T1, S1).
 *
 * The app is now distributed as an APK on GitHub Releases (S1), which makes two facts load-bearing
 * that no compiler checks:
 *
 * - **The release build type is signed, and it is the ONLY signed build type.** An unsigned release
 *   APK is not installable, and a release APK signed with the debug key cannot be updated by the
 *   next release (different signature = "App not installed"). Signing the debug build type would
 *   quietly do the same thing to the artifact testers sideload.
 * - **A release build with no `keystore.properties` FAILS instead of succeeding unsigned.** AGP's
 *   default is to warn and hand back an unsigned `app-release-unsigned.apk`; that artifact looks
 *   like a release, uploads like a release, and cannot be installed. The human would find out from
 *   a stranger on the internet, so the build must refuse.
 * - **The keystore and its credentials are gitignored.** This is the difference between a leaked
 *   signing key and a private one; once the file is reachable from git history, rotation is the only
 *   remedy (and rotation breaks every existing install's update path).
 *
 * The build script lives in the module directory (the unit test working directory) and the
 * `.gitignore` one level up, the same convention as [VersionCatalogContractTest]. The keystore and
 * the properties file are deliberately NOT read: they are gitignored, so a fresh clone has neither
 * and the pins must still pass.
 */
class ReleaseSigningContractTest {

    private val buildFile = File("build.gradle.kts")
    private val gitignoreFile = File("../.gitignore")

    private val buildText: String by lazy { read(buildFile) }
    private val gitignoreText: String by lazy { read(gitignoreFile) }

    @Test
    fun `release is the only signed build type`() {
        val buildTypes = blockBody(buildText, "buildTypes")
        val releaseBlock = blockBody(buildTypes, "release")

        assertTrue(
            "the release build type declares no signingConfig: a release APK must be signed with " +
                "the release key, never shipped unsigned or debug-signed (M7a/T1)",
            releaseBlock.contains("signingConfig ="),
        )
        assertFalse(
            "the debug build type must stay debug-signed by AGP's default keystore: pinning a " +
                "signingConfig here would sign sideloaded test builds with the release key",
            blockBodyOrEmpty(buildTypes, "debug").contains("signingConfig"),
        )
        assertEquals(
            "exactly one build type may declare a signingConfig (release), found otherwise",
            1,
            buildTypes.lines().count { it.contains("signingConfig =") },
        )
    }

    @Test
    fun `the keystore properties file is required by the release build`() {
        assertTrue(
            "build.gradle.kts never references keystore.properties: the release signing config " +
                "has no source for storeFile/storePassword/keyAlias/keyPassword (M7a/T1)",
            buildText.contains("keystore.properties"),
        )
        for (key in listOf("storeFile", "storePassword", "keyAlias", "keyPassword")) {
            assertTrue(
                "build.gradle.kts does not read `$key` from keystore.properties: a release APK " +
                    "signed from incomplete credentials cannot be produced",
                buildText.contains("getProperty(\"$key\")"),
            )
        }
        assertTrue(
            "build.gradle.kts does not check whether keystore.properties exists: AGP would then " +
                "fall back to an unsigned release APK instead of failing",
            buildText.contains("keystorePropertiesFile.exists()"),
        )
        val failureSites = FailingStatement.findAll(buildText).toList()
        val failureMessages = failureSites.map {
            buildText.substring(it.range.first, minOf(buildText.length, it.range.first + 600))
        }
        assertTrue(
            "build.gradle.kts does not fail the build when keystore.properties is missing: an " +
                "accidentally unsigned release APK is indistinguishable from a good one until " +
                "someone tries to install it",
            failureSites.isNotEmpty(),
        )
        assertTrue(
            "the missing-keystore failure must name keystore.properties so the human knows which " +
                "file to restore, but the messages found are: $failureMessages",
            failureMessages.any { it.contains("keystore.properties") },
        )
    }

    @Test
    fun `the keystore and its credentials can never be committed`() {
        val patterns = gitignoreText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        assertTrue(
            "Ereader/.gitignore has no pattern covering keystore.properties: the signing " +
                "credentials would be committable (M7a/T1). Lines were: $patterns",
            patterns.any { it == "keystore.properties" || it == "/keystore.properties" },
        )
        assertTrue(
            "Ereader/.gitignore has no pattern covering the keystore/ directory: the release " +
                "signing key would be committable (M7a/T1). Lines were: $patterns",
            patterns.any { it == "keystore/" || it == "/keystore/" || it == "keystore" || it == "/keystore" },
        )
    }

    private fun read(file: File): String {
        assertTrue("expected $file at ${file.absolutePath}", file.exists())
        return file.readText()
    }

    /** The body of the first `name {` block in [text], or empty when there is no such block. */
    private fun blockBodyOrEmpty(text: String, name: String): String =
        if (text.contains("$name {")) blockBody(text, name) else ""

    /** The body of the first `name {` block in [text], with nested blocks intact. */
    private fun blockBody(text: String, name: String): String {
        val start = text.indexOf("$name {")
        assertTrue("no `$name {` block found in the build script", start >= 0)
        val open = text.indexOf('{', start)
        var depth = 0
        var index = open
        while (index < text.length) {
            when (text[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(open + 1, index)
                }
            }
            index++
        }
        throw AssertionError("unbalanced braces in the `$name {` block")
    }

    private companion object {
        /** `throw GradleException("...")` / `error("...")`: the two ways this script fails a build. */
        val FailingStatement = Regex("""(?:GradleException|error)\(""")
    }
}
