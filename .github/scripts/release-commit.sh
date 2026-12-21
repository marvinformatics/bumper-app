#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 3 ]]; then
  echo "usage: $0 <tagged commit> <head of main's newest green push build> <main ref>" >&2
  exit 2
fi

tagged="$1"
built="$2"
main="$3"

if ! git merge-base --is-ancestor "${tagged}" "${main}"; then
  echo "${tagged} is not on ${main}." >&2
  exit 1
fi
if ! git merge-base --is-ancestor "${built}" "${tagged}"; then
  echo "${tagged} does not contain ${built}, the head of main's newest push build; tag main's tip." >&2
  exit 1
fi

outside="$(git log --first-parent --no-renames --format= --name-only "${built}..${tagged}" | grep -v -e '^$' -e '^brain/' || true)"
if [[ -n "${outside}" ]]; then
  echo "Commits after ${built} change files outside brain/, so they have no green push build:" >&2
  sort -u <<<"${outside}" >&2
  exit 1
fi
