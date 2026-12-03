plugins { id("gimi.android.library"); id("gimi.android.hilt") }
android {
    namespace = "github.ponyhuang.gimi.data.environment"
    buildFeatures.buildConfig = true

    val runtimePackage = "github.ponyhuang.gimi.environment.runtime"
    val runtimePermission = "github.ponyhuang.gimi.environment.ACCESS_RUNTIME"
    defaultConfig {
        buildConfigField("String", "RUNTIME_PACKAGE", "\"$runtimePackage\"")
        manifestPlaceholders["runtimePackage"] = runtimePackage
        manifestPlaceholders["runtimePermission"] = runtimePermission
    }
    buildTypes {
        debug {
            buildConfigField("String", "RUNTIME_PACKAGE", "\"$runtimePackage.debug\"")
            manifestPlaceholders["runtimePackage"] = "$runtimePackage.debug"
            manifestPlaceholders["runtimePermission"] = "$runtimePermission.debug"
        }
    }
}
dependencies {
    implementation(project(":core:storage"))
    implementation(project(":domain:workfiles"))
    implementation(project(":domain:environment"))
    implementation(project(":domain:skills"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
}
