"""Validate commit subjects locally and in Mobile CI."""
import argparse
import re
import subprocess
from pathlib import Path

TYPES = 'feat fix docs refactor perf test build ci chore style revert'.split()
ROOT = Path(__file__).resolve().parents[1]


def git(*args):
    return subprocess.check_output(['git', *args], text=True).strip()


def iteration():
    match = re.search(r'^当前开发分支为 `dev-((?:ios-)?\d+\.\d+\.\d+(?:-preview\.\d+)?(?:-ios\.\d+)?)`',
                      (ROOT / 'README.md').read_text(), re.M)
    if not match:
        raise SystemExit('请在 README.md 标明当前开发分支，格式见开发者手册')
    return match[1]


def validate(subject, version):
    pattern = rf'\[{re.escape(version)}\] (?:{"|".join(TYPES)})(?:\([a-z0-9_-]+\))?: \S.*'
    if not re.fullmatch(pattern, subject):
        raise SystemExit(f'提交标题不符合规范。示例 [{version}] fix(android): 修复课表重试失败\n'
                         f'可用类型 {" ".join(TYPES)}，详见 dev-tools/README.md 第 4 节')


def check_range(base, head, version):
    for line in git('log', '--no-merges', '--format=%h %s', f'{base}..{head}').splitlines():
        sha, _, subject = line.partition(' ')
        try:
            validate(subject, version)
        except SystemExit as error:
            raise SystemExit(f'{sha} {error}') from error


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument('--message', type=Path)
    mode.add_argument('--range', nargs=2, metavar=('BASE', 'HEAD'))
    mode.add_argument('--push', action='store_true')
    args = parser.parse_args()
    version = iteration()
    if args.message:
        if not Path(git('rev-parse', '--git-path', 'MERGE_HEAD')).exists():
            validate(args.message.read_text().partition('\n')[0], version)
    elif args.range:
        base, head = args.range
        check_range(base if base.strip('0') else 'origin/dev', head, version)
    else:
        import sys
        for line in sys.stdin:
            _, head, ref, base = line.split()
            if head.strip('0') and ref.startswith('refs/heads/'):
                check_range(base if base.strip('0') else 'origin/dev', head, version)


if __name__ == '__main__':
    main()
