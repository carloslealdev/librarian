package dev.carlos.ereader.build

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tripwires for the crash-reporting decision (M6/T14, S13, PRD R34 "Crash reporting in release
 * builds only (e.g. Sentry/Crashlytics)").
 *
 * The decision (user, 2026-12-10) is Android vitals / Play Console with NO third-party SDK. That
 * makes the feature mostly a *non-feature*, which is exactly why it needs pins: the value of the
 * choice is the privacy posture it buys, and a posture that nothing enforces is a posture one
 * dependency bump can silently delete.
 *
 * What the pins encode:
 *
 * - **Crash reporting is delivered by Google Play, not by the app.** Android vitals is collected
 *   by the Play Store for Play-distributed builds, so "release builds only" holds structurally: a
 *   debug or sideloaded APK reports nothing and needs no runtime gate.
 * - **No third-party crash or telemetry SDK.** Adding one is not a dependency bump, it is a
 *   privacy, Data Safety (M7/R27) and privacy-policy (M7/R33) change made under the radar. The
 *   deny-list covers the SDKs the spec names plus the ones that ship the same class of data.
 * - **No permissions at all.** The app is a fully offline reader. Its zero-permission manifest is
 *   what makes "the app collects no data" true rather than merely asserted: without INTERNET no
 *   process of ours can send anything anywhere. This test is the tripwire that keeps that claim
 *   honest, so it fails loudly the day a network-capable SDK arrives.
 * - **No INTERNET in the MERGED manifest.** The first draft of this test read only
 *   `src/main/AndroidManifest.xml` and was blind: the merged output already carries
 *   `ACCESS_NETWORK_STATE` and `WAKE_LOCK`, contributed by `androidx.media3:media3-exoplayer`
 *   (a transitive dependency of the Readium navigator). INTERNET happens to be absent today,
 *   which is a coincidence of the dependency set, not a guarantee — so the load-bearing check is
 *   the merged artifact, the one the OS actually reads. A `tools:node="remove"` directive was
 *   tried and DISCARDED: this AGP's manifest merger reports it as REJECTED and the permission
 *   still merges in, so it would have been decoration.
 * - **Release stays minified and non-debuggable.** Play Console deobfuscates crash stacks with
 *   the mapping file that the minified release build produces. Turning R8 off, marking release
 *   debuggable, or changing the application id does not break the build — it silently degrades
 *   every future crash report to unreadable frames and breaks the Play app identity.
 * - **No handler of our own.** A `Thread.setDefaultUncaughtExceptionHandler` installed by the app
 *   would compete with the platform reporter and hide crashes instead of reporting them.
 *
 * The files are read from the module directory (the unit test working directory), the same
 * convention as [VersionCatalogContractTest].
 */
class CrashReportingContractTest {

    private val moduleBuildFile = File("build.gradle.kts")
    private val catalogFile = File("../gradle/libs.versions.toml")
    private val manifestFile = File("src/main/AndroidManifest.xml")
    private val mainSourcesDir = File("src/main/java")

    private val moduleBuildText: String by lazy { read(moduleBuildFile) }
    private val catalogText: String by lazy { read(catalogFile) }
    private val manifestText: String by lazy { read(manifestFile) }

    private val mainSourceFiles: List<File> by lazy {
        assertTrue(
            "main sources not found at ${mainSourcesDir.absolutePath}",
            mainSourcesDir.isDirectory,
        )
        mainSourcesDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun read(file: File): String {
        assertTrue("not found: ${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /**
     * The body of the first `{ ... }` block that follows [header], with braces counted so nested
     * blocks (`buildTypes { release { optimization { ... } } }`) are sliced correctly.
     */
    private fun blockAfter(text: String, header: String): String {
        val start = text.indexOf(header)
        assertTrue("`$header` not found in the build script", start >= 0)
        val open = text.indexOf('{', start)
        assertTrue("`$header` has no block", open >= 0)
        var depth = 0
        for (index in open until text.length) {
            when (text[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(open + 1, index)
                }
            }
        }
        throw AssertionError("unbalanced braces after `$header`")
    }

    private val releaseBlock: String by lazy {
        blockAfter(blockAfter(moduleBuildText, "buildTypes"), "release")
    }

    /** Coordinates and plugin ids that would mean a third-party crash/telemetry SDK ships. */
    private val forbiddenTelemetryMarkers = listOf(
        "firebase-crashlytics",
        "com.google.firebase",
        "google-services",
        "io.sentry",
        "com.bugsnag",
        "com.datadoghq",
        "com.newrelic",
        "com.amplitude",
        "com.mixpanel",
    )

    @Test
    fun `the app ships no third-party crash or telemetry SDK`() {
        val scanned = mapOf(
            "the version catalog" to catalogText,
            "the module build script" to moduleBuildText,
        )
        for ((label, text) in scanned) {
            for (marker in forbiddenTelemetryMarkers) {
                assertFalse(
                    "$label references `$marker`: crash reporting is Android vitals / Play Console " +
                        "only (T14/S13). Adding an SDK changes the privacy posture and the Data " +
                        "Safety answers (M7/R27) — that is a decision, not a dependency bump.",
                    text.contains(marker),
                )
            }
        }
    }

    @Test
    fun `the application sources initialise no reporting client`() {
        for (file in mainSourceFiles) {
            val source = file.readText()
            for (marker in forbiddenTelemetryMarkers) {
                assertFalse(
                    "${file.path} references `$marker`: no reporting client may be initialised " +
                        "in app code (T14/S13).",
                    source.contains(marker),
                )
            }
        }
    }

    @Test
    fun `the manifest requests no permission of its own`() {
        // Comments are stripped first: this file's KDoc and the repository docs legitimately name
        // permissions, and a naive substring check would match its own prose.
        val declarative = manifestText.replace(Regex("(?s)<!--.*?-->"), " ")
        assertFalse(
            "AndroidManifest.xml declares a permission. The app is a fully offline reader and " +
                "requesting nothing is the intent half of the privacy claim (T14/S13, M7/R27).",
            declarative.contains("uses-permission"),
        )
    }

    @Test
    fun `no merged manifest grants the app network access`() {
        // The merged artifact is what the OS reads. Our manifest is only one input: every library
        // contributes, which is how ACCESS_NETWORK_STATE and WAKE_LOCK got here from media3. This
        // walks the build output instead of trusting a fixed path, so an AGP that relocates it
        // produces a readable failure rather than a silent pass.
        val merged = File("build/intermediates")
            .walkTopDown()
            .filter { it.isFile && it.name == "AndroidManifest.xml" && it.path.contains("merged") }
            .toList()
        assertTrue(
            "no merged manifest found under ${File("build/intermediates").absolutePath}: the " +
                "unit test must run after the manifest merge (it does, as a task dependency). " +
                "If AGP moved the output, fix the lookup instead of deleting this check.",
            merged.isNotEmpty(),
        )
        for (file in merged) {
            assertFalse(
                "${file.path} grants android.permission.INTERNET. Crash reporting is delivered by " +
                    "Android vitals / Play Console, so the app must never reach the network: with " +
                    "INTERNET granted, an SDK in any dependency could transmit and the Data Safety " +
                    "answers (M7/R27) would be wrong. (T14/S13)",
                file.readText().contains("android.permission.INTERNET"),
            )
        }
    }

    @Test
    fun `the release build stays minified and non-debuggable`() {
        assertTrue(
            "the release build type no longer enables optimization: the mapping file it produces " +
                "is what lets Play Console deobfuscate crash stacks (T14/S13).",
            releaseBlock.contains("optimization") && releaseBlock.contains("enable = true"),
        )
        val debuggableMarkers = listOf("debuggable = true", "isDebuggable = true")
        for (marker in debuggableMarkers) {
            assertFalse(
                "the release build type sets `$marker`: a debuggable release is rejected by Play " +
                    "and degrades every crash report (T14/S13).",
                releaseBlock.replace(" ", "").contains(marker.replace(" ", "")),
            )
        }
        val minifyOffMarkers = listOf("isMinifyEnabled = false", "minifyEnabled = false")
        for (marker in minifyOffMarkers) {
            assertFalse(
                "the release build type sets `$marker`: without R8 there is no mapping file and " +
                    "crash stacks arrive unreadable (T14/S13).",
                releaseBlock.replace(" ", "").contains(marker.replace(" ", "")),
            )
        }
        assertFalse(
            "the release build type sets an applicationIdSuffix: Play identifies this app by its " +
                "application id, and a suffixed release is a different app (T14/S13).",
            releaseBlock.contains("applicationIdSuffix"),
        )
    }

    @Test
    fun `no uncaught exception handler of our own competes with the platform reporter`() {
        val handlerMarkers = listOf(
            "setDefaultUncaughtExceptionHandler",
            "UncaughtExceptionHandler",
        )
        for (file in mainSourceFiles) {
            val source = file.readText()
            for (marker in handlerMarkers) {
                assertFalse(
                    "${file.path} installs `$marker`: a handler of our own would swallow crashes " +
                        "before the platform reports them (T14/S13).",
                    source.contains(marker),
                )
            }
        }
    }
}
