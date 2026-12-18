plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.hilt)
}

import java.util.Properties

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val seedKeys: Boolean = localProps.getProperty("seedKeys")?.trim()?.lowercase() != "false"
fun seed(name: String): String = if (seedKeys) localProps.getProperty(name) ?: "" else ""
val rdToken: String = seed("rdToken")
val subdlApiKey: String = seed("subdlApiKey")
val tmdbApiKey: String = System.getenv("TMDB_API_KEY")?.trim()?.takeIf { it.isNotEmpty() } ?: seed("tmdbApiKey")
val traktClientId: String = localProps.getProperty("traktClientId")?.trim() ?: ""
val traktClientSecret: String = localProps.getProperty("traktClientSecret")?.trim() ?: ""
val traktRedirectUri: String = localProps.getProperty("traktRedirectUri")?.trim() ?: "urn:ietf:wg:oauth:2.0:oob"

android {
    namespace = "com.shieldstream.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dalton.tv"
        // SmartTube is embedded as a library; select its stable source flavor.
        missingDimensionStrategy("default", "ststable")
        minSdk = 21
        targetSdk = 35
        versionCode = 101
        versionName = "101"
        manifestPlaceholders["appLabel"] = "@string/app_name"

        buildConfigField("String", "RD_TOKEN", "\"$rdToken\"")
        buildConfigField("String", "SUBDL_API_KEY", "\"$subdlApiKey\"")
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbApiKey\"")
        buildConfigField("String", "TRAKT_CLIENT_ID", "\"$traktClientId\"")
        buildConfigField("String", "TRAKT_CLIENT_SECRET", "\"$traktClientSecret\"")
        buildConfigField("String", "TRAKT_REDIRECT_URI", "\"$traktRedirectUri\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file(System.getenv("RELEASE_KEYSTORE_PATH") ?: (localProps.getProperty("releaseStoreFile") ?: "keystore/butaca.keystore"))
            storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD") ?: (localProps.getProperty("releaseStorePassword") ?: "android")
            keyAlias = System.getenv("RELEASE_KEY_ALIAS") ?: (localProps.getProperty("releaseKeyAlias") ?: "androiddebugkey")
            keyPassword = System.getenv("RELEASE_KEY_PASSWORD") ?: (localProps.getProperty("releaseKeyPassword") ?: "android")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".iptvmod19"
            versionNameSuffix = "-mod19-pruebas"
            manifestPlaceholders["appLabel"] = "D+ IPTV Mod. 19 (pruebas)"
        }
        release {
            manifestPlaceholders["appLabel"] = "D+ Release 101"
            versionNameSuffix = ""
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:domain"))
    implementation(project(":core:network"))
    implementation(project(":core:data"))
    implementation(project(":core:media"))
    implementation(project(":core:ui"))
    implementation(project(":feature:home"))
    implementation(project(":feature:details"))
    implementation(project(":feature:player"))
    implementation(project(":feature:settings"))
    implementation(project(":smarttube"))

    // Solo para la prueba aislada del motor ExoPlayer de SmartTube (no entra en release).
    debugImplementation(project(":exoplayer-library-core"))
    debugImplementation(project(":exoplayer-library-ui"))
    debugImplementation(project(":exoplayer-library-hls"))
    debugImplementation(project(":exoplayer-library-dash"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.core.ktx)
    implementation("androidx.multidex:multidex:2.0.1")
    implementation("androidx.work:work-runtime:2.9.1")
    implementation(libs.coil)
    implementation(files("libs/media3-decoder-av1-1.6.0.aar"))
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
