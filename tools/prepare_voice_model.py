"""Download and verify the offline English model before packaging the APK."""

import hashlib
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
from urllib.request import urlretrieve
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
MODEL_NAME = "vosk-model-small-en-us-0.15"
EXPECTED_SHA256 = "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"


def main():
    downloads = ROOT / "build" / "voice-downloads"
    downloads.mkdir(parents=True, exist_ok=True)
    archive = downloads / f"{MODEL_NAME}.zip"
    if not archive.is_file():
        with TemporaryDirectory(dir=downloads) as temporary:
            incoming = Path(temporary) / archive.name
            urlretrieve(f"https://alphacephei.com/vosk/models/{archive.name}", incoming)
            verify(incoming)
            incoming.replace(archive)
    else:
        verify(archive)

    target = ROOT / "app" / "voice-assets" / "model-en-us"
    with TemporaryDirectory(dir=downloads) as temporary:
        with ZipFile(archive) as model:
            model.extractall(temporary)
        shutil.copytree(Path(temporary) / MODEL_NAME, target, dirs_exist_ok=True)
    (target / "uuid").write_text("vosk-small-en-us-0.15-wizardry-1", encoding="ascii")
    print("Verified offline English model is ready for packaging.")


def verify(path):
    with path.open("rb") as contents:
        checksum = hashlib.file_digest(contents, "sha256").hexdigest()
    if checksum != EXPECTED_SHA256:
        raise SystemExit(f"Voice model checksum mismatch: {path}")


if __name__ == "__main__":
    main()
