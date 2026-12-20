import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Version code rule (same as Earshot and ChargeWatt): MAJOR*1,000,000 + MINOR*10,000 + PATCH*100 + n,
// n = beta number (1-98) or 99 for stable. v1.2.0-beta.1 = 1020001, v1.2.0 = 1020099.
fun versionCodeOf(tag: String): Int? {
    val m = Regex("""^v?(\d+)\.(\d+)(?:\.(\d+))?(?:-beta\.(\d+))?$""").matchEntire(tag) ?: return null
    val (major, minor, patch, beta) = m.destructured
    val n = if (beta.isEmpty()) 99 else beta.toInt()
    return major.toInt() * 1_000_000 + minor.toInt() * 10_000 + (patch.ifEmpty { "0" }).toInt() * 100 + n
}

// CI sets MATCHDAY_VERSION_NAME/CODE from the tag. A local build is "latest tag + 1", so it installs
// over the last release, and the next release (always a higher code) installs over it.
val latestTag: String = providers.exec {
    commandLine("git", "describe", "--tags", "--abbrev=0", "--match", "v*")
    isIgnoreExitValue = true
}.standardOutput.asText.get().trim()
val ciName: String? = System.getenv("MATCHDAY_VERSION_NAME")?.takeIf { it.isNotBlank() }
val ciCode: Int? = System.getenv("MATCHDAY_VERSION_CODE")?.toIntOrNull()
// No tag yet: 0.9.x territory, below the first release (v1.0.0-beta.1 = 1000001).
val localCode: Int = (versionCodeOf(latestTag) ?: 999_999) + 1

// Release signing. CI: MATCHDAY_KEYSTORE_FILE + passwords. On the VM: local.properties
// matchday.signing=<path to keystore.properties> (kept outside the repo, in C:\dev\matchday-keys).
// With a key, debug builds are signed with it too, so tray installs and hub updates share one signature.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val signingProps: Properties? = localProps.getProperty("matchday.signing")?.let { path ->
    val f = file(path)
    if (f.exists()) Properties().apply { f.inputStream().use { load(it) } } else null
}
fun secret(env: String, prop: String): String? =
    System.getenv(env)?.trim()?.takeIf { it.isNotEmpty() } ?: signingProps?.getProperty(prop)?.trim()
val keystorePath: String? = secret("MATCHDAY_KEYSTORE_FILE", "storeFile")

android {
    namespace = "com.serena.matchday"
    // Compose 1.13 / Coil 3.6 / core 1.19 / lifecycle 2.11 need compileSdk 37.1+ (as in Earshot).
    // targetSdk stays 36.
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.serena.matchday"
        minSdk = 26
        targetSdk = 36
        versionCode = ciCode ?: localCode
        versionName = ciName ?: ((latestTag.removePrefix("v").ifEmpty { "0.9" }) + "+dev")
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = secret("MATCHDAY_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = secret("MATCHDAY_KEY_ALIAS", "keyAlias")
                keyPassword = secret("MATCHDAY_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        debug {
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // The services table has one copy: data/services.json at the repo root. The app downloads the
    // latest from GitHub and falls back to this bundled copy.
    sourceSets.getByName("main").assets.directories.add(rootProject.file("data").path)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.adaptive)
    implementation(libs.adaptive.layout)
    implementation(libs.adaptive.navigation)
    implementation(libs.work.runtime.ktx)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.svg)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
