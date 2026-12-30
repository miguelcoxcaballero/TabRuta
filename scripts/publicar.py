#!/usr/bin/env python3
"""Publicar la distribución de TabRuta desde una cuenta personal de GitHub CLI."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import runpy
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
TAG = "v1.1.7"
VERSION_CODE = 9
EXPECTED_APK = ""  # Inserted by empaquetar.py after verifying the signed APK.
BASE = Path(__file__).resolve().parent
BUNDLE = "TabRuta.bundle"
APK = "TabRuta-1.1.7.apk"
SOURCE = "TabRuta-fuentes-1.1.7.zip"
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
    if EXPECTED_APK and sums[APK] != EXPECTED_APK:
        raise RuntimeError("La APK no es el archivo firmado para esta versión.")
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


def git_remote(path, *args):
    return run("git", "-c", "credential.helper=", "-c", "credential.helper=!gh auth git-credential",
               *args, cwd=path)


def ensure_empty_or_matching(existing, commit, path):
    if existing.get("full_name") != REPO or existing.get("private") is not False:
        raise RuntimeError("El destino no es el repositorio público previsto.")
    if not existing.get("permissions", {}).get("push"):
        raise RuntimeError("La cuenta conectada carece de permisos de escritura.")
    refs = git_remote(path, "ls-remote", "--heads", GIT_URL)
    if not refs:
        return None
    remote = next((line.split()[0] for line in refs.splitlines() if line.endswith("\trefs/heads/main")), None)
    if remote == commit:
        return remote
    # A new distribution can extend a public main already present in this bundle.
    # Only fast-forward its exact parent. A concurrent change will fail a normal push.
    if remote and run("git", "rev-parse", "HEAD", cwd=path) == commit and (
            run("git", "show", "-s", "--format=%P", commit, cwd=path) == remote):
        return None
    # A previous run can stop after publishing the catalog and before enabling Pages.
    # Accept only its one-file, single-parent commit. Never replace another history.
    if remote:
        git_remote(path, "fetch", "--quiet", GIT_URL, "refs/heads/main")
        base = run("git", "show", "-s", "--format=%P", "FETCH_HEAD", cwd=path)
        if base == commit and run("git", "rev-parse", "FETCH_HEAD", cwd=path) == remote and (
                run("git", "diff", "--name-only", commit, remote, cwd=path) == "updates/A.json"):
            return remote
    raise RuntimeError("El repositorio ya tiene otro historial. Se ha conservado sin cambios.")


def verify_public_apk(url, expected, size):
    if url != f"https://github.com/{REPO}/releases/download/{TAG}/{APK}":
        raise RuntimeError("La dirección del APK apunta a otra versión.")
    # GitHub's release API can report a digest before anonymous downloads work.
    # Compare against the exact APK already verified with apksigner and aapt at packaging.
    with urllib.request.urlopen(url, timeout=120) as result:
        if result.status != 200:
            raise RuntimeError("La descarga pública de la APK aún no está disponible.")
        data = result.read(size + 1)
    if len(data) != size or hashlib.sha256(data).hexdigest() != expected:
        raise RuntimeError("La descarga pública no corresponde a la APK firmada. El catálogo no se publicará.")


def publish_catalog(path, commit, remote, apk_url, digest, size):
    tool = "vendor/inhouse-services-updater/catalog.py"
    lock = json.loads((path / "inhouse-updater.lock.json").read_text(encoding="utf-8"))
    if hashlib.sha256((path / tool).read_bytes()).hexdigest() != lock["files"][tool]["sha256"]:
        raise RuntimeError("El publicador Inhouse no coincide con la revisión de TabRuta.")
    manifest = dict(version=TAG[1:], versionCode=VERSION_CODE, apkUrl=apk_url,
                    apkSha256=digest, apkSizeBytes=size)
    name = "updates/A.json"
    # Isolate the canonical publisher from the checkout. Compare any existing catalog
    # before staging. Channel B remains unchanged without an explicit user request.
    with tempfile.TemporaryDirectory() as tmp:
        stage = Path(tmp)
        updates = stage / "updates"
        updates.mkdir()
        for channel in ("A", "B"):
            relative = f"updates/{channel}.json"
            (stage / relative).write_text(run("git", "show", f"{commit}:{relative}", cwd=path) + "\n", encoding="utf-8")
        before_b = (updates / "B.json").read_bytes()
        publisher = runpy.run_path(str(path / tool))
        publisher["write_release"](stage, manifest, "Zoom suave y diagnóstico de proyección local", "A")
        if (updates / "B.json").read_bytes() != before_b:
            raise RuntimeError("El canal B debe conservarse intacto.")
        catalog = json.loads((stage / name).read_text(encoding="utf-8"))
        if remote and remote != commit:
            existing = json.loads(run("git", "show", f"{remote}:{name}", cwd=path))
            # The first publication fixes the timestamp. Compare all other metadata exactly.
            if isinstance(existing.get("latest"), dict) and existing["latest"].get("releasedAt"):
                for entry in [catalog["latest"], *catalog["releases"]]:
                    if entry["versionCode"] == VERSION_CODE:
                        entry["releasedAt"] = existing["latest"]["releasedAt"]
            if existing != catalog:
                raise RuntimeError("El catálogo publicado ya contiene otra versión. Se ha conservado.")
            return remote
        if run("git", "rev-parse", "HEAD", cwd=path) != commit:
            raise RuntimeError("Cambió la rama local durante la publicación.")
        shutil.copyfile(stage / name, path / name)
    run("git", "add", "--", name, cwd=path)
    run("git", "-c", f"user.name={OWNER}", "-c", f"user.email={OWNER}@users.noreply.github.com",
        "commit", "--only", "--quiet", "-m", f"Publicar TabRuta {TAG} en el canal A", "--", name, cwd=path)
    git_remote(path, "push", GIT_URL, "HEAD:refs/heads/main")
    return run("git", "rev-parse", "HEAD", cwd=path)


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
    remote = ensure_empty_or_matching(repo, commit, path)
    if remote is None:
        git_remote(path, "push", GIT_URL, "HEAD:refs/heads/main")
    if api(API + "/commits/main")["sha"] != (remote or commit):
        raise RuntimeError("GitHub no ha confirmado el commit previsto.")
    print("https://github.com/" + REPO)
    release = api(f"{API}/releases/tags/{TAG}", missing_ok=True)
    if release is None:
        if api(f"{API}/git/ref/tags/{TAG}", missing_ok=True):
            raise RuntimeError("Existe una etiqueta sin versión publicada. Se ha conservado intacta.")
        run("gh", "release", "create", TAG, *ASSETS, "--repo", REPO, "--target", commit,
            "--title", "TabRuta 1.1.7 · Zoom suave y proyección local", "--notes",
            "APK para Android 10+ ARM64. El ajuste de bordes busca el marco hasta 30 segundos. Si aparece tarde, se aplica un único zoom suave que se pausa al tocar la pantalla. "
            "Proyección local distingue el servidor inactivo de una sesión fallida y permite recuperar el móvil vinculado. La aplicación de Google y su servidor activo siguen siendo necesarios en este modo. "
            "Versión experimental. La proyección con una S5e o S8 física está pendiente de comprobación. "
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
    url = assets[APK]["browser_download_url"]
    print(f"https://github.com/{REPO}/releases/tag/{TAG}")
    verify_public_apk(url, sums[APK], assets[APK]["size"])
    head = publish_catalog(path, commit, remote, url, sums[APK], assets[APK]["size"])
    if api(API + "/commits/main")["sha"] != head:
        raise RuntimeError("GitHub aún no confirma el catálogo de actualizaciones.")
    print("Inhouse Services Updater · canal A confirmado. Se ha conservado el canal B.")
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
