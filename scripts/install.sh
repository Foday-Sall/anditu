#!/usr/bin/env bash
# Installs or updates Anditu on Ubuntu 24.04. Run it as your normal user:
#   curl -fsSL https://raw.githubusercontent.com/Foday-Sall/anditu/main/scripts/install.sh | bash
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
DIR=/opt/anditu
REPO=https://github.com/Foday-Sall/anditu

# in a function, so bash has read all of it before apt can swallow the rest of a piped script
main() {
  echo "1/5 Java, Docker and Git"
  sudo apt-get update -qq
  sudo apt-get install -y -qq openjdk-21-jre-headless git curl openssl >/dev/null
  command -v docker >/dev/null || sudo apt-get install -y -qq docker.io docker-compose-v2 >/dev/null

  echo "2/5 Claude Code"
  CLAUDE="$(command -v claude || echo "$HOME/.local/bin/claude")"
  [ -x "$CLAUDE" ] || curl -fsSL https://claude.ai/install.sh | bash

  echo "3/5 Anditu"
  sudo install -d -o "$(id -un)" -g "$(id -gn)" "$DIR"
  if [ -d "$DIR/.git" ]; then git -C "$DIR" pull -q --ff-only; else git clone -q --depth 1 "$REPO" "$DIR"; fi
  cd "$DIR"
  # downloaded beside the old one and swapped in, so a broken download never replaces a working jar
  curl -fsSL "$REPO/releases/download/latest/anditu.jar" -o anditu.jar.new
  mv anditu.jar.new anditu.jar
  mkdir -p data # before Docker, which would make it as root
  bash scripts/setup.sh
  sed -i "s|^ANDITU_CLAUDE_BIN=claude$|ANDITU_CLAUDE_BIN=$CLAUDE|" .env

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
  echo "Your dashboard password is in $DIR/.env"
}

main </dev/null
