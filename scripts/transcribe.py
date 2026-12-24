#!/usr/bin/env python3
# Voice note to text on the VPS itself. Needs: pip install faster-whisper
import os
import sys

from faster_whisper import WhisperModel

model = WhisperModel(os.getenv("WHISPER_MODEL", "base"), device="cpu", compute_type="int8")
segments, _ = model.transcribe(sys.argv[1])
print(" ".join(part.text.strip() for part in segments))
