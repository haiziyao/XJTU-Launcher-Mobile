"""Adapt only a staged copy of the optional Preview 24 seat viewer."""
from pathlib import Path
import sys

def adapt(folder: Path):
    app = folder / "app24.js"
    if not app.is_file():
        return
    js = app.read_text()
    start = '<form id="settings24"><fieldset>'
    end = '</fieldset><div class="choices24"><label><span><b>预约成功后自动签到'
    if js.count(start) != 1 or js.count(end) != 1:
        return  # Leave unrelated plugin versions intact.
    app.write_text(js.replace(start, '<form id="settings24"><div class="seat-options"><fieldset>')
                   .replace(end, end.replace('</fieldset>', '</fieldset></div>')))
    with (folder / "look.css").open("a") as stylesheet:
        stylesheet.write(Path(__file__).with_suffix(".css").read_text())

if __name__ == "__main__":
    adapt(Path(sys.argv[1]))
