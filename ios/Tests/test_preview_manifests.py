import hashlib
import json
import plistlib
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

SCRIPT = Path(__file__).resolve().parents[1] / 'preview-manifests.py'


class PreviewTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def package(self, build, platform='iPhoneOS', profile=False):
        ipa = self.root / f'Launcher-0.1.0-preview.{build}-unsigned.ipa'
        info = dict(CFBundleIdentifier='org.example.launcher', CFBundleSupportedPlatforms=[platform],
                    CFBundleShortVersionString='0.1.0', CFBundleVersion=str(build), MinimumOSVersion='16.0',
                    NSCameraUsageDescription='测试权限')
        with ZipFile(ipa, 'w') as archive:
            archive.writestr('Payload/Launcher.app/Info.plist', plistlib.dumps(info))
            if profile:
                archive.writestr('Payload/Launcher.app/embedded.mobileprovision', b'demo')
        return ipa

    def generate(self, ipa):
        return subprocess.run([sys.executable, '-I', SCRIPT, ipa, '--notes', '测试更新'],
                              text=True, capture_output=True)

    def test_consecutive_builds(self):
        for build in (3, 4, 5, 6):
            ipa = self.package(build)
            result = self.generate(ipa)
            self.assertEqual(result.returncode, 0, result.stderr)
            latest = json.loads((self.root / 'latest.json').read_text())
            source = json.loads((self.root / 'source.json').read_text())
            app = source['apps'][0]
            release = app['versions'][0]
            self.assertEqual(app['bundleIdentifier'], latest['applicationId'])
            self.assertEqual(app['appPermissions']['privacy'], {'NSCameraUsageDescription': '测试权限'})
            self.assertEqual(release['version'], '0.1.0')
            self.assertEqual(release['buildVersion'], str(build))
            self.assertEqual(latest['versionCode'], build)
            self.assertEqual(latest['sha256'], hashlib.sha256(ipa.read_bytes()).hexdigest())
            self.assertTrue((self.root / 'icon.png').is_file())
            for key, field in [('marketingVersion', 'versionName'), ('downloadURL', 'url'),
                               ('size', 'bytes'), ('minOSVersion', 'minimumOSVersion'),
                               ('localizedDescription', 'notes')]:
                self.assertEqual(release[key], latest[field])

    def test_reject_simulator(self):
        self.assertIn('Expected an iPhoneOS build', self.generate(self.package(3, 'iPhoneSimulator')).stderr)
        self.assertFalse((self.root / 'source.json').exists())

    def test_reject_profile(self):
        self.assertIn('Expected unsigned IPA', self.generate(self.package(3, profile=True)).stderr)
        self.assertFalse((self.root / 'source.json').exists())


if __name__ == '__main__':
    unittest.main()
