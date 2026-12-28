#!/usr/bin/env bash
# Stand-in for scripts/signin.py: writes down what it was given, and answers by the website's name.
read -r job
echo "$job" > "$SCRAPLING_STATE_DIR/typed"
case "$job" in
  *refuse.gm*) echo '{"status":"refused"}' ;;
  *code.gm*) echo '{"status":"code"}'; read -r code; echo "$code" > "$SCRAPLING_STATE_DIR/code"; echo '{"status":"in","host":"code.gm"}' ;;
  *) echo '{"status":"in","host":"home.school.gm"}' ;;
esac
