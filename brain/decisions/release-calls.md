---
type: decision
title: Calls the manager made in the release PR's reviews
updated: 2026-12-20
sources:
  - https://github.com/marvinformatics/bumper-app/pull/6
---

# Calls the manager made in the release PR's reviews

Manager decisions, not owner orders, settled during the reviews of
[#6](https://github.com/marvinformatics/bumper-app/pull/6). The owner can
change any of them; that is a new decision, not a conflict.

## Signing secrets in the release environment

- Call: the four signing secrets (the keystore as base64, its passwords and
  the key alias) are secrets of a GitHub Environment named `release`, which
  only `v*` tags can use, not repo secrets. They are set with
  `gh secret set --env release`.
- Reason: repo secrets would reach the dry runs of PRs from branches in this
  repo, so any such PR could read the release key. The environment keeps the
  key away from every pull-request run.
- Applied: the release workflow and the `release` environment, in
  [#6](https://github.com/marvinformatics/bumper-app/pull/6); the
  environment and its secrets were created on 2026-12-21;
  [signed releases](obtainium-releases.md) and
  [the test pre-release](test-prerelease.md).
