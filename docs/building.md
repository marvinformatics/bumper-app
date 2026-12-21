---
title: Building
nav_order: 3
---

# Building

## Toolchain

- JDK 21 (the exact Temurin build is in `.java-version`). AGP 8.x does not support JDK 25 yet.
- The Gradle wrapper, pinned by `distributionSha256Sum`. Dependencies are checked against `gradle/verification-metadata.xml`.
- An Android SDK with platform 36, pointed to by `ANDROID_HOME` or `local.properties`.

## Commands

```sh
JAVA_HOME=<jdk21> ./gradlew test            # unit tests, including the brain validator
JAVA_HOME=<jdk21> ./gradlew spotlessApply   # format Kotlin with ktfmt
JAVA_HOME=<jdk21> ./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
```

Unit tests are JUnit 5 classes named `*Test` under `app/src/test`. They never touch the network. There are no integration or instrumented tests yet.

After changing a dependency, refresh the checksums from an empty Gradle home, so parent POMs and BOMs that a warm cache would skip are recorded too, then review the diff:

```sh
GRADLE_USER_HOME="$(mktemp -d)" JAVA_HOME=<jdk21> ./gradlew --write-verification-metadata sha256 resolveDependencies spotlessApply assembleDebug test
```

## CI

`.github/workflows/build.yml` runs on every pull request and on pushes to `main`:

- `changes` decides whether a pull request touches only Markdown; then only `brain` runs.
- `brain` checks `brain/` with `scripts/check-brain.main.kts`.
- `warm-up` downloads every dependency once and is the only job that writes the Gradle cache.
- `format` runs `spotlessCheck`; when it fails, it posts the fix as review suggestions.
- `test` runs `gradlew test`; `assemble` builds the debug APK and uploads it.
- `ci` is the required check. It passes only when the jobs above did, and on a pull request it fails while `main`'s tests are red.

The Gradle cache keys start with `GRADLE_BUILD_ACTION_CACHE_KEY_PREFIX` at the top of the workflow. Bumping its number (`bumper-1-` to `bumper-2-`) starts the cache fresh: no older entry matches the new prefix, so `warm-up` downloads everything again.
