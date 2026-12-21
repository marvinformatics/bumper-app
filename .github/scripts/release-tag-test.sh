#!/usr/bin/env bash
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/release-tag.sh"

failures=0
expect() {
  local got
  got="$("${script}" "$2" 2>/dev/null || echo refused)"
  if [[ "${got}" != "$1" ]]; then
    echo "FAIL: $2: expected $1, got ${got}" >&2
    failures=$((failures + 1))
  fi
}

expect false v0.1.0
expect true v0.1.0-rc.1
expect false v2099.99.99
expect true v2099.99.99-rc.98
expect false v10.0.0
expect false v1999.0.0
expect refused v2100.0.0
expect refused v10000.0.0
expect refused v0.100.0
expect refused v0.1.100
expect refused v0.1.0-rc.0
expect refused v0.1.0-rc.99
expect refused v0.01.0
expect refused v01.1.0
expect refused 0.1.0
expect refused v0.1
expect refused v0.1.0-beta.1

if [[ "${failures}" -ne 0 ]]; then
  exit 1
fi
echo "release-tag.sh: all cases pass"
