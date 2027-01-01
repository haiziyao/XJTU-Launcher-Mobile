"""Stage a digest-pinned private bundle outside the checkout. Never extract arbitrary paths."""
from pathlib import Path, PurePosixPath
import hashlib
import sys
import zipfile


def stage(bundle, dest):
    digest = Path(__file__).with_suffix('.sha256').read_text().strip()
    if hashlib.sha256(bundle.read_bytes()).hexdigest() != digest:
        raise ValueError('Private resource digest mismatch')
    dest.mkdir(mode=0o700)
    with zipfile.ZipFile(bundle) as archive:
        for item in archive.infolist():
            path = PurePosixPath(item.filename)
            if ('..' in path.parts or path.parts[:2] not in [('assets', 'seat-plugin'), ('assets', 'room-plugin')]
                    or item.is_dir() or item.file_size > 8 * 1024 * 1024):
                raise ValueError('Unexpected resource')
            base = dest / 'seat-assets' if path.parts[1] == 'seat-plugin' else dest
            out = base.joinpath(*path.parts[1:])
            out.parent.mkdir(parents=True, exist_ok=True)
            with out.open('xb') as f:
                f.write(archive.read(item))
    for required in ('room-plugin/index.html', 'seat-assets/seat-plugin/index.html', 'seat-assets/seat-plugin/app24.js',
                     'seat-assets/seat-plugin/vendor/three/LICENSE', 'seat-assets/seat-plugin/vendor/lucide/LICENSE'):
        if not (dest / required).is_file():
            raise ValueError('Incomplete release assets')


if __name__ == '__main__':
    stage(Path(sys.argv[1]), Path(sys.argv[2]))
