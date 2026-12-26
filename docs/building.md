---
title: Building
nav_order: 3
---

# Building

## Toolchain

- JDK 21 (the exact Amazon Corretto release is in `.java-version`). AGP 8.x does not support JDK 25 yet.
- The Gradle wrapper, pinned by `distributionSha256Sum`. Dependencies are checked against `gradle/verification-metadata.xml`.
- An Android SDK with platform 36, pointed to by `ANDROID_HOME` or `local.properties`.

## Commands

```sh
JAVA_HOME=<jdk21> ./gradlew test            # unit tests, including the brain validator
JAVA_HOME=<jdk21> ./gradlew spotlessApply   # format Kotlin with ktfmt
JAVA_HOME=<jdk21> ./gradlew assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
```

Unit tests are classes named `*Test` under `app/src/test`. They never touch the network. Most are JUnit 5. The Compose UI tests, such as `BackNavigationTest`, are JUnit 4 classes that drive the real composables under Robolectric with `@RunWith(AppTestRunner::class)`, which keeps the app's own XZ in the sandbox. Their base class `AppTest` runs the fake robot's calls on an `IdlingDispatcher` that Compose's test rule waits for, so a test settles until the app is idle instead of polling against a clock. They run on the same JUnit Platform through `junit-vintage-engine`. There are no integration or instrumented tests yet.

Robolectric doesn't download its Android SDK jar: the `robolectricSdk` configuration resolves it through Gradle, so it's verified like any other dependency, and the tests read it from `robolectric.dependency.dir`. The jar's version must match what the Robolectric release maps to `compileSdk`, so bump `robolectric` and `robolectricAndroidAll` in `gradle/libs.versions.toml` together.

After changing a dependency, refresh the checksums from an empty Gradle home, so parent POMs and BOMs that a warm cache would skip are recorded too, then review the diff:

```sh
GRADLE_USER_HOME="$(mktemp -d)" JAVA_HOME=<jdk21> ./gradlew --write-verification-metadata sha256 resolveDependencies spotlessApply assembleDebug lintVitalAnalyzeRelease test
```

## Versions and release signing

The version is the Gradle `version` in `gradle.properties`, `<major>.<minor>.<patch>` or `<major>.<minor>.<patch>-rc.<n>`; the release workflow overrides it with `-Pversion=` from the tag. The `versionCode` follows from it, so every candidate sorts below its release and above the previous one:

```
major * 1000000 + minor * 10000 + patch * 100 + (n for -rc.<n>, 99 for the release)
```

`0.1.0-rc.1` is `10001`, `0.1.0` is `10099`, `0.1.1-rc.1` is `10101`. Major goes up to 2099, which keeps the code under Android's limit of 2100000000; minor and patch go up to 99 and candidates to `rc.98`. The build refuses anything else.

`assembleRelease` signs with the key named by four environment variables, and refuses to package when any is missing:

| Variable | Value |
|---|---|
| `KEYSTORE_FILE` | path to the PKCS12 keystore |
| `KEYSTORE_PASSWORD` | the keystore's password |
| `KEY_ALIAS` | the key's alias |
| `KEY_PASSWORD` | the key's password (the same as the keystore's in PKCS12) |

The APK is signed with schemes v2 and v3. Releases are built only by the release workflow ([Releasing](releasing.md)); a local release build is for checking the signing, never for handing out.

## Push notifications

Push needs a Firebase project with an Android app for `com.velo.bumperapp`, and that app's `google-services.json`. The file never goes in the repo; `.gitignore` covers `app/google-services.json`. The build reads it from `BUMPER_GOOGLE_SERVICES` when set, or else from `app/google-services.json`, and puts the project id, app id, API key and sender id into `BuildConfig`. There is no Google Services Gradle plugin: the app starts Firebase itself from those four values. Without the file the four are empty, and the app builds and runs with push off. A file with no Android app for the package fails the build.

```sh
BUMPER_GOOGLE_SERVICES=<path to google-services.json> ./gradlew assembleDebug
```

The [watcher](watcher.md) sends the pushes, with a service account of the same Firebase project.

## CI

`.github/workflows/build.yml` runs on every pull request and on pushes to `main`:

- `changes` decides whether a pull request touches only Markdown; then only `brain` runs.
- `brain` checks `brain/` with `scripts/check-brain.main.kts`.
- `hub` runs the hub's Python tests with the runner's Python 3.12, the version of the hub's image, after installing `hub/requirements.txt` with every hash checked. They include the push contract in `contract/push/`, which the app's tests read too. It then builds `hub/` and the example overlay `deploy/hub-example/` with the runner's `kubectl kustomize`.
- `warm-up` downloads every dependency once and is the only job that writes the Gradle cache. From an empty cache that is a burst of requests, and Maven Central answers bursts from CI runners with `429 Too Many Requests`. By default Gradle makes 3 attempts per file, waiting 1 s and then 2 s between them. `gradle.properties` raises that to 6 attempts, with waits of 2, 4, 8, 16 and 32 s, about a minute per file. `org.gradle.internal.repository.max.tentatives` and `org.gradle.internal.repository.initial.backoff` are internal Gradle property names: recheck them in Gradle's `ErrorHandlingModuleComponentRepository` on every Gradle upgrade. The Kotlin Gradle plugins sit on the root `buildscript` classpath rather than in `plugins {}` with a version, because a failed plugin lookup drops its cause, while a failed classpath resolution prints it.
- `format` runs `spotlessCheck`; when it fails, it posts the fix as review suggestions.
- `test` runs `gradlew test`; `assemble` builds the debug APK and uploads it.
- `ci` is the required check. It passes only when the jobs above did, and on a pull request it fails while `main`'s tests are red.

The Gradle home cache key starts with `GRADLE_BUILD_ACTION_CACHE_KEY_PREFIX` at the top of the workflow. Bumping its number (`bumper-1-` to `bumper-2-`) resets only that Gradle home entry: no older one matches the new prefix, so the next `warm-up` starts from an empty home. The entries extracted from the home (every key starting with `gradle-`: dependencies, transforms, build cache, compiled scripts, wrapper and the rest) are keyed by their content without the prefix, so they stay, and a new home entry that ends up with the same content points at them again. To drop them all, on every branch, delete until none is left; the subshell exits non-zero if listing or deleting fails, without closing your terminal:

```sh
(
  while :; do
    ids="$(gh cache list --key gradle- --json id --jq '.[].id')" || exit 1
    [ -n "$ids" ] || exit 0
    printf '%s\n' "$ids" | xargs -n1 gh cache delete || exit 1
  done
)
```

The prefix stays even so: bumping it in a pull request resets only that branch's Gradle home entry and deletes nothing the other branches use, while the sweep above empties the shared entries everywhere.
