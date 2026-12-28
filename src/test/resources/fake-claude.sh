#!/usr/bin/env bash
# Stand-in for `claude -p --input-format stream-json`: answers each user line with "echo: <content>".
# Triggers are read from the owner's own line only (the last line, after any contact news):
# HANG never answers (tests the timeout), DIE exits once without answering (like a crash),
# "DO: when :: what" answers with a SCHEDULE line, like the real agent would.
# Each start writes its session flag to starts.log (the working folder), so tests can see --resume vs --session-id.
case " $* " in *" --fork-session "*) printf '%s | ' "$ANDITU_CHAT_KEY" >> review.log; cat >> review.log; exit 0 ;; esac
# a dream: keeps what it was asked and answers with the plan the test wrote
case " $* " in *" --system-prompt "*" --input-format "*|*" --input-format "*" --system-prompt "*) { printf '%s\n' "$*"; env; } > "contact-$$.log" ;; *" --system-prompt "*) cat > dream-asked.log; printf '%s\n' "$*" > dream-args.log; cat dream-plan.json; exit $? ;; esac
prev=""
for a in "$@"; do case "$prev" in --resume|--session-id) echo "$prev $a" >> starts.log ;; esac; prev=$a; done
while IFS= read -r line; do
  text=$(printf '%s' "$line" | sed -n 's/.*"content":"\(.*\)"}}$/\1/p')
  case "$line" in *'"type":"image"'*)
    printf '%s\n' "$line" > picture.log
    text="saw a photo: $(printf '%s' "$line" | sed -n 's/.*"type":"text","text":"\(.*\)"},{"type":"image".*/\1/p')" ;; esac
  last=${text##*'\n'}
  case "$last" in *HANG*) sleep 60 ;; esac
  case "$last" in *SEARCH*) printf '{"type":"assistant","message":{"content":[{"type":"tool_use","name":"WebSearch"}]}}\n%.0s' 1 2 ;; esac
  case "$last" in *STEPS*)
    printf '{"type":"assistant","message":{"content":[{"type":"tool_use","name":"mcp__ScraplingServer__make_request","input":{"url":"https://www.quiz.gm/?k=hidden-token"}}]}}\n'; sleep 2
    printf '{"type":"assistant","message":{"content":[{"type":"tool_use","name":"mcp__ScraplingServer__browser_fetch_once","input":{"url":"https://quiz.gm/pricing"}}]}}\n'; sleep 2 ;; esac
  case "$last" in *DIE*) [ -e died ] || { touch died; exit 1; } ;; esac
  case "$last" in *"DO: "*) printf '{"type":"result","session_id":"fake-session","result":"done\\nSCHEDULE: %s","is_error":false}\n' "${last##*DO: }"; continue ;; esac
  printf '{"type":"result","session_id":"fake-session","result":"echo: %s","is_error":false}\n' "$text"
done
