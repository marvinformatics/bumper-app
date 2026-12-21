---
type: decision
title: Gradle wrapper on JDK 21, Spotless with ktfmt, Feign, JUnit, GitHub Actions
updated: 2026-12-20
sources:
  - owner dialog 2026-12-20 "Gradle wrapper, JDK 21, ktfmt+Feign (Recommended)"
---

# Gradle wrapper on JDK 21, Spotless with ktfmt, Feign, JUnit, GitHub Actions

## Order

Dialog 2026-12-20, "Kotlin/Android replacements for the Java build rules:
which toolchain?": "Gradle wrapper, JDK 21, ktfmt+Feign (Recommended)". The
option read: "Gradle wrapper pinned by sha256, build on JDK 21 (AGP 8.x
doesn't support 25 yet), Spotless with ktfmt plus CI suggestions, Feign as
HTTP client, JUnit unit tests, GitHub Actions on ubuntu-24.04".

## Reason

These are the Kotlin and Android counterparts of the owner's general build
rules. JDK 21 because AGP 8.x does not support JDK 25 yet.

## What it means

- Gradle through the wrapper, its distribution pinned by sha256.
- The build runs on JDK 21.
- Spotless formats with ktfmt; CI suggests the fix on the PR.
- Feign is the HTTP client.
- Unit tests are JUnit.
- CI is GitHub Actions on vanilla `ubuntu-24.04` runners, no containers.
- The code rules that follow are in the root
  [AGENTS.md](../../AGENTS.md#build-and-test).

## Replaced

The Java and Maven build rules, which do not fit an Android app.

## Applied

- The root `AGENTS.md` in the bootstrap commit `dcbe3d9`.
- The Gradle build, Spotless, Feign, the JUnit tests and their CI jobs, in
  [#3](https://github.com/marvinformatics/bumper-app/pull/3).
