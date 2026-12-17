#!/usr/bin/env python3
"""
agent-guard.py — automatic safety guard for AI agents in TAK repos.

Wired into .claude/settings.json as a PreToolUse hook. It reads the pending tool
call from stdin (JSON) and BLOCKS unsafe actions before they run:

  * reading secret files (.env, keystores, certs, .har, local.properties, ...)
  * editing/creating files in secret locations
  * git bypasses (--no-verify), blind staging (git add . / -A), force pushes
  * piping the web into a shell (curl ... | bash) and similar remote-exec
  * reading secret files via cat/type/Get-Content/etc.

Blocking = exit code 2 with a plain-language reason on stderr (Claude Code shows
that reason to the agent). Allowing = exit code 0. The guard fails OPEN on its
own internal errors so it never bricks the agent, but it blocks on every match.

This is enforcement the agent cannot talk its way past — the point of a template
"for someone who hasn't coded." Do not weaken it to make something pass; see
SECURITY.md.
"""
import sys, json, re, os

# --- what counts as a secret/SDK path (never read, edit, or create) ----------
SECRET_PATH = re.compile(
    r"""(?ix)
    ( \.env($|\.) | /\.env$ | ^\.env($|\.)          # .env and .env.*
    | \.jks$ | \.keystore$ | android_keystore$
    | \.p12$ | \.pfx$ | \.pem$ | \.key$ | \.snk$ | \.cer$ | \.crt$
    | \.har$ | \.pcap$ | \.pcapng$ | \.dmp$
    | local\.properties$
    | appsettings\.local\.json$ | local\.settings\.json$
    | secrets\.properties$ | signing\.properties$ | release\.properties$
    | credentials\.json$ | token\.json$
    | CoreConfig\.xml$
    | (^|/)main\.jar$ | atak-gradle-takdev\.jar$     # license-restricted SDK
    )
    """,
)
# Allow the committed placeholder siblings.
EXAMPLE_OK = re.compile(r"(?i)\.example($|\.)|/.*example.*\.(json|properties|env)$")

def is_secret_path(p: str) -> bool:
    if not p:
        return False
    p = p.replace("\\", "/")
    if EXAMPLE_OK.search(p):
        return False
    return bool(SECRET_PATH.search(p))

# --- dangerous shell command patterns ----------------------------------------
DANGER = [
    (re.compile(r"--no-verify\b"),
     "That command uses --no-verify, which skips the safety checks. Never bypass them."),
    (re.compile(r"\bgit\s+add\s+(-A\b|--all\b|\.(\s|$))"),
     "Blind staging (git add . / -A) can sweep in secrets or SDKs. Stage files explicitly: git add <file>."),
    (re.compile(r"\bgit\s+push\b.*(--force\b|(^|\s)-f(\s|$)|--force-with-lease\b|(\s|:)\+)"),
     "Force-pushing can destroy history. Not allowed here - ask a human if you truly need it."),
    (re.compile(r"(?i)\b(curl|wget|iwr|invoke-webrequest)\b[^\n|]*\|\s*(sudo\s+)?(sh|bash|zsh|python|python3|node|iex|invoke-expression)\b"),
     "Piping the internet straight into a shell is a code-execution risk. Download, inspect, then run deliberately."),
    (re.compile(r"(?i)\|\s*(iex|invoke-expression)\b"),
     "Piping into Invoke-Expression runs untrusted code. Not allowed."),
    (re.compile(r"(?i)\b(cat|type|less|more|head|tail|get-content|gc)\b[^\n]*"
                r"(\.env|\.jks|\.keystore|\.p12|\.pfx|\.pem|\.key|\.har|local\.properties|appsettings\.local\.json|credentials\.json|CoreConfig\.xml)"),
     "That reads a secret file. Secrets must never be opened by the agent — point to the gitignored local file instead."),
]

HELP = "  See SECURITY.md and docs/SECURITY-CHECKLIST.md. A block means the guard is working."

def block(reason: str):
    sys.stderr.write("BLOCKED by agent-guard: " + reason + "\n" + HELP + "\n")
    sys.exit(2)

def main():
    raw = sys.stdin.read()
    try:
        data = json.loads(raw) if raw.strip() else {}
    except Exception:
        # Don't brick the agent on a parse hiccup; allow and move on.
        sys.exit(0)

    tool = data.get("tool_name", "")
    ti = data.get("tool_input", {}) or {}

    # File-touching tools: block secret/SDK paths.
    if tool in ("Read", "Edit", "Write", "NotebookEdit"):
        for key in ("file_path", "notebook_path", "path"):
            if is_secret_path(str(ti.get(key, ""))):
                block(f"'{ti.get(key)}' is a secret or license-restricted file. The agent must not read or write it.")

    # Shell commands: block dangerous patterns.
    if tool == "Bash":
        cmd = str(ti.get("command", ""))
        for pattern, reason in DANGER:
            if pattern.search(cmd):
                block(reason)

    sys.exit(0)

if __name__ == "__main__":
    main()
