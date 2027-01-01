"""Plan Preview releases. This command never pushes, merges or uploads."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
FILE = 'dev-tools/release.json'
PROJECT = ROOT / 'ios/Launcher.xcodeproj/project.pbxproj'
REPO = 'haiziyao/XJTU-Launcher-Mobile'
OWNER = 'haiziyao'
PLATFORMS = ('android', 'ios')
INITIAL_MAIN = '5418190039d33c33535ad6f6b6a76849f0f1354f'
INITIAL = {'android': 43, 'ios': 10}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def git(*args):
    return subprocess.check_output(['git', *args], cwd=ROOT, text=True).strip()


def read_plan(data):
    p = json.loads(data)
    require(set(p) == {'version', 'android', 'ios', 'notes'}, 'Unexpected release fields')
    require(p['version'] == '0.1.0', 'New marketing version requires client and update review')
    for k in PLATFORMS:
        require(type(p[k]) is int and INITIAL[k] <= p[k] <= 2100000000, f'Invalid {k} build')
    require(isinstance(p['notes'], str) and 1 <= len(p['notes']) <= 1024
            and p['notes'].strip() == p['notes'] and p['notes'].isprintable(), 'Invalid notes')
    return p


def current():
    return read_plan((ROOT / FILE).read_text(encoding='utf-8'))


def check_project(p):
    project = PROJECT.read_text()
    require(re.findall(r'CURRENT_PROJECT_VERSION = ([^;]+);', project) == [str(p['ios'])] * 2,
            'Both iOS configurations must match release.json')
    require(re.findall(r'MARKETING_VERSION = ([^;]+);', project) == [p['version']] * 2,
            'Mismatched iOS marketing version')
    readme = (ROOT / 'README.md').read_text()
    require(readme == render_readme(readme, p), 'README is stale. Run python3 dev-tools/release.py sync')


def render_readme(text, p):
    for k, suffix in [('android', 'arm64.apk'), ('ios', 'unsigned.ipa')]:
        name = f"Launcher-{p['version']}-preview.{p[k]}-{suffix}"
        pattern = r'(下载 Preview )\d+( [^\]]+\]\((?:https://xjtu-launcher.cn)?/download/' + k + r'-preview/)[^)]+'
        text, count = re.subn(pattern, lambda m: m[1] + str(p[k]) + m[2] + name, text)
        require(count == 1, f'Missing or ambiguous {k} download link')
    block = f"### Android Preview {p['android']} 和 iOS Preview {p['ios']}\n\n{p['notes']}\n"
    text, count = re.subn(r'(?m)^### Android Preview [0-9]+ 和 iOS Preview [0-9]+\n\n[^\n]+\n',
                          lambda _: block, text)
    require(count == 1, 'Keep the Preview heading and update paragraph in README')
    return text


def sync(p):
    doc = ROOT / 'README.md'
    readme = render_readme(doc.read_text(), p)
    project, count = re.subn(r'CURRENT_PROJECT_VERSION = [0-9]+;',
                             f"CURRENT_PROJECT_VERSION = {p['ios']};", PROJECT.read_text())
    require(count == 2, 'Review Xcode version fields')
    doc.write_text(readme)
    PROJECT.write_text(project)
    check_project(p)


def changes(old, new):
    require(all(new[k] >= old[k] for k in PLATFORMS), 'Build numbers cannot decrease')
    changed = [k for k in PLATFORMS if new[k] > old[k]]
    require(changed, 'Increase at least one build number before release')
    require(new['notes'] != old['notes'], 'Write release notes for this version')
    return changed


def release_tag(p, changed):
    # Keep the existing artifact tag format independent of development branches.
    if changed == ['ios']:
        return f"mobile-ios-{p['version']}-preview.{p['ios']}"
    suffix = f"-ios.{p['ios']}" if 'ios' in changed else ''
    return f"mobile-{p['version']}-preview.{p['android']}{suffix}"


# Only these repository maintenance files can enter main without a new build.
# Never include release.json, platform code, signing inputs or resource hashes.
TOOLING = {
    '.github/workflows/mobile-ci.yml', '.github/workflows/mobile-release.yml',
    'dev-tools/commits.py', 'dev-tools/install-hooks.sh', 'dev-tools/test_commits.py',
    'dev-tools/release.py', 'dev-tools/test_release.py',
}


def is_doc(path):
    return (path in {'AGENTS.md', '.github/pull_request_template.md'}
            or path.split('/')[-1] in {'README.md', 'README.html'}
            or (path.startswith('docs/') and path.endswith(('.md', '.html'))))


def scope(base, tip='HEAD'):
    # Inspect deletions too, including renames from application code into docs.
    paths = subprocess.check_output(
        ['git', 'diff', '--no-renames', '--name-only', '-z', base, tip, '--'], cwd=ROOT
    ).decode(errors='replace').rstrip('\0').split('\0')
    if all(is_doc(p) for p in paths):
        return 'docs'
    if all(is_doc(p) or p in TOOLING for p in paths):
        return 'maintenance'
    return 'app'


def check_route(base, head, same_repo):
    if base == 'main':
        require(same_repo and head == 'dev', 'Only the upstream dev branch can enter main')


def check_merge(pr, sha, parents, reviews=()):
    require(pr['merged'] and pr['merge_commit_sha'] == sha, 'Unexpected merge commit')
    if pr['merged_by']['login'] != OWNER:
        opinion = [r for r in reviews if r.get('user') and r['user']['login'] == OWNER
                   and r['state'] in ('APPROVED', 'DISMISSED', 'CHANGES_REQUESTED')]
        require(opinion and opinion[-1]['state'] == 'APPROVED'
                and opinion[-1]['commit_id'] == pr['head']['sha'], 'Owner approval required for this SHA')
    require(pr['base']['repo']['full_name'] == REPO and pr['base']['ref'] == 'main',
            'Wrong release target')
    check_route('main', pr['head']['ref'], pr['head']['repo']['full_name'] == REPO)
    require(len(parents) == 2 and parents[1] == pr['head']['sha'], 'Use Create a merge commit')


def api(path):
    return json.loads(subprocess.check_output(['gh', 'api', f'repos/{REPO}/{path}']))


def authorize():
    sha = os.environ['GITHUB_SHA']
    require(os.environ['GITHUB_REPOSITORY'] == REPO and os.environ['GITHUB_REF'] == 'refs/heads/main'
            and os.environ['GITHUB_EVENT_NAME'] == 'push'
            and os.environ['GITHUB_TRIGGERING_ACTOR'] in (OWNER, os.environ['GITHUB_ACTOR']),
            'Expected upstream main and original actor or owner')
    require(api('git/ref/heads/main')['object']['sha'] == sha == git('rev-parse', 'HEAD'),
            'Stale release. Review the current main commit')
    event = json.loads(Path(os.environ['GITHUB_EVENT_PATH']).read_text())
    if (os.environ['GITHUB_ACTOR'] == OWNER and not event['forced']
            and scope(event['before'], sha) != 'app'):
        # plan() checks the same diff and only permits a non-publishing result.
        return event['before']
    parents = git('show', '-s', '--format=%P', sha).split()
    require(not event['forced'] and len(parents) == 2 and parents[0] == event['before'],
            'Expected one non-forced merge')
    prs = [p for p in api(f'commits/{sha}/pulls') if p['merge_commit_sha'] == sha and p['base']['ref'] == 'main']
    require(len(prs) == 1, 'Missing or ambiguous release PR')
    path = f"pulls/{prs[0]['number']}"
    pr = api(path)
    require(pr['merged_by']['login'] == os.environ['GITHUB_ACTOR'], 'Unexpected push actor')
    reviews = []
    if pr['merged_by']['login'] != OWNER:
        pages = subprocess.check_output(['gh', 'api', '--paginate', '--slurp',
                                         f'repos/{REPO}/{path}/reviews?per_page=100'])
        reviews = [r for page in json.loads(pages) for r in page]
    check_merge(pr, sha, parents, reviews)
    return parents[0]


def plan(base, head, same_repo, previous):
    check_route(base, head, same_repo)
    p = current()
    if base != 'main':
        try:
            check_project(p)
        except ValueError as err:
            print('::warning::' + str(err))
        return {'publish': 'false'}
    check_project(p)
    revision = git('rev-parse', '--verify', previous + '^{commit}')
    old = INITIAL
    if revision == INITIAL_MAIN:
        require(all(p[k] == INITIAL[k] for k in PLATFORMS), 'Bootstrap only aligns Android 43 and iOS 10')
        changed = []
    else:
        old = read_plan(git('show', revision + ':' + FILE))
        if old == p and scope(revision) != 'app':
            return {'publish': 'false'}
        changed = changes(old, p)
    return {'publish': str(bool(changed)).lower(),
            'tag': release_tag(p, changed) if changed else '',
            'android': str(p['android']) if 'android' in changed else '',
            'ios': str(p['ios']) if 'ios' in changed else '',
            'previous_android': str(old['android']) if changed else '',
            'previous_ios': str(old['ios']) if changed else ''}


def start(args):
    require(git('branch', '--show-current') == 'dev' and not git('status', '--porcelain'),
            'Start on a clean dev checkout')
    require(git('rev-parse', 'HEAD') == git('rev-parse', 'origin/dev'), 'Sync dev first')
    require(not git('diff', '--name-only', 'origin/main', 'HEAD'), 'Release the current dev first')
    old = current()
    check_project(old)
    p = read_plan(json.dumps(dict(old, notes=args.notes, **{k: getattr(args, k)
                       for k in PLATFORMS if getattr(args, k) is not None})))
    changed = changes(old, p)
    version = f"{p['version']}-preview.{p[changed[0]]}"
    name = getattr(args, 'branch', None) or f'dev-{version}'
    readme = (ROOT / 'README.md').read_text()
    current_version = re.search(r'^当前开发版本为 `([^`]+)`', readme, re.M)
    require(current_version, 'Missing development version in README')
    git('switch', '-c', name)
    readme = readme.replace(current_version[0], f'当前开发版本为 `{version}`', 1)
    (ROOT / 'README.md').write_text(readme.replace(f'[{current_version[1]}] ', f'[{version}] '))
    (ROOT / FILE).write_text(json.dumps(p, indent=2, ensure_ascii=False) + '\n')
    sync(p)
    print(name, '已建立本地分支。请补充 README 的用户说明和自测记录。')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='action', required=True)
    new = sub.add_parser('start')
    for platform in PLATFORMS:
        new.add_argument('--' + platform, type=int)
    new.add_argument('--notes', required=True)
    new.add_argument('--branch', help='Optional custom branch name')
    sub.add_parser('sync')
    sub.add_parser('check')
    sub.add_parser('merged')
    sub.add_parser('scope')
    args = parser.parse_args()
    try:
        if args.action == 'scope':
            base = os.environ['BASE']
            print(scope(base if base.strip('0') else 'origin/dev'))
        elif args.action == 'sync':
            sync(current())
        elif args.action == 'start':
            start(args)
        else:
            if args.action == 'merged':
                result = plan('main', 'dev', True, authorize())
            else:
                head = os.getenv('GITHUB_HEAD_REF') or os.getenv('GITHUB_REF_NAME') or git('branch', '--show-current')
                base = os.getenv('GITHUB_BASE_REF') or ('main' if head == 'dev' and not os.getenv('GITHUB_ACTIONS') else 'dev')
                result = plan(base, head,
                              os.getenv('HEAD_REPO', REPO) == REPO, os.getenv('PR_BASE_SHA') or 'origin/main')
            print(json.dumps(result))
            if 'GITHUB_OUTPUT' in os.environ:
                with open(os.environ['GITHUB_OUTPUT'], 'a') as out:
                    for key, value in result.items():
                        print(f'{key}={value}', file=out)
    except ValueError as error:
        raise SystemExit(str(error))
