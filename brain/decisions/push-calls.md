---
type: decision
title: Calls the manager made for push, schedule writes and the order of work
updated: 2026-12-21
---

# Calls the manager made for push, schedule writes and the order of work

Manager decisions, not owner orders, made on 2026-12-21 while planning
[push notifications](push-notifications.md) and
[schedule editing](schedules-and-notifications.md). The owner can change any
of them; that is a new decision, not a conflict.

## The Firebase config stays out of the public repo

- Call: `google-services.json` and the Firebase project id are never
  committed. The build reads the Firebase config from a local file or a CI
  secret; when it is absent, push is off and the app works without it. PR CI
  builds without it, and `release.yml` supplies it from a `release`
  environment secret.
- Reason: the repo is public, and the config names the owner's existing
  Firebase project, which this repo must not reveal.
- Applied: not yet; the app's push PR.

## The order of work

- Call: PR [#10](https://github.com/marvinformatics/bumper-app/pull/10) (Back)
  first, then schedule editing, then the watcher with the app's push. The
  integration tests against a fake Bumper server come after these; the
  watcher's own tests come with the watcher.
- Reason: the owner's latest requests go first, smallest first; the
  integration tests then cover the finished client.
- Applied: the [master plan](../plan/master-plan.md).

## The first real schedule write needs the owner's OK

- Call: the first test of `setSched_V2` on the real robot waits for the
  owner's OK. It adds a disabled test schedule, then changes and deletes it,
  and never touches the robot's existing schedule
  ([schedule kept](robot-schedule-kept.md)).
- Reason: schedule writes are known from a single third-party source; no
  official library implements them.
- Applied: the owner gave the OK on 2026-12-21 for a six-step test with
  read-backs, run after the review fixes of
  [#11](https://github.com/marvinformatics/bumper-app/pull/11). It ran on
  2026-12-21 and passed, with the existing schedule unchanged
  ([schedule editing](schedules-and-notifications.md)).

## The overnight listener logs redacted values

The owner approved this call after it was raised as a conflict
([conflicts](../conflicts.md)).

- Call: the overnight listener logs payload values with location and
  identifiers redacted, not event names only.
- Reason: detecting the end of a clean needs the state and stop-reason
  values, not only the event names.
- Applied: tonight's listener.

## When the watcher pushes during an error

- Call: the watcher pushes on the first error, on each resume, and on the
  give-up ("needs you"). The owner was told exactly this.
- Reason: the owner's "Robot stuck or error" answer asks for the first push,
  so the owner can rescue the robot; the resume and give-up pushes show what
  the watcher did on its own.
- Applied: the watcher, when it lands.

## A robot stuck on its way to the dock gets the same two tries

- Call: when the robot is stuck while returning to the dock, the watcher
  retries with a "return to dock" command instead of a clean resume: at most
  two tries, five minutes apart, with the same battery gate and the same REST
  check right before sending.
- Reason: the owner's "Any error. 2 tries. 5 minutes interval between tries"
  covers this error too, and resuming a clean would be the wrong command for
  a robot that was heading home.
- Applied: [#12](https://github.com/marvinformatics/bumper-app/pull/12).

## A mid-job recharge is healthy

- Call: at the 5-minute check after a non-battery error, when the REST
  reading shows motion `goCharging` while a clean is running, the watcher
  treats it as healthy: it clears the error, with no extra "needs you" push
  and no retry.
- Reason: the robot heads to the dock to recharge mid-clean on its own and
  carries on afterwards, so it needs no rescue.
- Scope: the owner's low-battery push is untouched; it goes out when the
  error arrives ([push notifications](push-notifications.md),
  [conflicts](../conflicts.md)).
- Applied: [#12](https://github.com/marvinformatics/bumper-app/pull/12).

## The two tries count per error code within a job

- Call: the watcher keeps a separate count of two tries, five minutes apart,
  and a separate `gave_up`, for each error code within a job, not one count
  for the whole job.
- Reason: applies the owner's "Any error. 2 tries" (owner 2026-12-21) and
  "Every other error still gets the 2 resumes" (owner 2026-12-21): a second,
  different error in the same clean still gets its own two tries.
- Applied: [#12](https://github.com/marvinformatics/bumper-app/pull/12),
  after its fifth and sixth reviews.

## A give-up ends the retries for its whole stick

- Call: a `gave_up` ends the retries for every code that came in with the
  same stick, not only the code that gave up. Codes that arrive while the
  robot is still paused after both tries belong to that same stick.
- Reason: codes that arrive together describe one stuck robot; once it has
  had its two tries, more resumes for the other codes would only repeat them.
  A robot still paused has not moved since, so it is still the same stick.
- Applied: [#12](https://github.com/marvinformatics/bumper-app/pull/12),
  after its sixth and seventh reviews.

## A given-up code that comes back is pushed, not resumed

- Call: when a given-up code clears and comes back later in the same job, the
  watcher sends its error push again and runs a `not_resumed` check, with no
  resume. It pushes such a code again at most once per check cycle.
- Reason: the owner still hears about the new stick, while the robot gets no
  more than the two tries the owner set for that code; the once-per-cycle cap
  keeps a flapping code quiet.
- Applied: [#12](https://github.com/marvinformatics/bumper-app/pull/12),
  after its sixth and seventh reviews.

## No resume after a not_resumed, until the job ends

- Call: once the watcher sends a `not_resumed`, its no-resume latch stays on
  until the job ends.
- Reason: fewer commands to the robot.
- Applied: [#12](https://github.com/marvinformatics/bumper-app/pull/12),
  after its seventh review.

## Each error report is the robot's current set of codes

- Call: the watcher takes each `onError` report as the full set of codes the
  robot has right now; a code missing from a report has cleared.
- Reason: it is how the watcher tells a cleared code from a held one. Not yet
  confirmed on the T9.
- Applied: [#12](https://github.com/marvinformatics/bumper-app/pull/12),
  after its sixth review.

## A charging robot is never resumed or re-docked

- Call: the watcher reads the charge state over REST at each check; when the
  robot is charging, it never sends a resume or a "return to dock", it pushes
  the error only.
- Call: a transport failure on that read counts as unread; a robot refusal
  or a malformed answer counts as not charging. Re-reads after an unread are
  capped at 30 minutes, then the watcher sends `not_resumed`.
- Reason: a charging robot is already on the dock, and a command would pull
  it off its charge; the push still lets the owner step in. A transport
  failure says nothing about the robot, while a refusal or a bad answer is a
  reply that does not show charging; the cap keeps a lost link from holding
  the job open.
- Applied: [#12](https://github.com/marvinformatics/bumper-app/pull/12),
  after its fifth, sixth and seventh reviews.

## The watcher uses the owner's time zone

- Call: at deploy, the watcher gets the owner's time zone through its
  ConfigMap.
- Reason: push times and the cleaning log must read in the owner's local
  time.
- Applied: the watcher's deploy, in
  [#12](https://github.com/marvinformatics/bumper-app/pull/12).

## The listener and the watcher connect as Bumper clients

- Call: the listener and the watcher connect to Bumper's broker as
  `<name>@bumper/<resource>`. Each leaves one client row in Bumper's database,
  which is accepted.
- Reason: that is how a client joins Bumper's broker.
- Applied: tonight's listener, and the watcher when it lands.
