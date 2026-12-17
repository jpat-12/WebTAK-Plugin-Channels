#!/usr/bin/env bash
# =============================================================================
#  preflight-secret-scan.sh — block TAK secrets & SDKs before they reach git.
#  Usage:
#    bash scripts/preflight-secret-scan.sh            # scan STAGED files
#    bash scripts/preflight-secret-scan.sh --all      # scan ALL tracked+untracked
#  Exit code 0 = clean, 1 = findings. Safe to run manually or as a pre-commit hook.
#  This is a lightweight net. For deep history scans, use gitleaks (see CI).
# =============================================================================
set -euo pipefail

RED=$'\e[31m'; YEL=$'\e[33m'; GRN=$'\e[32m'; NC=$'\e[0m'
fail=0

# Which files to check
if [[ "${1:-}" == "--all" ]]; then
  mapfile -t files < <(git ls-files --cached --others --exclude-standard)
else
  mapfile -t files < <(git diff --cached --name-only --diff-filter=ACM)
fi

if [[ ${#files[@]} -eq 0 ]]; then
  echo "${GRN}No files to scan.${NC}"; exit 0
fi

# 1) Forbidden file types (secrets, SDKs, captures, build artifacts)
forbidden_ext='\.(jks|keystore|p12|pfx|pem|key|snk|cer|crt|har|pcap|pcapng|dmp|wpk|apk|nupkg)$'
forbidden_name='(^|/)(android_keystore|local\.properties|appsettings\.local\.json|local\.settings\.json|\.env|secrets\.properties|signing\.properties|release\.properties|credentials\.json|token\.json|CoreConfig\.xml|main\.jar|atak-gradle-takdev\.jar)$'

for f in "${files[@]}"; do
  [[ -z "$f" ]] && continue
  if [[ "$f" =~ $forbidden_ext ]]; then
    echo "${RED}✗ forbidden file type:${NC} $f"; fail=1
  fi
  if [[ "$f" =~ $forbidden_name ]]; then
    # allow *.example siblings
    [[ "$f" == *.example || "$f" == *.example.* ]] && continue
    echo "${RED}✗ forbidden file:${NC} $f"; fail=1
  fi
done

# 2) Content patterns inside text files (skip the examples/docs themselves)
# Looks for high-signal secret shapes. Tune for your org.
patterns=(
  'PRIVATE KEY-----'
  'AKIA[0-9A-Z]{16}'                                  # AWS access key id
  'xox[baprs]-[0-9A-Za-z-]{10,}'                      # Slack token
  'gh[pousr]_[0-9A-Za-z]{30,}'                        # GitHub token
  'eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.'       # JWT
  '(password|passwd|pwd|secret|token|api[_-]?key)[[:space:]]*[:=][[:space:]]*["'\''][^"'\'' ]{6,}'
)

for f in "${files[@]}"; do
  [[ -z "$f" || ! -f "$f" ]] && continue
  case "$f" in
    *.example|*.example.*|*SECURITY*|*scripts/preflight-secret-scan.*|*.md) continue ;;
  esac
  # skip binary
  if grep -Iq . "$f" 2>/dev/null; then
    for p in "${patterns[@]}"; do
      if grep -Enq "$p" "$f" 2>/dev/null; then
        echo "${YEL}⚠ possible secret in:${NC} $f  ${YEL}(pattern: ${p:0:24}…)${NC}"; fail=1
      fi
    done
  fi
done

echo
if [[ $fail -ne 0 ]]; then
  echo "${RED}SECRET SCAN FAILED — do not commit.${NC} See docs/SECURITY-CHECKLIST.md"
  echo "If a hit is a false positive, DO NOT use --no-verify. Fix it or ask the maintainer."
  exit 1
fi
echo "${GRN}✓ Secret scan clean.${NC}"
