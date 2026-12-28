import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** The Android ABIs the engine is built for: `-Panything.abis=arm64-v8a` builds one. */
val engineAbis: List<String> = (providers.gradleProperty("anything.abis").orNull ?: "arm64-v8a,x86_64")
    .split(',').map { it.trim() }.filter { it.isNotEmpty() }

/** The version of the app, said once: `anything.version` in gradle.properties. */
val appVersion: String = providers.gradleProperty("anything.version").get()

/**
 * The number that goes with it, which every release must have higher than
 * the one before: 0.1.0 is 100, 1.2.3 is 10203.
 */
val appVersionCode: Int = appVersion.split('.').map { it.toIntOrNull() }.let { parts ->
    require(parts.size == 3 && parts.all { it != null && it in 0..99 }) {
        "anything.version must be three numbers below 100, as in 1.2.3: $appVersion"
    }
    parts[0]!! * 10_000 + parts[1]!! * 100 + parts[2]!!
}

/**
 * The key that releases are signed with is not in the repository. Whoever
 * builds a release says where it is, in the environment (see "Releasing"
 * in the README); without it the release build is left unsigned.
 */
fun signingValue(name: String): String? = providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
val releaseKeystore: String? = signingValue("ANYTHING_KEYSTORE")

android {
    namespace = "io.github.prashp.anything"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "io.github.prashp.anything"
        // 26 (Android 8): what the launcher icon and the storage code count on.
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        ndk {
            abiFilters += engineAbis
        }
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = signingValue("ANYTHING_KEYSTORE_PASSWORD")
                keyAlias = signingValue("ANYTHING_KEY_ALIAS")
                // A key in a PKCS12 keystore has the password of its keystore.
                keyPassword = signingValue("ANYTHING_KEY_PASSWORD") ?: signingValue("ANYTHING_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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

    packaging {
        jniLibs {
            // The program that documents are read in is run from where the
            // libraries of the app are put: they have to be files of their
            // own there, and not only parts of the APK.
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // Brings the index up to date while the app is closed (CatchUpWorker).
    implementation(libs.androidx.work.runtime)
    // Reads the text in pictures and scans (MlKitReader); its model is in the app.
    implementation(libs.mlkit.text.recognition)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.androidx.compose.ui.tooling)

    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    // The screens, drawn on the computer that runs the tests (ScreensTest).
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}

// ---------------------------------------------------------------------------
// The engine: the Rust crate in ../native, built with cargo
// ---------------------------------------------------------------------------

val nativeDir = rootProject.layout.projectDirectory.dir("native")
val nativeSources = fileTree(nativeDir) {
    include("src/**", "fontdb/**", "Cargo.toml", "Cargo.lock")
}

/**
 * Builds `libanything_android.so` for Android with cargo-ndk, one folder
 * per ABI; and next to it the program that documents are read in. That is
 * called like a library, because Android puts nothing else where an app may
 * run a program from.
 */
abstract class CargoNdkBuild : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Internal
    abstract val crateDir: DirectoryProperty

    @get:Internal
    abstract val ndkDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun build() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        exec.exec {
            workingDir = crateDir.get().asFile
            environment("ANDROID_NDK_HOME", ndkDir.get().asFile.absolutePath)
            val command = mutableListOf("cargo", "ndk")
            abis.get().forEach { command += listOf("-t", it) }
            command += listOf("--platform", minSdk.get().toString(), "-o", out.absolutePath)
            command += listOf("build", "--release", "--locked")
            commandLine(command)
        }
        // cargo-ndk copies every shared library that was built. One of the
        // engine's dependencies builds one of its own, which nothing loads:
        // its code is inside ours.
        out.walkTopDown()
            .filter { it.isFile && it.name != "libanything_android.so" }
            .forEach { it.delete() }
        abis.get().forEach { abi ->
            val triple = checkNotNull(triples[abi]) { "The engine is not built for $abi" }
            crateDir.get().file("target/$triple/release/anything-worker").asFile
                .copyTo(out.resolve("$abi/libanything_worker.so"), overwrite = true)
        }
    }

    private companion object {
        /** What Rust calls each ABI. */
        val triples = mapOf(
            "arm64-v8a" to "aarch64-linux-android",
            "armeabi-v7a" to "armv7-linux-androideabi",
            "x86_64" to "x86_64-linux-android",
            "x86" to "i686-linux-android",
        )
    }
}

val cargoNdkBuild = tasks.register<CargoNdkBuild>("cargoNdkBuild") {
    group = "build"
    description = "Builds the engine for Android (needs cargo-ndk and the Rust targets)."
    sources.from(nativeSources)
    abis.set(engineAbis)
    minSdk.set(android.defaultConfig.minSdk)
    crateDir.set(nativeDir)
    ndkDir.set(androidComponents.sdkComponents.ndkDirectory)
    outputDir.set(layout.buildDirectory.dir("generated/engine/jniLibs"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoNdkBuild, CargoNdkBuild::outputDir)
    }
}

/**
 * Builds the engine for the computer the build runs on, so that the unit
 * tests call the real thing through JNI. Unoptimised but for its
 * dependencies, like `cargo test`, whose work it shares.
 */
val cargoHostBuild = tasks.register<Exec>("cargoHostBuild") {
    group = "build"
    description = "Builds the engine for this computer, for the unit tests."
    workingDir = nativeDir.asFile
    commandLine("cargo", "build", "--locked")
    inputs.files(nativeSources)
    outputs.dir(nativeDir.dir("target/debug"))
}

/**
 * Where the pictures of the demo video go (see scripts/demo):
 * `-Panything.demo=<folder>` has DemoShots take them. Without it that
 * class is no test: it needs a storage that was made for it, and takes
 * minutes.
 */
val demoPictures: String? = providers.gradleProperty("anything.demo").orNull

tasks.withType<Test>().configureEach {
    dependsOn(cargoHostBuild)
    systemProperty("java.library.path", nativeDir.dir("target/debug").asFile.absolutePath)
    systemProperty("anything.worker", nativeDir.file("target/debug/anything-worker").asFile.absolutePath)
    if (demoPictures == null) {
        exclude("**/DemoShots*")
    } else {
        systemProperty("anything.demo", rootProject.file(demoPictures).absolutePath)
        // The pictures are taken every time they are asked for.
        outputs.upToDateWhen { false }
        maxHeapSize = "2g"
    }
    // File names are UTF-8, also where the computer that runs the tests
    // has no locale set (the JVM would write "?" for every other letter).
    environment("LC_ALL", "C.UTF-8")
    // ScreensTest writes the pictures of the screens, every time.
    systemProperty("roborazzi.test.record", "true")
    outputs.dir(layout.buildDirectory.dir("outputs/roborazzi"))
    testLogging {
        events("failed", "skipped")
        showStandardStreams = false
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
