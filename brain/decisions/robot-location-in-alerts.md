---
type: decision
title: Every attention push shows on the map where the robot is, then a live trail for the T9
updated: 2026-12-24
sources:
  - owner 2026-12-23 "vc consgue acompanhar onde o robo estah no mapa durante a navegacao?"
  - owner dialog 2026-12-23 "Sim, adicionar, mas o mais importante, eh quando houver qualquer notificacao de robo preso ou qualquer coisa q eu precise interferir, que a notificacao inclua a imagem de onde estah o robo, pra ficar facil de encontrar"
  - https://github.com/marvinformatics/bumper-app/pull/27
  - https://github.com/marvinformatics/bumper-app/pull/28
  - https://github.com/marvinformatics/bumper-app/pull/35
  - owner 2026-12-24 "On error I would like a notification, with map so I can help the robot. Roidmi just errored on me"
  - owner dialog 2026-12-24 "Yes, change it (Recommended)"
---

# Every attention push shows on the map where the robot is, then a live trail for the T9

## Orders

2026-12-23: "vc consgue acompanhar onde o robo estah no mapa durante a
navegacao?"

Dialog 2026-12-23, "O T9 já aparece andando no mapa do app, com a posição
atualizada a cada ~3 s, mas o trajeto não fica desenhado. Quer que eu
adicione o rastro...?": "Sim, adicionar, mas o mais importante, eh quando
houver qualquer notificacao de robo preso ou qualquer coisa q eu precise
interferir, que a notificacao inclua a imagem de onde estah o robo, pra ficar
facil de encontrar".

2026-12-24: "On error I would like a notification, with map so I can help
the robot. Roidmi just errored on me".

## Reason

When the robot is stuck or needs the owner, the owner has to find it. A map
image in the push shows where to go.

## What it means

- First, and the priority: every push that needs the owner (stuck, error,
  anything to step in for) carries a map image showing where the robot is.
- Both robots get it. Since 2026-12-24 the ROIDMI sends a push on error,
  with the map picture showing where it is, so the owner can help it. Its
  map and position come from the
  [local tracker](roidmi-feasibility.md#local-tracker).
- Then the T9's live trail: the path drawn on the app's map during a clean.
  The T9 already moves on the map, its position refreshed about every 3 s.

## Replaced

The live cleaning path sat among the later
[cleaning extras](original-app-gaps.md); the T9 trail now follows the map
image in pushes.

The owner's 2026-12-24 order replaces "The ROIDMI's pushes stay text only
unless the owner says otherwise" and the ROIDMI's pushes being off since its
driver was deployed.

## Applied

The map image in pushes merged as `33bd76c`
([#27](https://github.com/marvinformatics/bumper-app/pull/27)) after two
reviews. The fixes: an attention push is never dropped or delayed, and the
position read is capped at 5 s and can be cancelled. The hub side was
deployed 2026-12-23: healthy, and the new route answers 401 without a token.
The phone side reaches the owner with
[rc.3](rc3-with-roidmi.md).

The T9 live trail merged as `8f208c6`
([#28](https://github.com/marvinformatics/bumper-app/pull/28)) after two
reviews: the app's map draws the T9's path, read from the hub a piece at a
time. The hub side was deployed 2026-12-23: the T9 lists "trace", the
endpoint returned the last job's trace in pages, and it answers 401 without
a token. The phone side ships with [rc.3](rc3-with-roidmi.md)
([master plan](../plan/master-plan.md)).

ROIDMI error pushes, 2026-12-24: the hub saw two ROIDMI errors that day and
sent no push, because ROIDMI pushes were off. They are now on in the running
hub, text only for now; no real ROIDMI push has been seen on the phone yet.
They carry no map picture yet: the hub gives no robot position for ROIDMI
alerts, and the app draws the picture only with one. The robot uploads its
position only when a job ends, so the ROIDMI's live position and trail
during a clean are not confirmed either. Auto-resume stays off.

The fresh position at error time now has a chosen source, the robot's own
log, which records its position as it drives. Dialog 2026-12-24, "Robot
script": after the ROIDMI stopped with a fault near the dock, the question
asked to change the robot's upload script to also send the last logged
position every few seconds while it moves, keeping a backup, with the
tracker service unchanged. Answer: "Yes, change it (Recommended)".

The hub side merged as `265362d`
([#35](https://github.com/marvinformatics/bumper-app/pull/35)) after an
approving review and green CI, and is live on the hub. It takes the live
position from the robot's upload script and puts it in an error alert only
if it is the newest one and at most 2 minutes old; otherwise the push goes
out without a picture. The robot's upload script now also sends its last
logged position while it moves; it is installed on the robot, with a backup
kept. The app needs no change. Not confirmed yet: a live position arriving
during a real clean, how often the log writes one while cleaning, and a
real ROIDMI error push with the picture on the phone.
