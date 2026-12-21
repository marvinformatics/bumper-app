---
type: decision
title: Calls the manager made in the app PR's reviews
updated: 2026-12-20
sources:
  - https://github.com/marvinformatics/bumper-app/pull/3
---

# Calls the manager made in the app PR's reviews

Manager decisions, not owner orders. They were settled during the reviews of
[#3](https://github.com/marvinformatics/bumper-app/pull/3), which applies all
of them. The owner can change any of them; that is a new decision, not a
conflict.

## Settings in plain app-private SharedPreferences

The server URL, user and password are kept in app-private SharedPreferences,
excluded from backup and device transfer (`allowBackup="false"`, with backup
and data-extraction rules). Reason: every class of security-crypto 1.1.0 is
deprecated.

## A warning on http:// with credentials

Cleartext traffic stays allowed so a LAN `http://` Bumper server works. The
connection screen warns when the URL is `http://` and a user or password is
set, since they would travel unencrypted.

## The red-main gate

While the tests of `main`'s latest finished push run of `build.yml` are red,
`ci` fails on every PR except markdown-only ones. Runs whose `test` job was
skipped or cancelled are passed over; API errors fail the step. Rule source:
the root [AGENTS.md](../../AGENTS.md#code-review).

## The warm-up job is the only Gradle cache writer

A `warm-up` job resolves every dependency and saves the Gradle cache, on PRs
and `main`. The `format`, `test` and `assemble` jobs wait for it and only read
the cache, so Maven Central is hit once per cache key.

## Kotlin plugins only from Maven Central

The Gradle Plugin Portal is excluded for the `org.jetbrains.kotlin` groups, so
Kotlin plugins resolve only from Maven Central.

## Strict sha256 dependency verification

`gradle/verification-metadata.xml` pins the sha256 of every dependency and
plugin artifact, and Gradle fails the build on any mismatch or unlisted
artifact.

## Limits on LZMA map decoding

Map blobs from the robot are decoded with at most 4 MiB of decoder memory and
rejected if they decode to more than a map piece, so a bad blob cannot
exhaust the phone's memory.

## Locate sends an empty body

`playSound` sends `{}` as its data, as the official Ecovacs app does.
