package com.velo.bumperapp

import java.nio.file.Path
import java.util.concurrent.TimeUnit
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Runs `scripts/check-brain.main.kts` as CI's `brain` job does, through the Kotlin compiler from
 * Gradle.
 */
class BrainTest {
  private val root = Path.of(System.getProperty("repo.root"))

  private data class Run(val exitCode: Int, val output: String)

  private fun validate(folder: String): Run {
    val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
    val classpath = System.getProperty("brain.validator.classpath")
    val process =
        ProcessBuilder(
                java,
                "-cp",
                classpath,
                "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                "-no-stdlib",
                "-no-reflect",
                "-classpath",
                classpath,
                "-script",
                root.resolve("scripts/check-brain.main.kts").toString(),
                root.resolve(folder).toString(),
            )
            .redirectErrorStream(true)
            .start()
    val output = process.inputStream.bufferedReader().readText()
    assertThat(process.waitFor(2, TimeUnit.MINUTES)).isTrue()
    return Run(process.exitValue(), output)
  }

  @Test
  fun givenBrainFolder_whenValidated_thenNoProblems() {
    val underTest = validate("brain")

    assertThat(underTest.output).isEmpty()
    assertThat(underTest.exitCode).isZero()
  }

  @Test
  fun givenValidFixture_whenValidated_thenAccepted() {
    val underTest = validate("scripts/check-brain-fixtures/valid")

    assertThat(underTest.output).isEmpty()
    assertThat(underTest.exitCode).isZero()
  }

  @Test
  fun givenBrokenFixture_whenValidated_thenRejectedNamingEachProblem() {
    val underTest = validate("scripts/check-brain-fixtures/broken")

    assertThat(underTest.exitCode).isEqualTo(1)
    assertThat(underTest.output)
        .containsPattern("no-type.md: no frontmatter with a type and a title")
        .containsPattern("no-title.md: no frontmatter with a type and a title")
        .containsPattern("no-frontmatter.md: no frontmatter with a type and a title")
        .containsPattern("index.md: broken link to .*/missing.md")
        .containsPattern("index.md: does not list .*/unlisted.md")
  }
}
