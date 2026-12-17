# Day Zero — Start Here (no coding experience needed)

👋 You've never written code before? **Perfect — you're in the right place.**
This guide takes you from a blank computer to your first working TAK project,
with an AI agent doing the heavy lifting and automatic guardrails keeping you
safe. Read top to bottom. Don't skip the safety parts.

> **The one promise of this repo:** you cannot easily leak a secret or break the
> rules, even by accident. The guardrails are automatic (see §5). Your job is to
> describe what you want; the agent writes the code; the guardrails keep it safe.

Estimated time: **about an hour**, most of it installing tools (downloads are slow).

---

## 1. What you're actually doing (plain English)

- **TAK** is a mapping/situational-awareness app used by responders and teams.
- You'll build a **plugin** — a small add-on that gives TAK a new feature.
- You won't type much code yourself. You'll use an **AI agent** (Claude Code)
  that writes and edits code when you describe what you want.
- This folder (a **template**) gives the agent strict rules and gives you a
  one-command way to start a new project with all the safety built in.

New words (git, repo, SDK, plugin…) are all explained in
[`GLOSSARY.md`](GLOSSARY.md). Keep it open in another tab.

---

## 2. Install your tools (do these in order)

You don't need to understand these yet — just install them. Pick the section for
what you want to build; **everyone does 2.1–2.3**.

### 2.1 Git  *(the "save history" system — required for everything)*
- Windows: download from https://git-scm.com → run installer → click Next on all
  defaults → Finish.
- macOS: open the Terminal app and type `git --version`; if it offers to install
  "Command Line Tools," say yes.

### 2.2 Python 3  *(powers the automatic safety guard — required)*
- Download from https://www.python.org/downloads → install.
- ⚠️ **Windows: on the first installer screen, tick "Add python.exe to PATH"**
  before clicking Install. This matters.
- Check it worked: open a new terminal and type `python3 --version` (Windows: try
  `python --version` too). You should see `Python 3.x.x`.

### 2.3 Claude Code  *(your AI coding agent — required)*
- Install the Claude desktop app (or the Claude Code CLI). Sign in.
- This is the tool you'll actually "talk to" to build things.

### 2.4 For an **ATAK** (Android) plugin
- **Android Studio** — https://developer.android.com/studio → install with
  defaults. This is the big one (several GB).
- **The ATAK-CIV SDK** — download from the **TAK Product Center** (ask your team
  for access). Save the unzipped folder somewhere easy like `C:\TAK\ATAK-SDK`.
  ⚠️ **Never put the SDK inside a project folder or on GitHub** — it's not
  allowed to be shared.

### 2.5 For a **WinTAK** (Windows) plugin
- **Visual Studio** (the Community edition is free) —
  https://visualstudio.microsoft.com → during install, check the **".NET desktop
  development"** workload.
- **The WinTAK SDK** — from the TAK Product Center. Same rule: keep it out of the
  project and off GitHub.

### 2.6 For a **WebTAK / CloudTAK** (browser) plugin
- **Node.js** (LTS version) — https://nodejs.org → install with defaults.

---

## 3. Get this template onto your computer

1. Open the terminal (Windows: "Terminal" or "Git Bash"; macOS: "Terminal").
2. Go to where you keep projects, e.g.:
   ```
   cd "path/to/your/projects/folder"
   ```
3. Download the template:
   ```
   git clone https://github.com/jpat-12/TAK-Template-AgentWorkspace.git
   ```
   (If your team gave you a different link, use that one.)

Don't worry about what `clone` means — it just copies the template to your
machine. Details in the [glossary](GLOSSARY.md).

---

## 4. Start your first project (one command)

From inside the template folder, run the starter. It asks you a few simple
questions and sets everything up for you.

- **Windows (PowerShell):**
  ```powershell
  pwsh scripts/new-tak-project.ps1
  ```
- **macOS / Linux / Git Bash:**
  ```bash
  bash scripts/new-tak-project.sh
  ```

It will ask:
1. **What are you building?** (ATAK / WinTAK / WebTAK / Infra) — pick a number.
2. **A short name** for your feature, like `QuickNote` — it checks the name
   follows the team's naming rules and tells you the final repo name.

When it finishes, you'll have a brand-new project folder that already contains:
the right ignore rules, the agent's instructions, a safe example config, and the
automatic guardrails — all wired up. **You didn't have to copy anything by hand.**

---

## 5. The guardrails (why you can relax)

This setup protects you automatically. You don't have to remember any of it:

- 🛑 **The agent is blocked** from committing or pushing if a secret is detected,
  from reading your secret files, and from risky commands — even if you or it
  tries. (This is the `agent-guard` in `scripts/`, wired into `.claude/`.)
- 🧹 **A safety scan runs automatically** every time you save to history (commit),
  and again on GitHub.
- 🙈 **Secrets and SDKs are ignored by default** — they can't be added to history
  even if they're sitting in your folder.

If a guardrail stops you, it will tell you *why* in plain language and point you
to [`SECURITY-CHECKLIST.md`](SECURITY-CHECKLIST.md). **A block is the system
working, not you failing.** Don't try to disable it — ask your team instead.

The three things that must **never** go onto GitHub:
1. **Secrets** — passwords, keys, certificates, `.env` files, `.har` files.
2. **SDKs** — the ATAK/WinTAK SDK you downloaded (not allowed to be shared).
3. **Real mission data** — real coordinates, callsigns, frequencies. Use made-up
   test data.

---

## 6. Build something (talking to the agent)

Open your new project folder in Claude Code and just describe what you want, in
plain English. Good first asks:

- *"Explain what the files in this project do, simply."*
- *"Add a button to the plugin that shows a message when tapped. Walk me through it."*
- *"I want to show a marker on the map at a test coordinate. How do we start?"*

Tips for working with the agent (full version in
[`AGENT-PLAYBOOK.md`](AGENT-PLAYBOOK.md)):
- Ask for **small steps** and have it **explain as it goes**.
- Before it saves (commits), ask it to **show you what changed** and explain it.
- If you don't understand a word, ask: *"what does that mean?"* — that's normal.

---

## 7. When you get stuck

- Something broke or a command failed → [`TROUBLESHOOTING.md`](TROUBLESHOOTING.md)
- A word you don't know → [`GLOSSARY.md`](GLOSSARY.md)
- A guardrail blocked you → [`SECURITY-CHECKLIST.md`](SECURITY-CHECKLIST.md),
  then ask your team.
- Still stuck → ask the agent *"I'm stuck on X, what are my options?"* or ask a
  teammate. Being stuck is part of learning, not a problem.

---

**You're ready.** Install the tools (§2), clone the template (§3), run the
starter (§4), and start describing what you want (§6). The guardrails have your
back.
