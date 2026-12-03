import java.util.zip.ZipFile

plugins {
    id("gimi.android.application")
    id("gimi.android.compose")
}

android {
    namespace = "github.ponyhuang.gimi.environment.runtime"
    defaultConfig {
        applicationId = "github.ponyhuang.gimi.environment.runtime"
        manifestPlaceholders["runtimePermission"] = "github.ponyhuang.gimi.environment.ACCESS_RUNTIME"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures.buildConfig = true
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    packaging.jniLibs.useLegacyPackaging = true
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("generated/runtimeJni").get().asFile)
    testOptions.unitTests.isIncludeAndroidResources = true
    signingConfigs {
        create("release") {
            // 与主 App 使用同一发布密钥，保证签名权限通信及组件覆盖更新可用。
            val storeFilePath = providers.gradleProperty("releaseStoreFile").orNull
            if (storeFilePath != null) {
                storeFile = file(storeFilePath)
                storePassword = providers.gradleProperty("releaseStorePassword").orNull
                keyAlias = providers.gradleProperty("releaseKeyAlias").orNull
                keyPassword = providers.gradleProperty("releaseKeyPassword").orNull
            }
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["runtimePermission"] = "github.ponyhuang.gimi.environment.ACCESS_RUNTIME.debug"
        }
        release {
            signingConfig = when {
                providers.gradleProperty("releaseStoreFile").isPresent -> signingConfigs.getByName("release")
                providers.gradleProperty("android.injected.signing.store.file").isPresent -> null
                else -> signingConfigs.getByName("debug")
            }
        }
    }
}

val prepareRuntime by tasks.registering(Exec::class) {
    inputs.file("prepare_native.py")
    outputs.dir(layout.buildDirectory.dir("generated/runtimeJni"))
    commandLine(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
        "prepare_native.py", layout.buildDirectory.dir("generated/runtimeJni/arm64-v8a").get().asFile.absolutePath)
}
tasks.named("preBuild") { dependsOn(prepareRuntime) }

val termuxEmulatorAar by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
// 只保留上游 Java 字节码，JNI 由同版本源码用本项目的 NDK 构建。
abstract class ExtractTermuxClasses : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val aar: ConfigurableFileCollection

    @get:OutputFile
    abstract val jar: RegularFileProperty

    @TaskAction
    fun extract() {
        val output = jar.get().asFile
        output.parentFile.mkdirs()
        ZipFile(aar.singleFile).use { archive ->
            val classes = requireNotNull(archive.getEntry("classes.jar"))
            archive.getInputStream(classes).use { input ->
                output.outputStream().use { input.copyTo(it) }
            }
        }
    }
}

val extractTermuxClasses by tasks.registering(ExtractTermuxClasses::class) {
    aar.from(termuxEmulatorAar)
    jar.set(layout.buildDirectory.file("generated/termux/terminal-emulator.jar"))
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:security"))
    implementation(project(":domain:environment"))
    implementation(project(":domain:skills"))
    implementation(libs.commons.compress)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.runtime.saveable)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.termux.terminal.view) {
        exclude(group = "com.termux.termux-app", module = "terminal-emulator")
    }
    termuxEmulatorAar(libs.termux.terminal.emulator)
    implementation(files(extractTermuxClasses.flatMap { it.jar }))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
