#!/usr/bin/env bash
# Fetches the voice engine (sherpa-onnx) that app/build.gradle.kts builds against, and checks it is the expected file.
set -euo pipefail
cd "$(dirname "$0")/.."
version=1.13.8
sha=633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96
file=app/libs/sherpa-onnx-$version.aar
mkdir -p app/libs
if [ ! -f "$file" ]; then
  curl -fsSL --retry 3 -o "$file.part" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$version/sherpa-onnx-$version.aar"
  mv "$file.part" "$file"
fi
echo "$sha  $file" | sha256sum -c -
