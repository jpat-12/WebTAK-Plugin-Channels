#!/usr/bin/env bash
# Install the pre-commit secret scan as a git hook. Run once per clone.
#   bash scripts/install-hooks.sh
set -euo pipefail
root="$(git rev-parse --show-toplevel)"
hook="$root/.git/hooks/pre-commit"
cat > "$hook" <<'EOF'
#!/usr/bin/env bash
# Auto-installed by scripts/install-hooks.sh — runs the TAK secret scan.
exec bash "$(git rev-parse --show-toplevel)/scripts/preflight-secret-scan.sh"
EOF
chmod +x "$hook"
echo "✓ Installed pre-commit secret scan at .git/hooks/pre-commit"
echo "  It runs scripts/preflight-secret-scan.sh on every commit."
echo "  Do NOT bypass it with --no-verify."
