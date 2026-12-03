// Platform-independent core of Voffice: document / sheet / slide models, their readers and writers (docx, odt, rtf, md, txt, doc,
// pptx, odp, ppt, xlsx, ods, csv, xls), format detection and the Kotlin bindings of the Rust core. No Android framework classes:
// the Android app adds rendering, files and screens; a desktop app can add its own.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

// ABIs of the native libraries, the same -Pabis property as the app (see app/build.gradle.kts).
val abiList = ((findProperty("abis") as String?) ?: "arm64-v8a,armeabi-v7a,x86_64,x86").split(",").map { it.trim() }.filter { it.isNotEmpty() }
val rustDir = rootProject.file("rust")

// Native core (Rust): builds rust/ for the app's ABIs into app/src/rust/jniLibs and generates the UniFFI Kotlin bindings into
// src/rust/kotlin. Needs rustup, cargo-ndk and the Android NDK (see rust/README.md); missing Rust targets are installed.
val buildRustCore = tasks.register<Exec>("buildRustCore") {
    group = "build"
    description = "Builds the Rust core with cargo-ndk and generates the UniFFI Kotlin bindings"
    workingDir = rustDir
    environment("ABIS", abiList.joinToString(" "))
    commandLine("bash", "build-android.sh", file("src/rust/kotlin").absolutePath, rootProject.file("app/src/rust/jniLibs").absolutePath)
    inputs.dir(rustDir.resolve("core/src"))
    inputs.dir(rustDir.resolve("ffi/src"))
    inputs.files(rustDir.resolve("Cargo.toml"), rustDir.resolve("Cargo.lock"), rustDir.resolve("ffi/uniffi.toml"), rustDir.resolve("build-android.sh"))
    inputs.property("abis", abiList)
    outputs.dir(rootProject.file("app/src/rust/jniLibs"))
    outputs.dir(file("src/rust/kotlin/documents"))
}
sourceSets { main { kotlin.srcDir("src/rust/kotlin") } }
tasks.named("compileKotlin") { dependsOn(buildRustCore) }

dependencies {
    // Editable models are Compose snapshot state (the screens observe them); runtime and ui-text exist for Android and desktop JVM.
    api(platform("androidx.compose:compose-bom:2026.09.00"))
    api("androidx.compose.runtime:runtime")
    api("androidx.compose.ui:ui-text")
    // Supplied by the platform: Android has its own JNA (the app adds the AAR) and the XmlPull parser; a desktop app adds jna + kxml2.
    compileOnly("net.java.dev.jna:jna:5.17.0")
    compileOnly("xmlpull:xmlpull:1.1.3.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("net.java.dev.jna:jna:5.17.0")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}

tasks.test {
    dependsOn(buildRustCore)
    systemProperty("jna.library.path", rustDir.resolve("target/debug").absolutePath)
    systemProperty("corpus.dir", rootProject.file("app/src/test/resources/corpus").absolutePath)
    // Optional folder of real-world files (too large to keep in git): ./gradlew :shared:test -Psamples=/path/to/folder
    providers.gradleProperty("samples").orNull?.let { systemProperty("samples.dir", it); outputs.upToDateWhen { false } }
    maxHeapSize = "2g"
}
