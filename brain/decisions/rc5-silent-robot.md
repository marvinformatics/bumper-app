---
type: decision
title: Pre-release v0.1.0-rc.5 with the silent-robot alert and ROIDMI fault names
updated: 2026-12-26
sources:
  - owner dialog 2026-12-26 "Publicar agora (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/41
  - https://github.com/marvinformatics/bumper-app/releases/tag/v0.1.0-rc.5
---

# Pre-release v0.1.0-rc.5 with the silent-robot alert and ROIDMI fault names

## Order

Dialog 2026-12-26, "Publico a v0.1.0-rc.5 do app? Todos os PRs foram
revisados e aprovados. Ela traz o aviso "robô parou de responder" com mapa
e hora, avisos de erro que não somem enquanto o robô está preso, a hora da
posição nas fotos e nomes para os 25 erros do ROIDMI. Só publico se o build
do main ficar verde. Depois você atualiza pelo Obtainium.": "Publicar agora
(Recommended)". The other option was "Esperar o robô voltar". One release,
now used.

## Reason

rc.4 ignores the "stopped answering" push, so the phone shows it only from
a new release; the owner asked for an error notification with a map.

## What it means

- `v0.1.0-rc.5` brings the "stopped answering" alert with map and time,
  error alerts that stay while the robot is stuck, the position's time on
  alert pictures, and names for the ROIDMI's 25 fault codes.
- It ships only from a green `main`.

## Replaced

Nothing.

## Applied

[#41](https://github.com/marvinformatics/bumper-app/pull/41) merged as
`3931b64`: names for ROIDMI fault codes 1 to 25 from the public spec's
display texts, and names instead of codes on Home. Small leftovers from its
review: names phrased as instructions read oddly inside the "not resumed"
and "gave up" sentences, and code 1's text ("recharging") disagrees with
its low-battery title.

Published 2026-12-26 on the owner's word as the
[pre-release `v0.1.0-rc.5`](https://github.com/marvinformatics/bumper-app/releases/tag/v0.1.0-rc.5)
from `3931b64`, versionCode 10005, signed with the same EC key as rc.4,
checks passed. The hub
runs `a5784c0`, which has all the hub code rc.5 needs. Not yet installed on
the owner's phone ([master plan](../plan/master-plan.md)).
