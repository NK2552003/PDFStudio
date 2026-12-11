# PDF Tools — Optional Self-Hosted Conversion Server

> **Important:** The Android app works **100% offline** for 122 of 126 tools without this server. Deploy this server **only** if you need Microsoft Publisher (`.pub`), PostScript (`.ps`/`.eps`), OFD (`.ofd`), or opt-in high-fidelity desktop LibreOffice/qpdf/Ghostscript conversions.

---

## Supported Operations & Engine Licenses

| Operation | Accepted Inputs | Engine | License | Network Service Note |
|---|---|---|---|---|
| `office_to_pdf` | `doc`, `docx`, `xls`, `xlsx`, `ppt`, `pptx`, `odt`, `ods`, `odp`, `odg`, `rtf`, `pub`, `wps` | LibreOffice headless | **MPL-2.0** | File-level copyleft only; no network disclosure obligation |
| `ps_to_pdf` | `ps`, `eps` | Ghostscript (`gs -dSAFER`) | **AGPL-3.0** | **AGPL-3.0 §13**: offering as a public network service requires source availability; private personal self-hosting has no third-party network distribution |
| `ofd_to_pdf` | `ofd` | OFDRW Converter CLI (Java 17) | **Apache-2.0** | Permissive |
| `pdf_to_docx` | `pdf` | LibreOffice Writer PDF import | **MPL-2.0** | Chosen over PyMuPDF/`pdf2docx` to avoid AGPL copyleft on Office export |
| `pdf_to_xlsx` | `pdf` | `pdfplumber` + `openpyxl` | **MIT** | Permissive |
| `pdf_to_pptx` | `pdf` | LibreOffice Impress PDF import | **MPL-2.0** | File-level copyleft only |
| `pdf_linearize` | `pdf` | `qpdf --linearize` | **Apache-2.0** | Permissive; produces true byte-range linearized PDFs |
| `pdf_to_pdfa` | `pdf` | Ghostscript (`-dPDFA=1/2/3`) | **AGPL-3.0** | See Ghostscript AGPL-3.0 note above |
| `pdf_repair` | `pdf` | `qpdf` structural repair | **Apache-2.0** | Permissive |

---

## Quick Start (Local / LAN)

```bash
cd server
cp .env.example .env
# Generate a strong 64-hex-char bearer token
make token
# Put the token in .env under API_TOKENS=... and set SERVER_DOMAIN=localhost (or your domain)
mkdir -p custom-fonts
docker compose up -d --build
```

Verify health and capabilities:
```bash
curl -fsS https://convert.example.com/v1/health
curl -fsS -H "Authorization: Bearer YOUR_TOKEN" https://convert.example.com/v1/capabilities
```

---

## Deploying to a Small VPS (Hetzner / DigitalOcean / Linode)

1. Provision a **2 vCPU / 4 GB RAM** Linux VPS (Ubuntu 24.04 or Debian 12).
2. Point an `A` / `AAAA` DNS record (e.g., `convert.yourdomain.com`) to the VPS IP.
3. Open only ports **80/tcp** and **443/tcp** (plus SSH 22). Do **not** expose port `8080`.
4. Install Docker Engine + Compose plugin, clone the repo, `cd server`, create `.env` with `SERVER_DOMAIN` and a random `API_TOKENS` value, and run `docker compose up -d`.
5. Caddy automatically obtains and renews a Let's Encrypt TLS certificate and enforces HTTPS + HSTS.

## Deploying to a Cloud Container Service (Cloud Run / Fly.io / ECS)

- Build and push `server/Dockerfile` to your container registry.
- Configure **2 vCPU / 4 GB RAM**, concurrency `2`–`4`, request timeout `180s`, ephemeral `/tmp/pdftools-jobs` storage (≥ 1 GB), and `API_TOKENS` from your cloud secret manager.
- Terminate TLS at the cloud load balancer; disable public unauthenticated access (`PUBLIC_MODE=true`).
- Note: Scale-to-zero containers incur ~3–5 s cold start when LibreOffice initializes its first profile.

---

## Token Management

- Generate tokens with `make token` (`secrets.token_hex(32)`).
- Rotate with zero downtime by comma-separating old and new tokens in `API_TOKENS=old_token,new_token`, updating devices, then removing `old_token` and restarting.
- Tokens are verified in constant time (`hmac.compare_digest`). The server **refuses to start** in `PUBLIC_MODE=true` without at least one token (≥ 16 chars).

## Custom Fonts

Pre-installed fonts include **Noto** (Latin, Devanagari, Arabic, CJK), **Liberation**, **DejaVu**, and **Crosextra** (Carlito/Caladea metric-compatible substitutes for Calibri/Cambria).
To add proprietary/corporate fonts:
1. Drop `.ttf` / `.otf` files into `server/custom-fonts/`.
2. Restart the container (`docker compose restart converter`). Fontconfig reads the read-only mount automatically.

## Upgrades & Backups

- **Backups:** **None required.** The server is 100% stateless; jobs live strictly in `tmpfs` and are wiped immediately after download or after `JOB_TTL_SECONDS` (default 10 min). Keep only your `.env` token and `custom-fonts/`.
- **Upgrades:** `git pull && docker compose up -d --build`.

## Cost & Capacity Estimate Guide

| Concurrent Jobs | Recommended vCPU | Recommended RAM | Typical Monthly VPS Cost |
|---|---|---|---|
| 1–2 (personal / family) | 2 vCPU | 4 GB | ~$5–$8 / mo |
| 4 (small team) | 4 vCPU | 8 GB | ~$15–$24 / mo |
| 8+ (department) | 8 vCPU | 16 GB | ~$40–$60 / mo |

*Rule of thumb:* budget **~0.8–1.0 vCPU and ~700–1000 MB RAM per concurrent LibreOffice worker**, and **~150–250 MB RAM per Ghostscript/qpdf worker**. Leave `MAX_CONCURRENCY=2` on a 2 vCPU / 4 GB box.
