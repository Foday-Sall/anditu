#!/usr/bin/env python3
"""Voice note to text, on this server: no key, and the recording goes nowhere.

transcribe.py FILE       prints the words
transcribe.py --fetch    downloads the model once and tries it, so later it works without the internet
"""
import os
import sys
import tempfile
import wave

from faster_whisper import WhisperModel

SIZE = os.getenv("WHISPER_MODEL", "small")
FOLDER = os.path.join(sys.prefix, "models")


def load(offline):
    return WhisperModel(SIZE, device="cpu", compute_type="int8", download_root=FOLDER, local_files_only=offline)


def words(model, file):
    # vad_filter skips silence, where Whisper makes words up
    parts, _ = model.transcribe(file, vad_filter=True)
    return " ".join(part.text.strip() for part in parts)


if sys.argv[1] == "--fetch":
    with tempfile.NamedTemporaryFile(suffix=".wav") as silence:
        with wave.open(silence.name, "wb") as w:
            w.setparams((1, 2, 16000, 0, "NONE", ""))
            w.writeframes(bytes(32000))
        words(load(False), silence.name)
else:
    print(words(load(True), sys.argv[1]))
