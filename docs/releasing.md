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
2. Check that `main`'s push build of the commit is green:

   ```sh
   gh run list -w build.yml -b main -e push -L 1
   ```

3. Publish the release on that commit of `main`. A candidate must be a pre-release; a release must not be:

   ```sh
   gh release create v0.1.0-rc.1 --target main --prerelease --generate-notes
   gh release create v0.1.0 --target main --generate-notes
   ```

4. Watch the workflow: `gh run watch "$(gh run list -w release.yml -L 1 --json databaseId --jq '.[0].databaseId')"`. It attaches `bumper-app-<version>.apk`.

The workflow refuses, without attaching anything, when:

- the tag is not one of the two forms, or the pre-release flag does not match it;
- the tagged commit is not on `main`;
- `main`'s latest push build of that commit is not green;
- a secret is missing, or the APK is not signed with ECDSA P-256 using schemes v2 and v3.

A published version's APK can't be replaced. If nothing was attached, delete the release and its tag (`gh release delete <tag> --cleanup-tag`), fix the cause, and publish again.

## Installing candidates

Obtainium skips pre-releases unless the app's **Include prereleases** option is on.

## Pull requests

On every pull request the workflow dry-runs: it checks `main`'s last green commit as `v0.0.1-rc.1`, builds the release APK with a throwaway key, checks the signature, and uploads the APK as a workflow artifact. It never touches a release.
