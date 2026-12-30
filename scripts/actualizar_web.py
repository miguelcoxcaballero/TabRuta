#!/usr/bin/env python3
"""Publica en docs los renders de Android y los datos de la APK de distribución."""
import argparse
import hashlib
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import tempfile

from comprobar_apk import check

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "docs/assets"
SHOTS = ("inicio", "moviles", "pantalla", "audio", "energia", "ejecucion", "ayuda", "noche", "llamadas", "enlace")


def details(page, apk):
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    size = f"{apk.stat().st_size / 1_000_000:.1f} MB".replace(".", ",")
    for tag, name, value in [("code", "digest", digest), ("dd", "size", size)]:
        pattern = rf'(<{tag} id="{name}">)[^<]*(</{tag}>)'
        page, count = re.subn(pattern, lambda m: m[1] + value + m[2], page)
        if count != 1:
            raise ValueError(f"Se esperaba un solo campo {name} en docs/index.html")
    return page


def render(folder):
    if not shutil.which("magick"):
        raise RuntimeError("Instala ImageMagick 7 con WebP para actualizar las capturas.")
    with tempfile.TemporaryDirectory(dir=ASSETS) as tmp:
        for name in SHOTS:
            shot = folder / (name + ".png")
            with shot.open("rb") as stream:
                header = stream.read(24)
            if (not header.startswith(b"\x89PNG\r\n\x1a\n") or len(header) != 24 or
                    struct.unpack(">II", header[16:]) != (2560, 1600)):
                raise ValueError(f"Se esperaba una captura de 2560 por 1600 píxeles en {shot}.")
            output = Path(tmp) / (name + ".webp")
            subprocess.run(["magick", str(shot), "-strip", "-define", "webp:lossless=true",
                            "-quality", "85", str(output)], check=True)
        for file in Path(tmp).glob("*.webp"):
            file.replace(ASSETS / file.name)
            print(file.name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--capturas", action="store_true", help="Regenerar también las imágenes con ImageMagick 7")
    parser.add_argument("--apk", type=Path, default=ROOT / "app/build/outputs/apk/release/app-release.apk")
    args = parser.parse_args()
    check(args.apk)
    html = ROOT / "docs/index.html"
    page = details(html.read_text(encoding="utf-8"), args.apk)
    if args.capturas:
        render(ROOT / "app/build/reports/preview")
    html.write_text(page, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, RuntimeError, OSError, subprocess.CalledProcessError) as error:
        sys.exit(f"No se ha actualizado la web. {error}")
