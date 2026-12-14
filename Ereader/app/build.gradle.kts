import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// --- Release signing material (M7a/T1, S1) ---------------------------------------------------
// The APK is distributed as a GitHub Releases download, so the release build type is signed with
// the owner's release key. The keystore and these credentials are gitignored (Ereader/.gitignore)
// and live in the owner's password manager; they never enter version control.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "dev.carlos.ereader"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "dev.carlos.ereader"
        minSdk = 26
        targetSdk = 37
        versionCode = 3
        versionName = "0.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Declared ahead of the build-type block because release binds to it by name.
    signingConfigs {
        // Only created when the credentials exist: they are gitignored, so a fresh clone must still
        // configure, build debug, and run the unit tests. A release build without them fails in
        // `verifyReleaseKeystore` instead of producing an unsigned artifact.
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Release is the ONLY signed build type (M7a/T1). The APK ships as a GitHub Releases
            // download, so it must carry the release key: an unsigned APK does not install, and a
            // debug-signed one cannot be upgraded by the next release (different signature =>
            // "App not installed"; the M6 backup/restore JSON is the migration path).
            signingConfig = signingConfigs.findByName("release")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        // Mandatory for Readium 3.x (M4/L3-a): it uses java.time / java.util.stream APIs that
        // minSdk 26 does not fully expose, so core library desugaring backports them.
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
    }
}

// Room schema exports go to version control: they make DB migrations reviewable (M6+).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// A release build without keystore.properties must FAIL, never succeed unsigned: AGP's fallback is
// only a warning plus an `app-release-unsigned.apk` that looks like a release, uploads like a
// release, and cannot be installed. The human would learn it from a stranger who tried to sideload
// it, so the build refuses to package instead. Debug builds and tests stay unaffected.
val verifyReleaseKeystore = tasks.register("verifyReleaseKeystore") {
    group = "verification"
    description = "Fails a release build when keystore.properties (release signing) is missing."
    // Captured as locals: a task action may not hold a reference to the build script object, or the
    // configuration cache refuses to store the build.
    val keystoreFile = keystorePropertiesFile
    val declaredStoreFile = keystoreProperties.getProperty("storeFile")
    val keyFile = if (declaredStoreFile != null) rootProject.file(declaredStoreFile) else null
    doFirst {
        if (!keystoreFile.exists()) {
            throw GradleException(
                "Missing ${keystoreFile.absolutePath}: the release build type is signed, so a " +
                    "release APK must never be produced unsigned. Restore keystore.properties " +
                    "(storeFile, storePassword, keyAlias, keyPassword) and the release .jks it names " +
                    "from the password manager backup.",
            )
        }
        if (keyFile != null && !keyFile.exists()) {
            throw GradleException(
                "Missing ${keyFile.path} (named by keystore.properties storeFile): the release " +
                    "build type is signed, so a release APK must never be produced unsigned. " +
                    "Restore the release keystore from the password manager backup.",
            )
        }
    }
}

listOf("assembleRelease", "bundleRelease", "installRelease").forEach { releaseTask ->
    tasks.matching { it.name == releaseTask }.configureEach { dependsOn(verifyReleaseKeystore) }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.documentfile)
    // EPUB engine (M4). Pinned, not BOM-managed: Readium publishes no BOM.
    implementation(libs.readium.shared)
    implementation(libs.readium.streamer)
    implementation(libs.readium.navigator)
    implementation(libs.readium.navigator.web.reflowable)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    // Real-SQLite migration probes (M6/T9, Risk item 1): JVM-only, never packaged in the APK.
    testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}