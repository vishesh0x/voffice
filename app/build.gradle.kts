import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import com.android.build.api.variant.FilterConfiguration

// Copies every APK of a variant to build/outputs/named/<variant>/ as Documents-v<version>[-play]-<abi>[-debug].apk
// (arm64-v8a, armeabi-v7a, x64 for x86_64, x86, universal), so the files are recognisable without opening the folder AGP writes them to.
abstract class NameApksTask : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val apkFolder: DirectoryProperty
    @get:Internal abstract val builtArtifactsLoader: Property<BuiltArtifactsLoader>
    @get:Input abstract val baseName: Property<String>
    @get:Input abstract val suffix: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val built = builtArtifactsLoader.get().load(apkFolder.get()) ?: throw GradleException("No APKs found in ${apkFolder.get().asFile}")
        val dest = outputDir.get().asFile
        dest.deleteRecursively(); dest.mkdirs()
        for (el in built.elements) {
            val file = File(el.outputFile)
            // AGP names split APKs app-<flavour>-<abi>-<type>.apk; check x86_64 before x86 because the second name is a prefix of the first.
            val abi = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86").firstOrNull { file.name.contains("-$it") } ?: "universal"
            val label = if (abi == "x86_64") "x64" else abi
            val target = File(dest, "${baseName.get()}-$label${suffix.get()}.apk")
            file.copyTo(target, overwrite = true)
            logger.lifecycle("APK: ${target.absolutePath}")
        }
    }
}

val appVersion = "1.1.0"

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ABIs and APK layout (see README "Building"):
//   -Pabis=arm64-v8a,armeabi-v7a,x86_64,x86   which CPU architectures to build (default: all four)
//   -Psplits=false                            one APK holding every selected ABI instead of one APK per ABI (F-Droid uses this)
//   -Puniversal=false                         do not also write the extra "universal" APK next to the per-ABI ones
val abiList = ((findProperty("abis") as String?) ?: "arm64-v8a,armeabi-v7a,x86_64,x86").split(",").map { it.trim() }.filter { it.isNotEmpty() }
val splitApks = (findProperty("splits") as String?) != "false"
val universalApk = (findProperty("universal") as String?) != "false"

android {
    namespace = "in.visheshraghuvanshi.documents"
    compileSdk = 37

    defaultConfig {
        applicationId = "in.visheshraghuvanshi.documents"
        minSdk = 29
        targetSdk = 37
        versionCode = 2
        versionName = appVersion
        // OpenCV and ML Kit ship native libraries for 4 ABIs, which is most of the APK size, so by default every ABI gets its own APK
        // (app-foss-arm64-v8a-debug.apk, app-foss-armeabi-v7a-debug.apk, app-foss-x86_64-debug.apk, app-foss-x86-debug.apk, plus a
        // universal one). With -Psplits=false there is a single APK with the selected ABIs. A Play bundle (.aab) is split by the store.
        if (!splitApks) ndk { abiFilters += abiList }
    }
    splits {
        abi {
            isEnable = splitApks
            if (splitApks) {
                reset()
                include(*abiList.toTypedArray())
                isUniversalApk = universalApk
            }
        }
    }

    // "foss" is what F-Droid builds: no proprietary libraries (no ML Kit OCR). "play" adds bundled ML Kit OCR.
    flavorDimensions += "dist"
    productFlavors {
        create("foss") { dimension = "dist" }
        create("play") { dimension = "dist" }
    }
    // F-Droid rejects the encrypted dependency-metadata blob that AGP adds to APKs and bundles by default.
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    testOptions { unitTests { isReturnDefaultValues = true; isIncludeAndroidResources = true } }

    androidResources { generateLocaleConfig = true } // lets Android 13+ show per-app language choices

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        jniLibs.useLegacyPackaging = true // compress native libs inside the APK (smaller download; installs a little larger)
    }
}

// Every per-ABI APK needs its own versionCode (stores and `adb install -r` compare them): base * 10 + ABI number, universal = base * 10.
if (splitApks) {
    val abiNumbers = mapOf("armeabi-v7a" to 1, "arm64-v8a" to 2, "x86" to 3, "x86_64" to 4)
    androidComponents {
        onVariants { variant ->
            variant.outputs.forEach { output ->
                val abi = output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
                output.versionCode.set((output.versionCode.orNull ?: 1) * 10 + (abiNumbers[abi] ?: 0))
            }
        }
    }
}

androidComponents {
    onVariants { variant ->
        val cap = variant.name.replaceFirstChar { it.uppercase() }
        val naming = tasks.register<NameApksTask>("nameApks$cap") {
            apkFolder.set(variant.artifacts.get(SingleArtifact.APK))
            builtArtifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
            baseName.set("Documents-v$appVersion" + if (variant.flavorName == "play") "-play" else "")
            suffix.set(if (variant.buildType == "release") "" else "-${variant.buildType}")
            outputDir.set(layout.buildDirectory.dir("outputs/named/${variant.name}"))
        }
        tasks.matching { it.name == "assemble$cap" }.configureEach { finalizedBy(naming) }
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    // Expressive components (ButtonGroup, FAB menu, floating toolbar, LoadingIndicator, MaterialShapes...) are only in the 1.5 line.
    // The BOM still maps material3 to 1.4.0, so pin it explicitly (the higher version wins).
    implementation("androidx.compose.material3:material3:1.5.0-rc01")
    implementation("androidx.compose.material:material-icons-extended") // trimmed by R8 in release
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("androidx.window:window:1.5.1")                       // fold / posture awareness

    // PDF, image and spreadsheet work runs in the Rust core (rust/); the UniFFI Kotlin bindings call it through JNA.
    implementation("net.java.dev.jna:jna:5.17.0@aar")

    // Scanner: CameraX + bundled (offline) ML Kit OCR
    val camerax = "1.6.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    // proprietary, bundled (offline) models: excluded from the F-Droid (foss) flavour
    "playImplementation"("com.google.mlkit:text-recognition:16.0.1")
    "playImplementation"("com.google.mlkit:text-recognition-devanagari:16.0.1")
    "playImplementation"("com.google.mlkit:text-recognition-chinese:16.0.1")
    "playImplementation"("com.google.mlkit:text-recognition-japanese:16.0.1")
    "playImplementation"("com.google.mlkit:text-recognition-korean:16.0.1")

    testImplementation("junit:junit:4.13.2")
    // Unit tests call the real Rust core on the host: the desktop JNA jar (the app uses the Android AAR) plus the host library that
    // rust/build-android.sh builds for binding generation (rust/target/debug/libdocuments_ffi.so).
    testImplementation("net.java.dev.jna:jna:5.17.0")
    // Robolectric runs Android code (XML parsers, bitmaps, Compose screens) on the JVM; Roborazzi saves screenshots of screens.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test.espresso:espresso-core:3.7.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.80.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.80.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Build both distributions in one go: ./gradlew assembleAllDebug  (or assembleAllRelease).
// Both flavours share one applicationId, so only one of them can be installed on a device at a time.
tasks.register("assembleAllDebug") { group = "build"; dependsOn("assembleFossDebug", "assemblePlayDebug") }
tasks.register("assembleAllRelease") { group = "build"; dependsOn("assembleFossRelease", "assemblePlayRelease") }

// Native core (Rust): builds rust/ for the app's ABIs, generates the Kotlin bindings into src/rust/kotlin/documents/core and puts the
// libraries into src/rust/jniLibs. Needs rustup, cargo-ndk and the Android NDK (see rust/README.md); missing Rust targets are installed.
run {
    val rustAbis = abiList.joinToString(" ")
    val rustDir = rootProject.file("rust")
    val buildRustCore = tasks.register<Exec>("buildRustCore") {
        group = "build"
        description = "Builds the Rust core with cargo-ndk and generates the UniFFI Kotlin bindings"
        workingDir = rustDir
        environment("ABIS", rustAbis)
        commandLine("bash", "build-android.sh")
        inputs.dir(rustDir.resolve("core/src"))
        inputs.dir(rustDir.resolve("ffi/src"))
        inputs.files(rustDir.resolve("Cargo.toml"), rustDir.resolve("Cargo.lock"), rustDir.resolve("ffi/uniffi.toml"), rustDir.resolve("build-android.sh"))
        outputs.dir(layout.projectDirectory.dir("src/rust/jniLibs"))
        outputs.dir(layout.projectDirectory.dir("src/rust/kotlin/documents"))
    }
    tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(buildRustCore) }
    tasks.withType<Test>().configureEach {
        dependsOn(buildRustCore)
        systemProperty("jna.library.path", rustDir.resolve("target/debug").absolutePath)
        // Screenshots: ./gradlew testFossDebugUnitTest -Pshots  writes PNGs to app/build/outputs/roborazzi
        systemProperty("roborazzi.test.record", if (project.hasProperty("shots")) "true" else "false")
        systemProperty("robolectric.graphicsMode", "NATIVE")
        maxHeapSize = "3g"
        // UniFFI's Android cleaner uses android.system.SystemCleaner (API 34+); Robolectric implements it with a JDK-internal class.
        jvmArgs("--add-exports=java.base/jdk.internal.ref=ALL-UNNAMED", "--add-opens=java.base/jdk.internal.ref=ALL-UNNAMED")
        // Full failure messages and stack traces in the console (the XML reports are easy to lose).
        testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showStackTraces = true }
    }
    androidComponents {
        onVariants { variant ->
            variant.sources.kotlin?.addStaticSourceDirectory("src/rust/kotlin")
            variant.sources.jniLibs?.addStaticSourceDirectory("src/rust/jniLibs")
        }
    }
}
