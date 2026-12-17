plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.ksp) apply false
    alias(libs.plugins.hilt) apply false
}


// Legacy Android libraries bundled from SmartTube predate AGP 8 and declare their
// namespace in the manifest. Supply that namespace before AGP validates each module.
subprojects {
    plugins.withId("com.android.library") {
        val androidExtension = extensions.findByName("android")
        if (androidExtension != null) {
            val namespaceGetter = androidExtension.javaClass.methods.firstOrNull {
                it.name == "getNamespace" && it.parameterCount == 0
            }
            val currentNamespace = runCatching { namespaceGetter?.invoke(androidExtension) as? String }.getOrNull()
            if (currentNamespace.isNullOrBlank()) {
                val manifest = file("src/main/AndroidManifest.xml")
                if (manifest.isFile) {
                    val packageName = Regex("""package\\s*=\\s*["']([^"']+)["']""")
                        .find(manifest.readText())
                        ?.groupValues
                        ?.get(1)
                    if (!packageName.isNullOrBlank()) {
                        androidExtension.javaClass.methods.firstOrNull {
                            it.name == "setNamespace" && it.parameterCount == 1
                        }?.invoke(androidExtension, packageName)
                    }
                }
            }
            // AGP 8 disables generated BuildConfig in libraries by default.
            val buildFeatures = runCatching {
                androidExtension.javaClass.methods.firstOrNull {
                    it.name == "getBuildFeatures" && it.parameterCount == 0
                }?.invoke(androidExtension)
            }.getOrNull()
            buildFeatures?.javaClass?.methods?.firstOrNull {
                it.name == "setBuildConfig" && it.parameterCount == 1
            }?.invoke(buildFeatures, true)
        }
    }
}
