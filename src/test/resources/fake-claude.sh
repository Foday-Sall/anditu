#!/usr/bin/env bash
# Stand-in for `claude -p --input-format stream-json`: answers each user line with "echo: <content>".
# Triggers are read from the owner's own line only (the last line, after any contact news):
# HANG never answers (tests the timeout), DIE exits once without answering (like a crash),
# "DO: when :: what" answers with a SCHEDULE line, like the real agent would.
# Each start writes its session flag to starts.log (the working folder), so tests can see --resume vs --session-id.
prev=""
for a in "$@"; do case "$prev" in --resume|--session-id) echo "$prev $a" >> starts.log ;; esac; prev=$a; done
while IFS= read -r line; do
  text=$(printf '%s' "$line" | sed -n 's/.*"content":"\(.*\)"}}$/\1/p')
  last=${text##*'\n'}
  case "$last" in *HANG*) sleep 60 ;; esac
  case "$last" in *DIE*) [ -e died ] || { touch died; exit 1; } ;; esac
  case "$last" in *"DO: "*) printf '{"type":"result","session_id":"fake-session","result":"done\\nSCHEDULE: %s","is_error":false}\n' "${last##*DO: }"; continue ;; esac
  printf '{"type":"result","session_id":"fake-session","result":"echo: %s","is_error":false}\n' "$text"
done
