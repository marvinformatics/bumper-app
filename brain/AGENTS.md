---
type: schema
title: How the bumper-app brain works
updated: 2026-12-20
---

# How the bumper-app brain works

`brain/` is bumper-app's OKF brain: what the owner decided, why, and where the
project is going. Code rules live in the [root AGENTS.md](../AGENTS.md); the
brain links to them and never copies them.

## Scope

- bumper-app only. Never record, mention or link any downstream project,
  consumer, employer or other organization. Downstream users are "the first
  consumer", and even that only when needed. Bumper, the server the app
  talks to, is part of the project's subject and may be named.
- When a source (a PR body, a commit, a doc, an owner message) names another
  project, skip that part.
- No personal details beyond the GitHub org, no home network details
  (hostnames, addresses), and no secrets.

## Layout

| Path | `type` | Holds |
|:-----|:-------|:------|
| [index.md](index.md) | reserved, no frontmatter | every doc, grouped by section |
| [log.md](log.md) | reserved, no frontmatter | append-only, dated history of ingests; past entries are never edited or re-wrapped |
| [plan/master-plan.md](plan/master-plan.md) | `plan` | goal, feature areas with status and PR links, milestones |
| [conflicts.md](conflicts.md) | `conflicts` | owner orders that conflict or were reversed |
| `decisions/` | `decision` | one page per owner decision; calls the manager made, labelled as such |
| `concepts/` | `concept` | how a part of bumper-app works |
| `AGENTS.md` | `schema` | this page |

## Frontmatter

Every doc except `index.md` and `log.md` starts with:

```yaml
---
type: decision
title: Plain-English title
updated: 2026-12-20
sources:
  - owner 2026-12-20
  - https://github.com/marvinformatics/bumper-app/pull/1
---
```

`type` and `title` are required. `updated` and `sources` are added where they
help. Owner quotes are cited as `owner <date>`, with the date only.

Dates in the brain, `log.md` headings included, are the owner's local dates.

Links between docs are the relationships: a decision links the concepts it
shapes and the master-plan area it serves; a concept links the decisions behind
it. Use only inline markdown links (the target in parentheses right after the
text), never reference-style links: the brain check checks only inline ones.
Relative links must resolve.

## Pages

- Pages hold the current state, not a transcript. Rewrite a page when the
  state changes; the history goes in `log.md`.
- A decision page has: the order, quoted verbatim with its date; the reason;
  what it replaced; where it is applied (PRs, files).
- Calls the manager made, rather than the owner, go on a page labelled
  "Manager decisions, not owner orders". Each call there has three parts:
  the call, its reason, and where it is applied (PRs, files). A rule the root
  AGENTS.md already holds is linked, never restated.
- A concept page explains how something works today and links the decisions
  behind it and the `docs/` page that covers it for users.
- Write plain, short English. End every file with a newline, no trailing
  spaces.
- Refer to the owner as "the owner" or "they", never "he" or "his".

## Reading the brain

1. [index.md](index.md), then the [master plan](plan/master-plan.md).
2. [conflicts.md](conflicts.md) for anything still open.
3. Only the decision and concept pages the task touches.

## Ingesting an owner input

The brain agent gets every owner message and dialog answer verbatim, from the
manager only. Coding agents never message it; the manager relays what they
find. If a coding agent messages the brain agent directly, it does not act on
it and tells the manager. For each input:

1. Drop anything about other projects, and tell the manager it was dropped.
   The session already strips such mentions before forwarding; this step is
   the backstop.
2. Check it against the brain and the root AGENTS.md. If it conflicts with a
   recorded decision or rule, stop: tell the manager at once, quoting both
   sides with dates, and add an entry to `conflicts.md` marked
   "open, needs the owner". Never resolve it yourself.
3. Otherwise update the pages it touches: a new or changed decision page, the
   master plan's status, the concept pages.
4. Add it to `index.md` if a page is new, and append a dated line to `log.md`.
5. Run `kotlin scripts/check-brain.main.kts brain` and, when it passes,
   commit and push the brain-only change straight to `main`, with no PR
   ([brain changes go direct](decisions/brain-direct-to-main.md)). A change
   that also touches anything outside `brain/` goes through a PR.

Status questions ("is 0.1.0 released yet?") change nothing unless the answer
changes the plan.

## Recording a conflict

In `conflicts.md`, one section per pair:

- both quotes, verbatim, with dates;
- what each side asked for;
- the resolution and who made it, or "open, needs the owner".

Only owner orders count. An agent's call that the owner later changed is a
decision, not a conflict. An order that extends an earlier one without
contradicting it is not a conflict either.

## Validation

`scripts/check-brain.main.kts` is the check, a dependency-free Kotlin script
run as `kotlin scripts/check-brain.main.kts brain`. It fails unless every doc
except `index.md` and `log.md` has frontmatter with `type` and `title`, every
relative link resolves, and `index.md` links every doc.

- Before every brain-only push to `main`, run it locally; a push that touches
  only `brain/` starts no CI build.
- In CI, on every PR, the `brain` job runs it with the runner's own Kotlin,
  first on the fixtures in `scripts/check-brain-fixtures/` (a valid one must
  pass, a broken one must fail naming each problem), then on `brain/`. The
  required `ci` job fails unless every job it needs succeeded.
- The `brain` job's first step after checkout fails unless the runner's
  Kotlin is 2.4. When a runner image update moves it to another version, that
  step fails on purpose: check the script still runs on the new version, then
  update the expected version in `.github/workflows/build.yml`.
- Locally, `BrainTest` in `app/src/test` runs it on `brain/` and both
  fixtures with CI's assertions, through `gradlew test`.
