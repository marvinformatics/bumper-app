---
type: decision
title: One admin-bypass merge for #15, which turns main green again
updated: 2026-12-21
sources:
  - owner dialog 2026-12-21 "Allow for #15 only (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/13
  - https://github.com/marvinformatics/bumper-app/pull/15
---

# One admin-bypass merge for #15, which turns main green again

## Order

Dialog 2026-12-21, "main's tests are red after #13 merged: one new test could
fail on a fast machine even though the code is correct. PR #15 fixes that
test. I've checked its diff, and its own test job has to pass before anything
merges. But the repo's CI gate fails every PR while main is red, and says only
the fixing PR merges, with admin bypass. Earlier you chose \"Admin bypass
always brain only\". Allow one admin-bypass merge for #15?": "Allow for #15
only (Recommended)". The option read: "Coding agent merges #15 with --admin
after its test job is green; brain-only rule stays for everything else. main
goes green, then #14 merges normally."

## Reason

`main` went red after [#13](https://github.com/marvinformatics/bumper-app/pull/13)
merged: its new `IdlingDispatcherTest` raced and could fail on a fast machine
even though the code is correct. While `main` is red, the CI gate fails every
PR, so only the fixing PR can merge, and only with admin bypass.

## What it means

- [#15](https://github.com/marvinformatics/bumper-app/pull/15) fixes the test
  with a latch that holds the block after the gate, so it can't finish before
  the assertion.
- The coding agent merges #15 with `--admin`, once, after #15's own test job
  is green.
- It is a one-off exception. The
  [brain-only bypass rule](brain-direct-to-main.md) is unchanged: every other
  code change still goes through a reviewed PR with green CI.
- Once `main` is green,
  [#14](https://github.com/marvinformatics/bumper-app/pull/14) merges
  normally.

## Replaced

Nothing. It is an exception for #15 alone.

## Applied

[#15](https://github.com/marvinformatics/bumper-app/pull/15) merged
2026-12-21 as `e784fc3` with the one-off admin bypass, and `main` is green.
[#14](https://github.com/marvinformatics/bumper-app/pull/14) then merged
normally as `ed559f1` ([master plan](../plan/master-plan.md)).
