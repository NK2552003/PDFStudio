plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.hilt.android)
}

android {
  namespace = "com.pdftools.core.convert"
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
    unitTests {
      isReturnDefaultValues = true
      all {
        it.useJUnitPlatform()
      }
    }
  }
}

dependencies {
  api(project(":core:data"))
  api(project(":core:pdf"))
  api(project(":core:ocr"))

  // Apache POI (Office read/write: DOC/DOCX/XLS/XLSX/PPT/PPTX) + Aalto StAX for Android
  api(libs.poi) {
    exclude(group = "org.apache.logging.log4j", module = "log4j-core")
  }
  api(libs.poi.ooxml) {
    exclude(group = "org.apache.logging.log4j", module = "log4j-core")
    exclude(group = "stax", module = "stax-api")
  }
  api(libs.poi.ooxml.lite)
  api(libs.poi.scratchpad) {
    exclude(group = "org.apache.logging.log4j", module = "log4j-core")
  }
  implementation(libs.aalto.xml)

  // Markup, HTML, Email, SVG, TIFF, Images
  api(libs.commonmark)
  api(libs.commonmark.tables)
  api(libs.jsoup)
  api(libs.android.mail)
  api(libs.android.activation)
  api(libs.androidsvg)
  api(libs.nga.tiff)
  api(libs.coil.compose)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.exifinterface)
  implementation(libs.okhttp)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.hilt.android)
  ksp(libs.hilt.compiler)

  testImplementation(libs.junit5.jupiter)
  testRuntimeOnly(libs.junit5.launcher)
  testImplementation(libs.mockk)
  testImplementation(libs.turbine)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation("com.squareup.okhttp3:mockwebserver:4.10.0")
  testImplementation("net.sf.kxml:kxml2:2.3.0")
}
