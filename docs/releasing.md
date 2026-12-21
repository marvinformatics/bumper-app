---
title: Releasing
nav_order: 4
---

# Releasing

Releases are built and signed only by `.github/workflows/release.yml`, with the key from the `release` environment's secrets. Obtainium installs the APK attached to each GitHub release.

## One-time setup

### The key

The release key is EC P-256, never RSA, in a PKCS12 keystore kept outside the repo, with a strong random password in a file next to it:

```sh
(umask 077 && openssl rand -base64 48 | tr -d '\n/+=' > <password-file>)
keytool -genkeypair -keystore <keystore.p12> -storetype PKCS12 -alias <alias> \
  -keyalg EC -groupname secp256r1 -sigalg SHA256withECDSA -validity 10000 -dname CN=bumper-app \
  -storepass:file <password-file> -keypass:file <password-file>
```

An existing PKCS12 keystore works whatever its file name, `.jks` included; `keytool -list -keystore <file>` shows `Keystore type: PKCS12`. A trailing newline in a password file is harmless: `gh secret set` trims it from stdin, and `keytool -storepass:file` reads only the first line.

The certificate ships inside every APK, so it is public: keep the DN free of personal details. Keep the keystore and its password backed up. Android only installs an update signed with the same key, so if the key is lost, every Obtainium user must uninstall the app, losing its settings, and install it again.

### The `release` environment

Run the `gh api` calls below inside the clone, where gh fills `{owner}/{repo}` from the git remote; elsewhere, write `marvinformatics/bumper-app` instead.

Only the job that signs a release can read the secrets. It runs in the `release` environment, which deploys only from tags matching `v*`:

```sh
gh api -X PUT 'repos/{owner}/{repo}/environments/release' \
  -F 'deployment_branch_policy[protected_branches]=false' -F 'deployment_branch_policy[custom_branch_policies]=true'
gh api -X POST 'repos/{owner}/{repo}/environments/release/deployment-branch-policies' -f name='v*' -f type=tag
```

Then set the four secrets in it from the files, so nothing secret is typed or pasted:

```sh
base64 -w0 <keystore.p12> | gh secret set --env release BUMPER_KEYSTORE_B64
gh secret set --env release BUMPER_KEYSTORE_PASSWORD < <password-file>
gh secret set --env release BUMPER_KEY_PASSWORD < <password-file>
gh secret set --env release BUMPER_KEY_ALIAS --body <alias>
```

Without a password file, leave out the redirect and gh prompts for the value without echoing it:

```sh
gh secret set --env release BUMPER_KEYSTORE_PASSWORD
gh secret set --env release BUMPER_KEY_PASSWORD
```

For push notifications, add the Firebase app config as a fifth secret. Without it the release still builds, with a warning, and that APK gets no pushes ([Building](building.md#push-notifications)):

```sh
base64 -w0 <google-services.json> | gh secret set --env release BUMPER_GOOGLE_SERVICES_B64
```

In PKCS12 the key's password is the keystore's. `gh secret list --env release` shows the secret names, and `gh api 'repos/{owner}/{repo}/environments/release/deployment-branch-policies'` shows the `v*` tag policy.

### The tag ruleset

Only admins may create, move or delete `v*` tags, so a release tag can't be made or rewritten by anyone else. The ruleset already exists for this repository ("Release tags"); a fresh fork creates it with:

```sh
gh api -X POST 'repos/{owner}/{repo}/rulesets' --input - <<'EOF'
{
  "name": "Release tags",
  "target": "tag",
  "enforcement": "active",
  "conditions": {"ref_name": {"include": ["refs/tags/v*"], "exclude": []}},
  "rules": [{"type": "creation"}, {"type": "update"}, {"type": "deletion"}],
  "bypass_actors": [{"actor_id": 5, "actor_type": "RepositoryRole", "bypass_mode": "always"}]
}
EOF
```

`actor_id` 5 is the repository admin role. `gh api 'repos/{owner}/{repo}/rulesets'` lists it.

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

4. Watch the workflow: `gh run watch "$(gh run list -w release.yml -e release -L 1 --json databaseId --jq '.[0].databaseId')"`. It attaches `bumper-app-<version>.apk`.

The workflow refuses, without attaching anything, when:

- the tag is not one of the two forms (major up to 2099, minor and patch up to 99, `n` from 1 to 98; `.github/scripts/release-tag.sh`, tested by `release-tag-test.sh` in every pull request, matching the [versionCode](building.md#versions-and-release-signing) range), or the pre-release flag does not match it;
- `main`'s newest push build is not finished and green;
- the tagged commit is not covered by that build (below);
- a secret is missing, or the APK is not signed with ECDSA P-256 using schemes v2 and v3.

### Which commit a build covers

Brain-only commits go straight to `main` and get no push build, so `main`'s tip can be newer than its newest build. `.github/scripts/release-commit.sh <tagged> <built> origin/main` accepts the tagged commit only when:

1. it is on `main`: `git merge-base --is-ancestor <tagged> origin/main`;
2. it contains the build's head `<built>`: `git merge-base --is-ancestor <built> <tagged>`;
3. every commit in between changes only `brain/`: `git log --first-parent --no-renames --format= --name-only <built>..<tagged>` lists nothing outside it. `--no-renames` lists both sides of a move, so moving code into `brain/` counts as a change outside it.

`<built>` is the `head_sha` of the newest run from `gh api 'repos/<owner>/<repo>/actions/workflows/build.yml/runs?branch=main&event=push&per_page=1'`, used only when that run is completed with success. Anything else refuses. `.github/scripts/release-commit-test.sh` covers each case on a scratch repository, and runs in every pull request's dry run.

A published version's APK can't be replaced. If nothing was attached, delete the release and its tag (`gh release delete <tag> --cleanup-tag`), fix the cause, and publish again.

## Installing candidates

Obtainium skips pre-releases unless the app's **Include prereleases** option is on.

## Pull requests

On every pull request the workflow dry-runs. It tests the tag and commit checks, then checks `main`'s tip as `v0.0.1-rc.1` would be checked, turning each refusal into a warning, since `main` may be mid-build. Its `dry-run` job builds the release APK with a throwaway key generated in the job, checks the signature, uploads the APK as a workflow artifact, and checks that the build accepts version `2099.99.99` and refuses `2100.0.0`. It runs outside the `release` environment and never references the signing secrets. It never touches a release. Both `dry-run` and the release `build` job stop after 20 minutes, against about 3 for a normal run, so a stalled build fails instead of holding a runner for hours.
