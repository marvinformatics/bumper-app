---
type: plan
title: Master plan
updated: 2026-12-20
sources:
  - owner 2026-12-20 (first message)
  - owner dialog 2026-12-20 "Ecovacs via Bumper, any robot (Recommended)"
  - owner dialog 2026-12-20 "Signed APK releases for Obtainium (Recommended),Dependabot + bot app (Recommended),Docs site"
---

# Master plan

## Goal

An Android app that gives the owner full control of every Ecovacs robot vacuum
a self-hosted Bumper server lists, with no Ecovacs cloud and no Home
Assistant, installed on the phone through Obtainium
([scope](../decisions/scope-ecovacs-via-bumper.md),
[releases](../decisions/obtainium-releases.md)).

## Features

| Area | Status | PR |
|:-----|:-------|:---|
| Bootstrap: README, LICENSE, AGENTS.md | done | commit `dcbe3d9`, pushed to `main` |
| OKF brain and the CI `brain` and `ci` jobs ([decision](../decisions/okf-brain.md)) | in review | [#1](https://github.com/marvinformatics/bumper-app/pull/1) |
| Gradle build, JUnit tests, the format job, and the brain check as a JUnit test ([toolchain](../decisions/toolchain.md)) | planned | |
| Robot discovery: every robot the Bumper server lists | planned | |
| Status and controls: state, battery, start, pause, stop, return to dock | planned | |
| Map with rooms, and room cleaning | planned | |
| Zone cleaning | planned | |
| No-go zones | planned | |
| Settings: suction, water level, and the robot's other options | planned | |
| Consumables: brushes, filter, mop, and their resets | planned | |
| Schedules, read-only for now | planned | |
| Signed APK releases for Obtainium ([decision](../decisions/obtainium-releases.md)) | planned | |
| Docs site ([decision](../decisions/docs-site.md)) | planned | |
| Dependabot ([decision](../decisions/dependabot.md)) | planned | |

## Milestones

1. The project skeleton: brain, Gradle build with CI, docs site, Dependabot,
   signed releases.
2. A first release the owner can install through Obtainium, with robot
   discovery, status and controls.
3. Full control: map and rooms, zones, no-go zones, settings, consumables and
   schedules.

Every release is the owner's call.
