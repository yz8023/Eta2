#!/usr/bin/env bash
# 一键同步上游 Eta 更新；本地新增内容会保留，若上游改动同一处会提示冲突。
set -euo pipefail

cd "$(dirname "$0")/.."

if ! git remote get-url upstream >/dev/null 2>&1; then
  git remote add upstream https://github.com/Mangi-11/Eta.git
fi

git config rerere.enabled true
git fetch upstream
git merge --no-edit upstream/main

echo "上游同步完成。如有冲突，解决后执行 git add -A && git commit。"
