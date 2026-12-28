---
type: decision
title: Pre-release v0.1.0-rc.7, where a phone that cannot reach its hub keeps its robot
updated: 2026-12-28
sources:
  - owner dialog 2026-12-28 "Publicar agora (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/47
---

# Pre-release v0.1.0-rc.7, where a phone that cannot reach its hub keeps its robot

## Order

Dialog 2026-12-28, "O segundo ajuste do app também está pronto e aprovado:
quando o app não alcança o hub (fora de casa, por exemplo), ele mostra o
nome do seu robô, avisa que está sem conexão e tenta de novo sozinho, em
vez de mostrar o formulário de pareamento. Posso publicar a
v0.1.0-rc.7?": "Publicar agora (Recommended)". The other option was to hold
it for the next version.

## Reason

Away from the hub, the app showed the pairing form, as if the phone had
never been paired.

## What it means

- `v0.1.0-rc.7` ships from `61f3b46`, with
  [#47](https://github.com/marvinformatics/bumper-app/pull/47): a paired
  phone that cannot reach its hub keeps the pairing, shows its robot's
  name, says it has no connection and retries by itself.
- The OK covers this release only.

## Replaced

Nothing.

## Applied

Being published; not yet confirmed ([master plan](../plan/master-plan.md)).
