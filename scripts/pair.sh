#!/usr/bin/env bash
# pair.sh — connect WhatsApp with a pairing CODE (no QR, no camera).
#
#   bash scripts/pair.sh                # interactive: asks for the number
#   bash scripts/pair.sh 221771234567   # direct
#
# The number you enter is the WhatsApp account the agent will run on.
# Your main number: contacts get answered, you talk to Anditu on Telegram
# (your own messages are ignored). A spare SIM: you can talk to it on WhatsApp too. You'll get an 8-char
# code; type it into the WhatsApp app on that phone:
#   Settings → Linked Devices → Link a Device → Link with phone number.
set -u
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
# Load .env WITHOUT overriding variables the caller already set (like the TS config).
if [ -f .env ]; then
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in ''|'#'*) continue ;; esac
    k="${line%%=*}"; v="${line#*=}"
    case "$k" in *[!A-Z0-9_]*) continue ;; esac
    if [ -z "${!k:-}" ]; then
      export "$k=$v"
    fi
  done < .env
fi

ANDITU_GOWA_URL="${ANDITU_GOWA_URL:-http://127.0.0.1:3011}"
GOWA_USER="${ANDITU_GOWA_USER:-admin}"
GOWA_PASS="${ANDITU_GOWA_PASS:-}"
GOWA_DEVICE="${ANDITU_GOWA_DEVICE:-claude}"
PORT=8088
AUTH=(-u "$GOWA_USER:$GOWA_PASS")

if [ -z "$GOWA_PASS" ]; then
  echo "ANDITU_GOWA_PASS is not set — fill .env first (see .env.example)."
  exit 1
fi

# GOWA reachable? (authenticated probe — /app/info needs auth on some versions)
if ! curl -sf -u "$GOWA_USER:$GOWA_PASS" "$ANDITU_GOWA_URL/devices" >/dev/null 2>&1; then
  echo "GOWA is not reachable at $ANDITU_GOWA_URL."
  echo "Start it first:  docker compose up -d"
  exit 1
fi

# Already paired? Then there's nothing to do.
STATUS="$(curl -s "${AUTH[@]}" "$ANDITU_GOWA_URL/devices/$GOWA_DEVICE/status")"
if echo "$STATUS" | grep -q '"is_logged_in": *true'; then
  echo "✓ Device '$GOWA_DEVICE' is already paired and logged in — nothing to do."
  echo "  $STATUS"
  exit 0
fi

PHONE="${1:-}"
if [ -z "$PHONE" ]; then
  read -r -p "WhatsApp number to run the agent from (digits, e.g. 221771234567): " PHONE
fi
PHONE="$(echo "$PHONE" | tr -d ' +()-' | tr -d ' ')"
if ! echo "$PHONE" | grep -qE '^[0-9]{8,15}$'; then
  echo "That doesn't look like a phone number (8-15 digits, country code included)."
  exit 1
fi

# Make sure the device exists (fresh GOWA installs have no devices yet).
if ! echo "$STATUS" | grep -q '"device_id"'; then
  echo "Creating device '$GOWA_DEVICE' …"
  curl -s -X POST "$ANDITU_GOWA_URL/devices" "${AUTH[@]}" -H "Content-Type: application/json" \
    -d "{\"device_id\":\"$GOWA_DEVICE\"}" | head -c 200; echo
fi

echo
echo "Asking GOWA for a pairing code for +$PHONE …"
# New per-device route first, legacy /app route as fallback.
RESP="$(curl -s -X POST "$ANDITU_GOWA_URL/devices/$GOWA_DEVICE/login/code?phone=$PHONE" "${AUTH[@]}")"
if ! echo "$RESP" | grep -q 'pair_code'; then
  RESP="$(curl -s -G "$ANDITU_GOWA_URL/app/login-with-code" --data-urlencode "phone=$PHONE" \
    "${AUTH[@]}" -H "X-Device-Id: $GOWA_DEVICE")"
fi

CODE="$(echo "$RESP" | grep -oE '"pair_code" *: *"[^"]+"' | head -1 | sed 's/.*"\([A-Z0-9-]\{8,12\}\)"$/\1/')"
if [ -z "$CODE" ]; then
  echo "GOWA said: $RESP"
  exit 1
fi

echo "──────────────────────────────────────────"
echo "  Your pairing code:   $CODE"
echo "──────────────────────────────────────────"
echo
echo "On the phone with that WhatsApp number:"
echo "  WhatsApp → Settings → Linked Devices → Link a Device"
echo "  → Link with phone number → enter: $CODE"
echo
echo "Code expires in ~2 minutes. Waiting until the device is linked…"
for _ in $(seq 1 24); do
  sleep 5
  STATUS="$(curl -s "${AUTH[@]}" "$ANDITU_GOWA_URL/devices/$GOWA_DEVICE/status")"
  if echo "$STATUS" | grep -q '"is_logged_in": *true'; then
    echo "✓ Linked! WhatsApp is live — message the agent's number to test."
    echo "  Health: curl -s localhost:$PORT/health"
    exit 0
  fi
done
echo "…still not linked after 2 minutes. Re-run this script for a fresh code."
exit 1
