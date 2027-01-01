#!/usr/bin/env bash
# Explicit owner operation. Do not run in CI or with GITHUB_TOKEN.
set -euo pipefail
repo=haiziyao/XJTU-Launcher-Mobile
[[ $# == 2 && $1 =~ ^[1-9][0-9]*$ && $2 =~ ^[0-9a-f]{40}$ ]] || {
  echo 'Usage: dev-tools/merge.sh PR_NUMBER REVIEWED_FULL_SHA' >&2; exit 2;
}
[[ -z "${GITHUB_ACTIONS:-}" && "$(gh api user --jq .login)" == haiziyao ]]
actual=$(gh api "repos/$repo/pulls/$1" --jq '[.base.ref,.head.repo.full_name,.head.ref,.head.sha,.state,(.draft|tostring),(.mergeable|tostring)] | join(" ")')
[[ "$actual" == "main $repo dev $2 open false true" ]] || {
  echo 'Check the PR route, mergeability and reviewed SHA.' >&2; exit 1;
}
gh pr checks "$1" -R "$repo" --required
gh pr merge "$1" -R "$repo" --merge --match-head-commit "$2"
