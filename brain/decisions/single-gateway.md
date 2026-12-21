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
  - owner dialog 2026-12-21 "Username and password. Can use the same currently used by bumper"
  - owner dialog 2026-12-21 "Reissue as ECDSA P-256 (Recommended)"
  - owner dialog 2026-12-21 "Keep as is for now. I'm the sole user of this"
  - owner dialog 2026-12-21 "LAN only"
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

Dialog 2026-12-21, "Hub pairing: how does a new phone prove it's yours
(besides being on home Wi-Fi)?": the owner typed "Username and password. Can
use the same currently used by bumper".

Dialog 2026-12-21, "Your wildcard certificate [...] is RSA 2048
(cert-manager's default) — you should move away from RSA. The hub's LAN
listener would serve it. What do we do?": "Reissue as ECDSA P-256
(Recommended)". The option read, with the cluster name left out: "Change the
cert-manager Certificate to ECDSA P-256; all [...] sites get the new key on
renewal. [Cluster] change I'd do with you."

Dialog 2026-12-21, "How should pushes reach phones once the hub exists?": the
owner typed "Keep as is for now. I'm the sole user of this".

Dialog 2026-12-21, "Revoking a lost phone:": "LAN only". The option read:
"Listing and revoking phones only at home."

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
- Pairing also asks for a username and password: the same ones Bumper's web
  UI uses today, kept out of the repo.
- Listing and revoking phones work only at home, on the local network.
- Pushes stay as they are for now; the owner is the only user.
- The certificate the hub's LAN listener serves moves from RSA 2048 to ECDSA
  P-256: the owner's certificate is reissued, and every site using it gets
  the new key on renewal. It is a change in the owner's cluster, done with
  the owner.
- Manager decision, not an owner order: the LAN listener is a NodePort under
  a LAN-only name, with a source-address check.
- Manager decision, not an owner order: room names are kept in the hub and
  shared by all phones.
- Manager decision, not an owner order: from step 1 the hub runs under a
  second public hostname; it takes over Bumper's hostname only at step 5.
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

The design merged 2026-12-21 as `3700ae5`
([#17](https://github.com/marvinformatics/bumper-app/pull/17)), approved on
its second review at `10a0296`. The certificate was reissued as ECDSA P-256
the same day, still issued by Let's Encrypt. Step 1, the hub skeleton and
auth, is starting ([master plan](../plan/master-plan.md)).
