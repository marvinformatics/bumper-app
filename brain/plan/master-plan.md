---
type: plan
title: Master plan
updated: 2026-12-20
sources:
  - https://github.com/marvinformatics/bumper-app/pull/3
  - owner dialog 2026-12-20 "Pre-release after review fixes (Recommended)"
  - owner dialog 2026-12-20 "Release workflow first (Recommended)"
  - owner 2026-12-20 (first message)
  - owner dialog 2026-12-20 "Ecovacs via Bumper, any robot (Recommended)"
  - owner dialog 2026-12-20 "Signed APK releases for Obtainium (Recommended),Dependabot + bot app (Recommended),Docs site"
---

# Master plan

## Goal

An Android app that gives the owner full control of every Ecovacs robot vacuum
a self-hosted Bumper server lists, with no Ecovacs cloud, installed on the
phone through Obtainium
([scope](../decisions/scope-ecovacs-via-bumper.md),
[releases](../decisions/obtainium-releases.md)).

## Features

| Area | Status | PR |
|:-----|:-------|:---|
| Bootstrap: README, LICENSE, AGENTS.md | done | commit `dcbe3d9`, pushed to `main` |
| OKF brain and the CI `brain` and `ci` jobs ([decision](../decisions/okf-brain.md)) | done | [#1](https://github.com/marvinformatics/bumper-app/pull/1) |
| Gradle build, JUnit tests, the format job, and the brain check as a JUnit test ([toolchain](../decisions/toolchain.md), [app PR calls](../decisions/app-pr-calls.md)) | done | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Robot discovery: every robot the Bumper server lists | done, not yet run on a device | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Status and controls: state, battery, start, pause, stop, return to dock, locate | done, not yet run on a device | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Map with rooms, and room cleaning | done, not yet run on a device | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Zone cleaning | done, not yet run on a device | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| No-go zones | done, not yet run on a device | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Settings: suction, water level, and the robot's other options | done, not yet run on a device | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Consumables: brushes, filter, mop, and their resets | done, not yet run on a device | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Schedules, read-only for now | done, not yet run on a device | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Release workflow: builds, signs from the `release` environment's secrets and attaches the APK; also publishes pre-releases for `-rc` tags ([decision](../decisions/obtainium-releases.md)) | in review, comes before rc.1 | [#6](https://github.com/marvinformatics/bumper-app/pull/6) |
| The owner's EC P-256 release key and the four `release` environment secrets ([decision](../decisions/test-prerelease.md)) | planned, the owner's step | |
| Read-only emulator check before any APK goes to the owner ([decision](../decisions/emulator-check.md)) | planned | |
| Test pre-release `v0.1.0-rc.1`, cut by the release workflow ([decision](../decisions/test-prerelease.md)) | planned, after the three rows above | |
| Integration tests against a fake Bumper server ([decision](../decisions/integration-tests.md)) | planned | |
| Docs site ([decision](../decisions/docs-site.md)) | started: `docs/` pages exist, no Jekyll site or Pages deploy yet | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Dependabot ([decision](../decisions/dependabot.md)) | planned | |

## Milestones

1. The project skeleton: brain, Gradle build with CI, docs site, Dependabot,
   signed releases.
2. A test pre-release the owner can install through Obtainium: the release
   workflow first, then a read-only emulator check, then `v0.1.0-rc.1` cut by
   the workflow.
3. A first release the owner can install through Obtainium, with robot
   discovery, status and controls.
4. Full control: map and rooms, zones, no-go zones, settings, consumables and
   schedules.

Every release is the owner's call.
