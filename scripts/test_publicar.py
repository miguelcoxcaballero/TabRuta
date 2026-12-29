"""Prueba aislada con Git real, un repositorio local y respuestas simuladas de GitHub."""
import hashlib
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import publicar as pub


class PublicarTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.remote = self.root / "host.git"
        self.src = self.root / "src"
        self.src.mkdir()
        self.git = pub.run
        self.git("git", "init", "--quiet", "--initial-branch=main", "--bare", str(self.remote))
        self.git("git", "init", "--quiet", "--initial-branch=main", cwd=self.src)
        (self.src / "example").write_text("TabRuta", encoding="utf-8")
        self.git("git", "add", "--", "example", cwd=self.src)
        self.git("git", "-c", "user.name=Pruebas", "-c", "user.email=pruebas@example.invalid",
                 "commit", "--only", "--quiet", "-m", "Inicio de la prueba", "--", "example", cwd=self.src)
        self.commit = self.git("git", "rev-parse", "HEAD", cwd=self.src)
        self.sums = {}
        for file in pub.ASSETS:
            data = file.encode()
            (self.root / file).write_bytes(data)
            self.sums[file] = hashlib.sha256(data).hexdigest()
        self.login = pub.OWNER
        self.repo = None
        self.release = None
        self.pages = None
        self.writes = []
        self.website = "https://example.invalid/TabRuta/"
        for target, name, value in [(pub, "GIT_URL", self.remote.as_uri()), (pub, "BASE", self.root),
                                    (pub, "api", self.api), (pub, "run", self.run_command),
                                    (pub.urllib.request, "urlopen", self.web)]:
            p = patch.object(target, name, value)
            p.start()
            self.addCleanup(p.stop)

    def publish(self):
        pub.publish(self.src, self.commit, self.sums)

    def web(self, url, timeout):
        self.assertEqual(self.website, url)
        response = io.BytesIO(self.sums[pub.APK].encode())
        response.status = 200
        return response

    def run_command(self, *args, **kwargs):
        if args[0] == "git":
            self.assertNotIn("https://", " ".join(args))
            if "push" in args:
                self.writes.append("push")
                self.assertNotIn("--force", args)
            return self.git(*args, **kwargs)
        self.assertEqual(("gh", "release", "create", pub.TAG, *pub.ASSETS), args[:7])
        self.assertEqual(self.commit, args[args.index("--target") + 1])
        self.writes.append("release")
        self.release = {"assets": [
            {"name": file, "size": (self.root / file).stat().st_size,
             "digest": "sha256:" + self.sums[file], "browser_download_url": self.website + file}
            for file in pub.ASSETS
        ]}

    def api(self, path, body=None, missing_ok=False):
        if path == "user":
            return {"login": self.login}
        if path == pub.API:
            return self.repo
        if path == "user/repos":
            self.assertEqual("TabRuta", body["name"])
            self.assertFalse(body["private"])
            self.writes.append("create")
            self.repo = {"full_name": pub.REPO, "private": False, "permissions": {"push": True}}
            return {}
        if path in [pub.API + "/commits/main", pub.API + "/commits/" + pub.TAG]:
            return {"sha": self.git("git", "rev-parse", "main", cwd=self.remote)}
        if path == pub.API + "/releases/tags/" + pub.TAG:
            return self.release
        if path == pub.API + "/git/ref/tags/" + pub.TAG:
            return None
        if path == pub.API + "/pages":
            if body is not None:
                self.writes.append("pages")
                self.assertEqual({"branch": "main", "path": "/docs"}, body["source"])
                self.pages = dict(body, html_url=self.website)
            return self.pages
        self.fail(f"Llamada imprevista a {path}")

    def test_publishes_all_three_assets_and_second_run_is_read_only(self):
        self.publish()
        self.assertEqual(["create", "push", "release", "pages"], self.writes)
        self.writes.clear()
        self.publish()
        self.assertEqual([], self.writes)

    def test_stops_on_other_owner_or_private_repository(self):
        self.login = "otra-persona"
        with self.assertRaisesRegex(RuntimeError, "Cuenta activa"):
            self.publish()
        self.login = pub.OWNER
        self.repo = {"full_name": pub.REPO, "private": True}
        with self.assertRaisesRegex(RuntimeError, "destino"):
            self.publish()
        self.assertEqual([], self.writes)

    def test_preserves_unrelated_history(self):
        self.publish()
        self.writes.clear()
        self.commit = "f" * 40
        with self.assertRaisesRegex(RuntimeError, "otro historial"):
            self.publish()
        self.assertEqual([], self.writes)

    def test_preserves_existing_release_and_other_pages_configuration(self):
        self.publish()
        self.writes.clear()
        assets = self.release["assets"]
        original = assets[0]["digest"]
        assets[0]["digest"] = "sha256:" + "0" * 64
        with self.assertRaisesRegex(RuntimeError, "otro archivo"):
            self.publish()
        assets[0]["digest"] = original
        self.pages["source"] = {"branch": "gh-pages", "path": "/"}
        with self.assertRaisesRegex(RuntimeError, "otro origen"):
            self.publish()
        self.assertEqual([], self.writes)

    def test_rejects_modified_downloads(self):
        (self.root / pub.CHECKSUM).write_text(
            "".join(f"{self.sums[x]}  {x}\n" for x in [pub.APK, pub.SOURCE]), encoding="utf-8")
        (self.root / pub.APK).write_bytes(b"modificada")
        with self.assertRaisesRegex(RuntimeError, "huella"):
            pub.verify_files(self.root)
        self.assertEqual([], self.writes)


if __name__ == "__main__":
    unittest.main()
