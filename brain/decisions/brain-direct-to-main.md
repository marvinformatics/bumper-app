---
type: decision
title: Brain-only commits go straight to main, with no PR and no build
updated: 2026-12-20
sources:
  - owner 2026-12-20 "Brain changes can go straight to main. No need for pr nor build"
  - owner dialog 2026-12-20 "Admin bypass 'always', brain only (Recommended)"
---

# Brain-only commits go straight to main, with no PR and no build

## Orders

2026-12-20: "Brain changes can go straight to main. No need for pr nor build"

Dialog 2026-12-20, "Your order \"Brain changes can go straight to main. No
need for pr nor build\" conflicts with AGENTS.md: \"Brain changes go through a
PR like everything else\", \"Never push to main; work on a branch and open a
PR\", and the \"Protect main\" ruleset, whose admin bypass works only via PRs.
A ruleset can't allow direct pushes for brain/ alone, so how should I allow
it?": "Admin bypass 'always', brain only (Recommended)". The option read:
"Switch the ruleset's admin bypass from PR-only to always, so your identity
can push to main; AGENTS.md then says only brain/ commits go direct
(validator run locally first), code still via PRs. build.yml ignores pushes
that touch only brain/. Policy enforced by agents, not by GitHub".

## Reason

The owner wants brain updates recorded at once, without a PR, a review and a
build each time.

## What it means

- A commit that changes only `brain/` is pushed straight to `main` after
  `kotlin scripts/check-brain.main.kts brain` passes locally. No PR, no
  review.
- Everything else still goes through a reviewed PR with green CI. The one
  exception so far is a single admin-bypass merge of #15, which leaves this
  rule unchanged ([admin merge for #15](admin-merge-15.md)).
- The "Protect main" ruleset's one bypass actor, the repository admin role,
  is in `always` mode. GitHub can't limit it to `brain/`, so agents keep to
  that rule.
- Pushes to `main` that touch only `brain/` start no `build.yml` run. The
  red-main gate reads `main`'s latest push run that has a `test` job, so a
  brain-only push neither blocks nor clears PRs. Pull requests still run the
  `brain` job.
- The commit that brought this in also changed the root `AGENTS.md` and
  `.github/workflows/build.yml`. The owner's answer named both edits, so that
  one commit went straight to `main` too; it is not a precedent for code.
- Releases: the root [AGENTS.md](../../AGENTS.md#releasing) says a release
  refuses unless `main`'s push build passed for the tagged commit. A
  brain-only commit has no push build, so the release workflow must tag, or
  check, the newest commit that has one.

## Replaced

"Brain changes go through a PR like everything else" in the root AGENTS.md,
and the ruleset's admin bypass in `pull_request` mode; see
[conflicts.md](../conflicts.md). This also replaces the PR rule in
[the OKF brain decision](okf-brain.md).

## Applied

- Ruleset "Protect main": bypass mode `pull_request` changed to `always` on
  2026-12-20.
- The root `AGENTS.md` (Brain and Git sections) and the `push` trigger's
  `paths-ignore` in `.github/workflows/build.yml`, in the direct commit that
  added this page.
