"""Generate the in-app manifest and AltSource from the same unsigned device IPA."""
import argparse
import hashlib
import json
import plistlib
import re
import shutil
from datetime import datetime, timezone
from pathlib import Path
from zipfile import ZipFile

BASE = 'https://xjtu-launcher.cn/mobile/ios/'
ICON = Path(__file__).parent / 'Assets.xcassets/AppIcon.appiconset/Launcher.png'
NOTES = json.loads((Path(__file__).resolve().parents[1] / 'dev-tools/release.json').read_text())['notes'] + '未签名 IPA，需自行签名后安装。'


def generate(ipa, output, notes):
    with ZipFile(ipa) as archive:
        paths = archive.namelist()
        if any('/_CodeSignature/' in p or p.endswith('embedded.mobileprovision') or '.appex/' in p for p in paths):
            raise ValueError('Expected unsigned IPA without extensions; review source permissions')
        app = plistlib.loads(archive.read('Payload/Launcher.app/Info.plist'))
    if app['CFBundleSupportedPlatforms'] != ['iPhoneOS']:
        raise ValueError('Expected an iPhoneOS build')
    bundle = app['CFBundleIdentifier']
    version = app['CFBundleShortVersionString']
    build = app['CFBundleVersion']
    label = f'{version}-preview.{build}'
    if not re.fullmatch(r'[0-9]+(?:\.[0-9]+){0,2}', version) or not re.fullmatch(r'[1-9][0-9]*', build):
        raise ValueError('Expected a numeric version and positive integer build')
    if ipa.name != f'Launcher-{label}-unsigned.ipa':
        raise ValueError('IPA filename does not match Info.plist')
    url = BASE + 'preview/' + ipa.name
    size = ipa.stat().st_size
    minimum = app['MinimumOSVersion']
    digest = hashlib.sha256(ipa.read_bytes()).hexdigest()
    latest = dict(platform='ios', channel='preview', applicationId=bundle,
                  versionName=label, versionCode=int(build), minimumOSVersion=minimum,
                  architecture='arm64', signed=False, notes=notes, url=url, bytes=size, sha256=digest)
    release = dict(version=version, buildVersion=build, marketingVersion=label,
                   date=datetime.fromtimestamp(ipa.stat().st_mtime, timezone.utc).date().isoformat(),
                   localizedDescription=notes, downloadURL=url, size=size, minOSVersion=minimum)
    privacy = {k: v for k, v in app.items() if k.endswith('UsageDescription')}
    entry = dict(name='交大 Launcher', bundleIdentifier=bundle, developerName='XJTU Launcher',
                 localizedDescription='第三方校园工具，提供课表、待办、校园查询与社区。iOS 预览版需自行签名。',
                 iconURL=BASE + 'icon.png', versions=[release],
                 appPermissions=dict(entitlements=[], privacy=privacy))
    source = dict(name='XJTU Launcher', identifier=bundle + '.source',
                  website='https://xjtu-launcher.cn/', iconURL=entry['iconURL'], apps=[entry], news=[])
    output.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(ICON, output / 'icon.png')
    for name, data in [('latest.json', latest), ('source.json', source)]:
        (output / name).write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(ipa.resolve(), digest)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('ipa', type=Path)
    parser.add_argument('--output', type=Path)
    parser.add_argument('--notes', default=NOTES)
    args = parser.parse_args()
    generate(args.ipa, args.output or args.ipa.parent, args.notes)
