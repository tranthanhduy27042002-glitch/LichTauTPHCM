#!/usr/bin/env bash
set -euo pipefail

TARGET_FILE="${1:-}"
COMMIT_MSG="${2:-chore: auto update ${TARGET_FILE} [skip ci]}"
BRANCH="${3:-main}"

if [ -z "$TARGET_FILE" ]; then
  echo "Usage: bash scripts/safe_push.sh <file_path> [commit_msg] [branch]"
  exit 1
fi

if [ ! -f "$TARGET_FILE" ]; then
  echo "[INFO] Khong thay file '$TARGET_FILE', bo qua push."
  exit 0
fi

git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"

git add "$TARGET_FILE"

if git diff --staged --quiet; then
  echo "[INFO] '$TARGET_FILE' khong co thay doi, khong can commit."
  exit 0
fi

git commit -m "$COMMIT_MSG"

for attempt in 1 2 3 4; do
  if git pull --rebase --autostash origin "$BRANCH" && git push origin "$BRANCH"; then
    echo "[OK] Da push '$TARGET_FILE' len nhanh '$BRANCH' (lan $attempt)."
    exit 0
  fi
  echo "[WARN] Push lan $attempt bi xung dot voi commit moi tren '$BRANCH', thu lai sau 3 giay..."
  git rebase --abort >/dev/null 2>&1 || true
  sleep 3
done

echo "[ERROR] Khong the push '$TARGET_FILE' len '$BRANCH' sau 4 lan thu."
exit 1
