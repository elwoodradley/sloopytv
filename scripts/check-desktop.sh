#!/usr/bin/env bash
# Native playback test, no provider account, network stream or audio required.
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -f "$work/test.mp4"; rmdir "$work"' EXIT
export SLOOPY_VIDEO_FIXTURE="$work/test.mp4"
ffmpeg -loglevel error -f lavfi -i testsrc2=size=480x270:rate=20 -t 6 -c:v mpeg4 -an "$SLOOPY_VIDEO_FIXTURE"
./gradlew :core:test :desktop:test --rerun-tasks
