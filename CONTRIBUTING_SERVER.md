# Self-Hosted Conversion Server Guide

Over 96% of PDF Tools features (122 of 126 tools) run **100% offline on your Android device**. An optional, self-hostable Docker conversion server is included in [`server/`](server/) for:

- **SERVER-only formats:** Microsoft Publisher (`.pub`), PostScript (`.ps`/`.eps`), and OFD (`.ofd`).
- **Opt-in "High quality (server)" / "Retry with server" upgrades:** desktop LibreOffice headless Office/ODF/RTF → PDF, PDF → DOCX/XLSX/PPTX, `qpdf` byte-range linearization & structural repair, and Ghostscript PDF/A conversion.

## Full Documentation
- **Setup, Docker Compose, VPS/Cloud Deployment, Fonts & Cost Guide:** [`server/README.md`](server/README.md)
- **One-Page Security Threat Model:** [`server/THREAT_MODEL.md`](server/THREAT_MODEL.md)
- **User-Facing Privacy Statement:** [`server/PRIVACY_STATEMENT.md`](server/PRIVACY_STATEMENT.md)

## Versioned `/v1` API Summary
- `GET /v1/health` — liveness & version check.
- `GET /v1/capabilities` — authenticated discovery of supported operations, limits, and engine licenses (used by **Test connection** in Android Settings).
- `POST /v1/jobs` — streaming `multipart/form-data` upload (`operation`, `options` JSON, `file`) returning `202` with `job_id`.
- `GET /v1/jobs/{id}` — job status (`queued`, `running`, `done`, `failed`, `cancelled`), progress, and error code.
- `GET /v1/jobs/{id}/result` — streaming output download with HTTP `Range` support; deletes server temp files immediately upon completion.
- `DELETE /v1/jobs/{id}` — cancels active converter process group and deletes temp files.
