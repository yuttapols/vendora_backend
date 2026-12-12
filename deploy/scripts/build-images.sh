#!/usr/bin/env bash
# Run on your own computer, never on the server. Builds the three images for an x86 server from the last commit of both
# repositories and saves them to one file. Nothing is sent anywhere.
# Usage: build-images.sh TAG DOMAIN      for example build-images.sh 0.2.0 example.com
#        WEB_SRC=/path/to/vendora_frontend when that repository is not next to this one
set -euo pipefail
fail() { echo "$1" >&2; exit 1; }
tag="${1:-}" domain="${2:-}"
[[ "$tag" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[a-z0-9]+)?$ && "$tag" != *-local ]] || fail "usage: build-images.sh TAG DOMAIN   (TAG like 0.2.0)"
[[ "$domain" =~ ^[a-z0-9-]+(\.[a-z0-9-]+)+$ ]] || fail "Bad domain: '$domain'"
cd "$(dirname "$0")/.."
web="${WEB_SRC:-../../vendora_frontend}"
file="images/vendora-$tag.tar.gz"
[ ! -e "$file" ] || fail "deploy/$file already exists. A version is built once, use a new tag"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp" "$file.part"' EXIT
# Only what is committed goes into an image, not the work in progress in the folder.
copy() { # repository, folder
  local top
  top="$(git -C "$1" rev-parse --show-toplevel)"
  [ -z "$(git -C "$top" status --porcelain)" ] || echo "NOTE: $top has changes that are not committed, they are left out" >&2
  mkdir "$tmp/$2"
  git -C "$top" rev-parse HEAD >"$tmp/$2.commit"
  git -C "$top" archive "$(cat "$tmp/$2.commit")" | tar -x -C "$tmp/$2"
}
build() { # name, folder, then more options
  local image="vendora-$1:$tag" source="$2"
  shift 2
  docker buildx build --platform linux/amd64 --provenance=false --load -t "$image" \
    --label "vendora.base-domain=$domain" --label "org.opencontainers.image.revision=$(cat "$tmp/$source.commit")" "$@" "$tmp/$source"
  [ "$(docker image inspect -f '{{.Architecture}}' "$image")" = amd64 ] || fail "$image is not for amd64"
}
copy . api
copy "$web" web
build api api
build storefront web -f "$tmp/web/apps/storefront/Dockerfile" --build-arg "NEXT_PUBLIC_BASE_DOMAIN=$domain"
build backoffice web -f "$tmp/web/apps/backoffice/Dockerfile"

mkdir -p images
docker save "vendora-api:$tag" "vendora-storefront:$tag" "vendora-backoffice:$tag" | gzip >"$file.part"
mv "$file.part" "$file"
echo "deploy/$file ($(du -h "$file" | cut -f1 | tr -d ' ')). Copy it to the server, then: scripts/load-images.sh images/vendora-$tag.tar.gz"
