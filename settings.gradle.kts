pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        exclusiveContent {
            // Current builds of PDFium, see app/build.gradle.kts.
            forRepository {
                ivy("https://github.com/bblanchon/pdfium-binaries/releases/download") {
                    patternLayout { artifact("chromium/[revision]/[artifact].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeGroup("pdfium-binaries") }
        }
        exclusiveContent {
            // The models that read text, see ocr/build.gradle.kts.
            forRepository {
                ivy("https://huggingface.co/PaddlePaddle") {
                    patternLayout { artifact("[artifact]/resolve/[revision]/inference.[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeGroup("PaddlePaddle") }
        }
    }
}
rootProject.name = "L4150Print"
include(":core", ":ocr", ":app")
