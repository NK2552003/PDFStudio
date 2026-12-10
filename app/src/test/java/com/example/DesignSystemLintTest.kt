package com.example

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Automated Design System Lint Check:
 * Scans every Kotlin UI screen file under feature modules (src/main/java) and fails if any screen
 * bypasses the centralized `:core:ui` design system by introducing:
 * 1. Hardcoded raw `.dp` literals (must use `AppSpacing` / `AppShapes` tokens)
 * 2. Hardcoded `Color(0x...)` hex literals (must use `MaterialTheme.colorScheme` or theme tokens)
 * 3. Ad-hoc `tween(...)` or `spring(...)` calls (must use `MotionSpec`)
 */
class DesignSystemLintTest {

  private fun projectRoot(): File {
    val cwd = File(System.getProperty("user.dir") ?: ".")
    return if (File(cwd, "feature").exists()) cwd else cwd.parentFile
  }

  @Test
  fun featureScreensContainZeroHardcodedDpHexColorsOrAdHocAnimations() {
    val featureDir = File(projectRoot(), "feature")
    assertTrue(featureDir.exists(), "feature/ directory not found at ${featureDir.absolutePath}")

    val ktFiles =
      featureDir
        .walkTopDown()
        .filter { it.isFile && it.extension == "kt" && it.path.contains("${File.separator}src${File.separator}main${File.separator}") }
        .toList()

    assertTrue(ktFiles.isNotEmpty(), "Expected Kotlin screen files under feature/")

    val rawDpRegex = Regex("""\b\d+(\.\d+)?\.dp\b""")
    val rawHexColorRegex = Regex("""\bColor\s*\(\s*0x[0-9A-Fa-f]{6,8}\s*\)""")
    val rawAnimSpecRegex = Regex("""\b(tween|spring)\s*(<[^>]+>)?\s*\(""")

    val violations = mutableListOf<String>()

    for (file in ktFiles) {
      val relativePath = file.relativeTo(projectRoot()).path
      file.readLines().forEachIndexed { idx, rawLine ->
        val line = rawLine.substringBefore("//").trim()
        if (line.isEmpty() || line.startsWith("*") || line.startsWith("/*")) return@forEachIndexed

        rawDpRegex.find(line)?.let { match ->
          violations.add("$relativePath:${idx + 1} hardcoded dp literal '${match.value}' -> use AppSpacing/AppShapes")
        }
        rawHexColorRegex.find(line)?.let { match ->
          violations.add("$relativePath:${idx + 1} hardcoded hex color '${match.value}' -> use MaterialTheme.colorScheme")
        }
        rawAnimSpecRegex.find(line)?.let { match ->
          violations.add("$relativePath:${idx + 1} ad-hoc animation '${match.value}' -> use MotionSpec")
        }
      }
    }

    assertTrue(
      violations.isEmpty(),
      "Design System lint violations found (${violations.size}):\n" + violations.joinToString("\n"),
    )
  }
}
