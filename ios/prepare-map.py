"""Stage the same licensed map and notices as the verified Android preview."""
from pathlib import Path
import hashlib, os, tempfile, zipfile

name = "Launcher-0.1.0-preview.24-arm64.apk"
digest = "bd195e3f16ab76aaff4cd03b6de363c474eaaad4f56910575953a90117cd016b"
build = Path(__file__).resolve().parent / "build"
build.mkdir(exist_ok=True)
# The optional classroom viewer is one self-contained local document. Always
# restage it, including when the library map is absent or the viewer is disabled.
import shutil
source = Path(os.environ.get("LAUNCHER_ROOM_PLUGIN",
    build.parents[2] / "XJTU-Launcher-Private/target/room-assets/room-plugin"))
rooms = build / "room-plugin"
rooms.mkdir(exist_ok=True)
if (source / "index.html").is_file():
    shutil.copyfile(source / "index.html", rooms / "index.html")
else:
    (rooms / "index.html").unlink(missing_ok=True)

apk = Path(os.environ.get("LAUNCHER_MAP_APK", Path.home() / "Developer/Task_List/XJTU-Launcher-Mobile/preview-24" / name))
if not apk.exists() and "LAUNCHER_MAP_APK" not in os.environ:
    apk = build / name
    if not apk.exists():
        out = build / "seat-plugin"
        out.mkdir(exist_ok=True)
        if any(out.iterdir()):
            raise SystemExit("Existing map assets found. Set LAUNCHER_MAP_APK to verify their source or move them out of build/seat-plugin.")
        print("No local map package. Building without a seat map.")
        raise SystemExit(0)
# Release jobs use the same seat files in a digest-pinned, resources-only ZIP.
bundle_digest = (Path(__file__).resolve().parents[1] / 'dev-tools/maps.sha256').read_text().strip()
if hashlib.sha256(apk.read_bytes()).hexdigest() not in (digest, bundle_digest):
    raise SystemExit("Unexpected Android map source. Set LAUNCHER_MAP_APK to the pinned ZIP or verified preview.24 APK.")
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
    import runpy
    script = Path(__file__).resolve().parents[1] / "android/preview/seat_layout.py"
    runpy.run_path(str(script))["adapt"](root)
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
