"""Comprobaciones sin red de la publicación y el vínculo entre la APK y la web."""
import hashlib
from pathlib import Path
import tempfile
import unittest
import zipfile

from actualizar_web import details
from publicar import APK, CHECKSUM, SOURCE, verify_files


class PaqueteTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.apk = self.root / APK
        with zipfile.ZipFile(self.apk, "w") as android:
            android.writestr("lib/arm64-v8a/libusb1.0.so", b"fixture")
        self.sources()

    def sources(self, include_usb=True):
        with zipfile.ZipFile(self.root / SOURCE, "w") as source:
            for name in [".engine/open-headunit.zip", ".engine/ffmpeg-9.0.2.tar.xz", "LICENSE",
                         "gradlew", "app/src/main/AndroidManifest.xml", "docs/index.html"]:
                source.writestr("TabRuta/" + name, b"fixture")
            if include_usb:
                source.writestr("TabRuta/.engine/libusb-1.0.30.tar.bz2", b"fixture")
        self.checksum()

    def checksum(self):
        self.hashes = {name: hashlib.sha256((self.root / name).read_bytes()).hexdigest() for name in [APK, SOURCE]}
        (self.root / CHECKSUM).write_text("".join(f"{h}  {n}\n" for n, h in self.hashes.items()), encoding="utf-8")

    def test_digest_and_size_are_idempotent(self):
        self.apk.write_bytes(b"0" * 1630000)
        page = '<code id="digest"></code><dd id="size">sin determinar</dd>'
        html = details(page, self.apk)
        self.assertIn(hashlib.sha256(self.apk.read_bytes()).hexdigest(), html)
        self.assertIn(">1,6 MB<", html)
        self.assertEqual(html, details(html, self.apk))
        with self.assertRaises(ValueError):
            details(html + html, self.apk)

    def test_full_package(self):
        self.assertEqual(verify_files(self.root), self.hashes)

    def test_packaging_requires_the_usb_source(self):
        self.sources(include_usb=False)
        with self.assertRaisesRegex(RuntimeError, "incompleto"):
            verify_files(self.root)

    def test_wrong_abi_is_rejected(self):
        with zipfile.ZipFile(self.apk, "w") as android:
            android.writestr("lib/x86_64/libusb1.0.so", b"fixture")
        self.checksum()
        with self.assertRaisesRegex(RuntimeError, "ARM64"):
            verify_files(self.root)

    def test_mismatched_download_is_rejected(self):
        self.apk.write_bytes(b"changed")
        with self.assertRaisesRegex(RuntimeError, "huella"):
            verify_files(self.root)


if __name__ == "__main__":
    unittest.main()
