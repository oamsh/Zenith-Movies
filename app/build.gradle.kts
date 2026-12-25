import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun loadPropertiesIfPresent(relativePath: String): Properties = Properties().apply {
    val target = rootProject.file(relativePath)
    if (target.isFile) {
        target.inputStream().use { load(it) }
    }
}

val localProps = loadPropertiesIfPresent("local.properties")
val secretsProps = loadPropertiesIfPresent("secrets.properties")
val keystoreProps = loadPropertiesIfPresent("keystore.properties")
val versionProps = loadPropertiesIfPresent("version.properties")

fun resolveConfigValue(key: String, defaultValue: String = ""): String {
    val gradleProp = providers.gradleProperty(key).orNull
    val envProp = providers.environmentVariable(key).orNull
    return (gradleProp?.takeIf { it.isNotBlank() }
        ?: envProp?.takeIf { it.isNotBlank() }
        ?: secretsProps.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: defaultValue).trim()
}

fun quoteForBuildConfig(value: String): String {
    val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$escaped\""
}

val resolvedVersionCode = (
    providers.gradleProperty("APP_VERSION_CODE").orNull
        ?: providers.environmentVariable("APP_VERSION_CODE").orNull
        ?: versionProps.getProperty("VERSION_CODE")
        ?: "1"
    ).trim().toIntOrNull()?.coerceAtLeast(1) ?: 1

val resolvedVersionName = (
    providers.gradleProperty("APP_VERSION_NAME").orNull
        ?: providers.environmentVariable("APP_VERSION_NAME").orNull
        ?: versionProps.getProperty("VERSION_NAME")
        ?: "1.0"
    ).trim().ifBlank { "1.0" }

val tmdbApiKey = resolveConfigValue("TMDB_API_KEY")
val otaManifestUrl = resolveConfigValue(
    "OTA_MANIFEST_URL",
    "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/update.json"
)
val remoteConfigUrl = resolveConfigValue(
    "REMOTE_CONFIG_URL",
    "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/remote-config.json"
)
val remoteProvidersManifestUrl = resolveConfigValue(
    "REMOTE_PROVIDERS_MANIFEST_URL",
    "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/providers-manifest.json"
)

val releaseStorePath = resolveConfigValue(
    "ANDROID_KEYSTORE_PATH",
    keystoreProps.getProperty("storeFile", "")
)
val releaseStorePassword = resolveConfigValue(
    "ANDROID_KEYSTORE_PASSWORD",
    keystoreProps.getProperty("storePassword", "")
)
val releaseKeyAlias = resolveConfigValue(
    "ANDROID_KEY_ALIAS",
    keystoreProps.getProperty("keyAlias", "")
)
val releaseKeyPassword = resolveConfigValue(
    "ANDROID_KEY_PASSWORD",
    keystoreProps.getProperty("keyPassword", "")
)
val hasReleaseSigning = releaseStorePath.isNotBlank() &&
    releaseStorePassword.isNotBlank() &&
    releaseKeyAlias.isNotBlank() &&
    releaseKeyPassword.isNotBlank() &&
    rootProject.file(releaseStorePath).let { it.isFile || file(releaseStorePath).isFile }

android {
    namespace = "com.oam.zenithmovies"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.oam.zenithmovies"
        minSdk = 24
        targetSdk = 36
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "TMDB_API_KEY", quoteForBuildConfig(tmdbApiKey))
        buildConfigField("String", "OTA_MANIFEST_URL", quoteForBuildConfig(otaManifestUrl))
        buildConfigField("String", "REMOTE_CONFIG_URL", quoteForBuildConfig(remoteConfigUrl))
        buildConfigField("String", "REMOTE_PROVIDERS_MANIFEST_URL", quoteForBuildConfig(remoteProvidersManifestUrl))
        buildConfigField("String", "GITHUB_REPO_URL", quoteForBuildConfig("https://github.com/oamsh/Zenith-Movies"))

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                val resolvedFile = rootProject.file(releaseStorePath).takeIf { it.isFile }
                    ?: file(releaseStorePath)
                storeFile = resolvedFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.work.runtime.ktx)

    // Media3 (ExoPlayer)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.effect)
    implementation(libs.media3.ui)
    implementation(libs.media3.common)
    implementation(libs.media3.datasource)
    implementation(libs.media3.datasource.okhttp)
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")

    // Network & Web
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.gson)

    // Image loading & Coroutines
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.jsoup)

    // Google ML Kit On-Device Translation
    implementation("com.google.mlkit:translate:17.0.3")

    // Third-Party Icon Library: Tabler Icons for Jetpack Compose
    implementation("br.com.devsrsouza.compose.icons:tabler-icons-android:1.1.1")

    // Authentic iOS 26 Liquid Glass Optical Refraction & Lens Effects
    implementation(libs.backdrop)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
