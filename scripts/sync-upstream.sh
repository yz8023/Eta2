#!/usr/bin/env bash
# 一键同步上游 Eta 更新；Eta2 自己新增的内容会保留。
set -euo pipefail

cd "$(dirname "$0")/.."

if ! git remote get-url upstream >/dev/null 2>&1; then
  git remote add upstream https://github.com/Mangi-11/Eta.git
fi

git config rerere.enabled true
git fetch upstream

echo "上游新增提交："
git log --oneline HEAD..upstream/main || true

git merge --no-edit upstream/main

UPSTREAM_COMMIT="$(git rev-parse upstream/main)"
cat > UPSTREAM_BASE <<BASE
upstream=Mangi-11/Eta
branch=main
commit=$UPSTREAM_COMMIT
version=$(git describe --tags --abbrev=0 upstream/main 2>/dev/null || echo unknown)
synced_at=$(date +%F)
BASE

echo "同步完成，当前上游基线：$UPSTREAM_COMMIT"
echo "如有冲突，请解决后执行 git add -A && git commit。"
