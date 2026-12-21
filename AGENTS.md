# AGENTS.md

bumper-app: an Android app (Kotlin, Jetpack Compose) that fully controls Ecovacs robot vacuums through a self-hosted Bumper server, with no cloud.
Package root: `com.velo.bumperapp`. Built on JDK 21, because AGP 8.x does not support JDK 25 yet.

Convention over configuration: defaults that just work everywhere (app, build, CI); options and configuration exist only to deviate from them.

## Brain

- `brain/` is bumper-app's OKF brain: the owner's decisions, the master plan of features, and conflicting orders. [brain/AGENTS.md](brain/AGENTS.md) says how it works.
- Every new session and every agent reads `brain/index.md` and `brain/plan/master-plan.md` before working. Code reviewers are the exception: they get only the PR number and open the brain only to check a change against recorded decisions, never as context about the PR.
- Every session launches a dedicated brain agent at its start and keeps it running for the whole session. The session forwards it every owner message and dialog answer verbatim, after removing any mention of other projects; the agent records decisions and keeps the master plan current.
- The brain agent is bumper-app-only: it is never told about, and never records, any other project.
- A new owner order that conflicts with the brain or this file goes to the owner, quoting both sides, before anyone acts on it.
- Commits that change only `brain/` go straight to `main`, with no PR and no review, after `kotlin scripts/check-brain.main.kts brain` passes locally. Everything else goes through a PR. The script, a dependency-free Kotlin validator, also runs in CI's `brain` job on every PR and in a JUnit test.

## Modules

- `app/`: the Android app, package `com.velo.bumperapp`. Published as a signed APK on GitHub releases.
- `hub/`: the Python service in front of the robots, with two containers. `api` runs the watcher (`hub/watcher.py`: Bumper's MQTT reports, the FCM pushes, auto-resume) and the public API; `lan` runs pairing and phone management, on the LAN only. The Ecovacs driver (`hub/ecovacs.py`, the map in `hub/ecovacs_map.py`) makes the app's Bumper calls; its tests answer from `hub/fixtures/ecovacs/` through `hub/bumper_fake.py`. Later steps add the ROIDMI EVE through miio. Deployed with `kubectl apply -n <namespace> -k hub`; addresses, tokens, keys and certificates come only from a ConfigMap and Secrets created out-of-band, never from the repo. Running today: [docs/hub-service.md](docs/hub-service.md); design: [docs/hub.md](docs/hub.md) and [docs/roidmi.md](docs/roidmi.md). Tests: install `hub/requirements.txt` with `--require-hashes` into a virtual environment, then `python -m unittest discover -s hub -t hub`.
- `contract/push/`: one example of each push the hub sends. The hub's tests build each one exactly, and the app's tests read each one.
- `contract/api/v1/` and `contract/lan/v1/`: examples of the hub's public and LAN requests and answers. The hub's tests build the answers exactly and send the requests.

## Build and test

- Gradle through the wrapper, pinned by sha256, on a JDK 21: `JAVA_HOME=<jdk21> <repo>/gradlew -p <repo> test`.
- Unit tests are JUnit, named `*Test`, under `app/src/test`. Run `gradlew test` before every commit.
- There are no integration (`*IT`) or instrumented tests for now.
- Format with `gradlew spotlessApply` (Spotless with ktfmt); CI's `format` job suggests the fix on the PR.
- Feign is the HTTP client.
- Every image, download and action is pinned by version and sha256, digest or commit SHA; no `latest`, no `curl | sh`.
- CI runs on GitHub Actions, on vanilla `ubuntu-24.04` runners, never in containers. Every Gradle call is its own step.

## Code style

- Convention over configuration in the app, the build (Gradle and AGP defaults, standard layouts, no config that restates a default) and CI.
- Minimal comments; explain in code. Use imports, never fully qualified names.
- Spotless with ktfmt.
- Test names are `given_when_then`; the object under test is `underTest`.
- KDoc on every public class; it doesn't count toward the comment-ratio rule, which covers implementation comments.
- Never use `containsAnyOf` or `satisfiesAnyOf` in assertions.
- No retries, `@Disabled` or timeout bumps for flaky tests; fix the mechanism.
- Files end with a newline; no trailing spaces.
- Never name an employer, client or other project anywhere: code, docs, commits or PRs.

## Docs

- `docs/` is a Jekyll site with the just-the-docs theme, published on GitHub Pages.
- Every user-visible or build change updates `docs/` in the same PR.
- The site deploys from `main` and on every release. PRs dry-run every publish step with only what earlier jobs upload.

## Releasing

- Publishing a GitHub release `v<major>.<minor>.<patch>`, or a pre-release `v<major>.<minor>.<patch>-rc.<n>`, releases (`.github/workflows/release.yml`, steps in `docs/releasing.md`): it builds the APK, signs it with the release key from the `release` environment's secrets (readable only from `v*` tags) and attaches it to the release, where Obtainium picks it up. It refuses unless `main`'s newest push build passed and covers the tagged commit; check it first with `gh run list -w build.yml -b main -e push -L 1`. A published APK version can't be replaced; if nothing was attached, delete the release and tag and create them again.
- The release key is EC P-256, never RSA.
- Secrets are set with `gh secret set`, never pasted anywhere.

## Code review

- Every PR is reviewed by a fresh agent given only the PR number, never a summary or the author's framing; it reaches its conclusions from the diff.
- Reviewers are read-only: they report, never edit, commit or push.
- Check:
  - mergeable state and CI checks, naming any that fail;
  - correctness and failure modes, including resource lifetime: every connection and stream closed exactly once;
  - tests prove the motivating case and would fail without the change;
  - the rules in this file: convention over configuration, pinned downloads and actions, no fully qualified names, no rise in the ratio of implementation comments, files end with a newline;
  - names that say what the code does;
  - security basics: no secrets, untrusted input handled, third-party code pinned;
  - `docs/` updated when user-visible behavior or the build changes;
  - simpler alternatives: dead code, needless abstraction, config that restates a default.
- Output: verdict `APPROVE` or `CHANGES REQUESTED`, then findings ranked must-fix and should-fix, each with `file:line`, the problem and the fix.
- Merge when the review is `APPROVE` and every CI check is green. A PR with no checks is not green.
  - While `main`'s tests are red, `ci` fails on every PR except markdown-only ones; only the PR that fixes `main` merges, with admin bypass, once its review is `APPROVE` and its own rows are green.
  - Before merging, confirm that the tests of `main`'s latest finished Main run are green.

## Git

- Commit with `git commit -s -S` and a single-line message, no co-author or attribution lines.
- Never push to `main`; work on a branch and open a PR. The one exception is a commit that changes only `brain/` (see Brain).
- PRs merge by squash, with the PR title as the one-line message.
- The "Protect main" ruleset enforces this: `main` only changes through squash-merged PRs with green CI, apart from brain-only direct pushes, keeps a linear history, and cannot be deleted or force-pushed. Its one bypass actor is the repository admin role in `always` mode, used only for brain-only direct pushes and the red-main exception under Code review; GitHub can't limit it to `brain/`, so agents keep to that. The required check is the `ci` job in `build.yml`, which fails unless the brain check and every test row passed, so a new row needs no ruleset change. A PR that changes only `.md` files runs only the brain check.
