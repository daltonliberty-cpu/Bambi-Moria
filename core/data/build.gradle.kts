import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.hilt)
}

val moriaLocalProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val moriaMaterialB64 = System.getenv("MORIA_AES_MATERIAL_B64")
    ?.takeIf { it.isNotBlank() }
    ?: moriaLocalProps.getProperty("moriaAesMaterialB64", "").trim()

android {
    namespace = "com.shieldstream.tv.data"
    compileSdk = 35

    defaultConfig {
        minSdk = 21
        buildConfigField(
            "String",
            "MORIA_AES_MATERIAL_B64",
            "\"${moriaMaterialB64.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:domain"))
    implementation(project(":core:network"))

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp) // subtítulos externos
    implementation(libs.okhttp.dnsoverhttps) // DNS de respaldo para webs de subtítulos
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.security.crypto)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20240303")
}
