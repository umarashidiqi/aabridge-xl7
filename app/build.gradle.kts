import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/** Release signing comes from the gitignored keystore.properties. Without it, release builds come out unsigned. */
val releaseKeys = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }
}

/**
 * CI hands the values over as secrets, and a secret copied with a trailing newline is still a
 * "valid" string that fails much later with a confusing keytool error. Trim, then treat empty as
 * absent so a half-configured key falls back to an unsigned build instead of a broken one.
 */
fun ciEnv(name: String): String? = System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }

/**
 * The same release key, handed to CI base64-encoded.
 *
 * It has to be *this* key: Android refuses to install a release APK over an existing one signed
 * by a different certificate (INSTALL_FAILED_UPDATE_INCOMPATIBLE), so a CI-only key would break
 * every update for everyone. When the secret isn't configured the release build still runs -- it
 * just comes out unsigned, which still proves R8 and the shrinker are happy.
 */
val ciKeystore: File? = ciEnv("AABRIDGE_KEYSTORE_BASE64")?.let { encoded ->
    File(rootProject.layout.buildDirectory.get().asFile, "ci-release.keystore").apply {
        if (!isFile || length() == 0L) {
            parentFile?.mkdirs()
            writeBytes(Base64.getMimeDecoder().decode(encoded))
        }
    }
}

/** `-PversionCode=…` / `-PversionName=…` let CI stamp a release without editing this file. */
val versionCodeOverride = providers.gradleProperty("versionCode").orNull?.toIntOrNull()
val versionNameOverride = providers.gradleProperty("versionName").orNull

/**
 * Where the in-app update check looks for releases.
 *
 * Build-time values, not constants, so moving the project to another repository does not need a new
 * APK: CI passes `-PupdateOwner=… -PupdateRepo=…`, or a fork's own workflow does. The default is
 * this repository, because that is where the APKs are published from.
 */
val updateOwner: String = providers.gradleProperty("updateOwner").orNull?.takeIf { it.isNotBlank() } ?: "umarashidiqi"
val updateRepo: String = providers.gradleProperty("updateRepo").orNull?.takeIf { it.isNotBlank() } ?: "aabridge-xl7"

/**
 * The donation Worker (server/donation-worker) and the public key its unlock tokens verify against
 * (tools/donation-keys.mjs). A blank API leaves the donation gate off, so a build made before the
 * Worker exists never locks anyone out.
 */
val donationApi: String = providers.gradleProperty("donationApi").orNull
    ?: "https://aabridge-xl7-donation.aabridge-xl7-donation-worker.workers.dev"
val donationPubkey: String = providers.gradleProperty("donationPubkey").orNull
    ?: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEkL7pi2USXpYWTKUKyU8qa+e0KNVlFmo+kDUaSwyhs4Z9foftpIG+8ZTKJUpCrvRsHPl3GX7JKytooM+3rSRfgw=="

/**
 * Stamped into BuildConfig and into the release tag, so both come from one place.
 * Bump the fallback here when cutting a release by hand.
 */
val appVersionCode: Int = versionCodeOverride ?: 41
val appVersionName: String = versionNameOverride ?: "2.1.0"

/** Short commit this build was made from, written to the diagnostic log. */
fun gitSha(): String = runCatching {
    providers.exec { commandLine("git", "rev-parse", "--short=10", "HEAD") }.standardOutput.asText.get().trim()
}.getOrDefault("unknown")

android {
    namespace = "dev.caraalink"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.alimorgaan.aabridge"
        minSdk = 29
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "GIT_SHA", "\"${gitSha()}\"")
        buildConfigField("String", "UPDATE_OWNER", "\"$updateOwner\"")
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
        buildConfigField("String", "DONATION_API", "\"$donationApi\"")
        buildConfigField("String", "DONATION_PUBKEY", "\"$donationPubkey\"")
    }

    buildFeatures {
        aidl = true
        buildConfig = true
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    signingConfigs {
        // Committed on purpose (see .gitignore) so every debug build --
        // local, CI, anyone's machine -- signs with the same key. Without
        // this, each environment's auto-generated ~/.android/debug.keystore
        // differs, so swapping a locally-built APK for a CI-built one (or
        // vice versa) fails to install with INSTALL_FAILED_UPDATE_INCOMPATIBLE.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeys != null) create("release") {
            storeFile = file(releaseKeys.getProperty("storeFile"))
            storePassword = releaseKeys.getProperty("storePassword")
            keyAlias = releaseKeys.getProperty("keyAlias")
            keyPassword = releaseKeys.getProperty("keyPassword")
        } else if (ciKeystore != null) create("release") {
            storeFile = ciKeystore
            storePassword = ciEnv("AABRIDGE_KEYSTORE_PASSWORD")
            keyAlias = ciEnv("AABRIDGE_KEY_ALIAS")
            keyPassword = ciEnv("AABRIDGE_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            // The shipped APK is downloaded by strangers over GitHub Releases, so symbol names and
            // dead code go: ~40% smaller, and the resources a user can't reach are stripped too.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            // Faster incremental builds during development; R8 for release only.
            isMinifyEnabled = false
            // -PdebugSuffix=.test installs a debug build next to the release one, e.g. on a phone
            // that runs the real app, so testing never wipes its setup or donation.
            providers.gradleProperty("debugSuffix").orNull?.let { applicationIdSuffix = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

/**
 * Prints `versionName versionCode` on one line for CI, so the release tag, the APK and
 * BuildConfig.VERSION_NAME can never disagree.
 */
tasks.register("printVersion") {
    doLast { println("$appVersionName $appVersionCode") }
}

/**
 * The release notes in docs/ go into the APK as assets/changelog/, so Settings › Riwayat perubahan
 * reads the same text the GitHub release shows, offline.
 */
val changelogAssets = layout.buildDirectory.dir("generated/changelogAssets")
val copyChangelog = tasks.register<Copy>("copyChangelog") {
    from(rootProject.layout.projectDirectory.dir("docs")) { include("release-notes-*.md") }
    into(changelogAssets.map { it.dir("changelog") })
}
android.sourceSets.getByName("main").assets.srcDir(changelogAssets)
tasks.named("preBuild") { dependsOn(copyChangelog) }

dependencies {
    implementation(project(":protocol"))
    // The phone's own Wireless debugging, to start the car apps' shell service (appdisplay/).
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    // The self-signed certificate adbd pairs with (appdisplay/LocalAdb.kt); libadb's own version.
    implementation("org.bouncycastle:bcprov-jdk15to18:1.81")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    // QRIS codes from BorderPay drawn on the donate screen (core only, no camera or UI).
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.material:material:1.12.0")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.0")
    // Radio: an Android Auto media app inside AA Bridge. 1.4.x is the last line that builds on compileSdk 34.
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.11.0")
    // android.jar's org.json is a stub that throws; the radio parser is tested on the real one.
    testImplementation("org.json:json:20240303")
    // XmlPullParser for the podcast RSS parser off-device (Android ships its own).
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}
