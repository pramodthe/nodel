#!/bin/bash
# Turn the frames render_moves.py wrote into animated WebPs for the app, like the other animations:
# lossy, transparent, 80 ms a frame, played once (loop count 0 is set by the app, which plays it once).
#
#   encode_moves.sh <frames folder> <app drawable folder>
#
# Writes <app drawable folder>/mascot_anim_<name>.webp for each <frames folder>/<name>/, and warns when a
# frame's visible pixels touch the picture's edge (the move left the camera's framing).
set -euo pipefail
frames=$1
out=$2
here=$(cd "$(dirname "$0")" && pwd)
for dir in "$frames"/*/; do
  name=$(basename "$dir")
  for f in "$dir"f_*.png; do
    read -r l t r b w h < <(python3 "$here/png_bounds.py" "$f")
    if [ "$l" -le 0 ] || [ "$t" -le 0 ] || [ "$r" -ge $((w - 1)) ] || [ "$b" -ge $((h - 1)) ]; then
      echo "warning: $name $(basename "$f") touches the edge ($l $t $r $b)" >&2
    fi
  done
  img2webp -loop 0 -lossy -q 80 -m 6 -d 80 "$dir"f_*.png -o "$out/mascot_anim_$name.webp" >/dev/null
  echo "$name: $(ls "$dir"f_*.png | wc -l | tr -d ' ') frames, $(stat -f %z "$out/mascot_anim_$name.webp") bytes"
done
