---
type: decision
title: One hub service is the app's only API and the only service reachable from the internet
updated: 2026-12-23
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
  - owner dialog 2026-12-21 "Deploy as you go. Do not wait on me"
  - owner dialog 2026-12-21, the second public hostname "(Recommended)"
  - owner dialog 2026-12-21, the home-only pairing name "(Recommended)"
  - owner dialog 2026-12-21 "Add the hub adapter to same git repo as hub app"
  - owner dialog 2026-12-22 "Yes, got it"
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

Dialog 2026-12-21, "Hub step 1 is merged. Deploy it to the cluster now? It
replaces the current push watcher (same pushes, same auto-resume) and adds
the home-only pairing listener. The app can't use the hub until step 4, so
for now it just runs the pushes and gets soak time.": the owner typed "Deploy
as you go. Do not wait on me".

Dialog 2026-12-21, "The hub needs a second public hostname until step 5...
Which name?": "[second hostname] (Recommended)". The option read: "Ingress +
[DNS provider] CNAME; only the token-protected API is reachable there."

Dialog 2026-12-21, "And the home-only pairing address?": "[LAN name]
(Recommended)". The names are left out.

Dialog 2026-12-21, "The hub's deploy files are in [the owner's cluster
repo]/hub/ (overlay, Ingress, TLS patch, plus a copy of the hub code from the
app repo), untracked. What should happen with them?": the owner typed "Add
the hub adapter to same git repo as hub app.  That way we can share it".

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
  The owner picked that name: only the token-protected API is reachable
  there.
- The home-only pairing name, picked by the owner, resolves only at home, has
  no public DNS record, and points at the fixed NodePort.
- Standing go-ahead from the owner: each hub step is deployed after it
  merges, without asking. Releases still need the owner's word.
- The step 1 deploy replaces the separate push watcher, with the same pushes
  and the same auto-resume.
- A shareable kustomize overlay example, with placeholders and no domain,
  lives in this repo under `hub/deploy/example`. The owner's real overlay
  references this repo remotely instead of copying the hub code.
- Manager decision, not an owner order: the app keeps its Bumper login until
  it pairs with the hub, instead of dropping it at first start, so the current
  app is never cut off. It overrides a sentence in the hub design doc.
- The app accepts the hub's public URL only as https under the parent domain
  of the paired LAN host, and only the hub's own 401 unpairs a phone.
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
auth, merged as `7430a28`
([#18](https://github.com/marvinformatics/bumper-app/pull/18)) with `main`
green, after two reviews and a per-address connection cap.

Step 1 was deployed on 2026-12-21. The separate watcher was stopped and its
deployment removed, with its manifests kept for rollback; pushes were down
for about 35 s. The hub is healthy and connected to the broker. The second
public hostname answers 401 on every path, including through the DNS
provider's edge. The LAN listener refuses node and pod addresses and serves
the ECDSA certificate. The push path is fully proven only at the next T9
clean, tonight.

The overlay example merged as `898478c`
([#20](https://github.com/marvinformatics/bumper-app/pull/20)). Step 2, the
Ecovacs driver at parity, merged as `ebbe477`
([#19](https://github.com/marvinformatics/bumper-app/pull/19)) after three
review rounds, and was deployed the same day; the owner's overlay now
references this repo by commit, with no code copied. Read-only checks against
the real robot all passed. Step 3, the ROIDMI driver's basic set, merged as
`aa8cb57` ([#21](https://github.com/marvinformatics/bumper-app/pull/21)) and
runs for reads only.

Step 4, the app switching to the hub, merged as `5dd2ee2`
([#22](https://github.com/marvinformatics/bumper-app/pull/22)) after two
reviews; release jobs also got a 20-minute timeout after an infra stall. No
release was cut: rc.3 is the owner's call ([rc.3](rc3-with-roidmi.md)). The
follow-up, cleaning up an orphan phone after a refused pairing and the ROIDMI
firmware override, merged as `fc5eb82`
([#23](https://github.com/marvinformatics/bumper-app/pull/23)) and is
deployed. Step 6, ROIDMI auto-resume, merged as `617a4b4`
([#24](https://github.com/marvinformatics/bumper-app/pull/24)) and is deployed
switched off; step 7 has started ([ROIDMI EVE](roidmi-feasibility.md),
[master plan](../plan/master-plan.md)).

Pushes through the hub are proven: asked on 2026-12-22 whether the T9's
"cleaning finished" push, the first sent by the hub, reached the phone, the
owner answered "Yes, got it".

rc.3, with the hub pairing, was published 2026-12-23 on the owner's word
([rc.3](rc3-with-roidmi.md)). Pairing is confirmed: on 2026-12-24 the hub's
own log shows one phone paired from the local network. Step 5, the cleanup
that removes the app's direct path to Bumper, is now unblocked but not
started.
