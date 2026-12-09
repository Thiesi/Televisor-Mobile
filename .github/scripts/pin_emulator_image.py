"""Pin the emulator system image before the journey emulator starts.

The emulator action installs whatever image revision Google currently serves. If that is not the
pinned revision, replace just that image with the pinned, checksum-verified official archive, so a
new image never changes the journey results unannounced. Updating a pin is a reviewed change here.
Usage: EMULATOR_API=35|36 [EMULATOR_TARGET=google_apis|android-tv|google-tv] python3 -B pin_emulator_image.py
"""

import hashlib
import os
import re
import shutil
import stat
import subprocess
import tempfile
import urllib.request
import zipfile
from pathlib import Path, PurePosixPath

EMULATOR_BUILD = "16740729"
# Official archives listed in https://dl.google.com/android/repository/sys-img/<target>/sys-img2-1.xml
# (google_apis) and sys-img2-3.xml (android-tv, google-tv: the TV journeys, M6).
PINS = {
    ("google_apis", "35"): dict(revision="9", url="https://dl.google.com/android/repository/sys-img/google_apis/x86_64-35_r09.zip",
                                size=1_738_815_903, sha1="0103e6dab21290c4b9d16550a3ce99476f884eef"),
    ("google_apis", "36"): dict(revision="7", url="https://dl.google.com/android/repository/sys-img/google_apis/x86_64-36_r07.zip",
                                size=1_895_447_397, sha1="c6bf44bdcd885bb902b4ba752d111a073ad7a817"),
    ("android-tv", "36"): dict(revision="4", url="https://dl.google.com/android/repository/sys-img/android-tv/x86_64-36_r04.zip",
                               size=990_109_855, sha1="76ce3bce72a6834949ec880de38c3890f9b5fa11"),
    ("google-tv", "36"): dict(revision="4", url="https://dl.google.com/android/repository/sys-img/google-tv/x86_64-36_r04.zip",
                              size=1_010_386_331, sha1="a2dce29124eeb4f3611efcfb23260dd6b40abd0d"),
}


def revision(path: Path) -> str | None:
    try:
        match = re.search(r"(?m)^Pkg\.Revision\s*=\s*([0-9.]+)\s*$", path.read_text())
        return match[1] if match else None
    except OSError:
        return None


def extract(archive: zipfile.ZipFile, destination: Path) -> None:
    for item in archive.infolist():
        name = PurePosixPath(item.filename)
        if (name.is_absolute() or ".." in name.parts or not name.parts or name.parts[0] != "x86_64"
                or "\\" in item.orig_filename or stat.S_ISLNK(item.external_attr >> 16)):
            raise ValueError(f"unexpected entry in the image archive: {item.filename!r}")
        target = destination.joinpath(*name.parts)
        if item.is_dir():
            target.mkdir(parents=True, exist_ok=True)
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            with archive.open(item) as source, target.open("xb") as output:
                shutil.copyfileobj(source, output, length=1024 * 1024)


def main() -> None:
    api = os.environ.get("EMULATOR_API", "")
    target = os.environ.get("EMULATOR_TARGET", "google_apis")
    if (target, api) not in PINS:
        raise SystemExit(f"EMULATOR_TARGET/EMULATOR_API must be one of {sorted(PINS)}, not {(target, api)!r}")
    pin = PINS[(target, api)]
    sdk = Path(os.environ["ANDROID_HOME"]).resolve(strict=True)
    image = sdk / f"system-images/android-{api}/{target}/x86_64"

    # -no-window: without it the emulator loads its audio and window libraries, absent on CI hosts.
    version = subprocess.check_output([str(sdk / "emulator/emulator"), "-no-window", "-version"], text=True)
    if f"(build_id {EMULATOR_BUILD})" not in version:
        raise SystemExit(f"emulator is not the pinned build {EMULATOR_BUILD}:\n{version}")

    if revision(image / "source.properties") == pin["revision"]:
        print(f"API {api} {target} x86_64 image is the pinned revision {pin['revision']}.")
        return

    print(f"API {api}: installed revision {revision(image / 'source.properties')}, "
          f"pinned {pin['revision']}; installing the pinned archive.")
    with tempfile.TemporaryDirectory(dir=os.environ.get("RUNNER_TEMP")) as temp:
        scratch = Path(temp)
        archive_path = scratch / "image.zip"
        digest = hashlib.sha1()
        with urllib.request.urlopen(pin["url"], timeout=60) as response, archive_path.open("wb") as out:
            while chunk := response.read(1024 * 1024):
                digest.update(chunk)
                out.write(chunk)
        if archive_path.stat().st_size != pin["size"] or digest.hexdigest() != pin["sha1"]:
            raise SystemExit("pinned image archive failed its size or SHA-1 check")
        with zipfile.ZipFile(archive_path) as archive:
            extract(archive, scratch / "unpacked")
        if revision(scratch / "unpacked/x86_64/source.properties") != pin["revision"]:
            raise SystemExit("pinned image archive carries an unexpected revision")
        if image.exists():
            shutil.rmtree(image)
        image.parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(scratch / "unpacked/x86_64"), image)
    print(f"API {api} {target} x86_64 image pinned to revision {pin['revision']}.")


if __name__ == "__main__":
    main()
