#!/usr/bin/env bash
# Stand-in for `claude -p --input-format stream-json`: answers each user line with "echo: <content>".
# A message containing HANG never answers, to test the timeout.
while IFS= read -r line; do
  text=$(printf '%s' "$line" | sed -n 's/.*"content":"\(.*\)"}}$/\1/p')
  case "$text" in *HANG*) sleep 60 ;; esac
  printf '{"type":"result","session_id":"fake-session","result":"echo: %s","is_error":false}\n' "$text"
done
