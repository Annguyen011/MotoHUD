#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
command -v gh >/dev/null || { echo 'Install GitHub CLI: sudo dnf install gh'; exit 1; }
if git remote get-url origin >/dev/null 2>&1; then
  echo "Origin already exists; review the existing repository and use normal git push."
  exit 1
fi
gh auth status
python3 scripts/check_publish.py
git add -A
python3 scripts/check_publish.py
git diff --cached --stat
echo "Review staged paths and licenses. Do not publish private information."
read -r -p "Type PUBLISH to commit and create a PRIVATE repository named MotoHUD: " ANSWER
[[ "$ANSWER" == PUBLISH ]] || { echo "Cancelled. Files remain staged for review."; exit 1; }
if ! git rev-parse --verify HEAD >/dev/null 2>&1 || ! git diff --cached --quiet; then
  git commit -m "chore: import Android and ESP32 source baseline"
fi
gh repo create MotoHUD --private --source=. --remote=origin --push
gh repo view --json url,visibility --jq '.url + " (" + .visibility + ")"'
