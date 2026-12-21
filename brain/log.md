# Log

Append-only. Dates are the owner's local dates.

## 2026-12-20

- Bootstrap: the repo `marvinformatics/bumper-app` was created, public, with README, LICENSE and AGENTS.md in commit `dcbe3d9` on `main`.
- Brain created: schema, index, log, conflicts and master plan, with the validator `scripts/check-brain.main.kts` and the CI `brain` and `ci` jobs.
- Ingested the owner's first message ("full control of vacuum", installed only through Obtainium): [scope](decisions/scope-ecovacs-via-bumper.md), [releases](decisions/obtainium-releases.md).
- Ingested the owner pointing at the existing local scaffold as the place to build the app; the local path is not recorded.
- Ingested "follow /new-feature and /new-project principles": [working with the owner](decisions/working-with-the-owner.md), [OKF brain](decisions/okf-brain.md).
- Ingested the repo dialog answer: [public repo](decisions/public-repo.md).
- Ingested the license dialog answers, MITNC-1.0 copied from its published text: [license](decisions/license.md).
- Ingested the session go-ahead: agents may open and merge PRs on APPROVE plus green CI for this session; releases still ask the owner each time ([working with the owner](decisions/working-with-the-owner.md)).
- Ingested the purpose answer, Ecovacs via Bumper, any robot, dropping the scaffold's Xiaomi stub and manual floor field: [scope](decisions/scope-ecovacs-via-bumper.md).
- Ingested the toolchain answer: [toolchain](decisions/toolchain.md).
- Ingested the pieces answer, signed APK releases, Dependabot with the bot app, and a docs site: [releases](decisions/obtainium-releases.md), [Dependabot](decisions/dependabot.md), [docs site](decisions/docs-site.md); the [master plan](plan/master-plan.md) lists them.
- Session logistics, not a project decision: the owner first chose to continue in a fresh session, then replaced that with "Get the work going here".
- The brain PR [#1](https://github.com/marvinformatics/bumper-app/pull/1) merged; the [master plan](plan/master-plan.md) marks the brain done.
- The schema's and this log's date note now says "UTC−3 local dates" instead of naming a city, so the brain does not reveal where the owner lives.
- The app PR [#3](https://github.com/marvinformatics/bumper-app/pull/3) merged: Gradle build, unit tests, CI, and every feature area up to read-only schedules, not yet run on a device. The [master plan](plan/master-plan.md) marks them done; `docs/` pages started.
- Recorded the manager's calls from #3's reviews: [app PR calls](decisions/app-pr-calls.md).
- Ingested the owner's questions on integration tests, an emulator run and a first APK, and the three dialog answers: [test pre-release](decisions/test-prerelease.md), [emulator check](decisions/emulator-check.md), [integration tests](decisions/integration-tests.md). The root AGENTS.md's "no integration tests for now" was a statement of state, not an order, so no conflict.
- Conflict raised: the pre-release was to be debug-signed, and Android's default debug key is RSA, against the earlier "never RSA" release order.
- The owner resolved it the same day: rc.1 is signed with the permanent EC P-256 release key, kept in a local keystore outside the repo ([conflicts](conflicts.md)).
- The schema now explains the `brain` job's Kotlin 2.4 check, and that `BrainTest` runs the validator through `gradlew test`.
- Conflict raised: the manager's plan to build rc.1 locally and upload it by hand, against the root AGENTS.md rule that only the release workflow builds and signs releases.
- The owner resolved it the same day: the release workflow comes first, allows pre-releases for `-rc` tags, and cuts rc.1 from repo secrets ([conflicts](conflicts.md), [test pre-release](decisions/test-prerelease.md)).
- The schema now cites owner quotes by date only, calls brain dates the owner's local dates, and defines the manager-call page layout; [app PR calls](decisions/app-pr-calls.md) follows it and links the red-main rule instead of restating it.
- PR [#4](https://github.com/marvinformatics/bumper-app/pull/4) merged with green CI; the owner waived its re-review, since brain changes no longer need one.
- Ingested "Brain changes can go straight to main. No need for pr nor build". It conflicted with the root AGENTS.md's PR rule for brain changes; the owner resolved it the same day: admin bypass `always`, brain-only commits go direct after a local validator run, and brain-only pushes start no build ([brain changes go direct](decisions/brain-direct-to-main.md), [conflicts](conflicts.md)).
- The ruleset "Protect main" now has its admin bypass in `always` mode. The commit that added this line went straight to `main` and also changed the root AGENTS.md and `build.yml`; the owner's answer named those edits, so that one commit was covered.
- Manager call from the review of release PR [#6](https://github.com/marvinformatics/bumper-app/pull/6): the signing secrets move from repo secrets to a `release` environment that only `v*` tags can use, so no pull-request run can read the key ([release calls](decisions/release-calls.md)); [signed releases](decisions/obtainium-releases.md), [test pre-release](decisions/test-prerelease.md) and the [master plan](plan/master-plan.md) now say so.
- The read-only emulator check ran and passed on #3's code, after its review fixes: an Android 11 emulator against the owner's Bumper server, no commands sent, no crashes ([emulator check](decisions/emulator-check.md)). Its screenshots stay outside the repo.

## 2026-12-21

- PRs [#5](https://github.com/marvinformatics/bumper-app/pull/5), [#6](https://github.com/marvinformatics/bumper-app/pull/6), [#7](https://github.com/marvinformatics/bumper-app/pull/7), [#8](https://github.com/marvinformatics/bumper-app/pull/8) and [#9](https://github.com/marvinformatics/bumper-app/pull/9) merged: app review follow-ups, the release workflow and its follow-ups, and the build's Kotlin plugin and download-retry fix. The [master plan](plan/master-plan.md) marks the release workflow done.
- Status question "Url for obtanium": the owner was given the repo URL, to add in Obtainium with "Include prereleases" on. No decision changed.
- Ingested "Set for me": the manager created the `release` environment, limited to `v*` tags, and its four `BUMPER_*` signing secrets ([test pre-release](decisions/test-prerelease.md), [signed releases](decisions/obtainium-releases.md)).
- Ingested the dialog answer "Publish v0.1.0-rc.1 (Recommended)": rc.1 is cut by the release workflow from `main`'s green commit `0863a33`. The emulator check ran on #3's code, not on `0863a33`; that is a fact, not a conflict.
- rc.1 was published. Obtainium found no release until "Include prereleases" was on, then reported a signing conflict with a copy of the app signed by another key; after that copy was uninstalled, it installed rc.1. Release signing works; only that first install needed an uninstall ([test pre-release](decisions/test-prerelease.md)).
- Owner bug report on rc.1: "If I use Android back, it close the app instead of navigating to previous screen." A coding agent fixes it in a PR before the integration tests ([master plan](plan/master-plan.md)).
- Owner question "How do I edit map?": a usage question; no decision changed.
- Owner request: "There are 2 table with chairs.  Can you set no go areas benit it. Half way into the chairs. Robot has the habit of getting stuck if goes all way in". The robot gets stuck when it goes fully under the two tables with chairs, so the owner wants no-go zones reaching halfway under them. Who draws them is waiting on the owner's answer. No map coordinates or home layout are recorded.
- Ingested the dialog answer "Claude proposes, I confirm": an agent proposes the two zones on a render of the map, and they are written to the robot only after the owner's OK ([no-go under the tables](decisions/no-go-under-tables.md)). A read-only agent is drafting the proposal.
- Ingested the owner's answer on the first proposal: "A +B is a single table. Merge in a single area.", plus where the second table is (grid labels left out). The zones are being redrawn as one merged zone and one for the second table; nothing goes to the robot until the owner OKs them ([no-go under the tables](decisions/no-go-under-tables.md)).
- The Android Back fix is in PR [#10](https://github.com/marvinformatics/bumper-app/pull/10), under fresh review.
- Owner question: "It my robot scheduled to run every night at super odd hours?" A read-only check found one enabled schedule: a full auto clean every day at night, created by "app", most likely the old Ecovacs app. The answer to the owner is pending; nothing changed on the robot.
- The owner answered "Merge t1 and T2 into a single no go zone, then add" on the redrawn zones, then withdrew it: "Sorry, didn't realized there is a new map", "T1 and T2 look correct". T1 and T2 go in as two zones and are being written to the robot ([no-go under the tables](decisions/no-go-under-tables.md), [conflicts](conflicts.md)).
- PR #10's review: APPROVE, with fixes made first: real Compose back tests and per-mode drafts.
- T1 and T2 were written to the robot as two no-go zones and read back; the robot now has five ([no-go under the tables](decisions/no-go-under-tables.md)).
- Ingested the dialog answer "Leave it": the robot's existing nightly schedule is kept as is ([schedule kept](decisions/robot-schedule-kept.md)). Schedule editing was offered only inside an option the owner did not choose, so it is not a plan item.
- Ingested "I would like app to be able to configure schedule, and to get a notification once it completes": schedule editing and a cleaning-finished notification join the [master plan](plan/master-plan.md), waiting on the owner's design answers ([decision](decisions/schedules-and-notifications.md)). It supersedes the earlier note that schedule editing was not a plan item; it extends "Leave it", so it is not a conflict.
- Removed a stray blank line in `index.md`'s Scope list.
- Ingested four dialog answers: notifications through Google push ("Can't we make Google notification?"), full schedule editing ("Full: add, edit, delete (Recommended)"), the watcher's code in this repo ("In the bumper-app repo (Recommended)"), and an agent registering the app in the owner's existing Firebase project with the existing key ("Yes, try with the key (Recommended)"). Names of another project, its Firebase project, a key path and a cleaning hour were dropped from the quotes ([push notifications](decisions/push-notifications.md), [schedule editing](decisions/schedules-and-notifications.md)).
- Recorded two manager calls: the Firebase config stays out of the public repo, with push off when it is absent; and the order of work, Back fix, schedule editing, watcher and push, then the integration tests ([calls](decisions/push-calls.md)).
- Owner question: "We had several screen shots from original app, are we covering it all?" A read-only agent is auditing the app against the original Ecovacs app's screenshots, kept outside the repo. The [master plan](plan/master-plan.md) changes once the owner picks from the gaps.
- The owner picked all four gaps: warnings and error text, the cleaning log, map editing on the robot, and cleaning extras. They join the [master plan](plan/master-plan.md) in that order, after schedule editing and the push, before the integration tests. Unconfirmed robot commands are checked against primary sources and tried once on the T9, with the owner's OK before any write ([original-app gaps](decisions/original-app-gaps.md)).
- PR [#10](https://github.com/marvinformatics/bumper-app/pull/10), the Back fix, merged after its third fresh review.
- Ingested the dialog answer "Wait for schedules": `v0.1.0-rc.2` comes after schedule editing merges and carries the Back fix with it ([rc.2](decisions/rc2-after-schedules.md)).
- Ingested two dialog answers: a temporary read-only listener watches tonight's scheduled clean and is removed after ("Tonight's [night-time] clean (Recommended)"), and pushes go out for a finished clean and for the robot stuck or in error, not for a clean the owner stopped ([push notifications](decisions/push-notifications.md)).
- Recorded a manager call: the first real `setSched_V2` test waits for the owner's OK and uses a disabled test schedule only ([calls](decisions/push-calls.md)).
- Conflict raised: the manager's call to log redacted payload values goes beyond the owner's approval of event names only. Open, needs the owner ([conflicts](conflicts.md)).
- The owner resolved it: "This should be safe enough". The listener logs values with location and identifiers removed ([conflicts](conflicts.md)).
- Ingested "For robot stuck.... Can server resume cleaning in 5 minutes?" and the answer "Any error. 2 tries. 5 minutes interval between tries", chosen over the recommended "Stuck only, 2 tries" after the warning that retries can grind a tangled brush or a hung wheel. The watcher resumes on any error, at most twice per job, five minutes apart, then pushes "needs you"; it is no longer read-only ([push notifications](decisions/push-notifications.md)).
- Recorded a manager call: the listener and the watcher connect to Bumper's broker as `<name>@bumper/<resource>`, leaving one client row each in Bumper's database ([calls](decisions/push-calls.md)).
- Recorded a manager call, told to the owner: the watcher pushes on the first error, on each resume, and on the give-up ([calls](decisions/push-calls.md)).
- Ingested "Do a quick area clean now.. Faster this way": the manager started a small custom-area clean of about 2 × 1.5 m of open floor, which the listener is capturing, so the capture no longer waits for the night clean; the listener stays up for it anyway ([push notifications](decisions/push-notifications.md)).
