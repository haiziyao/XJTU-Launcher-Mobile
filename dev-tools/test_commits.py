import unittest
from unittest.mock import patch

import commits


class CommitTests(unittest.TestCase):
    version = '0.1.0-preview.44'

    def test_types(self):
        for kind in commits.TYPES:
            commits.validate(f'[{self.version}] {kind}: 更新课表', self.version)
        commits.validate(f'[{self.version}] fix(ios): 修复重试', self.version)

    def test_invalid(self):
        for subject in ('fix: 重试', '[0.1.0-preview.43] fix: 重试',
                        '[0.1.0-preview.44] bugfix: 重试', '[0.1.0-preview.44] feat:  '):
            with self.subTest(subject=subject), self.assertRaises(SystemExit):
                commits.validate(subject, self.version)

    @patch('commits.git', return_value='abc bad\ndef [0.1.0-preview.44] docs: 更新说明')
    def test_checks_earlier_commits(self, git):
        with self.assertRaisesRegex(SystemExit, 'abc'):
            commits.check_range('base', 'head', self.version)
        git.assert_called_once_with('log', '--no-merges', '--format=%h %s', 'base..head')

    def test_readme(self):
        self.assertTrue(commits.iteration())
