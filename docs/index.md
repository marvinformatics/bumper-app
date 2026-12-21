---
title: Home
nav_order: 1
---

# bumper-app

An Android app that fully controls Ecovacs robot vacuums through a self-hosted [Bumper](https://github.com/MVladislav/bumper) server.

Bumper replaces the Ecovacs cloud on your local network. Once the robots are cut off from the internet, the official Ecovacs app stops working; this app talks only to your Bumper server instead. It controls every robot the server lists, found automatically.

- [Using the app](usage.md): connecting, the home controls, the map and the settings.
- [Building](building.md): the toolchain, the Gradle commands, versions, release signing and CI.
- [Releasing](releasing.md): the signing secrets and how to cut a release.
- [Watcher](watcher.md): the hub's part that sends push notifications and resumes a stuck job.
- [Hub service](hub-service.md): what the hub runs today, pairing, its deploy and its tests.
- [Hub (design)](hub.md): the planned single service and API in front of every robot, with LAN-only pairing.
- [ROIDMI driver (design)](roidmi.md): the hub's planned driver for a ROIDMI EVE, and cutting it off the internet.

Install it with [Obtainium](https://github.com/ImranR98/Obtainium) from the signed APKs on the GitHub releases.
