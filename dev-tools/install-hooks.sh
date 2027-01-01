#!/bin/sh
set -eu
cd "$(git rev-parse --show-toplevel)"
if git config --get core.hooksPath >/dev/null; then
    echo '已有自定义 hooksPath，请手动接入开发者手册中的两条检查命令。' >&2
    exit 1
fi
hooks=$(git rev-parse --git-path hooks)
mkdir -p "$hooks"
for hook in commit-msg pre-push; do
    dst="$hooks/$hook"
    if [ -e "$dst" ] || [ -L "$dst" ]; then
        echo "保留已有 $dst，请核对其检查命令。"
        continue
    fi
    cat > "$dst" <<'EOF'
#!/bin/sh
set -eu
[ -f dev-tools/commits.py ] || exit 0
case "${0##*/}" in
    commit-msg) exec python3 dev-tools/commits.py --message "$1" ;;
    pre-push) exec python3 dev-tools/commits.py --push ;;
esac
EOF
    chmod +x "$dst"
    echo "已安装 $dst"
done
