#!/usr/bin/env bash
# Builds the plugin and uploads it to plugins/minegoon.jar on the Apex server.
# Server details come from infra/apex/.env (see .env.example); the password
# from APEX_FTP_PASSWORD, and is passed to curl on stdin, never as an argument.
# Restart the server from the Apex panel afterwards to load it.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
# shellcheck source=/dev/null
source "$here/.env"
: "${APEX_FTP_PASSWORD:?Set APEX_FTP_PASSWORD to the FTP password from the Apex panel}"

(cd "$root/server" && ./gradlew build -q)
jar="$root/server/build/libs/minegoon-0.1.0.jar"

printf 'user = "%s:%s"\n' "$APEX_FTP_USER" "$APEX_FTP_PASSWORD" |
  curl --config - --fail --show-error --silent --ssl --ftp-create-dirs \
    --upload-file "$jar" "ftp://$APEX_FTP_HOST:$APEX_FTP_PORT/plugins/minegoon.jar"

echo "Uploaded $(basename "$jar") to plugins/minegoon.jar. Restart the server in the Apex panel to load it."
