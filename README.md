# bumper-app

An Android app that fully controls Ecovacs robot vacuums through a self-hosted [Bumper](https://github.com/MVladislav/bumper) server.

## Why

Bumper replaces the Ecovacs cloud on your local network. Once the robots are cut off from the internet, the official Ecovacs app no longer works. This app brings robot control back to the phone, talking only to your Bumper server.

It controls every robot the Bumper server lists, discovered automatically. Today that is a DEEBOT T9+.

## Install

Install with [Obtainium](https://github.com/ImranR98/Obtainium): add `https://github.com/marvinformatics/bumper-app` as an app. Obtainium tracks the GitHub releases, which carry signed APKs.

## Setup

The app needs:

- the URL of a Bumper server reachable from the phone;
- if the server is behind HTTP basic auth, its user and password.

## Compared with

| | Robot control | Without the Ecovacs cloud | Without Home Assistant |
|---|---|---|---|
| Ecovacs Home app | yes | no | yes |
| Bumper web UI | no, server admin only | yes | yes |
| Home Assistant Ecovacs integration (self-hosted mode) | yes | yes | no |
| bumper-app | yes | yes | yes |

Only this app gives you a phone app for cleaning, rooms, zones, no-go zones, the map and settings, with no cloud and no Home Assistant.

## License

Source-available under [MITNC-1.0](LICENSE) (`LicenseRef-MITNC-1.0`). It is not an OSI-approved open source license.
