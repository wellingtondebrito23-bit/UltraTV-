#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
media=app/src/main/assets/media
mkdir -p "$media/hls" "$media/dash"
ffmpeg -hide_banner -loglevel error -y -f lavfi -i testsrc2=size=320x180:rate=25 -f lavfi -i sine=frequency=550:sample_rate=44100 -t 6 -c:v libx264 -pix_fmt yuv420p -preset fast -g 50 -c:a aac -b:a 48k -movflags +faststart "$media/qa.mp4"
for variant in low high; do
  if [ "$variant" = low ]; then size=160:90; rate=110k; else size=320:180; rate=240k; fi
  ffmpeg -hide_banner -loglevel error -y -i "$media/qa.mp4" -vf "scale=$size" -c:v libx264 -preset fast -b:v "$rate" -g 50 -sc_threshold 0 -c:a aac -b:a 32k -hls_time 2 -hls_playlist_type vod -hls_segment_filename "$media/hls/${variant}%02d.ts" "$media/hls/${variant}.m3u8"
done
printf '#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=220000,RESOLUTION=160x90\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=420000,RESOLUTION=320x180\nhigh.m3u8\n' > "$media/hls/master.m3u8"
# Work in the manifest directory to avoid relative-path regressions across FFmpeg versions.
(
  cd "$media/dash"
  ffmpeg -hide_banner -loglevel error -y -i "../qa.mp4" -c:v libx264 -preset fast -g 50 -sc_threshold 0 -c:a aac -b:a 48k -seg_duration 2 -use_template 1 -use_timeline 1 -init_seg_name 'init-stream$RepresentationID$.m4s' -media_seg_name 'chunk-stream$RepresentationID$-$Number%05d$.m4s' -f dash manifest.mpd
)
