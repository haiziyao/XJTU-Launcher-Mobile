"""Stage the same licensed map and notices as the verified Android preview."""
from pathlib import Path
import hashlib, os, tempfile, zipfile

name = "Launcher-0.1.0-preview.16-arm64.apk"
digest = "e47415eb24a7d23653ad85e1248b7066dee8995d5b571622677ecf9be821fb0a"
build = Path(__file__).resolve().parent / "build"
build.mkdir(exist_ok=True)
apk = Path(os.environ.get("LAUNCHER_MAP_APK", Path.home() / "Developer/Task_List/XJTU-Launcher-Mobile/review-30-android" / name))
if not apk.exists() and "LAUNCHER_MAP_APK" not in os.environ:
    apk = build / name
    if not apk.exists():
        out = build / "seat-plugin"
        out.mkdir(exist_ok=True)
        if any(out.iterdir()):
            raise SystemExit("Existing map assets found. Set LAUNCHER_MAP_APK to verify their source or move them out of build/seat-plugin.")
        print("No local map package. Building without a seat map.")
        raise SystemExit(0)
if hashlib.sha256(apk.read_bytes()).hexdigest() != digest:
    raise SystemExit("Unexpected Android map source. Set LAUNCHER_MAP_APK to the verified preview.16 APK.")
with tempfile.TemporaryDirectory(dir=build) as stage, zipfile.ZipFile(apk) as z:
    prefix = "assets/seat-plugin/"
    root = Path(stage) / "plugin"
    for key in z.namelist():
        if key.startswith(prefix) and not key.endswith("/"):
            dest = root / key[len(prefix):]
            if root not in dest.resolve().parents:
                raise ValueError(key)
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(z.read(key))
    for item in ("index.html", "app24.js", "vendor/three/LICENSE", "vendor/lucide/LICENSE"):
        if not (root / item).is_file():
            raise ValueError(item)
    out = build / "seat-plugin"
    previous = Path(stage) / "previous"
    if out.exists():
        out.rename(previous)
    try:
        root.rename(out)
    except OSError:
        if previous.exists():
            previous.rename(out)
        raise
    print("Verified seat map assets:", len(list(out.rglob("*"))))
