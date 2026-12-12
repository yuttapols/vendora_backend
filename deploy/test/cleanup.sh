# Sourced by the tests. On every way out, also after a failure or Ctrl-C, it removes what the test made and checks that
# nothing is left. Needs: P (compose project of the test), T (its temporary folder), and may use IMAGES and PIDS.
mine() { # container, volume or network: full names, only of exactly this project
  local all=""
  [ "$1" != container ] || all=-a
  docker "$1" ls $all --filter "label=com.docker.compose.project=$P" --format "{{.Name${2:-}}}"
}
left() {
  mine container s
  mine volume
  mine network
  for image in ${IMAGES:-}; do docker image ls -q "$image"; done
}
cleanup() {
  local status=$?
  trap '' INT TERM HUP
  set +e
  [ -z "${PIDS:-}" ] || kill $PIDS 2>/dev/null
  mine container s | xargs docker rm -fv >/dev/null 2>&1
  mine volume | xargs docker volume rm >/dev/null 2>&1
  mine network | xargs docker network rm >/dev/null 2>&1
  for image in ${IMAGES:-}; do docker image rm "$image" >/dev/null 2>&1; done
  chmod -R u+rwX "$T" && rm -rf "$T"
  if [ -n "$(left)" ] || [ -e "$T" ]; then
    echo "FAIL something of $P is left behind" >&2
    status=1
  fi
  exit "$status"
}
[[ "$P" = *test* ]] && [ -n "$T" ] || { echo "cleanup.sh needs P and T" >&2; exit 1; }
[ -z "$(mine container s; mine volume)" ] ||
  { echo "$P exists already: another test is running, or one was killed (docker compose -p $P down -v)" >&2; rm -rf "$T"; exit 1; }
trap cleanup EXIT
trap 'exit 130' INT TERM HUP
