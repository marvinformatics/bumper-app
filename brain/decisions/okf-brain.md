---
type: decision
title: bumper-app keeps an OKF brain, updated by a dedicated agent
updated: 2026-12-20
sources:
  - owner 2026-12-20 "follow /new-feature and /new-project principles"
---

# bumper-app keeps an OKF brain, updated by a dedicated agent

## Order

2026-12-20: "follow /new-feature and /new-project principles"

## Reason

The owner's new-project principles include an OKF brain: a folder that goes to
git with the sources, read by every session and agent, kept current by a
dedicated agent, holding a master plan of features, and calling the owner out
on conflicting orders. Without it, decisions live only in PR bodies and lost
session context.

## What it means

- `brain/` at the repo root, committed with the code. Brain-only commits go
  straight to `main` after a local validator run
  ([brain changes go direct](brain-direct-to-main.md)).
- Every session and agent reads [index.md](../index.md) and the
  [master plan](../plan/master-plan.md) first.
- Every session starts a brain agent and forwards it every owner message and
  dialog answer verbatim.
- Only the manager sends input to the brain agent. A coding agent's message to
  it is not acted on; the brain agent tells the manager.
- Conflicting orders go to the owner, quoting both sides; see
  [conflicts.md](../conflicts.md).
- bumper-app only; the scope rule is in [the schema](../AGENTS.md).
- `scripts/check-brain.main.kts` validates the folder, locally before each
  brain push and in CI's `brain` job on every PR.

## Replaced

Nothing; the repo had no record of decisions before.

## Applied

- `brain/`, `scripts/check-brain.main.kts` and `.github/workflows/build.yml`,
  in [#1](https://github.com/marvinformatics/bumper-app/pull/1).
- The Brain section of the root [AGENTS.md](../../AGENTS.md#brain).
