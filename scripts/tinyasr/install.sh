# TinyASR hears English and French with far less memory than Whisper, which stays as the backup.
# Used by scripts/install.sh. The library is built on GitHub, so the server needs no Rust.
TINYASR=caecfc07cc1ebc5cc13337642ae7641c56455a6d

tinyasr() {
  local at="$DIR/tinyasr" name
  local from="https://raw.githubusercontent.com/dkaraush/tinyasr/$TINYASR/models"
  sudo apt-get install -y -qq ffmpeg >/dev/null && mkdir -p "$at" &&
    curl -fsSL "$REPO/releases/download/latest/libtinyasr-$(uname -m).so" -o "$at/lib.new" &&
    mv "$at/lib.new" "$at/libtinyasr.so" || return 1
  for name in en-es-it-pt.tzf fr-de.tzf silero_vad.onnx tinylid.bin; do
    [ -s "$at/$name" ] && [ "$(cat "$at/version" 2>/dev/null)" = "$TINYASR" ] && continue
    curl -fsSL "$from/$name.gz" -o "$at/$name.gz" && gzip -df "$at/$name.gz" || return 1
  done
  echo "$TINYASR" >"$at/version"
  # Whisper takes over when TinyASR cannot: another language, or any error
  cat >"$DIR/whisper/hear" <<END
#!/bin/sh
nice -n 10 python3 $DIR/scripts/tinyasr/hear.py $at "\$1" && exit 0
exec nice -n 10 $DIR/whisper/bin/python $DIR/scripts/transcribe.py "\$1"
END
}
