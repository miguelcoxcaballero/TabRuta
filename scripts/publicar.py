#!/usr/bin/env python3
"""Publicar la distribución de TabRuta desde una cuenta personal de GitHub CLI."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.request
import zipfile

OWNER = "miguelcoxcaballero"
REPO = f"{OWNER}/TabRuta"
GIT_URL = f"https://github.com/{REPO}.git"
API = f"repos/{REPO}"
TAG = "v1.0.0"
BASE = Path(__file__).resolve().parent
BUNDLE = "TabRuta.bundle"
APK = "TabRuta-1.0.0.apk"
SOURCE = "TabRuta-fuentes-1.0.0.zip"
CHECKSUM = "SHA256SUMS.txt"
ASSETS = [APK, SOURCE, CHECKSUM]
PAGES = {"branch": "main", "path": "/docs"}


def run(*args, cwd=None, data=None, missing_ok=False):
    p = subprocess.run(args, cwd=cwd or BASE, input=data, capture_output=True, text=True, encoding="utf-8")
    if p.returncode:
        if missing_ok and "HTTP 404" in p.stderr:
            return None
        raise RuntimeError(p.stderr.strip() or p.stdout.strip() or f"Error al ejecutar {args[0]}")
    return p.stdout.strip()


def api(path, body=None, missing_ok=False):
    args = ["gh", "api", path]
    if body is not None:
        args += ["--method", "POST", "--input", "-"]
    result = run(*args, missing_ok=missing_ok, data=None if body is None else json.dumps(body))
    return json.loads(result) if result else None


def verify_files(root):
    sums = {}
    for line in (root / CHECKSUM).read_text(encoding="utf-8").splitlines():
        digest, filename = line.split(maxsplit=1)
        if filename not in (APK, SOURCE) or filename in sums:
            raise RuntimeError(f"No se esperaba {filename} en el archivo de huellas.")
        sums[filename] = digest
    for filename in (APK, SOURCE):
        if hashlib.sha256((root / filename).read_bytes()).hexdigest() != sums.get(filename):
            raise RuntimeError(f"No coincide la huella de {filename}. Descarga de nuevo el paquete.")
    with zipfile.ZipFile(root / APK) as package:
        abis = {name.split("/")[1] for name in package.namelist() if name.startswith("lib/") and name.endswith(".so")}
        if abis != {"arm64-v8a"}:
            raise RuntimeError("La APK no es la compilación para ARM64.")
    with zipfile.ZipFile(root / SOURCE) as sources:
        required = {"TabRuta/.engine/open-headunit.zip", "TabRuta/.engine/libusb-1.0.30.tar.bz2",
                    "TabRuta/.engine/ffmpeg-9.0.2.tar.xz", "TabRuta/LICENSE", "TabRuta/gradlew",
                    "TabRuta/app/src/main/AndroidManifest.xml", "TabRuta/docs/index.html"}
        if not required.issubset(sources.namelist()) or sources.testzip() is not None:
            raise RuntimeError("El paquete de código fuente está incompleto.")
    return sums


def ensure_empty_or_matching(existing, commit):
    if existing.get("full_name") != REPO or existing.get("private") is not False:
        raise RuntimeError("El destino no es el repositorio público previsto.")
    if not existing.get("permissions", {}).get("push"):
        raise RuntimeError("La cuenta conectada carece de permisos de escritura.")
    refs = run("git", "-c", "credential.helper=", "-c", "credential.helper=!gh auth git-credential",
               "ls-remote", "--heads", GIT_URL)
    if refs and f"{commit}\trefs/heads/main" not in refs.splitlines():
        raise RuntimeError("El repositorio ya tiene otro historial. Se ha conservado sin cambios.")
    return not refs


def publish(path, commit, sums):
    account = api("user")["login"]
    if account != OWNER:
        raise RuntimeError(f"Cuenta activa {account}. Usa la cuenta {OWNER} en GitHub CLI.")
    repo = api(API, missing_ok=True)
    if repo is None:
        print(f"Creando {REPO} como repositorio público.")
        api("user/repos", {"name": "TabRuta", "private": False,
            "description": "Receptor de Android Auto para la Galaxy Tab S8 por USB y Wi-Fi Direct."})
        repo = api(API)
    if ensure_empty_or_matching(repo, commit):
        run("git", "-c", "credential.helper=", "-c", "credential.helper=!gh auth git-credential",
            "push", GIT_URL, "HEAD:refs/heads/main", cwd=path)
    if api(API + "/commits/main")["sha"] != commit:
        raise RuntimeError("GitHub no ha confirmado el commit previsto.")
    print("https://github.com/" + REPO)
    release = api(f"{API}/releases/tags/{TAG}", missing_ok=True)
    if release is None:
        if api(f"{API}/git/ref/tags/{TAG}", missing_ok=True):
            raise RuntimeError("Existe una etiqueta sin versión publicada. Se ha conservado intacta.")
        run("gh", "release", "create", TAG, *ASSETS, "--repo", REPO, "--target", commit,
            "--title", "TabRuta 1.0.0 · Galaxy Tab S8", "--notes",
            "APK para Android 12+ ARM64. Instálala en la tablet y conecta el móvil por USB-C o Wi-Fi Direct. "
            "Versión experimental. La proyección con una Tab S8 física está pendiente de comprobación. "
            "Se incluyen fuentes y huellas SHA-256.")
        release = api(f"{API}/releases/tags/{TAG}")
    if release.get("draft") or release.get("prerelease") or api(f"{API}/commits/{TAG}")["sha"] != commit:
        raise RuntimeError("Hay otra versión con esta etiqueta. Se conserva sin modificar.")
    assets = {asset["name"]: asset for asset in release["assets"]}
    for filename in ASSETS:
        asset = assets.get(filename)
        expected = sums.get(filename) or hashlib.sha256((BASE / filename).read_bytes()).hexdigest()
        if not asset or asset["size"] != (BASE / filename).stat().st_size:
            raise RuntimeError(f"La versión existente no contiene el archivo esperado {filename}.")
        digest = asset.get("digest")
        if not digest:
            with urllib.request.urlopen(asset["browser_download_url"], timeout=90) as existing:
                digest = "sha256:" + hashlib.sha256(existing.read()).hexdigest()
        if digest != f"sha256:{expected}":
            raise RuntimeError(f"La versión existente contiene otro archivo {filename}.")
    print(assets[APK]["browser_download_url"])
    pages = api(f"{API}/pages", missing_ok=True)
    if not pages:
        pages = api(f"{API}/pages", {"source": PAGES, "build_type": "legacy"})
    if pages.get("build_type") != "legacy" or any((pages.get("source") or {}).get(k) != v for k, v in PAGES.items()):
        raise RuntimeError("Pages ya tiene otro origen. Se conserva esa configuración.")
    url = pages["html_url"]
    print(f"Comprobando {url}")
    for _ in range(40):
        try:
            with urllib.request.urlopen(url, timeout=15) as result:
                if result.status == 200 and sums[APK] in result.read().decode("utf-8"):
                    print(f"Publicación verificada en {url}")
                    return
        except OSError:
            pass
        time.sleep(8)
    raise RuntimeError("GitHub aceptó Pages, pero el sitio aún no devuelve esta versión. " +
                       f"Consulta https://github.com/{REPO}/settings/pages.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--comprobar", action="store_true", help="Verificar el paquete local sin publicar")
    args = parser.parse_args()
    for name in (["git"] if args.comprobar else ["git", "gh"]):
        if not shutil.which(name):
            raise RuntimeError(f"Falta {name}. Consulta LEEME.txt.")
    sums = verify_files(BASE)
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "TabRuta"
        run("git", "clone", "--quiet", "--branch", "main", str(BASE / BUNDLE), str(path))
        run("git", "fsck", "--full", cwd=path)
        commit = run("git", "rev-parse", "HEAD", cwd=path)
        if sums[APK] not in (path / "docs/index.html").read_text(encoding="utf-8"):
            raise RuntimeError("La web y el APK no corresponden a la misma versión.")
        print(f"Paquete local verificado. Commit {commit}.")
        if not args.comprobar:
            publish(path, commit, sums)


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, ValueError, OSError, KeyError, zipfile.BadZipFile) as error:
        sys.exit(f"No se ha completado la publicación. {error}")
