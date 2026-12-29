import java.time.Duration
import java.util.Properties
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun propertiesOf(file: File): Properties? =
    providers.fileContents(layout.file(provider { file })).asText.orNull?.let { text -> Properties().apply { load(text.reader()) } }

val version = propertiesOf(rootProject.file("version.properties")) ?: error("version.properties is missing")
val local = propertiesOf(rootProject.file("local.properties")) ?: Properties()

/** The signing key lies outside the repository; `sadaa.signing` in local.properties names its description. */
val signingKey = local.getProperty("sadaa.signing")?.let { File(it) }
val signingData = signingKey?.let { propertiesOf(it) }

android {
    namespace = "io.github.muhammadhanzala103.sadaa"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.muhammadhanzala103.sadaa"
        minSdk = 26
        targetSdk = 36
        versionCode = version.getProperty("versionCode").toInt()
        versionName = version.getProperty("versionName")
        // Other processors would get the app without its engine.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // Libraries bring texts in eighty languages; the app itself speaks two.
    androidResources.localeFilters += listOf("en", "b+ur+Latn")

    if (signingKey != null && signingData != null) {
        val release = signingConfigs.create("release") {
            storeFile = signingKey.resolveSibling(signingData.getProperty("storeFile"))
            storePassword = signingData.getProperty("storePassword")
            keyAlias = signingData.getProperty("keyAlias")
            keyPassword = signingData.getProperty("storePassword")
        }
        buildTypes.named("release") { signingConfig = release }
    }

    buildTypes.named("release") {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
    // The test build can live next to the real one.
    buildTypes.named("debug") { applicationIdSuffix = ".debug" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The tests run the real app on the computer, with the real engine if `sadaa.hostEngine` in local.properties
    // names the folder of an engine that was built for the computer (cargo build in engine/).
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { test ->
            local.getProperty("sadaa.hostEngine")?.let { test.jvmArgs("-Djava.library.path=$it", "-Dsadaa.engine=true", "--enable-native-access=ALL-UNNAMED") }
            local.getProperty("sadaa.screenshots")?.let { test.systemProperty("sadaa.screenshots", it) }
            test.maxHeapSize = "2g"
            test.timeout = Duration.ofMinutes(8)
        }
    }

    // Cargo has already removed the symbols.
    packaging.jniLibs.keepDebugSymbols += "**/libsadaa_engine.so"
}

ksp {
    // Exported schemas let migrations be tested, so updates never lose recordings.
    arg("room.schemaLocation", "$projectDir/schemas")
}

/** Builds the Rust library for one kind of processor. */
abstract class BuildEngine @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val engineDir: DirectoryProperty

    @get:Input
    abstract val abis: MapProperty<String, String>

    @get:Internal
    abstract val environment: MapProperty<String, String>

    @get:Internal
    abstract val searchPath: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun build() {
        val variables = System.getenv() + environment.get()
        val ndk = variables["ANDROID_NDK_HOME"]
            ?: error("Set ANDROID_NDK_HOME, or sadaa.env.ANDROID_NDK_HOME in local.properties, to the folder of the Android NDK")
        val windows = System.getProperty("os.name").startsWith("Windows")
        val clang = File(ndk, "toolchains/llvm/prebuilt").listFiles()!!.single { it.isDirectory }.resolve("bin/clang" + if (windows) ".exe" else "")
        val targetDir = File(variables["CARGO_TARGET_DIR"] ?: engineDir.get().dir("target").asFile.path)
        val path = searchPath.get() + File.pathSeparator + System.getenv("PATH")
        val cargo = path.split(File.pathSeparator).map { File(it, if (windows) "cargo.exe" else "cargo") }.firstOrNull { it.isFile }
            ?: error("cargo was not found: install Rust from rustup.rs, or set sadaa.path in local.properties")
        // Messages of the libraries should not name the folders of the computer that built the app.
        val hideFolder = variables["CARGO_HOME"]?.takeIf { ' ' !in it }?.let { " --remap-path-prefix=$it=cargo" }.orEmpty()
        abis.get().forEach { (abi, target) ->
            // The compiler of the NDK calls 32-bit ARM differently from Rust.
            val clangTarget = target.replace("armv7-", "armv7a-") + "26"
            val name = target.uppercase().replace('-', '_')
            exec.exec {
                workingDir = engineDir.get().asFile
                environment.keys.filter { it.equals("PATH", ignoreCase = true) }.forEach { environment.remove(it) }
                environment(this@BuildEngine.environment.get())
                environment("PATH", path)
                environment("ANDROID_NDK_HOME", ndk)
                environment("CARGO_TARGET_${name}_LINKER", clang.path)
                environment("CARGO_TARGET_${name}_RUSTFLAGS", "-Clink-arg=--target=$clangTarget -Clink-arg=-Wl,-z,max-page-size=16384$hideFolder")
                commandLine(cargo.path, "build", "--release", "--target", target)
            }
            targetDir.resolve("$target/release/libsadaa_engine.so").copyTo(output.get().file("$abi/libsadaa_engine.so").asFile, overwrite = true)
        }
    }
}

val buildEngine = tasks.register<BuildEngine>("buildEngine") {
    engineDir = rootProject.layout.projectDirectory.dir("engine")
    sources.from(rootProject.fileTree("engine") { include("src/**", "Cargo.*", "build.rs", "vendor/opus/package_version") })
    abis = mapOf(
        "arm64-v8a" to "aarch64-linux-android",
        "armeabi-v7a" to "armv7-linux-androideabi",
        "x86_64" to "x86_64-linux-android",
    )
    environment = local.stringPropertyNames().filter { it.startsWith("sadaa.env.") }.associate { it.removePrefix("sadaa.env.") to local.getProperty(it) }
    searchPath = local.getProperty("sadaa.path").orEmpty().replace(";", File.pathSeparator)
}

androidComponents.onVariants { variant ->
    variant.sources.jniLibs?.addGeneratedSourceDirectory(buildEngine, BuildEngine::output)
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test)
}
