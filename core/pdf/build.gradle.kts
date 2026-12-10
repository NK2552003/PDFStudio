plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.hilt.android)
}

android {
  namespace = "com.pdftools.core.pdf"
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

configurations.configureEach {
  exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
  exclude(group = "org.bouncycastle", module = "bcpkix-jdk15to18")
  exclude(group = "org.bouncycastle", module = "bcutil-jdk15to18")
  exclude(group = "org.bouncycastle", module = "bcprov-jdk15on")
  exclude(group = "org.bouncycastle", module = "bcpkix-jdk15on")
}

dependencies {
  api(project(":core:data"))
  api(project(":core:ocr"))
  api(libs.pdfbox.android) {
    exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
    exclude(group = "org.bouncycastle", module = "bcpkix-jdk15to18")
    exclude(group = "org.bouncycastle", module = "bcutil-jdk15to18")
  }
  api(libs.openpdf) {
    exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
    exclude(group = "org.bouncycastle", module = "bcpkix-jdk15to18")
    exclude(group = "org.bouncycastle", module = "bcutil-jdk15to18")
  }
  api(libs.bouncycastle.bcprov)
  api(libs.bouncycastle.bcpkix)
  api(libs.zxing.core)
  api(libs.kotlinx.serialization.json)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.hilt.android)
  implementation(libs.androidx.hilt.work)
  ksp(libs.hilt.compiler)
  ksp(libs.androidx.hilt.compiler)

  testImplementation(libs.junit5.jupiter)
  testRuntimeOnly(libs.junit5.launcher)
  testImplementation(libs.mockk)
  testImplementation(libs.turbine)
  testImplementation(libs.kotlinx.coroutines.test)
}
