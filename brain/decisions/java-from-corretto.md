---
type: decision
title: CI and the release build take Java from Amazon Corretto instead of Temurin
updated: 2026-12-26
sources:
  - owner dialog 2026-12-24 "Trocar para Corretto (Recommended)"
  - owner dialog 2026-12-24 "Sim, só no #38 (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/36
  - https://github.com/marvinformatics/bumper-app/pull/37
  - https://github.com/marvinformatics/bumper-app/pull/38
---

# CI and the release build take Java from Amazon Corretto instead of Temurin

## Orders

Dialog 2026-12-24, "O CI do bumper-app está parado: o Adoptium, de onde ele
baixa o Java (Temurin), saiu do ar por causa de um incidente de segurança,
sem previsão de volta. Isso segura os PRs #36 (mapa, já no hub) e #37
(posição na notificação). O que fazemos?": "Trocar para Corretto
(Recommended)". The other options were "Esperar o Adoptium" and "Atualizar o
hub antes do merge".

Dialog 2026-12-24, "O PR #38 (Java do CI passa para o Corretto) compilou e
passou em todos os testes. Só a checagem final `ci` falha: ela barra
qualquer PR enquanto o último build do main estiver vermelho, e ele está
vermelho por causa do Adoptium. A própria checagem diz que o PR que conserta
o main entra com bypass de admin, e você só liberou bypass para o brain. A
revisão do #38 ainda está rodando. Posso usar o bypass só neste PR, se ela
aprovar?": "Sim, só no #38 (Recommended)". The other options were "Não, eu
faço o merge" and "Não, esperar o Adoptium".

## Reason

The Adoptium API is offline during a security incident, with no date for its
return, and CI cannot download Temurin. That holds every PR, #36 and #37
among them, since a PR merges only on green CI.

## What it means

- CI and the release build take Java from Amazon Corretto, the same version
  as before; the build stays on [JDK 21](toolchain.md).
- The merge rule does not change: green CI is still required.
- The owner allowed one admin bypass for #38 alone, if its review approved,
  like the one for [#15](admin-merge-15.md). It was not used and has no
  further use: the [brain-only bypass rule](brain-direct-to-main.md) stands.

## Replaced

Temurin from Adoptium as the Java source for CI and the release build.

## Applied

[#38](https://github.com/marvinformatics/bumper-app/pull/38) merged as
`3cfd0b0` by the normal rule, without the bypass: the Adoptium API came back,
`main`'s failed build was re-run and went green. CI and the release build
use Corretto 21.0.13.0.11. A possible follow-up from the review: 21.0.13.1.2
is out, with nine security fixes.
