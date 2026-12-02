#!/usr/bin/env bash
# Starts a local Paper 26.3 server for scripts/bench.py, without Docker: a flat,
# peaceful world with RCON on 127.0.0.1:25575, and the plugin freshly built.
# Runs in the foreground; stop it with "stop" on its console.
#
#   scripts/bench-server.sh [data folder, default /tmp/minegoon-bench] [flat|normal]
#
# Needs Java 25 (JAVA, or the one Gradle downloads). With OPENROUTER_API_KEY set,
# the key goes into the plugin config so missions can run too.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
data="${1:-/tmp/minegoon-bench}"
world="${2:-flat}"
paper_build="${PAPER_BUILD:-273}"

java="${JAVA:-}"
if [[ -z "$java" ]]; then
  java="$(ls -d "$HOME"/.gradle/jdks/*25*/bin/java 2>/dev/null | head -1 || true)"
fi
[[ -x "$java" ]] || { echo "Set JAVA to a Java 25 binary." >&2; exit 1; }

(cd "$root/server" && ./gradlew build -q -x test)
mkdir -p "$data/plugins/Minegoon"
if [[ ! -f "$data/paper.jar" ]]; then
  url="$(curl -fsS "https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/$paper_build" \
    | python3 -c 'import json,sys; print(json.load(sys.stdin)["downloads"]["server:default"]["url"])')"
  curl -fsS -o "$data/paper.jar" "$url"
fi
cp "$root/server/build/libs/minegoon-0.1.0.jar" "$data/plugins/"
echo "eula=true" > "$data/eula.txt"
if [[ ! -f "$data/server.properties" ]]; then
  level_type="minecraft\\:normal"
  difficulty=normal
  if [[ "$world" == flat ]]; then
    level_type="minecraft\\:flat"
    difficulty=peaceful
  fi
  cat > "$data/server.properties" <<EOF
level-type=$level_type
level-seed=minegoon
gamemode=survival
difficulty=$difficulty
spawn-protection=0
view-distance=8
simulation-distance=6
online-mode=false
enable-rcon=true
rcon.port=25575
rcon.password=bench
server-ip=127.0.0.1
server-port=25565
generate-structures=$([[ "$world" == flat ]] && echo false || echo true)
motd=Minegoon bench
EOF
fi
if [[ ! -f "$data/plugins/Minegoon/config.yml" ]]; then
  python3 - "$root/infra/lab-config.yml" "$data/plugins/Minegoon/config.yml" <<'EOF'
import os, sys
config = open(sys.argv[1]).read()
key = os.environ.get("OPENROUTER_API_KEY", "")
open(sys.argv[2], "w").write(config.replace('api-key: ""', f'api-key: "{key}"'))
EOF
fi
cd "$data"
exec "$java" -Xmx3G -jar paper.jar nogui
