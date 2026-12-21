#!/usr/bin/env bash
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/release-commit.sh"
repo="$(mktemp -d)"
trap 'rm -rf "${repo}"' EXIT
cd "${repo}"

git init -q -b main
git config user.name test
git config user.email test@example.invalid
git config commit.gpgsign false
git config core.hooksPath /dev/null

commit() {
  mkdir -p "$(dirname "$1")"
  echo "$2" >> "$1"
  git add -A
  git commit -q -m "$2"
  git rev-parse HEAD
}

built="$(commit app/a.kt built)"
brain="$(commit brain/b.md brain-only)"
git checkout -q -b side
side="$(commit app/side.kt side)"
git checkout -q main
merged_code="$(git merge -q --no-ff -m merge side && git rev-parse HEAD)"
git reset -q --hard "${brain}"
code="$(commit app/a.kt code)"

failures=0
expect() {
  local outcome=pass
  "${script}" "$2" "$3" "$4" 2>/dev/null || outcome=fail
  if [[ "${outcome}" != "$1" ]]; then
    echo "FAIL: expected $1, got ${outcome}: $5" >&2
    failures=$((failures + 1))
  fi
}

expect pass "${built}" "${built}" main "the tagged commit is the build's head"
expect pass "${brain}" "${built}" main "only brain/ changed since the build"
expect fail "${code}" "${built}" main "app code changed since the build"
expect fail "${built}" "${brain}" main "the tagged commit is older than the build"
expect fail "${side}" "${built}" main "the tagged commit is not on main"
expect fail "${merged_code}" "${built}" "${merged_code}" "a merge brought app code in"

if [[ "${failures}" -ne 0 ]]; then
  exit 1
fi
echo "release-commit.sh: all cases pass"
