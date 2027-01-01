#!/usr/bin/env python3
"""Voice note to text with TinyASR, for English and French. Exit 3 hands the note to Whisper.

hear.py FOLDER FILE
"""
import ctypes as c
import json
import subprocess
import sys

MODELS = {b"en": "en-es-it-pt.tzf", b"fr": "fr-de.tzf"}
SURE = 0.5  # below this it is probably another language


def library(folder):
    lib = c.CDLL(f"{folder}/libtinyasr.so")
    pointers = ("tinylid_load", "tinyasr_load_file", "tinyasr_file_new")
    for name in pointers:
        getattr(lib, name).restype = c.c_void_p
    lib.tinyasr_file_next.restype = c.c_char_p
    lib.tinylid_load.argtypes = [c.c_char_p, c.c_size_t]
    lib.tinylid_set_vad.argtypes = [c.c_void_p, c.c_char_p, c.c_size_t]
    lib.tinylid_detect.argtypes = [c.c_void_p, c.c_void_p, c.c_size_t, c.c_char_p, c.c_char_p, c.c_size_t, c.POINTER(c.c_float)]
    lib.tinyasr_load_file.argtypes = [c.c_char_p, c.c_char_p, c.c_char_p, c.c_size_t]
    lib.tinyasr_file_new.argtypes = [c.c_void_p, c.c_char_p, c.c_uint32, c.c_char_p, c.c_size_t]
    lib.tinyasr_file_push.argtypes = [c.c_void_p, c.c_void_p, c.c_size_t]
    lib.tinyasr_file_finish.argtypes = [c.c_void_p]
    lib.tinyasr_file_next.argtypes = [c.c_void_p]
    return lib


def language(lib, folder, audio, samples):
    with open(f"{folder}/tinylid.bin", "rb") as f:
        model = f.read()
    with open(f"{folder}/silero_vad.onnx", "rb") as f:
        vad = f.read()
    detector = lib.tinylid_load(model, len(model))
    if not detector or lib.tinylid_set_vad(detector, vad, len(vad)) != 0:
        sys.exit(1)
    found, sure = c.create_string_buffer(32), c.c_float()
    ok = lib.tinylid_detect(detector, audio, samples, b",".join(MODELS), found, 32, c.byref(sure))
    if ok != 1 or sure.value < SURE:
        sys.exit(3)
    return found.value


def words(lib, folder, audio, samples, lang):
    error = c.create_string_buffer(256)
    models = lib.tinyasr_load_file(f"{folder}/{MODELS[lang]}".encode(), f"{folder}/silero_vad.onnx".encode(), error, 256)
    job = models and lib.tinyasr_file_new(models, lang, 0, error, 256)
    if not job:
        sys.exit(error.value.decode())
    parts = []

    def drain():
        while piece := lib.tinyasr_file_next(job):
            parts.extend(item["text"] for item in json.loads(piece))

    lib.tinyasr_file_push(job, audio, samples)
    drain()
    lib.tinyasr_file_finish(job)
    drain()
    return " ".join(part.strip() for part in parts).strip()


def main(folder, file):
    raw = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", file, "-ac", "1", "-ar", "16000", "-f", "f32le", "-"],
                         capture_output=True, check=True).stdout
    audio, samples = c.create_string_buffer(raw, len(raw)), len(raw) // 4
    lib = library(folder)
    text = words(lib, folder, audio, samples, language(lib, folder, audio, samples))
    if not text:
        sys.exit(3)
    print(text)


main(sys.argv[1], sys.argv[2])
