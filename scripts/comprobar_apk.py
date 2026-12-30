#!/usr/bin/env python3
"""Comprueba la firma y los requisitos de instalación de la APK para tablets ARM64."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import sys
import zipfile


def require(condition, message):
    if not condition:
        raise ValueError(message)


def tool(*args):
    return subprocess.check_output(args, encoding="utf-8", stderr=subprocess.STDOUT)


def check_charge(apk, components):
    monitor = [c for c in components if '"com.andrerinas.openheadunit.tabruta.ChargeService"' in c]
    require(len(monitor) == 1 and re.search(r"android:exported[^\n]*\)0x0\s", monitor[0]) and
            re.search(r"android:foregroundServiceType[^\n]*\)0x10\s", monitor[0]),
            "El receptor de corriente debe ser privado y usar solo connectedDevice")
    admin = [c for c in components if '"com.andrerinas.openheadunit.app.ScreenOffAdminReceiver"' in c]
    require(len(admin) == 1 and '"android.permission.BIND_DEVICE_ADMIN"' in admin[0] and
            '"android.app.device_admin"' in admin[0], "Falta la protección del receptor de bloqueo")
    # The release optimizer shortens file paths. Follow the actual resource
    # referenced by the receiver instead of assuming a debug APK layout.
    ref = re.search(r'android:resource[^\n]*=@(0x[0-9a-fA-F]+)', admin[0])
    require(ref, "El receptor de bloqueo no declara una política")
    entry = re.search(r"resource " + ref.group(1) + r" xml/screen_off_admin\s+\(\) \(file\) (\S+)",
                      tool("aapt2", "dump", "resources", str(apk)))
    require(entry, "La política de bloqueo no está en el paquete")
    policy = tool("aapt", "dump", "xmltree", str(apk), entry.group(1))
    require(re.findall(r"^\s*E: ([\w-]+)", policy, re.MULTILINE) == ["device-admin", "uses-policies", "force-lock"],
            "El administrador de TabRuta solo puede bloquear la pantalla")


def check_server(apk, components):
    services = [c for c in components if '"android.permission.BIND_ACCESSIBILITY_SERVICE"' in c]
    require(len(services) == 1 and '"com.andrerinas.openheadunit.tabruta.ServerAccessService"' in services[0]
            and '"android.accessibilityservice.AccessibilityService"' in services[0],
            "El control del servidor debe estar protegido por el permiso del sistema")
    ref = re.search(r'android:resource[^\n]*=@(0x[0-9a-fA-F]+)', services[0])
    require(ref, "Falta la configuración de accesibilidad")
    entry = re.search(r"resource " + ref.group(1) + r" xml/ruta_server_access\s+\(\) \(file\) (\S+)",
                      tool("aapt2", "dump", "resources", str(apk)))
    require(entry, "Falta el recurso de accesibilidad")
    config = tool("aapt", "dump", "xmltree", str(apk), entry.group(1))
    require(re.search(r'android:packageNames[^\n]*="com.google.android.projection.gearhead"', config)
            and re.search(r'android:accessibilityEventTypes[^\n]*\)0x820\s', config),
            "El servidor solo debe recibir eventos de ventana y contenido de Android Auto")
    require(not any(key in config for key in ("canPerformGestures", "canRequestFilterKeyEvents",
                                             "canTakeScreenshot", "accessibilityFlags", "isAccessibilityTool")),
            "El control del servidor no necesita gestos, capturas ni teclas")


def check_so(name, data):
    # ELF64 little-endian for AArch64. Inspect each segment mapped by the loader.
    require(data[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<H", data, 18)[0] == 183,
            f"Biblioteca de otra arquitectura en {name}")
    table = struct.unpack_from("<Q", data, 32)[0]
    size, count = struct.unpack_from("<HH", data, 54)
    loads = 0
    for i in range(count):
        kind, _, offset, address, _, _, _, alignment = struct.unpack_from("<IIQQQQQQ", data, table + i * size)
        if kind == 1:
            loads += 1
            require(alignment >= 16384 and (address - offset) % 16384 == 0,
                    f"Segmento incompatible con páginas de 16 KB en {name}")
    require(loads, f"No hay segmentos de carga en {name}")


def check(apk):
    cert = tool("apksigner", "verify", "--verbose", "--print-certs", str(apk))
    signing = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})$", cert, re.M)
    require(signing == ["19aac51b3b992573761fdc23425c42b1f02cd47834535aaeebee6686ddbf7de2"],
            "La firma no permite actualizar TabRuta 1.0.0")
    # Check the Android 10 verifier independently of later APK signature schemes.
    tool("apksigner", "verify", "--min-sdk-version", "29", "--max-sdk-version", "29", str(apk))
    tool("zipalign", "-c", "-P", "16", "4", str(apk))
    info = tool("aapt", "dump", "badging", str(apk))
    for label in ["package: name='io.github.miguelcoxcaballero.tabruta' versionCode='11' versionName='1.1.9'",
                  "sdkVersion:'29'", "targetSdkVersion:'36'", "application-label:'TabRuta'",
                  "launchable-activity: name='com.andrerinas.openheadunit.main.MainActivity'",
                  "native-code: 'arm64-v8a'"]:
        require(label in info, f"Falta {label} en la APK")
    require("application-debuggable" not in info, "La compilación es de depuración")
    permissions = set(re.findall(r"uses-permission(?:-sdk-\d+)?: name='android.permission.([^']+)'", info))
    needed = {"RECORD_AUDIO", "FOREGROUND_SERVICE_CONNECTED_DEVICE", "FOREGROUND_SERVICE_MEDIA_PLAYBACK",
              "FOREGROUND_SERVICE_MICROPHONE", "INTERNET", "BLUETOOTH_CONNECT", "NEARBY_WIFI_DEVICES",
              "BLUETOOTH", "BLUETOOTH_ADMIN", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION",
              "CHANGE_WIFI_STATE", "ACCESS_WIFI_STATE", "REQUEST_INSTALL_PACKAGES", "WAKE_LOCK", "TURN_SCREEN_ON"}
    require(needed <= permissions, f"Faltan permisos para la proyección {needed - permissions}")
    forbidden = {"SYSTEM_ALERT_WINDOW", "READ_CONTACTS", "RECEIVE_BOOT_COMPLETED", "ACCESS_BACKGROUND_LOCATION",
                 "INSTALL_PACKAGES", "MANAGE_EXTERNAL_STORAGE", "QUERY_ALL_PACKAGES", "CAMERA"}
    require(not permissions & forbidden, f"Revisa permisos ajenos a la proyección {permissions & forbidden}")
    manifest = tool("aapt", "dump", "xmltree", str(apk), "AndroidManifest.xml")
    components = re.split(r"^      E: ", manifest, flags=re.MULTILINE)
    check_charge(apk, components)
    check_server(apk, components)
    importer = [item for item in components if '"com.andrerinas.openheadunit.tabruta.AndroidAutoInstallActivity"' in item]
    require(len(importer) == 1 and re.search(r"android:exported[^\n]*\)0x0\s", importer[0]) and
            "intent-filter" not in importer[0], "La importación de Android Auto debe ser privada")
    require('"com.google.android.projection.gearhead"' in manifest, "Falta la consulta de Android Auto")
    for name in ("UpdateActivity", "InstallActivity", "InstallReceiver", "UpdateFileProvider"):
        matches = [c for c in components if f'"com.inhouse.services.updater.{name}"' in c]
        require(len(matches) == 1 and re.search(r"android:exported[^\n]*\)0x0\s", matches[0]),
                f"Falta el componente privado {name}")
        if name == "UpdateFileProvider":
            require('"io.github.miguelcoxcaballero.tabruta.update-provider"' in matches[0] and
                    "android:grantUriPermissions" in matches[0], "Falta el proveedor del instalador Inhouse")
    with zipfile.ZipFile(apk) as archive:
        require(not any(n.lower().endswith((".apk", ".apkm")) for n in archive.namelist()),
                "No se deben distribuir paquetes Android dentro de TabRuta")
        config = json.loads(archive.read("assets/updates/config.json"))
        require(config == {"appName": "TabRuta", "appId": "tabruta",
                           "repository": "miguelcoxcaballero/TabRuta"}, "Destino de actualizaciones inesperado")
        lock = json.loads((Path(__file__).resolve().parents[1] / "inhouse-updater.lock.json").read_text())
        for path, entry in lock["files"].items():
            if path.startswith("vendor/inhouse-services-updater/web/"):
                data = archive.read("assets/updates/" + Path(path).name)
                require(hashlib.sha256(data).hexdigest() == entry["sha256"], f"Se ha alterado {path}")
        require(archive.testzip() is None, "Archivo ZIP dañado")
        for doc in ["LICENSE", "NOTICE.md", "COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt", "licenses/ffmpeg/COPYING.LGPLv2.1",
                    "licenses/libusb-LGPL.txt", "licenses/google-sans-OFL.txt", "licenses/material-symbols-APACHE.txt"]:
            require("assets/" + doc in archive.namelist(), f"Falta el aviso de licencia {doc}")
        native = [n for n in archive.namelist() if n.startswith("lib/") and n.endswith(".so")]
        require({"libusb1.0.so", "libusbhelper.so", "libavcodec.so", "libhur_soft_video.so",
                 "libhur_aaudio.so"} <= {Path(n).name for n in native}, "Faltan bibliotecas de audio, USB o vídeo")
        for entry in native:
            require(entry.startswith("lib/arm64-v8a/"), f"ABI inesperada en {entry}")
            check_so(entry, archive.read(entry))
    print("TabRuta 1.1.9 · Android 10+ · ARM64 · distribución firmada")
    print(f"{len(native)} bibliotecas nativas. Segmentos y archivo alineados para 16 KB.")
    print(next(line for line in cert.splitlines() if "certificate SHA-256 digest" in line))
    print(hashlib.sha256(apk.read_bytes()).hexdigest(), apk.name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    try:
        check(parser.parse_args().apk.resolve())
    except subprocess.CalledProcessError as error:
        sys.exit(error.output or str(error))
    except (ValueError, OSError, KeyError, zipfile.BadZipFile, struct.error) as error:
        sys.exit(str(error))
