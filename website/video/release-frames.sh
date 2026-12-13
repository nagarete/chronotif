#!/usr/bin/env bash
# Turns the 0.4.0 release takes (raw/t40/*.mp4, recorded on the chronotif36 emulator) into the
# JPEG frames trailer/release.html shows, in raw/t40/frames/<take>/. The top 120 px (the status
# bar) is cropped off. A take's -end.png still becomes a one-frame take named <take>-end.
#   ./release-frames.sh            every take
#   ./release-frames.sh s-files    just these
set -euo pipefail
cd "$(dirname "$0")"
takes=("$@")
if [[ ${#takes[@]} -eq 0 ]]; then
  for f in raw/t40/*.mp4 raw/t40/*-end.png; do [[ -e $f ]] && takes+=("$(basename "${f%.*}")"); done
fi
for take in "${takes[@]}"; do
  out=raw/t40/frames/$take
  rm -rf "$out"; mkdir -p "$out"
  if [[ -f raw/t40/$take.mp4 ]]; then
    ffmpeg -loglevel error -i "raw/t40/$take.mp4" -vf "fps=30,crop=1080:2280:0:120" -q:v 3 "$out/%05d.jpg"
  else
    magick "raw/t40/$take.png" -crop 1080x2280+0+120 +repage -quality 92 "$out/00001.jpg"
  fi
  echo "$take: $(ls "$out" | wc -l) frames"
done
