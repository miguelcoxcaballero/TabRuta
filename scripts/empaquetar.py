#!/usr/bin/env python3
"""Genera fuentes completas y un paquete local de publicación desde main."""
import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

from comprobar_apk import check
from prepare_engine import (DIGEST, FFMPEG_ARCHIVE, FFMPEG_SHA, FFMPEG_URL, ROOT,
                            URL, USB_ARCHIVE, USB_URL, USB_SHA, obtain)
from publicar import APK, BUNDLE, CHECKSUM, SOURCE, TAG, verify_files

DELIVERY = f"TabRuta-publicar-{TAG[1:]}.zip"


def run(*args):
    return subprocess.check_output(args, cwd=ROOT, text=True, encoding="utf-8").strip()


def build(path, apk):
    if run("git", "branch", "--show-current") != "main" or run("git", "status", "--porcelain"):
        raise RuntimeError("Empaqueta solo desde main con todos los cambios guardados en Git.")
    if not apk.is_file():
        raise FileNotFoundError(f"Falta la APK de distribución firmada en {apk}.")
    sources = [obtain("open-headunit.zip", URL, DIGEST), obtain(USB_ARCHIVE, USB_URL, USB_SHA),
               obtain(FFMPEG_ARCHIVE, FFMPEG_URL, FFMPEG_SHA)]
    check(apk)
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    if f'<code id="digest">{digest}</code>' not in (ROOT / "docs/index.html").read_text(encoding="utf-8"):
        raise RuntimeError("Actualiza la huella de la página a la de esta APK y guarda el cambio.")
    src = path / SOURCE
    run("git", "archive", "--format=zip", "--prefix=TabRuta/", "--output", str(src), "main")
    with zipfile.ZipFile(src, mode="a") as source_zip:
        for archive in sources:
            meta = zipfile.ZipInfo("TabRuta/.engine/" + archive.name, date_time=source_zip.infolist()[0].date_time)
            meta.external_attr = 0o100644 << 16
            source_zip.writestr(meta, archive.read_bytes())
    run("git", "bundle", "create", str(path / BUNDLE), "main")
    shutil.copyfile(apk, path / APK)
    files = [APK, SOURCE]
    (path / CHECKSUM).write_text("".join(
        f"{hashlib.sha256((path / name).read_bytes()).hexdigest()}  {name}\n" for name in files
    ), encoding="utf-8", newline="\n")
    publish = (ROOT / "scripts/publicar.py").read_text(encoding="utf-8")
    (path / "publicar.py").write_text(publish.replace('EXPECTED_APK = ""', f'EXPECTED_APK = "{digest}"'),
                                     encoding="utf-8", newline="\n")
    shutil.copyfile(ROOT / "scripts/LEEME.txt", path / "LEEME.txt")
    verify_files(path)
    print(run(sys.executable, str(path / "publicar.py"), "--comprobar"))
    with zipfile.ZipFile(path / DELIVERY, mode="x", compression=zipfile.ZIP_DEFLATED) as package:
        for name in [*files, CHECKSUM, BUNDLE, "publicar.py", "LEEME.txt"]:
            package.write(path / name, "TabRuta/" + name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destino", type=Path, help="Carpeta nueva o vacía para la distribución")
    parser.add_argument("--apk", type=Path, default=ROOT / "app/build/outputs/apk/release/app-release.apk")
    args = parser.parse_args()
    output = args.destino.resolve()
    output.mkdir(parents=True, exist_ok=True)
    if any(output.iterdir()):
        raise RuntimeError("Usa una carpeta vacía para evitar sustituir archivos.")
    with tempfile.TemporaryDirectory(dir=output) as temp:
        path = Path(temp)
        build(path, args.apk.resolve())
        for name in [APK, SOURCE, CHECKSUM, DELIVERY]:
            (path / name).rename(output / name)
            print(output / name)


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, ValueError, OSError, subprocess.CalledProcessError) as error:
        sys.exit(f"No se ha completado el paquete. {error}")
