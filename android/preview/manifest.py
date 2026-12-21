"""Generate a local update manifest from AGP metadata. Does not upload anything."""
import argparse
import hashlib
import json
from pathlib import Path
from urllib.parse import urlsplit

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("url", help="HTTPS URL of the APK, on the same origin as the manifest")
parser.add_argument("notes", help="Release notes shown before download")
args = parser.parse_args()
url = urlsplit(args.url)
if url.scheme != "https" or not url.hostname or url.username is not None or url.fragment:
    parser.error("An HTTPS URL without credentials or fragment is required")
folder = Path(__file__).resolve().parents[1] / "app/build/outputs/apk/debug"
meta = json.loads((folder / "output-metadata.json").read_text())
artifact, = meta["elements"]
apk = folder / artifact["outputFile"]
digest = hashlib.sha256()
with apk.open("rb") as stream:
    for block in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(block)
print(json.dumps({
    "channel": "preview", "applicationId": meta["applicationId"],
    "versionCode": artifact["versionCode"], "versionName": artifact["versionName"],
    "notes": args.notes, "minSdk": 26, "abi": "arm64-v8a", "url": args.url,
    "bytes": apk.stat().st_size, "sha256": digest.hexdigest()
}, ensure_ascii=False, indent=2))
