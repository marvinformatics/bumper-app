---
type: decision
title: One hub service is the app's only API and the only service reachable from the internet
updated: 2026-12-21
sources:
  - owner 2026-12-21 "Can we make and adapter between bumper and roidmi"
  - owner dialog 2026-12-21 "One hub service (Recommended)"
  - owner dialog 2026-12-21 "Pair on LAN, token after (Recommended)"
  - owner dialog 2026-12-21 "Make it LAN only (Recommended)"
  - owner dialog 2026-12-21 "Together"
---

# One hub service is the app's only API and the only service reachable from the internet

## Orders

2026-12-21: "Can we make and adapter between bumper and roidmi.... So the app
talks a single protocol.  That becomes the only thing exposed to the internet
and we make it only possible to authenticate over local network.  Bumper and
roidmi are local only"

Dialog 2026-12-21, "Single gateway: what should it contain?": "One hub service
(Recommended)". The option read: "One Python service with two drivers
(Ecovacs via Bumper REST+MQTT, ROIDMI via miio). It also absorbs the push
watcher and auto-resume, so pushes, resume and the app API live in one
place."

Dialog 2026-12-21, "'Authenticate only over local network' — which model?":
"Pair on LAN, token after (Recommended)". The option read: "The app pairs once
while on home Wi-Fi and receives its own long random token (stored hashed on
the server, revocable per phone). After that the token works from anywhere.
The pairing endpoint is not reachable through the internet tunnel at all."

Dialog 2026-12-21, "Bumper's own web UI is public today ([behind basic
auth]). Once the gateway exists:": "Make it LAN only (Recommended)". The option
read, with the hostname left out: "Remove its public route; the gateway takes
over the public hostname. Web UI stays reachable at home."

Dialog 2026-12-21, "Order of work?": "Together". The option read: "Build the
gateway with both drivers at once."

## Reason

The app talks one protocol for both robots, and the only thing reachable from
the internet is a service that cannot be paired from outside the home.
Pushes, auto-resume and the app API sit in one place.

## What it means

- One hub service, in Python, is the app's only API. It has two drivers:
  Ecovacs through Bumper's REST and MQTT, and the ROIDMI through miio.
- The hub absorbs the [push watcher](push-notifications.md) and auto-resume;
  there is no separate watcher or ROIDMI bridge service.
- The hub is the only service exposed to the internet. It takes over the
  public hostname that Bumper's web UI uses today.
- Bumper and the ROIDMI are local only. Bumper's web UI loses its public
  route and stays reachable at home.
- A phone pairs once, on home Wi-Fi, and gets its own long random token,
  stored hashed on the server and revocable per phone. The token then works
  from anywhere. The pairing endpoint is not reachable through the internet
  tunnel at all.
- The hub is built with both drivers at once.
- The app no longer talks to Bumper directly
  ([scope](scope-ecovacs-via-bumper.md)).

## Replaced

- The ROIDMI's "Behind existing basic auth (Recommended)", owner 2026-12-21
  ([conflicts](../conflicts.md)).
- The separate push watcher and ROIDMI bridge services
  ([push notifications](push-notifications.md),
  [ROIDMI EVE](roidmi-feasibility.md)).
- The app talking to Bumper directly, and Bumper's web UI being public.

## Applied

Not yet ([master plan](../plan/master-plan.md)).
