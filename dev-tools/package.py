"""Assemble the only files the site receiver accepts. Uses the final signed APK."""
import json
import os
from pathlib import Path
import plistlib
import re
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile

import delivery as d
from release import ROOT, current, check_project

CERT = 'e313e8a7075833557c218d4303039230bfcc8da052c162f8e8d4ff3724a78555'


def android(apk, plan, tools):
    code = plan['android']
    name = d.filename('android', code)
    certs = subprocess.check_output([tools / 'apksigner', 'verify', '--print-certs', apk], text=True)
    d.verify(re.findall(r'^Signer #\d+ certificate SHA-256 digest: (\w+)$', certs, re.M) == [CERT],
             'Preview signing certificate changed')
    info = subprocess.check_output([tools / 'aapt', 'dump', 'badging', apk], text=True)
    d.verify(info.startswith(f"package: name='{d.APPS['android']}' versionCode='{code}' versionName='0.1.0-preview.{code}'")
             and "sdkVersion:'26'" in info and "native-code: 'arm64-v8a'" in info
             and 'application-debuggable' not in info, 'Invalid APK configuration')
    data = apk.read_bytes()
    return dict(channel='preview', applicationId=d.APPS['android'], versionCode=code,
                versionName=f'0.1.0-preview.{code}', notes=plan['notes'], minSdk=26, abi='arm64-v8a',
                url=f'https://{d.SITE}/mobile/preview/{name}', bytes=len(data), sha256=d.sha(data))


def resources(package, prefix, maps):
    with ZipFile(package) as archive:
        actual = {p[len(prefix):]: d.sha(archive.read(p)) for p in archive.namelist()
                  if p.startswith((prefix + 'seat-plugin/', prefix + 'room-plugin/')) and not p.endswith('/')}
    with tempfile.TemporaryDirectory() as work:
        base = Path(work)
        shutil.copytree(maps / 'seat-assets/seat-plugin', base / 'seat-plugin')
        shutil.copytree(maps / 'room-plugin', base / 'room-plugin')
        subprocess.run([sys.executable, ROOT / 'android/preview/seat_layout.py', base / 'seat-plugin'], check=True)
        expected = {p.relative_to(base).as_posix(): d.sha(p.read_bytes()) for p in base.rglob('*') if p.is_file()}
        d.verify(expected and actual == expected, 'Packaged maps differ from pinned resources')


def assemble(out, maps, previous, tools):
    p = current()
    check_project(p)
    kinds = [k for k in d.PATHS if p[k] > previous[k]]
    d.verify(kinds and all(p[k] >= previous[k] for k in d.PATHS), 'Unexpected release plan')
    with ZipFile(out / 'release.zip', 'x') as bundle:
        bundle.writestr('previous.json', json.dumps(previous))
        for kind in kinds:
            name = d.filename(kind, p[kind])
            package = out / name
            if kind == 'android':
                m = android(package, p, tools)
                resources(package, 'assets/', maps)
            else:
                subprocess.run([sys.executable, '-I', ROOT / 'ios/preview-manifests.py', package], check=True)
                m = json.loads((out / 'latest.json').read_bytes())
                d.check_source(json.loads((out / 'source.json').read_bytes()), m)
                resources(package, 'Payload/Launcher.app/', maps)
                bundle.write(out / 'source.json', 'source.json')
                bundle.write(out / 'icon.png', 'icon.png')
            d.check(kind, m, package.read_bytes(), previous[kind])
            d.verify(m['versionCode'] == p[kind], 'Wrong build number')
            bundle.writestr(kind + '.json', json.dumps(m, ensure_ascii=False, indent=2) + '\n')
            bundle.write(package, name)


def validate(out, maps, previous, tools):
    """Validate a fresh or resumed delivery without trusting names from the receiver."""
    p = current()
    expected = {'previous.json'}
    with ZipFile(out / 'release.zip') as z, tempfile.TemporaryDirectory() as work:
        d.verify(json.loads(z.read('previous.json')) == previous, 'Unexpected previous release')
        for kind in d.PATHS:
            if previous[kind] == p[kind]:
                continue
            name = d.filename(kind, p[kind])
            key = kind + '.json'
            expected.update([name, key])
            data = z.read(name)
            path = Path(work) / name
            path.write_bytes(data)
            m = json.loads(z.read(key))
            d.check(kind, m, data, previous[kind])
            d.verify(m['versionCode'] == p[kind], 'Wrong version')
            if kind == 'android':
                d.verify(m == android(path, p, tools), 'Unexpected signed APK manifest')
                resources(path, 'assets/', maps)
            else:
                expected.update(['source.json', 'icon.png'])
                d.check_source(json.loads(z.read('source.json')), m)
                d.verify(m['notes'] == p['notes'] + '未签名 IPA，需自行签名后安装。', 'Unexpected iOS notes')
                with ZipFile(path) as ipa:
                    app = plistlib.loads(ipa.read('Payload/Launcher.app/Info.plist'))
                    d.verify(app['CFBundleSupportedPlatforms'] == ['iPhoneOS']
                             and app['CFBundleIdentifier'] == d.APPS[kind]
                             and app['CFBundleVersion'] == str(p[kind])
                             and app['CFBundleShortVersionString'] == p['version']
                             and not any('/_CodeSignature/' in n or n.endswith('embedded.mobileprovision')
                                         or '.appex/' in n for n in ipa.namelist()), 'Unexpected device IPA')
                resources(path, 'Payload/Launcher.app/', maps)
        d.verify(len(expected) > 1 and sorted(expected) == sorted(z.namelist()), 'Unexpected delivery files')


if __name__ == '__main__':
    folder = Path(os.environ['OUT'])
    if sys.argv[1] in ('assemble', 'validate'):
        command = assemble if sys.argv[1] == 'assemble' else validate
        command(folder, Path(os.environ['MAPS']),
                {k: int(os.environ['PREVIOUS_' + k.upper()]) for k in d.PATHS},
                Path(os.environ['ANDROID_HOME']) / 'build-tools/35.0.0')
    elif sys.argv[1] == 'verify':
        notes = [current()['notes'], '']
        with ZipFile(folder / 'release.zip') as bundle:
            for kind in d.PATHS:
                if kind + '.json' in bundle.namelist():
                    m = json.loads(bundle.read(kind + '.json'))
                    d.live(kind, m)
                    name = d.filename(kind, m['versionCode'])
                    notes.append(f"- [{name}](https://{d.SITE}/download/{kind}-preview/{name}) · SHA-256 `{m['sha256']}`")
        (folder / 'release.md').write_text('\n'.join(notes) + '\n')
    else:
        raise SystemExit('Expected assemble, validate or verify')
