#!/usr/bin/env bash
# Retry infrastructure failures only. Never mask a compiler/test failure.
set -euo pipefail
log="$(mktemp)"
trap 'rm -f "$log"' EXIT
run() {
  set +e
  gradle --no-daemon "$@" 2>&1 | tee "$log"
  local result=${PIPESTATUS[0]}
  set -e
  return "$result"
}
if run "$@"; then exit 0; else status=$?; fi
if ! grep -Eq 'Received status code 429|Too Many Requests' "$log" ||
   ! grep -Eq 'repo\.maven\.apache\.org|repo1\.maven\.org' "$log" ||
   grep -Eq '(^|[[:space:]])error:|[0-9]+ tests? (completed, .*failed|failed)|There were failing tests' "$log"; then
  exit "$status"
fi
if [[ "${ENA_CENTRAL_MIRROR:-0}" == 1 ]]; then exit "$status"; fi
echo "::warning::Maven Central rate limited dependency resolution; retrying once through documented Google-hosted Central mirror."
export ENA_CENTRAL_MIRROR=1
sleep 10
run "$@"
