"""Refresh only the public reading frontend from a trusted local Olympus checkout."""
from pathlib import Path
import sys

source = Path(sys.argv[1]).resolve()
sys.path.insert(0, str(source))
from resources import assets, page_template

out = Path(__file__).resolve().parents[1] / "app/src/main/assets/openlife"
out.mkdir(parents=True, exist_ok=True)
paths, files = assets()
html = page_template(False).decode()
for name in ("browse.js", "home.css", "story.css", "code.css", "code.js", "math.js", "math.css"):
    url = paths[name]
    assert url in html
    html = html.replace(url, "/_reader/" + name)
    (out / name).write_bytes(files[url][1])
assert "__NONCE__" in html and "/assets/" not in html
(out / "index.html").write_text(html.replace("</head>", '<style>__SEASON__</style></head>'))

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
