---
type: decision
title: Pre-release v0.1.0-rc.6, where tapping an alert opens the robot's map
updated: 2026-12-28
sources:
  - owner dialog 2026-12-28 "Publicar agora (Recommended)"
  - owner 2026-12-28 "Pode liberar"
  - https://github.com/marvinformatics/bumper-app/pull/46
---

# Pre-release v0.1.0-rc.6, where tapping an alert opens the robot's map

## Order

Dialog 2026-12-28, "A correção do toque na notificação está pronta e
aprovada: tocar no aviso de erro abre o mapa do robô com um anel vermelho
onde ele parou. Posso publicar a versão v0.1.0-rc.6 do app para você
atualizar pelo Obtainium?": "Publicar agora (Recommended)". The other option
was to wait for the out-of-reach screen. Then the owner wrote: "Pode
liberar".

## Reason

The owner asked for a tap on an alert to open the robot, its error and the
map with its location ([decision](alert-tap-opens-robot.md)).

## What it means

- `v0.1.0-rc.6` ships from `b1c28b5`, with
  [#46](https://github.com/marvinformatics/bumper-app/pull/46).
- The OK covers this release only. The out-of-reach screen (#47) needs a
  later release, on the owner's word.

## Replaced

Nothing.

## Applied

Being published; not yet confirmed ([master plan](../plan/master-plan.md)).
