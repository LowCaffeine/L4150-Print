import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    maxParallelForks = 3
    // Optional: a folder of extra driver-made .prn files to compare against.
    System.getenv("ESCPR_PRN_DIR")?.let { environment("ESCPR_PRN_DIR", it) }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true }
}
