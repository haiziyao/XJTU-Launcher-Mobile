import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from urllib.parse import urlsplit

import delivery as d
import release as r


class Rules(unittest.TestCase):
    def setUp(self):
        self.old = dict(r.INITIAL, version='0.1.0', notes='旧版')
        self.new = dict(self.old, android=44, ios=11, notes='新版')

    def test_routes(self):
        for name in ('change-login', 'ios/fix', 'dev-随便起名', 'calendar'):
            r.check_route('dev', name, False)
            r.check_route(name, 'feature/foo', True)
        r.check_route('main', 'dev', True)
        for head, same_repo in [('dev', False), ('topic', True)]:
            with self.assertRaises(ValueError):
                r.check_route('main', head, same_repo)

    def test_release_tags(self):
        for changed, tag in [(['android'], 'mobile-0.1.0-preview.44'),
                             (['ios'], 'mobile-ios-0.1.0-preview.11'),
                             (['android', 'ios'], 'mobile-0.1.0-preview.44-ios.11')]:
            p = dict(self.old, notes='新版', **{k: self.new[k] for k in changed})
            self.assertEqual(changed, r.changes(self.old, p))
            self.assertEqual(tag, r.release_tag(p, changed))

    def test_version_and_notes(self):
        for bad in [self.old, dict(self.new, notes='旧版'), dict(self.new, android=42)]:
            with self.assertRaises(ValueError):
                r.changes(self.old, bad)
        for key, value in [('android', True), ('ios', '11'), ('version', '1.0'), ('notes', 'x\ny')]:
            with self.assertRaises(ValueError):
                r.read_plan(json.dumps(dict(self.new, **{key: value})))

    def test_owner_commit_and_branch(self):
        pr = {'merged': True, 'merged_by': {'login': r.OWNER}, 'merge_commit_sha': 'merge',
              'base': {'ref': 'main', 'repo': {'full_name': r.REPO}},
              'head': {'ref': 'dev', 'repo': {'full_name': r.REPO}, 'sha': 'tested'}}
        r.check_merge(pr, 'merge', ['base', 'tested'])
        for key, bad in [('merged', False), ('merge_commit_sha', 'stale'),
                         ('merged_by', {'login': 'contributor'})]:
            with self.assertRaises(ValueError):
                r.check_merge(dict(pr, **{key: bad}), 'merge', ['base', 'tested'])
        other = dict(pr, merged_by={'login': 'contributor'})
        approval = {'user': {'login': r.OWNER}, 'commit_id': 'tested', 'state': 'APPROVED'}
        r.check_merge(other, 'merge', ['base', 'tested'], [approval])
        for invalid in [[dict(approval, commit_id='old')], [approval, dict(approval, state='DISMISSED')]]:
            with self.assertRaises(ValueError):
                r.check_merge(other, 'merge', ['base', 'tested'], invalid)
        for parents in [['base'], ['base', 'changed']]:
            with self.assertRaises(ValueError):
                r.check_merge(pr, 'merge', parents)

    def test_scope(self):
        for paths, expected in [
            (['README.md', 'docs/说明.html'], 'docs'),
            (['dev-tools/release.py', 'README.md'], 'maintenance'),
            (['dev-tools/release.json'], 'app'),
            (['docs/foo.md', 'rust/src/lib.rs'], 'app'),
            (['docs/script.py'], 'app'), (['dev-tools/maps.sha256'], 'app'),
            (['ios/project', 'docs/project.md'], 'app'), ([], 'app'),
        ]:
            with patch.object(r.subprocess, 'check_output', return_value=('\0'.join(paths) + '\0').encode()):
                self.assertEqual(expected, r.scope('base'))

    def test_owner_direct_push(self):
        env = dict(GITHUB_SHA='tip', GITHUB_REPOSITORY=r.REPO, GITHUB_REF='refs/heads/main',
                   GITHUB_EVENT_NAME='push', GITHUB_TRIGGERING_ACTOR=r.OWNER,
                   GITHUB_ACTOR=r.OWNER, GITHUB_EVENT_PATH='event.json')
        with patch.dict(r.os.environ, env), patch.object(r, 'api', return_value={'object': {'sha': 'tip'}}), \
                patch.object(r, 'git', return_value='tip'), patch.object(Path, 'read_text', return_value=json.dumps(
                    {'before': 'base', 'forced': False})):
            with patch.object(r, 'scope', return_value='docs'):
                self.assertEqual('base', r.authorize())
                with patch.dict(r.os.environ, GITHUB_ACTOR='other'), self.assertRaises(ValueError):
                    r.authorize()
            with patch.object(r, 'scope', return_value='app'), self.assertRaises(ValueError):
                r.authorize()

    def test_no_build_for_maintenance_only(self):
        with patch.object(r, 'current', return_value=self.old), patch.object(r, 'check_project'), \
                patch.object(r, 'git', side_effect=lambda *a: 'base' if a[0] == 'rev-parse' else json.dumps(self.old)):
            for kind in ('docs', 'maintenance'):
                with patch.object(r, 'scope', return_value=kind):
                    self.assertEqual({'publish': 'false'}, r.plan('main', 'dev', True, 'base'))
            with patch.object(r, 'scope', return_value='app'), self.assertRaises(ValueError):
                r.plan('main', 'dev', True, 'base')

    def test_first_sync_never_republishes(self):
        with patch.object(r, 'git', return_value=r.INITIAL_MAIN), patch.object(r, 'current', return_value=self.old), \
                patch.object(r, 'check_project'):
            self.assertEqual('false', r.plan('main', 'dev', True, 'parent')['publish'])
            with patch.object(r, 'current', return_value=self.new), self.assertRaises(ValueError):
                r.plan('main', 'dev', True, 'parent')

    def test_start_in_disposable_repo(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / 'dev-tools').mkdir()
            project = root / 'project'
            project.write_text('CURRENT_PROJECT_VERSION = 10; MARKETING_VERSION = 0.1.0;\n' * 2)
            (root / r.FILE).write_text(json.dumps(self.old))
            (root / 'README.md').write_text(
                '当前开发版本为 `0.1.0-preview.43`。\n[0.1.0-preview.43] docs: 示例\n'
                '[下载 Preview 43 测试包](/download/android-preview/Launcher-0.1.0-preview.43-arm64.apk)\n'
                '[下载 Preview 10 未签名 IPA](/download/ios-preview/Launcher-0.1.0-preview.10-unsigned.ipa)\n\n### Android Preview 43 和 iOS Preview 10\n\n旧版\n')
            with patch.object(r, 'ROOT', root), patch.object(r, 'PROJECT', project):
                r.git('init', '-q', '-b', 'dev')
                r.git('add', '.')
                r.git('-c', 'user.name=Test', '-c', 'user.email=test@example.invalid',
                      '-c', 'commit.gpgsign=false', 'commit', '-qm', 'baseline')
                for b in ('main', 'dev'):
                    r.git('update-ref', 'refs/remotes/origin/' + b, 'HEAD')
                r.start(type('Options', (), dict(self.new, branch='calendar')))
                name = r.git('branch', '--show-current')
                self.assertEqual('calendar', name)
                self.assertIn('当前开发版本为 `0.1.0-preview.44`', (root / 'README.md').read_text())
                self.assertIn('[0.1.0-preview.44] docs:', (root / 'README.md').read_text())
                self.assertEqual('false', r.plan('dev', name, True, 'origin/main')['publish'])
                self.assertEqual('true', r.plan('main', 'dev', True, 'origin/main')['publish'])
                doc = root / 'README.md'
                doc.write_text(doc.read_text().replace('新版', '过时说明'))
                with self.assertRaises(ValueError):
                    r.plan('main', 'dev', True, 'origin/main')
                r.sync(r.current())
                self.assertIn('新版', doc.read_text())
                self.assertIn('下载 Preview 11', (root / 'README.md').read_text())


class Mirror(unittest.TestCase):
    def test_both_downloads_and_redirect(self):
        m = dict(versionCode=44, bytes=3, sha256=d.sha(b'abc'))
        url = urlsplit('https://' + d.MIRROR + '/android-preview/' + d.filename('android', 44))
        with patch.object(d, 'fetch', side_effect=[b'abc', url, b'abc']) as read:
            d.downloads('android', m)
            self.assertEqual(3, read.call_count)
        for results in [[b'abc', url, b'bad'], [b'ab'], [b'abc', url._replace(netloc='example.invalid')]]:
            with patch.object(d, 'fetch', side_effect=results), self.assertRaises(ValueError):
                d.downloads('android', m)

    def test_source(self):
        m = dict(applicationId=d.APPS['ios'], versionCode=11, versionName='0.1.0-preview.11',
                 url='https://example.invalid/example.ipa', bytes=4, notes='自签')
        entry = dict(version='0.1.0', buildVersion='11', marketingVersion=m['versionName'],
                     downloadURL=m['url'], size=4, localizedDescription='自签')
        source = {'apps': [dict(bundleIdentifier=m['applicationId'], versions=[entry])]}
        d.check_source(source, m)
        entry['buildVersion'] = '10'
        with self.assertRaises(ValueError):
            d.check_source(source, m)
