# CLAUDE.md — InfraTAK (TAK Server / Authentik / Web / IaC)

> Stack-specific agent rules. Read the repo-root `CLAUDE.md` and `SECURITY.md`
> first — those always apply. **Infra repos are the highest-risk for secret
> leaks.** Be maximally cautious.

## Scope
TAK Server deployment config, Authentik identity, restreamers, QR enrollment,
reverse proxies, Docker/Compose, and web front-ends (WebTAK/CloudTAK).

## The #1 rule here
**Secrets, certs, and real endpoints never enter git.** TAK Server
`CoreConfig.xml`, truststores, client certs, Authentik secrets, DB strings,
Terraform state, and `*.tfvars` are all sensitive. Commit only `*.example`
versions with placeholders.

## Setup (per machine/deployment)
1. Copy `.env.example` → `.env` (gitignored); fill in real endpoints/creds.
2. Keep all certs/keystores in a path **outside** the repo.
3. Use secrets managers / GitHub Actions encrypted secrets for CI — never inline
   secrets in YAML.

## Do / Don't for the agent
- ✅ Parameterize everything deployment-specific; provide `.example` files.
- ✅ Keep TLS/cert validation ON; TAK Server uses mutual-TLS enrollment.
- ✅ Treat QR codes / enrollment payloads as secrets — they embed endpoints and
  sometimes tokens.
- ❌ Don't commit `CoreConfig.xml`, truststores, `.pem`/`.key`/`.p12`/`.pfx`,
  `.env`, `*.tfstate`, `*.tfvars`, `docker-compose.override.yml`, or DB dumps.
- ❌ Don't disable cert validation or downgrade TLS to "make it work."
- ❌ Don't paste real server URLs/IPs into committed files or issues.
- ❌ Don't run `curl … | bash`, apply untrusted IaC, or pull unpinned images
  without asking.

## Before every commit
Run the secret-scan preflight and review the staged diff carefully. On infra
repos, when unsure whether something is sensitive — **it is.** Ask.
