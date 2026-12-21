---
type: decision
title: The ROIDMI EVE gets a read-only feasibility check; the scope is not widened yet
updated: 2026-12-21
sources:
  - owner 2026-12-21 "Can you add my other vacuum cleaner to bumper?"
  - owner dialog 2026-12-21 "Feasibility check first (Recommended)"
  - owner 2026-12-21 "Can you capture roidmi traffic like you did you ecovac"
  - owner 2026-12-21 "You can run mitmproxy on [the owner's cluster]"
  - owner 2026-12-21 "FWIW, roidmi is running scheduled run now"
  - owner 2026-12-21 "It's a roidmi eve. What is this token you want saved?"
  - owner 2026-12-21 "Can you run out for me and I do remote sign in from my phone?"
  - owner 2026-12-21 "Done", approving the Xiaomi sign-in
---

# The ROIDMI EVE gets a read-only feasibility check; the scope is not widened yet

## Orders

2026-12-21: "Can you add my other vacuum cleaner to bumper?" In the dialog the
owner named it: "ROIDMI EVE".

Dialog 2026-12-21, "Should we try the ROIDMI EVE? It would widen the app
beyond the 'Ecovacs via Bumper' scope set on 2026-12-20. You'd get local
control (start, dock, suction, water, consumables, schedules), but no map,
and room cleaning and no-go zones are unproven. One report says this model
may ignore local commands, so step 1 is a cheap feasibility check before
anything is built.": "Feasibility check first (Recommended)". The option
read, trimmed of a key path and a host: "You extract the token yourself and
save it to [a local key file] (mode 600; I'll give you the command, and you
don't paste it here). Then one read-only status check from [a machine on the
owner's network]. If it answers, I come back with the bridge + app +
lockdown plan to approve."

2026-12-21: "Can you run out for me and I do remote sign in from my phone?"
The owner means: the manager runs the token extractor, and the owner approves
the Xiaomi sign-in from the phone. This amends who extracts the token.

## Reason

The robot is not Ecovacs, so Bumper cannot host it, and one report says it
may ignore local commands. A cheap read-only check shows whether local control
works at all before anything is built.

## What it means

- The [scope](scope-ecovacs-via-bumper.md) stays "Ecovacs via Bumper". It is
  not widened yet.
- Approved now: the manager reads the token extractor first, then runs it
  while the owner approves the Xiaomi sign-in from the phone. The token is
  never printed; it goes into a local key file outside the repo and is never
  pasted in a chat. Then one read-only status check talks to the robot
  locally.
- If the robot answers, the owner gets a plan for a bridge, the app and the
  lockdown to approve. Only that approval widens the scope.

## Research so far

No network details of the robot are recorded.

- 2026-12-21: "It's a roidmi eve. What is this token you want saved?" The
  owner confirms the robot is a ROIDMI EVE, and the cloud listing confirms
  the model id `roidmi.vacuum.v60`. The owner asked what the token is, and the
  manager explained it.
- python-miio supports its local control (`RoidmiVacuumMiot`).
- Its map is cloud-only, and there is no Valetudo or root path.
- Cutting it off from the cloud needs firewall REJECT rules, not DROP.

## Traffic capture

2026-12-21: "Can you capture roidmi traffic like you did you ecovac (there
must be a season with this information)"

2026-12-21: "You can run mitmproxy on [the owner's cluster]"

- A passive capture runs on the owner's router, with no container on it. It
  found the robot's cloud channel is TLS ("OT over TLS"), so the device token
  cannot decrypt it, and map uploads go over HTTPS to Xiaomi storage.
- mitmproxy then ran in the owner's cluster behind a router redirect that
  could be switched off, to learn whether the robot checks the server's
  certificate. It does: the channel uses TLS with a device pre-shared key and
  checks the certificate against Xiaomi's private root, and a forged ECDSA
  certificate was rejected with "unknown ca". The cloud traffic, map
  included, cannot be intercepted.
- The temporary proxy and redirect are being removed. The robot was offline
  for about a minute and reconnected on its own.
- Local control through the device token is the only path left.
- 2026-12-21: "FWIW, roidmi is running scheduled run now". The passive capture
  covers this scheduled run.
- This is research under the feasibility check. The scope is still not
  widened.

## Feasibility result

- 2026-12-21: the owner approved the Xiaomi sign-in: "Done". The manager ran
  the extractor; the token went into a private local key file and was never
  printed, and the full device listing was deleted.
- One read-only local status query over miio worked straight from the LAN.
  It returned battery, state (charging), no faults, fan speed, and the last
  clean's time and area.
- Local control is feasible. Nothing was sent to the robot beyond that
  status read.
- The scope is not widened; that is the owner's call, on the bridge, app and
  lockdown plan.

## Replaced

"You extract the token yourself", from the option the owner chose on
2026-12-21: the owner then asked the manager to run the extractor.

## Applied

The feasibility check is done, 2026-12-21: a read-only local status read
worked, so local control is feasible. Widening the scope waits on the owner
([master plan](../plan/master-plan.md)).
