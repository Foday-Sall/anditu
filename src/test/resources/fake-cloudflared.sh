#!/bin/sh
echo "$@" > "$HOME/.fake-cloudflared" 2>/dev/null
echo 'ERR Post "https://api.trycloudflare.com/tunnel"' >&2
echo "INF |  https://blue-river-test.trycloudflare.com  |" >&2
exec sleep 60
