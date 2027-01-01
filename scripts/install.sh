#!/usr/bin/env bash
# Installs or updates Anditu on Ubuntu 24.04. Run it as your normal user:
#   curl -fsSL https://raw.githubusercontent.com/Foday-Sall/anditu/main/scripts/install.sh | bash
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
DIR=/opt/anditu
REPO=https://github.com/Foday-Sall/anditu

# the dashboard writes to brain/, which is also in git: set your version aside, update, and put it back
update() {
  local edited kept="" ok=1
  edited="$(git -C "$DIR" diff HEAD --name-only --diff-filter=M -- brain)"
  if [ -n "$edited" ]; then
    kept="$(mktemp)"
    tar -C "$DIR" -cf "$kept" $edited
    git -C "$DIR" checkout -q HEAD -- brain
  fi
  # not a pull: the history on GitHub may have been rewritten. --keep refuses to overwrite your other changes
  { git -C "$DIR" fetch -q --depth 1 origin main && git -C "$DIR" reset -q --keep FETCH_HEAD; } || ok=""
  if [ -n "$kept" ]; then tar -C "$DIR" -xf "$kept" && rm "$kept"; fi
  [ "$ok" ] || { echo "Could not update $DIR. See: git -C $DIR status"; exit 1; }
}

# Scrapling reads web pages for Claude, and signs in to websites you save. Its own tool server and skill, at fixed versions
SCRAPLING=0.5.4
SKILL=https://github.com/D4Vinci/Scrapling/raw/5ada7ab81b4e82423b78b95f71a716182730f8b8/agent-skill/Scrapling-Skill.zip
reader() {
  local skills="$HOME/.claude/skills" tmp
  sudo apt-get install -y -qq python3-venv unzip >/dev/null &&
    { [ -x "$DIR/reader/bin/pip" ] || python3 -m venv "$DIR/reader"; } &&
    "$DIR/reader/bin/pip" install -q "scrapling[all]==$SCRAPLING" &&
    "$DIR/reader/bin/scrapling" install >/dev/null &&
    tmp="$(mktemp -d)" && curl -fsSL "$SKILL" -o "$tmp/skill.zip" && unzip -q "$tmp/skill.zip" -d "$tmp" &&
    mkdir -p "$skills" && rm -rf "$skills/scrapling-official" && mv "$tmp/Scrapling-Skill" "$skills/scrapling-official" && rm -rf "$tmp" || return 1
  "$CLAUDE" mcp remove --scope user ScraplingServer >/dev/null 2>&1 || true
  "$CLAUDE" mcp add --scope user ScraplingServer -e "SCRAPLING_STATE_DIR=$DIR/data/sign-ins" -- "$DIR/reader/bin/scrapling-mcp" >/dev/null || return 1
  # your own lines in CLAUDE.md stay: only the part between the marks is replaced
  local md="$HOME/.claude/CLAUDE.md"
  touch "$md" && sed -i '/^<!-- anditu web -->$/,/^<!-- \/anditu web -->$/d' "$md" && cat "$DIR/deploy/web-rules.md" >>"$md"
}

# Camoufox is a browser that clicks and types for Claude. It gets its own Node, and none of Anditu's secrets
CAMOUFOX=2.8.1
camoufox() {
  local at="$DIR/camoufox" arch node
  arch="$(dpkg --print-architecture | sed 's/amd64/x64/')"
  if [ ! -x "$at/node/bin/node" ]; then
    node="$(curl -fsSL https://nodejs.org/dist/latest-v22.x/SHASUMS256.txt | grep " node-v.*-linux-$arch.tar.gz$")" || return 1
    mkdir -p "$at/node" && curl -fsSL "https://nodejs.org/dist/latest-v22.x/${node##* }" -o "$at/node.tar.gz" &&
      echo "${node%% *}  $at/node.tar.gz" | sha256sum -c --quiet && tar -xzf "$at/node.tar.gz" -C "$at/node" --strip-components=1 && rm "$at/node.tar.gz" || return 1
  fi
  export CAMOUFOX_INSTALL_DIR="$at/browser"
  PATH="$at/node/bin:$PATH" npm install --prefix "$at" --silent --no-audit --no-fund "camoufox-mcp-server@$CAMOUFOX" &&
    PATH="$at/node/bin:$PATH" env -u PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD "$at/node_modules/.bin/camoufox-mcp-fetch" >/dev/null || return 1
  # the Linux libraries Firefox needs: without them the browser does not start
  sudo "$at/node/bin/node" "$at/node_modules/playwright-core/cli.js" install-deps firefox >/dev/null || return 1
  "$CLAUDE" mcp remove --scope user camoufox >/dev/null 2>&1 || true
  "$CLAUDE" mcp add --scope user camoufox -- /usr/bin/env -u ANDITU_SECRET -u ANDITU_URL -u ANTHROPIC_API_KEY -u CLAUDE_CODE_OAUTH_TOKEN \
    -u GH_TOKEN -u GITHUB_TOKEN "CAMOUFOX_INSTALL_DIR=$at/browser" "$at/node/bin/node" "$at/node_modules/camoufox-mcp-server/dist/index.js" >/dev/null
}

# Whisper turns voice notes into text on this server: free, and no key
# exact versions: Whisper 1.2.1 cannot open a recording with av 19
WHISPER="faster-whisper==1.2.1 av==17.1.0 ctranslate2==4.9.5 onnxruntime==1.32.0"
voice() {
  local at="$DIR/whisper"
  { [ -x "$at/bin/pip" ] || python3 -m venv "$at"; } &&
    "$at/bin/pip" install -q $WHISPER &&
    "$at/bin/python" "$DIR/scripts/transcribe.py" --fetch || return 1
  # nice: a long voice note must not slow down everything else
  printf '#!/bin/sh\nexec nice -n 10 %s/bin/python %s/scripts/transcribe.py "$1"\n' "$at" "$DIR" >"$at/hear" && chmod +x "$at/hear" || return 1
  # a program of your own stays
  if grep -q '^ANDITU_TRANSCRIBE=' .env; then sed -i "s|^ANDITU_TRANSCRIBE=$|ANDITU_TRANSCRIBE=$at/hear|" .env; else echo "ANDITU_TRANSCRIBE=$at/hear" >>.env; fi
}

# in a function, so bash has read all of it before apt can swallow the rest of a piped script
main() {
  echo "1/5 Java, Docker and Git"
  sudo apt-get update -qq
  sudo apt-get install -y -qq openjdk-21-jre-headless git curl openssl >/dev/null
  # reads PDF and Word files, and turns iPhone photos into JPG copies
  sudo apt-get install -y -qq poppler-utils pandoc libheif-examples >/dev/null || echo "Some file readers did not install. Run this again to retry."
  command -v docker >/dev/null || sudo apt-get install -y -qq docker.io docker-compose-v2 >/dev/null

  echo "2/5 Claude Code"
  CLAUDE="$(command -v claude || echo "$HOME/.local/bin/claude")"
  [ -x "$CLAUDE" ] || curl -fsSL https://claude.ai/install.sh | bash

  echo "3/5 Anditu"
  sudo install -d -o "$(id -un)" -g "$(id -gn)" "$DIR"
  if [ -d "$DIR/.git" ]; then update; else git clone -q --depth 1 "$REPO" "$DIR"; fi
  cd "$DIR"
  # downloaded beside the old one and swapped in, so a broken download never replaces a working jar
  curl -fsSL "$REPO/releases/download/latest/anditu.jar" -o anditu.jar.new
  mv anditu.jar.new anditu.jar
  mkdir -p data # before Docker, which would make it as root
  bash scripts/setup.sh
  sed -i "s|^ANDITU_CLAUDE_BIN=claude$|ANDITU_CLAUDE_BIN=$CLAUDE|" .env

  # cloudflared makes the dashboard link
  cf="$(mktemp)"
  if curl -fsSL "https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-$(dpkg --print-architecture)" -o "$cf"; then
    sudo install -m 755 "$cf" /usr/local/bin/cloudflared
  else
    echo "Could not download cloudflared, so there is no dashboard link this time."
  fi
  rm -f "$cf"

  echo "Web reader (Scrapling), this takes a few minutes the first time"
  reader || echo "Scrapling did not install, so Claude keeps its simple page reader. Run this again to retry."
  echo "Clicking browser (Camoufox)"
  camoufox || echo "Camoufox did not install. Run this again to retry."

  echo "Voice notes (Whisper)"
  if voice; then
    . "$DIR/scripts/tinyasr/install.sh"
    tinyasr || echo "TinyASR did not install, so Whisper hears every note. Run this again to retry."
  else
    echo "Whisper did not install, so voice notes are not heard. Run this again to retry."
  fi

  echo "4/5 WhatsApp bridge"
  sudo docker compose up -d
  # only Docker may reach Anditu's port; it stays closed to the internet
  if sudo ufw status 2>/dev/null | grep -q "Status: active"; then
    sudo ufw allow from 172.16.0.0/12 to any port 8088 proto tcp >/dev/null
  fi

  echo "5/5 Service"
  sed "s|^User=.*|User=$(id -un)|" deploy/anditu.service | sudo tee /etc/systemd/system/anditu.service >/dev/null
  sudo systemctl daemon-reload
  sudo systemctl enable -q anditu
  sudo systemctl restart anditu
  for _ in $(seq 30); do curl -fs localhost:8088/health >/dev/null && ok=1 && break; sleep 2; done
  [ "${ok:-}" ] || { echo "Anditu did not start. See: sudo journalctl -u anditu -n 50"; exit 1; }

  echo
  echo "Anditu is running. Next: sign in to Claude by running  $CLAUDE"
  # only on your own screen, never in the log of an automatic install
  if [ -t 1 ]; then
    echo "Open the dashboard from your computer:  ssh -L 8088:127.0.0.1:8088 $(id -un)@YOUR_SERVER_IP"
    echo "then go to  http://localhost:8088  and pair a bot. After that, send the bot /link: no more SSH."
    grep "^ANDITU_ADMIN_PASSWORD=" .env | sed "s/^ANDITU_ADMIN_PASSWORD=/Password:  /"
  else
    echo "Your dashboard password is in $DIR/.env"
  fi
}

main </dev/null
