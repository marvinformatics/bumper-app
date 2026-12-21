---
title: Releasing
nav_order: 4
---

# Releasing

Releases are built and signed only by `.github/workflows/release.yml`, with the key from repo secrets. Obtainium installs the APK attached to each GitHub release.

## One-time setup: the signing secrets

The release key is EC P-256, never RSA, in a PKCS12 keystore kept outside the repo. Set the four secrets from files, so nothing secret is typed or pasted:

```sh
base64 -w0 <keystore.jks> | gh secret set BUMPER_KEYSTORE_B64
gh secret set BUMPER_KEYSTORE_PASSWORD < <password-file>
gh secret set BUMPER_KEY_PASSWORD < <password-file>
gh secret set BUMPER_KEY_ALIAS --body <alias>
```

In PKCS12 the key's password is the keystore's. `gh secret list` shows the four names.

## Cutting a release

1. Pick the version: `v<major>.<minor>.<patch>` for a release, `v<major>.<minor>.<patch>-rc.<n>` for a release candidate.
2. Check that `main`'s newest push build is green:

   ```sh
   gh run list -w build.yml -b main -e push -L 1
   ```

3. Publish the release on `main`'s tip. A candidate must be a pre-release; a release must not be:

   ```sh
   gh release create v0.1.0-rc.1 --target main --prerelease --generate-notes
   gh release create v0.1.0 --target main --generate-notes
   ```

4. Watch the workflow: `gh run watch "$(gh run list -w release.yml -L 1 --json databaseId --jq '.[0].databaseId')"`. It attaches `bumper-app-<version>.apk`.

The workflow refuses, without attaching anything, when:

- the tag is not one of the two forms, or the pre-release flag does not match it;
- `main`'s newest push build is not finished and green;
- the tagged commit is not covered by that build (below);
- a secret is missing, or the APK is not signed with ECDSA P-256 using schemes v2 and v3.

### Which commit a build covers

Brain-only commits go straight to `main` and get no push build, so `main`'s tip can be newer than its newest build. `.github/scripts/release-commit.sh <tagged> <built> origin/main` accepts the tagged commit only when:

1. it is on `main`: `git merge-base --is-ancestor <tagged> origin/main`;
2. it contains the build's head `<built>`: `git merge-base --is-ancestor <built> <tagged>`;
3. every commit in between changes only `brain/`: `git log --first-parent --format= --name-only <built>..<tagged>` lists nothing outside it.

`<built>` is the `head_sha` of the newest run from `gh api 'repos/<owner>/<repo>/actions/workflows/build.yml/runs?branch=main&event=push&per_page=1'`, used only when that run is completed with success. Anything else refuses. `.github/scripts/release-commit-test.sh` covers each case on a scratch repository, and runs in every pull request's dry run.

A published version's APK can't be replaced. If nothing was attached, delete the release and its tag (`gh release delete <tag> --cleanup-tag`), fix the cause, and publish again.

## Installing candidates

Obtainium skips pre-releases unless the app's **Include prereleases** option is on.

## Pull requests

On every pull request the workflow dry-runs. It tests the commit check, then checks `main`'s tip as `v0.0.1-rc.1` would be checked, turning each refusal into a warning, since `main` may be mid-build. It builds the release APK with a throwaway key, checks the signature, and uploads the APK as a workflow artifact. It never touches a release.
