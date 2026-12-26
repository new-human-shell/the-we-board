"""Fetch the pinned multilingual Whisper tiny Q5 model into the generated APK assets."""
import hashlib
import os
from pathlib import Path
import shutil
import sys
import tempfile
import urllib.request

SHA = "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7"
URL = ("https://huggingface.co/ggerganov/whisper.cpp/resolve/"
       "5359861c739e955e79d9a303bcbc70fb988958b1/ggml-tiny-q5_1.bin")
target = Path(sys.argv[1])
target.parent.mkdir(parents=True, exist_ok=True)
def digest(path):
    checksum = hashlib.sha256()
    with path.open("rb") as stream:
        for part in iter(lambda: stream.read(1024 * 1024), b""):
            checksum.update(part)
    return checksum.hexdigest()

if not target.exists() or digest(target) != SHA:
    with tempfile.NamedTemporaryFile(dir=target.parent, delete=False) as out:
        incoming = Path(out.name)
    try:
        with urllib.request.urlopen(URL, timeout=120) as remote, incoming.open("wb") as local:
            shutil.copyfileobj(remote, local)
        if digest(incoming) != SHA:
            raise RuntimeError("Speech model checksum mismatch")
        os.replace(incoming, target)
    finally:
        incoming.unlink(missing_ok=True)
