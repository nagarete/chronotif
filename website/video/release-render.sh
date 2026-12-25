#!/usr/bin/env bash
# Renders the 0.4.0 release video's parts from trailer/release.html into
# out/chronotif-0.4.0-N-silent.mp4. Run ./release-frames.sh first.
#   ./release-render.sh          all six parts
#   ./release-render.sh 2 5      just these
set -euo pipefail
cd "$(dirname "$0")"
export PLAYWRIGHT_CORE=${PLAYWRIGHT_CORE:-/usr/lib/node_modules/@playwright/cli/node_modules/playwright-core}
parts=("$@"); [[ ${#parts[@]} -gt 0 ]] || parts=(1 2 3 4 5 6)
mkdir -p out raw/t40/render
run() { node trailer/render.mjs "raw/t40/render/part$1.mp4" --page release.html --query "part=$1" --frames raw/t40/frames \
  && cp "raw/t40/render/part$1.mp4" "out/chronotif-0.4.0-$1-silent.mp4"; }
export -f run
# Three at a time: each holds a Chromium and an ffmpeg. xargs fails when any part does.
printf '%s\n' "${parts[@]}" | xargs -P3 -I{} bash -c 'run "$1"' _ {}
ls -la out/chronotif-0.4.0-*
