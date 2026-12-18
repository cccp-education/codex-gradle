#!/usr/bin/env bash
# GBL-013 US-5 (wave 2) — CI contract for codex-gradle.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT/codex-plugin"

job="${1:-}"
# GBL-014 — publication channel (jitpack default until the Sonatype reset).
channel="${CHANNEL:-central}"
case "$job" in
  fast|test)
    ./gradlew publishToMavenLocal -Pchannel="$channel" --no-daemon --console=plain
    ./gradlew check -Pchannel="$channel" --no-daemon --console=plain
    ;;
  guards)
    # GBL-021-4 — fast scope: publication + stdlib boundary guards only.
    ./gradlew test -Pchannel="$channel" --no-daemon --console=plain \
      --tests '*PluginPublicationTest' --tests '*PublishedKotlinStdBoundaryTest'
    ;;
  smoke)
    # GBL-019 US-4 — the deliverable smoke: the reduced fixture is chunked,
    # doubted and joined to its pages through the production domain, then
    # `chunks.json` is asserted usable. Deliberately outside `check`.
    ./gradlew smokeTest -Pchannel="$channel" --no-daemon --console=plain
    ;;
  *)
    printf 'unsupported job for codex-gradle: %s\n' "${job:-<none>}" >&2
    printf 'supported: fast | test | guards | smoke\n' >&2
    exit 2
    ;;
esac
