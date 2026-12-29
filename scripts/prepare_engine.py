"""Reproduce the source dependency from the release archive and the reviewed patches."""
from hashlib import sha256
from pathlib import Path
import os
import shutil
import subprocess
import tarfile
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
CACHE = ROOT / ".engine"
ENGINE = CACHE / "src"
COMMIT = "dd8e61c35234540858d68d0801ea8a129007ff7c"  # Open Headunit 4.2.3
DIGEST = "f0ee3233f73bf588943f091928844722487ea91ba308a86e10b918adf0333d24"
URL = f"https://codeload.github.com/andreknieriem/open-headunit/zip/{COMMIT}"


LIBUSB = "libusb-1.0.30"
USB_ARCHIVE = LIBUSB + ".tar.bz2"
USB_URL = f"https://github.com/libusb/libusb/releases/download/v1.0.30/{USB_ARCHIVE}"
USB_SHA = "fea36f34f9156400209595e300840767ab1a385ede1dc7ee893015aea9c6dbaf"
FFMPEG_ARCHIVE = "ffmpeg-9.0.2.tar.xz"
FFMPEG_SHA = "8c3850283eb25fa026482078a04051e0be17347b09ef81a0849bec15a96e002e"
FFMPEG_URL = f"https://ffmpeg.org/releases/{FFMPEG_ARCHIVE}"


def verify(archive, expected=DIGEST):
    if sha256(archive.read_bytes()).hexdigest() != expected:
        raise SystemExit(f"No coincide la huella SHA-256 de {archive}. Revisa la descarga.")


def obtain(name, url, expected):
    target = CACHE / name
    if not target.exists():
        with tempfile.TemporaryDirectory(dir=CACHE) as td:
            download = Path(td) / name
            with urllib.request.urlopen(url, timeout=120) as response, download.open("wb") as stream:
                shutil.copyfileobj(response, stream)
            verify(download, expected)
            os.replace(download, target)
    verify(target, expected)
    return target


def prepare_usb(tree, archive):
    main = tree / "app/src/main"
    cpp = main / "cpp"
    with tarfile.open(archive, "r:bz2") as upstream:
        for member in upstream:
            path = Path(member.name)
            if not member.isfile() or path.is_absolute() or ".." in path.parts or len(path.parts) < 2:
                continue
            if path.parts[0] != LIBUSB or path.parts[1] not in ("android", "libusb", "COPYING"):
                continue
            output = cpp / path
            output.parent.mkdir(exist_ok=True, parents=True)
            with upstream.extractfile(member) as source, output.open("wb") as dest:
                shutil.copyfileobj(source, dest)
    # This staging tree still contains the original prebuilt copies. Package the NDK build only.
    for prebuilt in (main / "jniLibs").glob("*/libusb1.0.so"):
        prebuilt.unlink()


def prepare():
    CACHE.mkdir(exist_ok=True)
    patches = sorted((ROOT / "patches").glob("*.patch"))
    version = sha256(Path(__file__).read_bytes())
    for patch in patches:
        version.update(patch.read_bytes())
    stamp = ENGINE / ".prepared"
    if stamp.exists() and stamp.read_text() == version.hexdigest():
        return
    archive = obtain("open-headunit.zip", URL, DIGEST)
    usb = obtain(USB_ARCHIVE, USB_URL, USB_SHA)
    with tempfile.TemporaryDirectory(dir=CACHE) as td:
        temp = Path(td)
        with zipfile.ZipFile(archive) as upstream:
            upstream.extractall(temp)
        tree = temp / ("open-headunit-" + COMMIT)
        prepare_usb(tree, usb)
        for patch in patches:
            # Outside any Git work tree, git apply acts as a portable unified-diff reader.
            subprocess.run(
                ["git", "apply", "--no-index", "--whitespace=nowarn", str(patch)], cwd=tree,
                env={**os.environ, "GIT_CEILING_DIRECTORIES": str(CACHE)}, check=True,
            )
        # Replace UI names only. Protocol messages, legal notices and credits stay intact.
        for strings in (tree / "app/src/main/res").glob("values*/strings.xml"):
            data = strings.read_text(encoding="utf-8").replace(
                'name="pref_floating_button_opacity_help">',
                'name="pref_floating_button_opacity_help" formatted="false">'
            )
            if strings.parent.name in ("values", "values-es", "values-es-rES"):
                lines = [line if 'name="copyright"' in line else line.replace("Open Headunit", "TabRuta")
                         for line in data.splitlines(keepends=True)]
                data = "".join(lines)
            strings.write_text(data, encoding="utf-8")
        (tree / ".prepared").write_text(version.hexdigest())
        if ENGINE.exists():
            ENGINE.rename(temp / "previous")
        tree.rename(ENGINE)


if __name__ == "__main__":
    prepare()
