---
type: plan
title: Master plan
updated: 2026-12-22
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
a self-hosted Bumper server lists, with no Ecovacs cloud, and local control
of the owner's ROIDMI EVE, both through one hub service that is the app's
only API, installed on the phone through Obtainium
([scope](../decisions/scope-ecovacs-via-bumper.md),
[releases](../decisions/obtainium-releases.md)).

## Features

| Area | Status | PR |
|:-----|:-------|:---|
| Bootstrap: README, LICENSE, AGENTS.md | done | commit `dcbe3d9`, pushed to `main` |
| OKF brain and the CI `brain` and `ci` jobs ([decision](../decisions/okf-brain.md)) | done | [#1](https://github.com/marvinformatics/bumper-app/pull/1) |
| Gradle build, JUnit tests, the format job, and the brain check as a JUnit test ([toolchain](../decisions/toolchain.md), [app PR calls](../decisions/app-pr-calls.md)) | done | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Robot discovery: every robot the Bumper server lists | done, in rc.1 on the owner's phone | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Status and controls: state, battery, start, pause, stop, return to dock, locate | done, in rc.1 on the owner's phone | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Map with rooms, and room cleaning | done, in rc.1 on the owner's phone | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Zone cleaning | done, in rc.1 on the owner's phone | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| No-go zones | done, in rc.1 on the owner's phone | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Settings: suction, water level, and the robot's other options | done, in rc.1 on the owner's phone | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Consumables: brushes, filter, mop, and their resets | done, in rc.1 on the owner's phone | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Schedules, shown read-only (editing is a separate row below); the robot's existing schedule is kept ([decision](../decisions/robot-schedule-kept.md)) | done, in rc.1 on the owner's phone | [#3](https://github.com/marvinformatics/bumper-app/pull/3) |
| Review follow-ups for the app, and the build's Kotlin plugin and download-retry fixes | done | [#5](https://github.com/marvinformatics/bumper-app/pull/5), [#7](https://github.com/marvinformatics/bumper-app/pull/7), [#9](https://github.com/marvinformatics/bumper-app/pull/9) |
| Release workflow: builds, signs from the `release` environment's secrets and attaches the APK; also publishes pre-releases for `-rc` tags ([decision](../decisions/obtainium-releases.md)) | done | [#6](https://github.com/marvinformatics/bumper-app/pull/6), [#8](https://github.com/marvinformatics/bumper-app/pull/8) |
| The EC P-256 release key, and the `release` environment (`v*` tags only) with its four signing secrets ([decision](../decisions/test-prerelease.md)) | done 2026-12-21, set up by the manager at the owner's request | |
| Read-only emulator check before any APK goes to the owner ([decision](../decisions/emulator-check.md)) | done 2026-12-20 on #3's code; not repeated after #5 to #9 | |
| Test pre-release `v0.1.0-rc.1`, cut by the release workflow from `0863a33` ([decision](../decisions/test-prerelease.md)) | done 2026-12-21: published, installed on the owner's phone through Obtainium | [release](https://github.com/marvinformatics/bumper-app/releases/tag/v0.1.0-rc.1) |
| Android Back goes to the previous screen instead of closing the app (owner's bug report on rc.1) | done 2026-12-21; released in rc.2 | [#10](https://github.com/marvinformatics/bumper-app/pull/10) |
| No-go zones that reach halfway under the two tables with chairs, where the robot gets stuck ([decision](../decisions/no-go-under-tables.md)) | done 2026-12-21: T1 and T2 written to the robot as two zones and read back; T2 moved 2026-12-21 at the owner's request so one edge lines up with a piece of furniture, confirmed on the map image, written as zone 5 with the old zone 4 deleted; five zones, read back | |
| Schedule editing, full: add, edit, delete; on/off, time, days, whole house or chosen rooms ([decision](../decisions/schedules-and-notifications.md)) | done 2026-12-21, merged after its fifth review; the live test with a disabled test schedule passed, the existing schedule unchanged; the openMap test flake gets a mechanism fix in a follow-up PR | [#11](https://github.com/marvinformatics/bumper-app/pull/11) |
| UI tests wait for an idle dispatcher instead of polling against a clock, the mechanism fix for the openMap flake | done 2026-12-21, merged as `b8f7e72`; its new `IdlingDispatcherTest` raced on correct code and turned `main` red | [#13](https://github.com/marvinformatics/bumper-app/pull/13) |
| Fix the `IdlingDispatcherTest` race with a latch, so `main` goes green; one admin-bypass merge once its test job is green ([decision](../decisions/admin-merge-15.md)) | done 2026-12-21, merged as `e784fc3` with the one-off admin bypass; `main` green | [#15](https://github.com/marvinformatics/bumper-app/pull/15) |
| Pre-release `v0.1.0-rc.2` with the Back fix, schedule editing and push ([decision](../decisions/rc2-after-schedules.md)) | done 2026-12-21: published as a pre-release, versionCode 10002, same signing cert, Firebase config included ([rollout](../decisions/push-rollout.md)) | |
| Deploy the watcher next to Bumper, config and Secret out-of-band; check `/healthz`, MQTT and a "finished" push from tonight's clean ([decision](../decisions/push-rollout.md)) | deployed and healthy 2026-12-21, redeployed from `ed559f1`; its startup check sees Bumper's REST API with one robot; the "finished" push from tonight's clean is still to confirm | |
| Set `BUMPER_GOOGLE_SERVICES_B64` in the `release` environment, straight from the local file ([decision](../decisions/push-rollout.md)) | done 2026-12-21 | |
| Watcher follow-up: the CA file named in the docs, a startup log and a REST check at start | done 2026-12-21, merged normally as `ed559f1` | [#14](https://github.com/marvinformatics/bumper-app/pull/14) |
| Register the app in the owner's existing Firebase project ([decision](../decisions/push-notifications.md)) | done 2026-12-21: registered, its config file saved privately, outside the repo | |
| Read-only listener on real cleans, to learn how the robot reports the end of a clean ([decision](../decisions/push-notifications.md)) | first sample done 2026-12-21: a finished clean is `onCleanInfo_V2` with trigger `workComplete` ([concept](../concepts/clean-end-detection.md)); stays up for the night clean as a second sample, then is removed | |
| Push to the phone when a cleaning finishes (area and time) or the robot is stuck or in error, from a watcher next to Bumper; on any error the watcher pushes, resumes the clean at most twice per error code within a job, five minutes apart, pushing on each resume, then pushes "needs you"; Firebase config kept out of the repo ([decision](../decisions/push-notifications.md), [calls](../decisions/push-calls.md)) | done 2026-12-21, merged as `92a711b`, main green; tries and `gave_up` count per error code within a job, and a `gave_up` ends the retries for its whole stick, which includes codes arriving while the robot is still paused; a given-up code that comes back gets its push, at most once per check cycle, and a `not_resumed` check, no resume; after a `not_resumed` no resume until the job ends; a charging robot, read over REST at each check, is never resumed or re-docked, only pushed, with unread re-reads capped at 30 minutes; no resume on a low-battery stop or under 20% charge, only a push, sent when the error arrives; a mid-job recharge seen at the 5-minute check is healthy, with no extra push and no retry | [#12](https://github.com/marvinformatics/bumper-app/pull/12) |
| No-go zone editor in the app: add, move, resize and delete zones; Save writes the new zone before deleting the old one ([decision](../decisions/no-go-editor.md)) | done 2026-12-21, merged as `1d85a53`, `main` green; released in rc.3 with the ROIDMI work | [#16](https://github.com/marvinformatics/bumper-app/pull/16) |
| Pre-release `v0.1.0-rc.3` with the no-go editor and the ROIDMI work ([decision](../decisions/rc3-with-roidmi.md)) | waiting, on the owner's "Wait" 2026-12-21; the app switch to the hub is merged; owner 2026-12-22: "After the ROIDMI test (Recommended)", approved to publish once today's ROIDMI test passes; the manager confirms with the owner once more before publishing (manager reading) | |
| Warnings and error text: consumable warnings on Home with hours left, also sent as a push; readable error messages instead of codes ([decision](../decisions/original-app-gaps.md)) | planned, after the no-go editor | |
| Cleaning log: past cleans with time, m² and minutes, and a detail view with the map and path; the watcher records each finished clean ([decision](../decisions/original-app-gaps.md)) | planned, after warnings | |
| Map editing on the robot: room names, combining and dividing rooms, renaming the map, virtual wall lines, no-mop zones ([decision](../decisions/original-app-gaps.md)) | planned, after the cleaning log; unconfirmed commands checked against primary sources and tried once on the T9, with the owner's OK before any write; no-go editing moved out to its own row, ahead | |
| Cleaning extras: several zones in one custom clean with sizes, the live cleaning path, firmware version, carpet boost ([decision](../decisions/original-app-gaps.md)) | planned, after map editing; carpet boost checked like map editing | |
| ROIDMI EVE feasibility: a read-only local check ([decision](../decisions/roidmi-feasibility.md)) | done 2026-12-21: model `roidmi.vacuum.v60`; the token saved privately, never printed; one local miio status read worked; its control channel cannot be intercepted; the passive capture shows a map snapshot uploaded about every 6 s over fresh HTTPS connections to Xiaomi storage, with signed URLs from the pinned control channel | |
| ROIDMI EVE map, before the block: one download from Xiaomi's cloud (the owner approves the sign-in) to learn the format and keep a static floor plan; a short test redirecting the map-upload host to a proxy ([decision](../decisions/roidmi-feasibility.md)) | map downloaded 2026-12-21 and stored privately; the upload redirect is on, waiting for the next clean; the plugin study is done: all controls are local miot, schedules live on the robot, the map, history and event pushes are cloud only, the map format is documented | |
| ROIDMI EVE design, as a doc PR: hub, app support, pushes, internet block ([decision](../decisions/roidmi-feasibility.md)) | done 2026-12-21: reviewed twice; the first review's ROIDMI robustness changes were folded into the hub rework, and the second approved it at `10a0296`; merged as `3700ae5` | [#17](https://github.com/marvinformatics/bumper-app/pull/17) |
| One hub service in Python, the app's only API and the only internet-facing service: an Ecovacs driver over Bumper's REST and MQTT and a ROIDMI driver over miio, built together; it absorbs the push watcher and auto-resume; phones pair once on the local network with the Bumper username and password and get their own token, listed and revoked only at home; pushes stay as they are; room names kept in the hub; Bumper and the ROIDMI local only, Bumper's web UI loses its public route and the hub takes over its hostname ([decision](../decisions/single-gateway.md)) | step 1, the hub skeleton and auth, merged 2026-12-21 as `7430a28` after two reviews and a per-address connection cap, `main` green; deployed 2026-12-21: healthy and connected to the broker, the second public hostname answers 401 on every path, the LAN listener refuses node and pod addresses and serves the ECDSA certificate; pushes through the hub proven 2026-12-22: the T9's "finished" push reached the owner's phone; each later step deploys after it merges on the owner's standing go-ahead; the hub runs under a second public hostname from step 1, and the hostname swap waits until step 5 (manager call); step 5 waits for rc.3 | [#18](https://github.com/marvinformatics/bumper-app/pull/18) |
| Reissue the owner's certificate as ECDSA P-256 instead of RSA 2048, for the hub's LAN listener and every site using it; a change in the owner's cluster, done with the owner ([decision](../decisions/single-gateway.md)) | done 2026-12-21: reissued as ECDSA P-256, still issued by Let's Encrypt | |
| Retire the separate watcher deployment once the hub runs with parity (cleanup in the owner's cluster) ([decision](../decisions/single-gateway.md)) | done 2026-12-21: the deployment was removed when hub step 1 went in, rollback kept; pushes were down about 35 s | |
| Hub step 2: the Ecovacs driver at parity, a neutral map with a carpet cell, and network info in settings ([decision](../decisions/single-gateway.md)) | done 2026-12-21: merged as `ebbe477` after three review rounds; the hub accepts zone edits on robot zones whose corners are off the 50 mm grid, and the minimum size applies only to new zones and to sides shrinking below it; deployed, with read-only checks against the real robot all passing (status, settings, map, zones, schedules, consumables, positions), and reads create no room names | [#19](https://github.com/marvinformatics/bumper-app/pull/19) |
| A shareable kustomize overlay example for the hub, with placeholders and no domain, under `hub/deploy/example`; the owner's real overlay references this repo remotely instead of copying the hub code ([decision](../decisions/single-gateway.md)) | done 2026-12-21: merged as `898478c`; the owner's overlay now references this repo by commit, with no code copied | [#20](https://github.com/marvinformatics/bumper-app/pull/20) |
| Hub step 3: the ROIDMI driver, basic set ([decision](../decisions/single-gateway.md)) | merged 2026-12-21 as `aa8cb57` after two reviews (a stall-induced test flake fixed with an injected clock); deployed for reads only, ROIDMI pushes off, polling every 15 s with no errors; the firmware property is empty on this unit, so a config override is planned for the no-go gate | [#21](https://github.com/marvinformatics/bumper-app/pull/21) |
| First live ROIDMI writes through the hub: one try per command, read back after each step ([decision](../decisions/roidmi-feasibility.md)) | allowed 2026-12-22 from a morning hour, only after a fresh confirmation from the owner | |
| Hub step 4: the app switches to the hub (pairing, Keystore token, capabilities, robot in pushes, room-name upload) ([decision](../decisions/single-gateway.md)) | done 2026-12-21: merged as `5dd2ee2` after two reviews; the Bumper login stays until pairing (manager call), the public URL is accepted only as https under the paired LAN host's parent domain, only the hub's own 401 unpairs; release jobs got a 20-minute timeout; not released | [#22](https://github.com/marvinformatics/bumper-app/pull/22) |
| Hub follow-up: clean up an orphan phone after a refused pairing, and the ROIDMI firmware override for the no-go gate ([decision](../decisions/single-gateway.md)) | done 2026-12-21: merged as `fc5eb82` and deployed; the firmware comes from config because the robot's property is empty | [#23](https://github.com/marvinformatics/bumper-app/pull/23) |
| Hub step 6: ROIDMI auto-resume, the T9's rule ([decision](../decisions/roidmi-feasibility.md)) | merged 2026-12-21 as `617a4b4` after two reviews, deployed with auto-resume and pushes off, only logging what it would do; an app stop always wins over a pending resume, recovery cancels the check, a comeback fault gets its second try, low battery is skipped in both modes as on the T9; switching it on needs the owner's live test and word | [#24](https://github.com/marvinformatics/bumper-app/pull/24) |
| Hub step 7: ROIDMI static map and room, area and spot cleaning ([decision](../decisions/roidmi-feasibility.md)) | merged 2026-12-21 as `7f3bb13` after two reviews; the map decoder matches the reference exactly and refuses malformed files safely; deployed with no map file and map cleaning off; the robot's map memory reads off, so its map capabilities stay hidden | [#25](https://github.com/marvinformatics/bumper-app/pull/25) |
| ROIDMI live tests with the owner: the first writes, the resume actions needed to switch on auto-resume, the room, area and spot tries, and whether to turn on the robot's map memory, a robot write without which it may rebuild its map each clean ([decision](../decisions/roidmi-feasibility.md)) | started early 2026-12-22 on the owner's go, "Test now, before [the scheduled clean]", to be docked shortly before the robot's own daily clean; all three extras approved, map memory turned on before the first clean (manager call); the owner watches at home; room tries on the old map, no Xiaomi sign-in, a stale room id as the unknown-map-id test; the mop-attached read fix merged as `0504fd3` on the manager's review and deployed | [#26](https://github.com/marvinformatics/bumper-app/pull/26) |
| Hub step 8: ROIDMI no-go zones and walls ([decision](../decisions/roidmi-feasibility.md)) | waiting for the ROIDMI live tests | |
| Hub step 9: ROIDMI schedules, do-not-disturb, consumables and settings ([decision](../decisions/roidmi-feasibility.md)) | waiting for the ROIDMI live tests | |
| Hub step 10: a ROIDMI cleaning log kept by the hub ([decision](../decisions/roidmi-feasibility.md)) | waiting for the ROIDMI live tests | |
| ROIDMI EVE in the app, through the hub: in steps, basic first: status, start, pause, dock, fan and mode, pushes (finished, stuck) and the T9's auto-resume rule; then room, zone and spot cleaning on the static map, no-go zones and walls, room rename, schedule editing, do-not-disturb, consumables and a cleaning log kept by the hub; no live map | in progress through the hub steps above; built and verified before the internet block | |
| Hub step 11, the lockdown trial: cut the ROIDMI EVE off the internet with REJECT rules, letting only NTP (UDP 123) out, after a 24-hour trial covering a scheduled run and a power cycle; Mi Home, the live map, history and event pushes stop working, the schedules on the robot keep running | planned, after steps 8 to 10 and only once local control is proven (manager calls) | |
| Integration tests against a fake Bumper server ([decision](../decisions/integration-tests.md)) | planned, after the no-go editor and the four gap rows above | |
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
