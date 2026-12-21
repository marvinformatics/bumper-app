---
type: decision
title: Integration tests against a fake Bumper server
updated: 2026-12-20
sources:
  - owner 2026-12-20 "Is the project heavy with integration tests?"
  - owner dialog 2026-12-20 "Yes, against a fake Bumper server (Recommended)"
---

# Integration tests against a fake Bumper server

## Orders

2026-12-20: "Is the project heavy with integration tests? Did you ran it on
simulator? Can you get me a first APK to test?"

Dialog 2026-12-20, "Add integration tests (*IT, run by a separate dev build,
never by gradlew test)?": "Yes, against a fake Bumper server (Recommended)".
The option read: "An in-process HTTP server replaying recorded (anonymized)
Bumper responses, exercising the real Feign client end to end; runs in CI".

## Reason

The unit tests reach the Feign client only through a fake Feign `Client`, so
nothing yet exercises real HTTP end to end.

## What it means

- Integration tests are named `*IT` and run only from a separate dev build,
  never from `gradlew test`.
- They start an in-process HTTP server that replays recorded Bumper
  responses, anonymized, and drive the real Feign client against it.
- CI runs them.
- The PR that adds them rewrites the root [AGENTS.md](../../AGENTS.md#build-and-test)
  line that says there are no integration tests for now, and says which build
  runs them.

## Replaced

The root AGENTS.md's "There are no integration (`*IT`) or instrumented tests
for now", a statement of the state at bootstrap, not an owner order.

## Applied

Still to come ([master plan](../plan/master-plan.md)).
