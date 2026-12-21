"""Check a candidate preview manifest against OSS before publishing latest.json."""
import hashlib
import http.client
import json
import re
import sys
from pathlib import Path
from urllib.parse import urlsplit


def check(manifest):
    name = manifest["url"].rsplit("/", 1)[-1]
    if not re.fullmatch(r"Launcher-[\w.-]+\.apk", name):
        raise ValueError("Invalid APK name")
    path = "/android-preview/" + name
    gateway = http.client.HTTPSConnection("xjtu-launcher.cn", timeout=15)
    try:
        gateway.request("HEAD", "/download" + path)
        response = gateway.getresponse()
        target = urlsplit(response.getheader("Location", ""))
        if (response.status != 302 or target.scheme != "https"
                or target.netloc != "dl.xjtu-launcher.cn" or target.path != path):
            raise ValueError("Unexpected preview redirect")
    finally:
        gateway.close()

    mirror = http.client.HTTPSConnection(target.netloc, timeout=20)
    try:
        mirror.request("GET", path + "?" + target.query)
        response = mirror.getresponse()
        if response.status != 200:
            raise ValueError(f"OSS HTTP {response.status}")
        digest = hashlib.sha256()
        size = 0
        while chunk := response.read(65536):
            size += len(chunk)
            if size > manifest["bytes"]:
                raise ValueError("Oversized APK")
            digest.update(chunk)
        if size != manifest["bytes"] or digest.hexdigest() != manifest["sha256"]:
            raise ValueError("APK size or SHA-256 mismatch")
        print(f"OSS verified: {name}, {size} bytes")
    finally:
        mirror.close()


if __name__ == "__main__":
    check(json.loads(Path(sys.argv[1]).read_text(encoding="utf-8")))
