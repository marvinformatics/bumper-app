---
type: decision
title: Calls the manager made in the app PR's reviews
updated: 2026-12-20
sources:
  - https://github.com/marvinformatics/bumper-app/pull/3
---

# Calls the manager made in the app PR's reviews

Manager decisions, not owner orders, settled during the reviews of
[#3](https://github.com/marvinformatics/bumper-app/pull/3), which applies all
of them. The owner can change any of them; that is a new decision, not a
conflict.

## Settings in plain app-private SharedPreferences

- Call: the server URL, user and password live in app-private
  SharedPreferences, excluded from cloud backup and device transfer.
- Reason: every class of security-crypto 1.1.0 is deprecated.
- Applied: `app/src/main/java/com/velo/bumperapp/store/AppStore.kt`;
  `allowBackup="false"`, `dataExtractionRules` and `fullBackupContent` in
  `app/src/main/AndroidManifest.xml` and `app/src/main/res/xml/`.

## A warning on http:// with credentials

- Call: cleartext traffic stays allowed, and the connection screen warns when
  the URL is `http://` and a user or password is set.
- Reason: a Bumper server on the LAN often has no TLS, but credentials sent
  over `http://` can be read by anyone on the network.
- Applied: `usesCleartextTraffic` in `app/src/main/AndroidManifest.xml`;
  `app/src/main/java/com/velo/bumperapp/ui/ConnectionScreen.kt` and its
  English and pt-BR strings.

## How the red-main gate reads main

The gate itself is a root [AGENTS.md](../../AGENTS.md#code-review) rule since
the bootstrap.

- Call: `ci` reads the last 50 finished push runs of `build.yml` on `main`,
  newest first, skipping runs with no `test` job. A green `test` passes. A
  `test` that was skipped while `warm-up` was also skipped and `changes`
  succeeded (a markdown-only push) is passed over for the next older run, and
  so is a cancelled `test` when `changes` succeeded. Any other `test` result
  that is not green counts as red. API errors fail the step. With no run that
  has a `test` job yet, the step passes with a notice.
- Reason: a markdown-only push or a cancelled run says nothing about the
  tests, so it must neither block nor clear PRs.
- Applied: the `ci` job's red-main step in `.github/workflows/build.yml`.

## The warm-up job is the only Gradle cache writer

- Call: a `warm-up` job resolves every dependency and saves the Gradle cache,
  on PRs and `main`; `format`, `test` and `assemble` wait for it and only
  read the cache.
- Reason: #3's first CI run failed on Maven Central 429s with three cold jobs
  downloading at once.
- Applied: the `warm-up` job and `cache-read-only` in
  `.github/workflows/build.yml`.

## Kotlin plugins only from Maven Central

- Call: the Gradle Plugin Portal is excluded for the `org.jetbrains.kotlin`
  groups, so Kotlin plugins resolve only from Maven Central.
- Reason: the portal's Kotlin plugin marker POMs are stripped copies of
  Central's, so each artifact must have a single source for its checksum.
- Applied: `pluginManagement` in `settings.gradle.kts`.

## Strict sha256 dependency verification

- Call: every dependency and plugin artifact has its sha256 pinned, and
  Gradle fails the build on a mismatch or an unlisted artifact. Checksums are
  regenerated from an empty Gradle home and the diff reviewed.
- Reason: the root [AGENTS.md](../../AGENTS.md#build-and-test) pins every
  download by sha256.
- Applied: `gradle/verification-metadata.xml`; the steps are in
  `docs/building.md`.

## Limits on LZMA map decoding

- Call: map blobs are decoded with at most 4 MiB of decoder memory, and a
  piece that decodes to more than 10,000 bytes is rejected as a bad response.
- Reason: a corrupt or hostile blob must not exhaust the phone's memory or
  crash the app.
- Applied: `app/src/main/java/com/velo/bumperapp/map/EcovacsLzma.kt`, tested
  by `EcovacsLzmaTest`.

## Locate sends an empty body

- Call: `playSound` sends `{}` as its data.
- Reason: that is exactly what the official app sent in the owner's capture.
- Applied: `locate()` in `app/src/main/java/com/velo/bumperapp/bumper/Robot.kt`.
