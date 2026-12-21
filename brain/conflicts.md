---
type: conflicts
title: Conflicting and reversed owner orders
updated: 2026-12-21
---

# Conflicting and reversed owner orders

How entries are written: [AGENTS.md](AGENTS.md#recording-a-conflict).

## Open, needs the owner

None.

## Resolved

### How the app reaches the ROIDMI bridge

- 2026-12-21, owner, dialog answer "Behind existing basic auth
  (Recommended)", option text: "Same [public address of the Bumper web UI]
  and password; works from outside home too." Asks for: the bridge reachable
  from the internet behind the existing basic auth.
- 2026-12-21, owner, later the same day: "Can we make and adapter between
  bumper and roidmi.... So the app talks a single protocol.  That becomes the
  only thing exposed to the internet and we make it only possible to
  authenticate over local network.  Bumper and roidmi are local only". Asks
  for: one gateway as the only internet-facing service, with the bridge and
  Bumper local only and pairing only from the local network.
- Resolution, by the owner, the same day: the follow-up answers "One hub
  service (Recommended)", "Pair on LAN, token after (Recommended)", "Make it
  LAN only (Recommended)" and "Together" replace the basic-auth answer. The
  app reaches the ROIDMI only through the hub, which is the only
  internet-facing service; pairing works only from the local network.
  Applied in [single gateway](decisions/single-gateway.md).

### A push for a low-battery recharge mid-clean

- 2026-12-21, owner, dialog answer "Skip low battery (Recommended)", option
  text: "Every other error still gets the 2 resumes, 5 minutes apart. For low
  battery (or <20%), no resume, just a push. The robot normally heads to the
  dock to recharge on its own." Asks for: a push on a low-battery stop.
- 2026-12-21, manager call, not an owner order: a mid-job recharge, with the
  robot reporting motion `goCharging` while cleaning, counts as healthy; the
  error is cleared with no push and no retry. Read as: no push.
- Resolution, by the manager, the same day: no clash. The low-battery push is
  sent when the error arrives: codes 101 and 115 get it at once, and errors
  under 20% charge get `low_battery` at the check. The recharge call only
  covers the 5-minute check after a non-battery error, when the REST reading
  shows the robot recharging mid-clean; then no extra "needs you" push and no
  retry. Nothing the owner asked for is dropped. Applied in
  [push notifications](decisions/push-notifications.md) and
  [push calls](decisions/push-calls.md).

### Auto-resume on a low-battery stop

- 2026-12-21, dialog answer "Any error. 2 tries. 5 minutes interval between
  tries". Asked for: a resume after every error.
- 2026-12-21, dialog answer "Skip low battery (Recommended)", after the
  watcher's review found that resuming a low-battery stop sends a nearly dead
  robot back out. Asked for: no resume for low battery or under 20% charge,
  only a push.
- Resolution, by the owner, the same day: the later answer amends the first;
  every other error keeps the two resumes. Applied in
  [push notifications](decisions/push-notifications.md).

### What the overnight listener may log

- 2026-12-21, the owner approved, in the dialog "For the cleaning-finished
  push, the T9 may not report the end of a clean the way the libraries
  expect. Before writing the detection code, the coding agent wants to watch
  one real clean on Bumper, read-only: it would log event names only, with no
  values, and send nothing to the robot. How should it get that clean?", the
  answer "Tonight's [night-time] clean (Recommended)". Approved: event names
  only, no values.
- 2026-12-21, manager call, not an owner order: the listener logs payload
  values with location and identifiers redacted, because detection needs the
  state and stop-reason values. Asks for: values, redacted.
- Resolution, by the owner, 2026-12-21, dialog "My earlier question promised
  the overnight listener would log event names only. I then widened it to log
  values too, with location and identifiers removed, without asking you, and
  that was wrong of me. Detection needs values like the robot's state, the
  stop reason, area, time and error codes; names alone can't show how a T9
  job ends. Which should the listener log tonight?", answer "This should be
  safe enough". Redacted values are approved. Applied in
  [push notifications](decisions/push-notifications.md) and
  [the manager's calls](decisions/push-calls.md).

### Merging the two redrawn no-go zones

- 2026-12-21, dialog on the redrawn zones T1 and T2: "Merge t1 and T2 into a
  single no go zone, then add". Asked for: one zone.
- 2026-12-21, the owner right after: "Sorry, didn't realized there is a new
  map" and "T1 and T2 look correct". Asked for: the two zones as drawn.
- Resolution, by the owner, the same day: the merge answer was given against
  the old map and is withdrawn; T1 and T2 go in as two zones. Applied in
  [no-go under the tables](decisions/no-go-under-tables.md).

### How brain changes reach main

- Root [AGENTS.md](../AGENTS.md#brain), since the bootstrap of 2026-12-20,
  and [the OKF brain decision](decisions/okf-brain.md): "Brain changes go
  through a PR like everything else"; "Never push to `main`; work on a branch
  and open a PR"; the "Protect main" ruleset's admin bypass worked only
  through PRs. Asked for: brain changes as reviewed PRs.
- 2026-12-20, owner: "Brain changes can go straight to main. No need for pr
  nor build". Asked for: brain changes pushed to `main` directly, with no
  build.
- Resolution, by the owner, 2026-12-20, dialog "Your order \"Brain changes
  can go straight to main. No need for pr nor build\" conflicts with
  AGENTS.md: \"Brain changes go through a PR like everything else\", \"Never
  push to main; work on a branch and open a PR\", and the \"Protect main\"
  ruleset, whose admin bypass works only via PRs. A ruleset can't allow
  direct pushes for brain/ alone, so how should I allow it?", answer "Admin
  bypass 'always', brain only (Recommended)", option text: "Switch the
  ruleset's admin bypass from PR-only to always, so your identity can push to
  main; AGENTS.md then says only brain/ commits go direct (validator run
  locally first), code still via PRs. build.yml ignores pushes that touch
  only brain/. Policy enforced by agents, not by GitHub". Applied in
  [brain changes go direct](decisions/brain-direct-to-main.md).

### How the test pre-release is built and published

- Root [AGENTS.md](../AGENTS.md#releasing), since the bootstrap of
  2026-12-20: "Publishing a GitHub release `v<major>.<minor>.<patch>`
  releases: it builds the APK, signs it with the release key from repo
  secrets and attaches it to the release, where Obtainium picks it up. It
  refuses unless `main`'s push build passed for the tagged commit". Asked
  for: releases built and signed only by the release workflow.
- 2026-12-20, the manager's plan after the owner's "Real EC P-256 release key
  now (Recommended)": build rc.1 locally and upload it by hand. Asked for: a
  hand-built pre-release.
- Resolution, by the owner, 2026-12-20, dialog "rc.1 conflict: your repo's
  AGENTS.md says releases are built and signed only by the release workflow
  (key from repo secrets, refuses unless main's build is green), but my plan
  was to build rc.1 locally and upload it by hand. Which way?", answer
  "Release workflow first (Recommended)", option text: "One small PR adds the
  release workflow (pre-releases allowed for -rc tags); you set 4 secrets with
  `! gh secret set` (keystore as base64, passwords, alias), then rc.1 is cut
  by the workflow like every later release. Adds roughly one PR + review
  before you get the APK". Applied in
  [the test pre-release](decisions/test-prerelease.md) and
  [signed releases](decisions/obtainium-releases.md).

### How the test pre-release is signed

- 2026-12-20, dialog "Which pieces should the project get?", answer "Signed
  APK releases for Obtainium (Recommended)", option text: "Publishing a GitHub
  release builds the APK, signed with a new EC P-256 key (never RSA), and
  attaches it; Obtainium tracks the repo". Asked for: releases signed with an
  EC P-256 key, never RSA.
- 2026-12-20, dialog "How should I get you a first APK to test through
  Obtainium?", answer "Pre-release after review fixes (Recommended)", option
  text: "Once PR #3's fixes land and an emulator run passes, publish a GitHub
  pre-release v0.1.0-rc.1 with the APK; in Obtainium add the repo with
  'Include prereleases' on. It's debug-signed, so the later signed release
  needs one uninstall/reinstall". Asked for: a debug-signed pre-release.
  Android's default debug key is RSA 2048, so this meant an RSA-signed APK.
- Resolution, by the owner, 2026-12-20, dialog "Conflict: rc.1 was to be
  'debug-signed', but Android's default debug key here is RSA 2048, and your
  earlier order says releases are signed with an EC P-256 key, never RSA. How
  should rc.1 be signed?", answer "Real EC P-256 release key now
  (Recommended)", option text trimmed of a local path: "Generate the app's
  permanent EC P-256 signing key locally (kept in a local keystore outside
  the repo, never in the repo) and sign rc.1 with it; no uninstall later, and
  the release workflow reuses the same key via secrets you set". Applied in
  [the test pre-release](decisions/test-prerelease.md).
