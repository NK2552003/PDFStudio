plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.hilt.android)
}

android {
  namespace = "com.pdftools.core.ocr"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    minSdk = 26
    consumerProguardFiles("consumer-rules.pro")
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }

  testOptions {
    unitTests.all {
      it.useJUnitPlatform()
    }
  }
}

dependencies {
  api(project(":core:data"))
  api(libs.mlkit.text.recognition)
  api(libs.mlkit.document.scanner)
  api(libs.androidx.camera.core)
  api(libs.androidx.camera.camera2)
  api(libs.androidx.camera.lifecycle)
  api(libs.androidx.camera.view)
  api(libs.opencv)
  api(libs.tesseract4android)

  implementation(libs.androidx.core.ktx)
  implementation(libs.okhttp)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.hilt.android)
  ksp(libs.hilt.compiler)

  testImplementation(libs.junit5.jupiter)
  testRuntimeOnly(libs.junit5.launcher)
  testImplementation(libs.mockk)
  testImplementation(libs.turbine)
}
