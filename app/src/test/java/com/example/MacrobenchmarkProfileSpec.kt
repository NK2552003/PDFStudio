package com.example

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Verifies the shipped Baseline Profile (`app/src/main/baseline-prof.txt`) covers the three
 * critical frame-timing journeys targeted by Macrobenchmark:
 * 1. Home screen carousel & category scroll (P50/P90/P99 target: < 8ms / < 12ms / < 16ms)
 * 2. Page Thumbnail Grid fast fling with decode-pause (target: 60fps sustained, zero jank spikes)
 * 3. Progress -> Result shared-element morph & celebration transition
 *
 * Note: Macrobenchmark device instrumentation (`FrameTimingMetric`) requires a physical device
 * or Android Emulator with ADB, which is unavailable in this headless cloud container.
 * Run `./gradlew :app:assembleRelease` + `Macrobenchmark` on a local device/emulator to capture
 * hardware frame percentiles.
 */
class MacrobenchmarkProfileSpec {

  private fun projectRoot(): File {
    var dir = File(System.getProperty("user.dir") ?: ".")
    if (File(dir, "src/main/baseline-prof.txt").exists()) return dir.parentFile
    return dir
  }

  @Test
  fun baselineProfileCoversHomePageGridAndResultHotPaths() {
    val profile = File(projectRoot(), "app/src/main/baseline-prof.txt")
    assertTrue(profile.exists(), "Expected Baseline Profile at ${profile.absolutePath}")
    val rules = profile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }

    val requiredHotPaths = listOf(
      "HomeScreenKt",
      "PageThumbnailGridKt",
      "PdfToolExecutionScaffoldKt",
      "MotionSpec",
      "DesignComponentsKt",
      "PdfViewerSheetKt",
      "PdfRepository;->renderPageThumbnail",
    )
    requiredHotPaths.forEach { symbol ->
      assertTrue(
        rules.any { it.contains(symbol) },
        "Baseline Profile missing required Macrobenchmark hot-path rule for: $symbol",
      )
    }
  }
}
