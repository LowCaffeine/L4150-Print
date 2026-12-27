import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.l4150print.ocr"
    compileSdk = 37

    defaultConfig { minSdk = 26 }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

/** Puts the models among the assets of the app, after a check that they are the expected ones. */
abstract class OcrModels : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val models: ConfigurableFileCollection

    /** The name in the app by the beginning of the file's name. */
    @get:Input
    abstract val names: MapProperty<String, String>

    /** SHA-256 by the name in the app. */
    @get:Input
    abstract val checksums: MapProperty<String, String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun run() {
        val folder = output.get().asFile.apply { deleteRecursively() }
        for ((beginning, name) in names.get()) {
            val model = models.files.single { it.name.startsWith(beginning) }
            val sha = MessageDigest.getInstance("SHA-256").digest(model.readBytes()).joinToString("") { "%02x".format(it) }
            check(sha == checksums.get()[name]) { "${model.name} is not the expected file: $sha" }
            model.copyTo(folder.resolve("ocr/$name"))
        }
    }
}

val ocrModels = configurations.create("ocrModels")

val ocrAssets = tasks.register<OcrModels>("ocrAssets") {
    models.from(ocrModels)
    names = mapOf("PP-OCRv6_tiny_det" to "lines.onnx", "PP-OCRv6_small_rec" to "letters.onnx", "arabic_PP-OCRv5_mobile_rec" to "arabic.onnx")
    checksums = mapOf(
        "lines.onnx" to "193bab7a04fca699a6c82e6abb5b81bdb28177f0abd4062552b04908dafb19f8",
        "letters.onnx" to "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634",
        "arabic.onnx" to "799113ebf267fbe742deb99eb36e8d42c9ddc5291ceacf92add41b4d52a59110",
    )
}
androidComponents.onVariants { it.sources.assets?.addGeneratedSourceDirectory(ocrAssets, OcrModels::output) }

dependencies {
    api(project(":core"))
    // Not visible to the app, so that another engine can take its place here.
    implementation(libs.onnxruntime.android)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    // The lists of characters in src/main/assets/ocr are from the files inference.yml next to these models.
    ocrModels.name("PaddlePaddle:PP-OCRv6_tiny_det_onnx:2ba1506c0380b8f0b03dd142459aac66d4421f6c@onnx")
    ocrModels.name("PaddlePaddle:PP-OCRv6_small_rec_onnx:b8f84f0b80c529de40b4fbb3544b84fa7233a513@onnx")
    ocrModels.name("PaddlePaddle:arabic_PP-OCRv5_mobile_rec_onnx:14aaedcd75825982689ecf5cd64ab33ee083215a@onnx")
}
