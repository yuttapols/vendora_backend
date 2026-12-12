#!/usr/bin/env bash
# Run on the server: loads a file made by build-images.sh. The running version is not changed.
# Usage: load-images.sh images/vendora-0.2.0.tar.gz      (the name of the file says which version it is)
set -euo pipefail
file="${1:?usage: load-images.sh FILE}"
tag="$(basename "$file" .tar.gz)"
tag="${tag#vendora-}"
# Loading other images under the same version would leave nothing to return to.
if docker image inspect "vendora-api:$tag" "vendora-storefront:$tag" "vendora-backoffice:$tag" >/dev/null 2>&1; then
  echo "Version $tag is loaded already. A change needs a new version" >&2
  exit 1
fi
# A copy that was cut off must not load half of the images.
gzip -t "$file" || { echo "$file is damaged, copy it again" >&2; exit 1; }
gzip -dc "$file" | docker load
echo "Next: scripts/deploy.sh $tag"
