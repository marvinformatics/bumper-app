---
type: decision
title: A docs site, Jekyll with just-the-docs on GitHub Pages
updated: 2026-12-20
sources:
  - owner dialog 2026-12-20 "Docs site"
  - https://github.com/marvinformatics/bumper-app/pull/3
---

# A docs site, Jekyll with just-the-docs on GitHub Pages

## Order

Dialog 2026-12-20, "Which pieces should the project get?", among the answers:
"Docs site". The option read: "Jekyll just-the-docs on GitHub Pages".

## Reason

The owner's choice among the offered pieces.

## What it means

- `docs/` is a Jekyll site with the just-the-docs theme, published on GitHub
  Pages from `main` and on every release.
- Every user-visible or build change updates `docs/` in the same PR, as the
  root [AGENTS.md](../../AGENTS.md#docs) says.

## Replaced

Nothing.

## Applied

- The first `docs/` pages, in
  [#3](https://github.com/marvinformatics/bumper-app/pull/3):
  [index](../../docs/index.md), [usage](../../docs/usage.md) and
  [building](../../docs/building.md).
- The Jekyll site and the GitHub Pages deploy are still to come
  ([master plan](../plan/master-plan.md)).
