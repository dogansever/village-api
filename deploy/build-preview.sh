#!/usr/bin/env bash
set -euo pipefail

api=$(cd "$(dirname "$0")/.." && pwd)
ui=${VILLAGE_UI_REPO:-"$api/../village-ui"}
artifact=${1:-/tmp/village-preview-release.tar.gz}
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT

(cd "$api" && bash mvnw -B clean package)
(cd "$ui" && npm ci --no-audit --no-fund && CI=true npm test -- --watchAll=false --runInBand && REACT_APP_API_URL='' npm run build)
mkdir -p "$stage/release/api" "$stage/release/ui"
cp "$api/target/village-0.0.1-SNAPSHOT.jar" "$stage/release/api/app.jar"
cp "$api/deploy/Dockerfile.api" "$stage/release/api/Dockerfile"
cp "$api/deploy/Dockerfile.ui" "$stage/release/ui/Dockerfile"
cp "$api/deploy/nginx.conf" "$stage/release/ui/"
cp -R "$ui/build" "$stage/release/ui/build"
cp "$api/deploy/compose.preview.yaml" "$api/deploy/compose.public.yaml" "$stage/"
printf 'api=%s\nui=%s\n' "$(git -C "$api" rev-parse HEAD)" "$(git -C "$ui" rev-parse HEAD)" > "$stage/release-manifest.txt"
tar -czf "$artifact" -C "$stage" .
printf 'Release: %s\n' "$artifact"
