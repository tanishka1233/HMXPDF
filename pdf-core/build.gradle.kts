plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.kyant.pdfcore"
    compileSdk {
        version = release(36)
    }
    buildToolsVersion = "36.1.0"

    defaultConfig {
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

kotlin {
    // Match the app module and the CI JDK (17); nothing here needs newer language features.
    jvmToolchain(17)
}

// ── Standard-14 font metrics for plain JVM tests ────────────────────────────────────────────
// pdfbox-android ships the AFM metrics in the AAR's `assets/`, which PDFBoxResourceLoader reads
// through Android's AssetManager. A plain JVM unit test has no AssetManager, so PDFBox falls
// back to a classpath lookup; put those assets on the unit-test classpath without vendoring them.
val pdfboxAar by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

val pdfboxTestResources = layout.buildDirectory.dir("pdfbox-test-resources")
val pdfboxTestResourcesFiles = files(pdfboxTestResources)

val extractPdfboxTestResources = tasks.register<Copy>("extractPdfboxTestResources") {
    from(provider { zipTree(pdfboxAar.singleFile) }) {
        include("assets/**")
        eachFile { path = path.removePrefix("assets/") }
        includeEmptyDirs = false
    }
    into(pdfboxTestResources)
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    dependsOn(extractPdfboxTestResources)
    classpath += pdfboxTestResourcesFiles
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)

    // Lossless PDF page operations (merge / split / reorder / rotate / text extraction).
    // PdfRenderer can only rasterise pages; PdfBox preserves the original text & vectors.
    implementation(libs.pdfbox.android)

    testImplementation("junit:junit:4.13.2")

    pdfboxAar(libs.pdfbox.android)
}
