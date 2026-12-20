---
type: decision
title: A public repo, marvinformatics/bumper-app, with package com.velo.bumperapp
updated: 2026-12-20
sources:
  - owner dialog 2026-12-20 "marvinformatics/bumper-app, public (Recommended)"
---

# A public repo, marvinformatics/bumper-app, with package com.velo.bumperapp

## Order

Dialog 2026-12-20, "Repo owner, name and visibility for the Android app
(Obtainium needs public GitHub releases)?": "marvinformatics/bumper-app,
public (Recommended)". The option read: "Keeps the scaffold's name and
package com.velo.bumperapp; public so Obtainium can read releases without a
token".

## Reason

The owner installs the app only through Obtainium, which reads GitHub
releases; a public repo lets it do so without a token
([signed releases for Obtainium](obtainium-releases.md)).

## What it means

- The repo is `marvinformatics/bumper-app`, public, default branch `main`.
- The application package and ID stay `com.velo.bumperapp`, as in the
  scaffold.
- Merges and the "Protect main" ruleset follow the root
  [AGENTS.md](../../AGENTS.md#git).

## Replaced

Nothing.

## Applied

- The repo, created with the bootstrap commit `dcbe3d9`.
