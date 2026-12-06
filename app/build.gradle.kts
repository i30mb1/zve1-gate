import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.chaquopy)
}

android {
    namespace = "n7.zvegate"
    compileSdk {
        version = release(37)
    }

    // -Pexperimental: a test build for one's own camera with the kit's untested states (never released); debuggable, so the
    // kit's camera_private logs can be pulled with run-as
    val experimental = providers.gradleProperty("experimental").isPresent

    defaultConfig {
        applicationId = "n7.zvegate"
        minSdk = 31
        targetSdk = 37
        versionCode = 6
        versionName = "0.4.2"
        buildConfigField("boolean", "EXPERIMENTAL", experimental.toString())
        if (experimental) versionNameSuffix = "-exp"
        // Phones with a USB host are arm64; x86_64 only adds 15 MB for emulators. -PwithX86 adds it back for an x86_64 emulator.
        ndk {
            abiFilters += listOf("arm64-v8a") + if (providers.gradleProperty("withX86").isPresent) listOf("x86_64") else emptyList()
        }
    }

    // The APK people download is signed with the upload key from ~/.gradle/gradle.properties (n7.upload.*, or the shared
    // kcal.upload.*), so every release installs over the one before. Without it a release falls back to the debug key.
    fun uploadProp(name: String): String? =
        providers.gradleProperty("n7.upload.$name").orNull ?: providers.gradleProperty("kcal.upload.$name").orNull
    val uploadStore = uploadProp("storeFile")
    signingConfigs {
        if (uploadStore != null) {
            create("upload") {
                storeFile = file(uploadStore)
                storePassword = uploadProp("storePassword")
                keyAlias = uploadProp("keyAlias")
                keyPassword = uploadProp("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
            isDebuggable = experimental
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    // Native libraries compressed in the APK: the download is about a third of their size (Android unpacks them on install).
    packaging {
        jniLibs.useLegacyPackaging = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(17)
    }
}

chaquopy {
    defaultConfig {
        version = "3.14"
    }
}

// The open-gate kit (windows/tools of ArcaneLantern/zve1-open-gate-test) goes into the APK as assets/kit.zip, as it is in
// that checkout at build time: update the checkout, rebuild, and the app carries the new steps. The app's own Python
// (src/main/python) only bridges USB and runs the kit's zv_apply.py / zv_run.py; it does not change a file of the kit.
abstract class KitZipTask : DefaultTask() {
    @get:InputDirectory
    abstract val kitDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun zip() {
        val src = kitDir.get().asFile
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        val files = src.walkTopDown()
            .filter { it.isFile && "__pycache__" !in it.path && !it.name.endsWith(".pyc") }
            .sortedBy { it.relativeTo(src).invariantSeparatorsPath }
            .toList()
        val md = MessageDigest.getInstance("SHA-256")
        ZipOutputStream(out.resolve("kit.zip").outputStream().buffered()).use { zip ->
            for (f in files) {
                val name = "tools/" + f.relativeTo(src).invariantSeparatorsPath
                val bytes = f.readBytes()
                md.update(name.toByteArray()); md.update(bytes)
                zip.putNextEntry(ZipEntry(name).apply { time = 0 })
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        out.resolve("kit.sha256").writeText(md.digest().joinToString("") { "%02x".format(it) })
    }
}

val kitZip = tasks.register<KitZipTask>("kitZip") {
    kitDir.set(rootProject.layout.projectDirectory.dir(providers.gradleProperty("kitDir").get()))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(kitZip, KitZipTask::outputDir)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
