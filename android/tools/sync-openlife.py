"""Refresh packaged OpenLife assets from a trusted local Olympus checkout."""
from pathlib import Path
import sys

source = Path(sys.argv[1]).resolve()
sys.path.insert(0, str(source))
from resources import assets, page_template

out = Path(__file__).resolve().parents[1] / "app/src/main/assets/openlife"
out.mkdir(parents=True, exist_ok=True)
paths, files = assets()
# Reader has its own mobile changes. Do not overwrite it on a writer refresh.
html = page_template(False).decode()
for name in ("browse.js", "home.css", "story.css", "code.css", "code.js", "math.js", "math.css"):
    url = paths[name]
    assert url in html
    html = html.replace(url, "/_reader/" + name)
    if name not in ("browse.js", "home.css"):
        (out / name).write_bytes(files[url][1])
assert "__NONCE__" in html and "/assets/" not in html

licenses = [(source.parent / "sites/Lucide-LICENSE").read_text()]
modules = source / "markdown/node_modules"
for package in ("markdown-it markdown-it-mark markdown-it-footnote markdown-it-task-lists "
                "dompurify @mdit/plugin-katex katex highlight.js lucide linkify-it "
                "entities mdurl punycode.js uc.micro").split():
    license_files = sorted((modules / package).glob("LICENSE*"))
    if not license_files:
        raise ValueError(package)
    licenses.append(package + "\n" + license_files[0].read_text())
(out / "NOTICE.txt").write_text("\n\n".join(licenses))

import subprocess, tempfile, json
writer = page_template(True).decode()
with tempfile.TemporaryDirectory() as tmp:
    deps = Path(tmp) / "dependencies.json"
    compiled = subprocess.check_output(["node", Path(__file__).with_name("package-writer.cjs"), source, deps])
    for name in json.loads(deps.read_text()):
        candidates = sorted((modules / name).glob("LICENSE*"))
        if not candidates:
            raise ValueError(name)
        notice = name + "\n" + candidates[0].read_text()
        if notice not in licenses:
            licenses.append(notice)
(out / "NOTICE.txt").write_text("\n\n".join(licenses))
for name in ("writer.js", "story.css", "code.css", "code.js", "math.js", "math.css"):
    writer = writer.replace(paths[name], "/_reader/" + name)
original = (source / "bundles/writer.js").read_bytes()
bundle = files[paths["writer.js"]][1]
assert bundle.endswith(original) and "/assets/" not in writer
(out / "writer.js").write_bytes(bundle[:-len(original)] + compiled)
(out / "writer.html").write_text(writer)
