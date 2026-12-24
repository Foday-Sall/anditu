#!/usr/bin/env bash
# First install: writes .env with fresh passwords. Run once, from the anditu folder.
set -eu
[ -e .env ] && { echo ".env already exists, left as it is"; exit 0; }
umask 077
admin=$(openssl rand -hex 12)
sed -e "s/^ANDITU_WEBHOOK_SECRET=.*/ANDITU_WEBHOOK_SECRET=$(openssl rand -hex 24)/" \
    -e "s/^ANDITU_GOWA_PASS=.*/ANDITU_GOWA_PASS=$(openssl rand -hex 24)/" \
    -e "s/^ANDITU_ADMIN_PASSWORD=.*/ANDITU_ADMIN_PASSWORD=$admin/" .env.example > .env
echo "Dashboard password: $admin   (also in .env)"
