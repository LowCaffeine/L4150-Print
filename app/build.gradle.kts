import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.l4150print.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.l4150print.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 12
        versionName = "1.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // The key every earlier version was signed with, so that 1.0 installs over them and keeps their data.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    // PdfiumAndroidKt has its own copies of these. The ones made by the task below come first.
    packaging {
        jniLibs {
            pickFirsts += listOf("lib/*/libpdfium.so", "lib/*/libpdfiumandroid.so")
            // Compressed. The libraries for four kinds of processors make up most of the APK, and a device needs one kind.
            useLegacyPackaging = true
        }
    }
}

/**
 * Replaces the PDFium of February 2024 that comes with PdfiumAndroidKt by a current build.
 *
 * On 32-bit devices PdfiumAndroidKt also calls `operator delete(void*, unsigned)`, which current builds
 * no longer export. It does the same as `operator delete(void*)`, so those calls are pointed there.
 */
abstract class PdfiumLibraries @Inject constructor(private val archives: ArchiveOperations) : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val pdfium: ConfigurableFileCollection

    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val bindings: ConfigurableFileCollection

    /** SHA-256 of each archive by processor. */
    @get:Input
    abstract val checksums: MapProperty<String, String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun run() {
        val folder = output.get().asFile.apply { deleteRecursively() }
        for ((cpu, abi) in ABIS) {
            val archive = pdfium.files.single { it.name.startsWith("pdfium-android-$cpu-") }
            val sha = MessageDigest.getInstance("SHA-256").digest(archive.readBytes()).joinToString("") { "%02x".format(it) }
            check(sha == checksums.get()[cpu]) { "${archive.name} is not the expected file: $sha" }
            val library = archives.tarTree(archives.gzip(archive)).matching { include("lib/libpdfium.so") }.singleFile
            library.copyTo(folder.resolve("$abi/libpdfium.so"))
            if (abi in ABIS_32) folder.resolve("$abi/libpdfiumandroid.so").writeBytes(redirectDelete(binding(abi)))
        }
    }

    private fun binding(abi: String) = ZipFile(bindings.singleFile).use { zip ->
        zip.getInputStream(zip.getEntry("jni/$abi/libpdfiumandroid.so")).use { it.readBytes() }
    }

    /** Gives the imported symbol `_ZdlPvj` the name of the imported symbol `_ZdlPv`. */
    private fun redirectDelete(library: ByteArray): ByteArray {
        val elf = ByteBuffer.wrap(library).order(ByteOrder.LITTLE_ENDIAN)
        check(elf.getInt(0) == 0x464C457F && library[4].toInt() == 1) { "Not a 32-bit library" }
        fun section(index: Int) = elf.getInt(0x20) + index * elf.getShort(0x2E)
        val symbols = (0 until elf.getShort(0x30)).map(::section).single { elf.getInt(it + 4) == 11 } // SHT_DYNSYM
        val names = elf.getInt(section(elf.getInt(symbols + 24)) + 16)
        val imports = (0 until elf.getInt(symbols + 20) / 16).map { elf.getInt(symbols + 16) + it * 16 }
            .filter { elf.getShort(it + 14).toInt() == 0 }
            .associateBy { symbol ->
                val start = names + elf.getInt(symbol)
                String(library, start, (start until library.size).first { library[it].toInt() == 0 } - start, Charsets.US_ASCII)
            }
        elf.putInt(imports.getValue("_ZdlPvj"), elf.getInt(imports.getValue("_ZdlPv")))
        return library
    }

    private companion object {
        val ABIS = mapOf("arm64" to "arm64-v8a", "arm" to "armeabi-v7a", "x64" to "x86_64", "x86" to "x86")
        val ABIS_32 = setOf("armeabi-v7a", "x86")
    }
}

val pdfiumBuild = configurations.create("pdfiumBuild")
val pdfiumBindings = configurations.create("pdfiumBindings")

val pdfiumLibraries = tasks.register<PdfiumLibraries>("pdfiumLibraries") {
    pdfium.from(pdfiumBuild)
    bindings.from(pdfiumBindings)
    checksums = mapOf(
        "arm64" to "ed3c3ea004f2ebba30b1f9f3866a6fdf16895cf2be135a7d276441e10d07cae8",
        "arm" to "f570c5c92f8e199fac362122dab1743e7178c1a4670d763ea22b2d504cd31363",
        "x64" to "922abf8b534ad141235f4b8ae42281782b48d7d9d17fc6f91bd290949bc4f1a1",
        "x86" to "28afa957eee8ec41f97ea3cbe059daff761aca8adabe81f738189bd0c23367bd",
    )
}
androidComponents.onVariants { it.sources.jniLibs?.addGeneratedSourceDirectory(pdfiumLibraries, PdfiumLibraries::output) }

dependencies {
    implementation(project(":core"))
    implementation(project(":ocr"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.pdfium.android)
    implementation(libs.pdfium.android.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.junit)
    for (cpu in listOf("arm64", "arm", "x64", "x86")) {
        pdfiumBuild.name("pdfium-binaries:pdfium-android-$cpu:${libs.versions.pdfiumBuild.get()}@tgz")
    }
    pdfiumBindings.name("io.legere:pdfiumandroid-core:${libs.versions.pdfium.get()}@aar")
}
