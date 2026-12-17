<#
=============================================================================
  preflight-secret-scan.ps1 — block TAK secrets & SDKs before they reach git.
  Usage:
    pwsh scripts/preflight-secret-scan.ps1          # scan STAGED files
    pwsh scripts/preflight-secret-scan.ps1 -All     # scan tracked + untracked
  Exit 0 = clean, 1 = findings. Run manually or as a pre-commit hook.
  Lightweight net; use gitleaks (CI) for deep history scans.
=============================================================================
#>
param([switch]$All)
$ErrorActionPreference = 'Stop'
$fail = $false

if ($All) {
  $files = git ls-files --cached --others --exclude-standard
} else {
  $files = git diff --cached --name-only --diff-filter=ACM
}
if (-not $files) { Write-Host "No files to scan." -ForegroundColor Green; exit 0 }

$forbiddenExt  = '\.(jks|keystore|p12|pfx|pem|key|snk|cer|crt|har|pcap|pcapng|dmp|wpk|apk|nupkg)$'
$forbiddenName = '(^|/)(android_keystore|local\.properties|appsettings\.local\.json|local\.settings\.json|\.env|secrets\.properties|signing\.properties|release\.properties|credentials\.json|token\.json|CoreConfig\.xml|main\.jar|atak-gradle-takdev\.jar)$'

$patterns = @(
  'PRIVATE KEY-----',
  'AKIA[0-9A-Z]{16}',
  'xox[baprs]-[0-9A-Za-z-]{10,}',
  'gh[pousr]_[0-9A-Za-z]{30,}',
  'eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.',
  '(?i)(password|passwd|pwd|secret|token|api[_-]?key)\s*[:=]\s*["''][^"'' ]{6,}'
)

foreach ($f in $files) {
  if ([string]::IsNullOrWhiteSpace($f)) { continue }
  $fslash = $f -replace '\\','/'
  if ($fslash -match $forbiddenExt) { Write-Host "X forbidden file type: $f" -ForegroundColor Red; $fail = $true }
  if ($fslash -match $forbiddenName) {
    if ($fslash -notmatch '\.example') { Write-Host "X forbidden file: $f" -ForegroundColor Red; $fail = $true }
  }
}

foreach ($f in $files) {
  if ([string]::IsNullOrWhiteSpace($f) -or -not (Test-Path $f)) { continue }
  if ($f -match '\.example|SECURITY|preflight-secret-scan|\.md$') { continue }
  try { $content = Get-Content -Raw -ErrorAction Stop $f } catch { continue }
  if ($content -match "\0") { continue }  # skip binary
  foreach ($p in $patterns) {
    if ($content -match $p) {
      Write-Host "! possible secret in: $f (pattern: $($p.Substring(0,[Math]::Min(24,$p.Length)))...)" -ForegroundColor Yellow
      $fail = $true
    }
  }
}

Write-Host ""
if ($fail) {
  Write-Host "SECRET SCAN FAILED - do not commit. See docs/SECURITY-CHECKLIST.md" -ForegroundColor Red
  Write-Host "If a hit is a false positive, DO NOT use --no-verify. Fix it or ask the maintainer."
  exit 1
}
Write-Host "Secret scan clean." -ForegroundColor Green
