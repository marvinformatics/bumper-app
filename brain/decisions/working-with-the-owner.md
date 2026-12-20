---
type: decision
title: How sessions work with the owner
updated: 2026-12-20
sources:
  - owner 2026-12-20 "follow /new-feature and /new-project principles"
  - owner dialog 2026-12-20 "Yes, for this session (Recommended)"
---

# How sessions work with the owner

## Orders

2026-12-20: "follow /new-feature and /new-project principles"

Dialog 2026-12-20, "Go-ahead for this session: may agents create the repo,
push the bootstrap commit to main, open PRs, and merge each on APPROVE plus
green CI? (Releases still ask you each time.)": "Yes, for this session
(Recommended)".

## Reason

The owner's standing way of running projects: a manager session coordinates
agents, every PR gets a fresh review, and the brain records decisions.

## What it means

- Work follows the owner's new-project and new-feature conventions, written
  down for this repo in the root [AGENTS.md](../../AGENTS.md).
- For the 2026-12-20 session, agents may open PRs and merge each on a fresh
  review's `APPROVE` plus green CI. A later session asks again.
- Releases always need the owner's word, each time
  ([signed releases](obtainium-releases.md)).

## Replaced

Nothing.

## Applied

- The bootstrap commit `dcbe3d9`, pushed to `main` under this go-ahead.
