<#
  Install the pre-commit secret scan as a git hook. Run once per clone.
    pwsh scripts/install-hooks.ps1
#>
$ErrorActionPreference = 'Stop'
$root = (git rev-parse --show-toplevel).Trim()
$hookPath = Join-Path $root ".git/hooks/pre-commit"

# Git on Windows runs hooks via its bundled bash; a bash shim works cross-platform.
$hook = @'
#!/usr/bin/env bash
# Auto-installed by scripts/install-hooks.ps1 — runs the TAK secret scan.
root="$(git rev-parse --show-toplevel)"
if command -v pwsh >/dev/null 2>&1; then
  exec pwsh "$root/scripts/preflight-secret-scan.ps1"
else
  exec bash "$root/scripts/preflight-secret-scan.sh"
fi
'@
Set-Content -Path $hookPath -Value $hook -Encoding utf8 -NoNewline
Write-Host "Installed pre-commit secret scan at .git/hooks/pre-commit" -ForegroundColor Green
Write-Host "  It runs the TAK secret scan on every commit. Do NOT bypass with --no-verify."
