#!/usr/bin/env python3
"""Use the canonical Inhouse sync function for TabRuta, without changing its registered consumers."""
from pathlib import Path
import runpy
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = "91e56ec768a5703715c6a2e0960f4abfbc64eb73"


def main():
    if len(sys.argv) != 2:
        raise SystemExit("Indica la ruta local de inhouse-services-updater.")
    checkout = Path(sys.argv[1]).resolve()
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=checkout, text=True).strip()
    if revision != UPSTREAM:
        raise SystemExit(f"Se necesita la revisión {UPSTREAM} del actualizador.")
    subprocess.run(["git", "diff", "--exit-code", "HEAD", "--", "tools/sync.py"], cwd=checkout, check=True)
    library = runpy.run_path(str(checkout / "tools/sync.py"))
    library["APPS"]["tabruta"] = ("TabRuta", "TabRuta")
    library["sync"]("tabruta", ROOT)
    subprocess.run([sys.executable, "vendor/inhouse-services-updater/verify.py"], cwd=ROOT, check=True)


if __name__ == "__main__":
    main()
