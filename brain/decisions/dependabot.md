---
type: decision
title: Dependabot, with automated PRs from the marvinformatics bot
updated: 2026-12-20
sources:
  - owner dialog 2026-12-20 "Dependabot + bot app (Recommended)"
---

# Dependabot, with automated PRs from the marvinformatics bot

## Order

Dialog 2026-12-20, "Which pieces should the project get?", among the answers:
"Dependabot + bot app (Recommended)". The option read: "Dependabot via the
dependabot skill; automated PRs from the marvinformatics bot".

## Reason

Keeps Gradle dependencies and pinned actions current without hand bumps.
Automated PRs come from the `marvinformatics` GitHub App, because checks do
not run on PRs opened with `GITHUB_TOKEN`.

## What it means

- Dependabot is set up with the owner's dependabot conventions.
- Any automated PR is opened as `marvinformatics[bot]`, never with
  `GITHUB_TOKEN`.

## Replaced

Nothing.

## Applied

Still to come ([master plan](../plan/master-plan.md)).
