#!/usr/bin/env bash
# Starts the native binary with a fake claude and checks the risky parts: SQLite + FTS5, the claude
# process protocol, and the secret gate. Prints the real memory use.
set -euo pipefail
BIN=$(realpath "${1:?path to the native binary}")
DIR=$(mktemp -d)
export ANDITU_DATA_DIR="$DIR" ANDITU_CLAUDE_BIN="$PWD/src/test/resources/fake-claude.sh" ANDITU_TURN_SECONDS=20
"$BIN" > "$DIR/out.log" 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null || true' EXIT
for _ in $(seq 1 60); do curl -sf localhost:8088/health >/dev/null && break; sleep 0.5; done
curl -sf localhost:8088/health >/dev/null || { echo "FAIL: did not start"; cat "$DIR/out.log"; exit 1; }
SECRET=$(cat "$DIR/internal-secret")

[ "$(curl -s -o /dev/null -w '%{http_code}' -d x localhost:8088/internal/say)" = 403 ] || { echo "FAIL: secret gate open"; exit 1; }

REPLY=$(curl -sf -H "X-Secret: $SECRET" -H 'Content-Type: text/plain' -d 'hello native' localhost:8088/internal/say)
echo "reply: $REPLY"
case "$REPLY" in *"echo:"*"hello native"*) ;; *) echo "FAIL: reply"; cat "$DIR/out.log"; exit 1 ;; esac

curl -sf -H "X-Secret: $SECRET" "localhost:8088/memory/search?q=native" | tee "$DIR/search.txt"
grep -q '\[cli\]' "$DIR/search.txt" || { echo "FAIL: FTS5 search found nothing"; cat "$DIR/out.log"; exit 1; }

echo "RSS: $(( $(ps -o rss= -p $PID) / 1024 )) MB"
echo "binary: $(du -h "$BIN" | cut -f1)"
echo "SMOKE OK"
