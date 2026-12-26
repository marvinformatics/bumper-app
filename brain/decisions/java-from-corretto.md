---
type: decision
title: CI and the release build take Java from Amazon Corretto instead of Temurin
updated: 2026-12-24
sources:
  - owner dialog 2026-12-24 "Trocar para Corretto (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/36
  - https://github.com/marvinformatics/bumper-app/pull/37
---

# CI and the release build take Java from Amazon Corretto instead of Temurin

## Order

Dialog 2026-12-24, "O CI do bumper-app está parado: o Adoptium, de onde ele
baixa o Java (Temurin), saiu do ar por causa de um incidente de segurança,
sem previsão de volta. Isso segura os PRs #36 (mapa, já no hub) e #37
(posição na notificação). O que fazemos?": "Trocar para Corretto
(Recommended)". The other options were "Esperar o Adoptium" and "Atualizar o
hub antes do merge".

## Reason

The Adoptium API is offline during a security incident, with no date for its
return, and CI cannot download Temurin. That holds every PR, #36 and #37
among them, since a PR merges only on green CI.

## What it means

- CI and the release build take Java from Amazon Corretto, the same version
  as before; the build stays on [JDK 21](toolchain.md).
- The merge rule does not change: green CI is still required.

## Replaced

Temurin from Adoptium as the Java source for CI and the release build.

## Applied

The PR is being written; not merged.
