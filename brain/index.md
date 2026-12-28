# bumper-app brain

What the owner decided for bumper-app, why, and where it is going. Read this
page and the master plan before any work; open the rest only as the task needs.
How the brain works: [AGENTS.md](AGENTS.md).

## Start here

- [Master plan](plan/master-plan.md): goal, feature areas with status, milestones
- [Conflicts](conflicts.md): owner orders that conflict or were reversed, and the open ones
- [Log](log.md): history of ingests

## Decisions

### Scope

- [Full control of every Ecovacs robot that Bumper lists, and the ROIDMI EVE](decisions/scope-ecovacs-via-bumper.md)
- [Schedule editing and a notification when cleaning finishes](decisions/schedules-and-notifications.md)
- [Cleaning-finished notifications through Google push, from a watcher in this repo](decisions/push-notifications.md)
- [Four gaps from the original app join the plan](decisions/original-app-gaps.md)
- [A no-go zone editor in the app, started ahead of the other original-app gaps](decisions/no-go-editor.md)
- [Every attention push shows on the map where the robot is, then a live trail for the T9](decisions/robot-location-in-alerts.md)
- [Tapping an alert opens the robot, its error and the map with its location](decisions/alert-tap-opens-robot.md)
- [A quick switch between robots in the app](decisions/robot-switch.md)
- [The ROIDMI EVE joins the app through the hub, then is cut off the internet](decisions/roidmi-feasibility.md)
- [One hub service is the app's only API and the only service reachable from the internet](decisions/single-gateway.md)
- [No-go zones halfway under the two tables, proposed by Claude and confirmed by the owner](decisions/no-go-under-tables.md)
- [The robot's existing nightly schedule stays as it is](decisions/robot-schedule-kept.md)

### Build, release and repository

- [A public repo, marvinformatics/bumper-app, with package com.velo.bumperapp](decisions/public-repo.md)
- [Licensed under MITNC-1.0, copied verbatim from its published text](decisions/license.md)
- [Gradle wrapper on JDK 21, Spotless with ktfmt, Feign, JUnit, GitHub Actions](decisions/toolchain.md)
- [CI and the release build take Java from Amazon Corretto instead of Temurin](decisions/java-from-corretto.md)
- [Signed APKs on GitHub releases, for Obtainium](decisions/obtainium-releases.md)
- [Dependabot, with automated PRs from the marvinformatics bot](decisions/dependabot.md)
- [A test pre-release v0.1.0-rc.1, cut by the release workflow with the permanent EC P-256 key](decisions/test-prerelease.md)
- [The next pre-release, v0.1.0-rc.2, waits for schedule editing and push](decisions/rc2-after-schedules.md)
- [Deploy the push watcher, set the app's Firebase release secret, then publish rc.2](decisions/push-rollout.md)
- [The next pre-release, v0.1.0-rc.3, waits to bundle the no-go editor with the ROIDMI work](decisions/rc3-with-roidmi.md)
- [Pre-release v0.1.0-rc.4 with the robot switch and the App section in Settings](decisions/rc4-robot-switch.md)
- [Pre-release v0.1.0-rc.5 with the silent-robot alert and ROIDMI fault names](decisions/rc5-silent-robot.md)
- [Pre-release v0.1.0-rc.6, where tapping an alert opens the robot's map](decisions/rc6-alert-tap.md)
- [Pre-release v0.1.0-rc.7, where a phone that cannot reach its hub keeps its robot](decisions/rc7-hub-out-of-reach.md)

### Testing

- [A read-only emulator run before any APK goes to the owner](decisions/emulator-check.md)
- [Integration tests against a fake Bumper server](decisions/integration-tests.md)

### Manager calls

- [Calls the manager made in the app PR's reviews](decisions/app-pr-calls.md)
- [Calls the manager made in the release PR's reviews](decisions/release-calls.md)
- [Calls the manager made for push, schedule writes and the order of work](decisions/push-calls.md)

### Docs and process

- [A docs site, Jekyll with just-the-docs on GitHub Pages](decisions/docs-site.md)
- [How sessions work with the owner](decisions/working-with-the-owner.md)
- [bumper-app keeps an OKF brain, updated by a dedicated agent](decisions/okf-brain.md)
- [Brain-only commits go straight to main, with no PR and no build](decisions/brain-direct-to-main.md)
- [One admin-bypass merge for #15, which turns main green again](decisions/admin-merge-15.md)

## Concepts

- [How the T9 reports the end of a clean](concepts/clean-end-detection.md)
