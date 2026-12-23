---
type: decision
title: Every attention push shows on the map where the robot is, then a live trail for the T9
updated: 2026-12-23
sources:
  - owner 2026-12-23 "vc consgue acompanhar onde o robo estah no mapa durante a navegacao?"
  - owner dialog 2026-12-23 "Sim, adicionar, mas o mais importante, eh quando houver qualquer notificacao de robo preso ou qualquer coisa q eu precise interferir, que a notificacao inclua a imagem de onde estah o robo, pra ficar facil de encontrar"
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

Not yet ([master plan](../plan/master-plan.md)).
