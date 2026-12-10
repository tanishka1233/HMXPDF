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

// Standard-14 AFM metrics are copied into src/test/resources because PDFBox-Android normally reads
// them from AAR assets through Android's AssetManager, which a plain JVM unit test does not have.
// Full failure output makes a redaction/signature assertion readable in CI.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)

    // Lossless PDF page operations (merge / split / reorder / rotate / text extraction).
    // PdfRenderer can only rasterise pages; PdfBox preserves the original text & vectors.
    implementation(libs.pdfbox.android)

    testImplementation("junit:junit:4.13.2")
}
