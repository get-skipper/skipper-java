#!/usr/bin/env bash
# End-to-end check without a spreadsheet: the fetch fails on purpose and the export falls back
# to a seeded disk cache that disables AuthTest.disabled.
# Usage: ./verify.sh <gradle command> <task>...   (after ./gradlew publishToMavenLocal in the root)
set -euo pipefail
cd "$(dirname "$0")"
printf '{"key":"[\\"fake\\",null,[]]","savedAt":"%s","entries":{"com/example/authtest.java > authtest > disabled":"2099-01-01T00:00:00Z"}}' \
    "$(date -u +%Y-%m-%dT%H:%M:%SZ)" > app/.skipper-cache.json
export SKIPPER_SPREADSHEET_ID=fake SKIPPER_CREDENTIALS_FILE=/nonexistent
"$@"
