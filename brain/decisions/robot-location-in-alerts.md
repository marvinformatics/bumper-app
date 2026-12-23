---
type: decision
title: Every attention push shows on the map where the robot is, then a live trail for the T9
updated: 2026-12-23
sources:
  - owner 2026-12-23 "vc consgue acompanhar onde o robo estah no mapa durante a navegacao?"
  - owner dialog 2026-12-23 "Sim, adicionar, mas o mais importante, eh quando houver qualquer notificacao de robo preso ou qualquer coisa q eu precise interferir, que a notificacao inclua a imagem de onde estah o robo, pra ficar facil de encontrar"
  - https://github.com/marvinformatics/bumper-app/pull/27
  - https://github.com/marvinformatics/bumper-app/pull/28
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

## Reason

When the robot is stuck or needs the owner, the owner has to find it. A map
image in the push shows where to go.

## What it means

- First, and the priority: every push that needs the owner (stuck, error,
  anything to step in for) carries a map image showing where the robot is.
- The T9 gets it. The ROIDMI gives no position on the local network, and the
  owner chose to keep it fully local without a map ("Tudo local, sem mapa",
  2026-12-23), so its pushes stay text only
  ([local cloud replacement](roidmi-feasibility.md#local-cloud-replacement)).
- Then the T9's live trail: the path drawn on the app's map during a clean.
  The T9 already moves on the map, its position refreshed about every 3 s.

## Replaced

The live cleaning path sat among the later
[cleaning extras](original-app-gaps.md); the T9 trail now follows the map
image in pushes.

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
