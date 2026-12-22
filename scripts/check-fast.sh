#!/usr/bin/env bash
set -euo pipefail

bash scripts/check-privacy.sh "$@"
git diff --cached --check
sh -n scripts/check-privacy.sh
sh -n .githooks/pre-commit
bash -n .githooks/pre-push
for script in scripts/*.sh; do bash -n "$script"; done
for script in ios/scripts/*.sh; do bash -n "$script"; done
python3 -m py_compile scripts/*.py ios/scripts/*.py
python3 -m unittest discover -s scripts -p 'test_*.py'
python3 scripts/release_utils.py validate-version --check-no-app-overrides
python3 ios/scripts/sync-design.py --check
python3 scripts/ci.py check
