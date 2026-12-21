---
title: Hub service
nav_order: 8
---

# Hub service

The hub is the Python service in `hub/`, run next to Bumper in Kubernetes. It replaces the watcher's own deploy; the watcher is now its Ecovacs part. This page covers what runs today, after step 1 of the [design](hub.md#steps): the two containers, pairing, tokens, `GET /api/v1/hub` and `GET /api/v1/robots`.

## Containers

One StatefulSet, `hub`, runs two containers from the same code, `hub/hub.py`:

| Container | Runs | Listens on | Service | Health |
|:----------|:-----|:-----------|:--------|:-------|
| `api` | the [watcher](watcher.md) and the public API, `/api/v1/` | 8080, plain HTTP | `hub`, ClusterIP | `GET :8081/healthz` |
| `lan` | pairing and phone management, `/lan/v1/` | 8443, TLS | `hub-lan`, NodePort `30843`, `externalTrafficPolicy: Local` | `GET :8082/healthz` |

No Service exposes a health port. Each `/healthz` answers 503 only when one of that container's own threads stops beating: in `api` the MQTT loop, the watcher's worker and tick, and the listener; in `lan` its listener. Each container's liveness probe restarts only that container. A broker or a Bumper that is down never fails it, so a Bumper restart doesn't take the public API down: `api`'s answer reports the broker in its body instead, as `connected`, `connecting`, or `down` once it has been unreachable for a minute.

`lan` holds at most 16 connections, and at most 4 from one address, so one device can't lock the others out. Each is cut 20 s after it opened, whatever it is doing; a client over either limit is closed at once. A `Content-Length` that isn't a plain number gets `400` on both listeners, and the public listener drops a connection idle for 10 s.

Both mount the state volume: `lan` writes `phones.json`, and `api` only reads it, again whenever it changed, before each call. `api` records each phone's last use in `usage.json`, at most once a minute per phone.

## Public API

Every call needs `Authorization: Bearer <token>`. A missing, unknown or revoked token gets `401` before anything else, whatever the path. `contract/api/v1/` holds the answers the hub's tests build exactly and the app's tests will read.

- `GET /api/v1/hub`: `{"public_url": ...}`.
- `GET /api/v1/robots`: Bumper's robots, each with `id`, `kind` (`ecovacs`), `name`, `model`, `online` and `capabilities`. The capabilities stay empty until step 2. When Bumper doesn't answer, `502` with `unreachable`.
- Any other path: `404` with `unsupported`. A body over 64 KB gets `413`.

## Pairing and phones

On `https://<lan-name>:30843`, every call carries the pairing username and password as HTTP Basic auth. `contract/lan/v1/` holds the examples.

- `POST /lan/v1/pair` with `{"phone": "<name>"}` (1 to 64 characters) answers `201` with `token`, `phone_id` and `public_url`. The token is 32 random bytes, base64url; the hub keeps only its SHA-256.
- `GET /lan/v1/phones` lists each phone's id, name, pairing time and last use.
- `DELETE /lan/v1/phones/<id>` revokes one phone: `204`, or `404` for an unknown id.

The checks, in order:

1. **Source.** A client outside `LAN_CLIENTS`, or inside `LAN_DENY`, is closed before TLS. With `LAN_CLIENTS` empty, everyone is.
2. **Backoff.** Per client address, before any password check: from the third failed login in a row, `429` with `Retry-After`, 1 s and doubling up to 15 minutes. A success starts the count over. Pairing, listing and revoking share it. An address with a check already running gets `429` too, so one address holds at most one check.
3. **Password.** bcrypt runs on two threads, for every login, even with a wrong username. A login that waits more than 5 s for one gets `503`, which doesn't count as a failure.

Each pairing, failed login, listing and revocation is logged with the address and the username, or `unknown` when it doesn't match. The password and the token never are.

**Break-glass**, without the password or the network:

```sh
kubectl exec hub-0 -c lan -- python /app/hub.py phones
kubectl exec hub-0 -c lan -- python /app/hub.py revoke <phone id|all>
```

## Deploying

```sh
kubectl apply -n <namespace> -k hub
```

The manifests hold no addresses, hostnames or credentials. Create these first, out-of-band:

- ConfigMap `hub-config`:
  - `MQTT_HOST` and `MQTT_PORT`: Bumper's MQTT broker, usually its Service name and `8883`;
  - `BUMPER_API`: Bumper's REST API, for example `http://<bumper service>:8007`;
  - `PUBLIC_URL`: the public API's address, given to each phone when it pairs;
  - `LAN_CLIENTS`: the home subnets, comma-separated CIDRs;
  - `LAN_DENY`: the nodes' addresses and the cluster's pod and service ranges, comma-separated CIDRs;
  - `TZ`, optional: the robot's time zone, such as `Europe/Lisbon`, for the `tzm` the commands carry. Without it the pod runs on UTC.
- Secret `hub-secret`:
  - `fcm-key.json`: a service account key of the app's Firebase project, allowed to send messages;
  - `bumper-ca.pem`: Bumper's CA certificate, its `ca.crt`, which holds that single certificate. Never `ca.pem`, which is a bundle, and never a `*.key` file. The broker's certificate is checked against it, but not its name;
  - `pair-user` and `pair-hash`: the pairing username and its bcrypt hash.
- A TLS Secret, `tls.crt` and `tls.key`, whose certificate covers `<lan-name>`. The manifest names it `hub-tls`. The owner points it at the existing wildcard certificate's Secret, by patching the `tls` volume's `secretName` in their deploy overlay as the [example](#overlay) does, so no second certificate is issued. `lan` is the only container that mounts it, without `subPath`, so the kubelet's update on renewal reaches the container, and `lan` loads the new files at the next connection.
- The node label `bumper-app/hub=true`, on the node that receives the LAN traffic.

`api` mounts only `fcm-key.json` and `bumper-ca.pem`; `lan` gets only the pairing username and hash, and the certificate. Both run as a non-root user with a read-only root filesystem, no capabilities and the runtime's default seccomp profile, with no service account token and no service environment variables.

### Overlay

`deploy/hub-example/` is a kustomize overlay on `hub/`, which adds what the base leaves to each home:

- `kustomization.yaml`: the namespace, `hub-example`;
- `ingress.yaml`: an Ingress for the public listener only, `/api/` on the `hub` Service. The LAN listener never goes in an Ingress;
- `tls-secret.yaml`: points the `tls` volume at an existing TLS Secret, such as a wildcard certificate's, in place of `hub-tls`.

To use it, copy the folder into your own deploy repo and fill in the placeholders:

- the namespace;
- the hostname, `hub.example.com`, twice in `ingress.yaml`;
- the TLS Secret, `example-tls`, in both files;
- the Ingress class, if it isn't `traefik`.

Then point its first resource at this repo, pinned to a commit, so no code is copied:

```yaml
resources:
  - https://github.com/marvinformatics/bumper-app//hub?ref=<commit sha>
  - ingress.yaml
```

Apply it with `kubectl apply -k <your folder>`. CI builds both `hub/` and the example with `kubectl kustomize`.

The watcher and the hub never run together: delete the `bumper-watcher` StatefulSet first, and copy its `state.json` to the hub's volume.

## Tests

```sh
python3 -m venv <venv>
<venv>/bin/pip install --require-hashes -r hub/requirements.txt
<venv>/bin/python -m unittest discover -s hub -t hub
```

The TLS tests make throwaway EC certificates with the `openssl` command, and connect from `127.0.0.2` as a refused source.
