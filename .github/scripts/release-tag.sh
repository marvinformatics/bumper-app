#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "usage: $0 <tag>; prints true for a release candidate, false for a release" >&2
  exit 2
fi

major='(0|[1-9][0-9]{0,2}|1[0-9]{3}|20[0-9]{2})'
minor_or_patch='(0|[1-9][0-9]?)'
candidate='(-rc\.([1-9]|[1-8][0-9]|9[0-8]))'

if ! [[ "$1" =~ ^v${major}\.${minor_or_patch}\.${minor_or_patch}${candidate}?$ ]]; then
  echo "Tag $1 is not v<major>.<minor>.<patch>[-rc.<n>] with major up to 2099, minor and patch up to 99 and n from 1 to 98." >&2
  exit 1
fi
[[ -n "${BASH_REMATCH[4]}" ]] && echo true || echo false
