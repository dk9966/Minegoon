#!/usr/bin/env bash
# Builds the plugin from this checkout and swaps it in as plugins/minegoon.jar on Apex.
# With --show, prints what is live instead.
#
# The checkout's HEAD must be pushed, so the live jar can always be rebuilt: the
# commit and the feature commits it holds over origin/main are written next to the
# jar as plugins/minegoon.deployed.txt. The jar replaced is kept as minegoon.jar.prev.
#
# FTP details come from infra/apex/.env or /cursor/stores/user/minegoon/apex.env
# (APEX_FTP_HOST, APEX_FTP_PORT, APEX_FTP_USER); the password from APEX_FTP_PASSWORD,
# passed to curl on stdin, never as an argument. Plain FTP: Apex's TLS handshake
# fails from cloud machines. Paper loads plugins at startup, so restart the server
# from the Apex panel afterwards.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
for env in "$here/.env" /cursor/stores/user/minegoon/apex.env; do
  if [[ -f "$env" ]]; then
    # shellcheck source=/dev/null
    source "$env"
    break
  fi
done
: "${APEX_FTP_HOST:?Set APEX_FTP_HOST, APEX_FTP_PORT and APEX_FTP_USER in infra/apex/.env}"
: "${APEX_FTP_USER:?Set APEX_FTP_USER in infra/apex/.env}"
: "${APEX_FTP_PASSWORD:?Set APEX_FTP_PASSWORD to the FTP password from the Apex panel}"
url="ftp://$APEX_FTP_HOST:${APEX_FTP_PORT:-21}"
plugins=default/plugins
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# The server takes a data connection only from the address that logged in, and a
# cloud machine's address can differ between the two, so transfers are retried.
ftp() {
  local path="$1" code
  shift
  for _ in $(seq 40); do
    code=0
    printf 'user = "%s:%s"\n' "$APEX_FTP_USER" "$APEX_FTP_PASSWORD" |
      curl --config - --fail --silent --show-error --max-time 120 --ftp-pasv --disable-epsv \
        "$@" "$url/$path" 2> "$work/error" || code=$?
    case $code in
      0) return 0 ;;
      7|13|17|18|19|25|28|35|56) sleep 1 ;;
      *) break ;;
    esac
  done
  cat "$work/error" >&2
  return 1
}

if [[ "${1:-}" == --show ]]; then
  ftp "$plugins/minegoon.deployed.txt"
  exit
fi

cd "$root"
commit="$(git rev-parse HEAD)"
if [[ -n "$(git status --porcelain)" ]] || [[ -z "$(git branch -r --contains "$commit")" ]]; then
  echo "Commit and push this checkout first, so the live jar can be rebuilt from it." >&2
  exit 1
fi

(cd server && ./gradlew build -q)
jar="$root/server/build/libs/minegoon-0.1.0.jar"
{
  echo "$commit"
  git log --no-merges --format='%h %s' origin/main..HEAD
} > "$work/deployed.txt"

ftp "$plugins/minegoon.jar.new" --upload-file "$jar"
ftp "" --head --quote "DELE $plugins/minegoon.jar.prev" > /dev/null 2>&1 || true
ftp "" --head \
  --quote "RNFR $plugins/minegoon.jar" --quote "RNTO $plugins/minegoon.jar.prev" \
  --quote "RNFR $plugins/minegoon.jar.new" --quote "RNTO $plugins/minegoon.jar" > /dev/null
ftp "$plugins/minegoon.jar" --output "$work/live.jar"
cmp --quiet "$work/live.jar" "$jar" || { echo "The live jar does not match the build." >&2; exit 1; }
ftp "$plugins/minegoon.deployed.txt" --upload-file "$work/deployed.txt"

echo "Deployed $commit as $plugins/minegoon.jar. Restart the server in the Apex panel to load it."
