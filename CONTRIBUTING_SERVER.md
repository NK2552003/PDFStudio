# Self-Hosted Conversion Server Guide

Over 95% of PDF Tools features run **100% offline on your Android device**. Only a small set of specialized desktop formats require an optional self-hosted conversion server:

- **PUB to PDF** (Microsoft Publisher — via LibreOffice)
- **PS to PDF** (PostScript — via Ghostscript)
- **OFD to PDF** (Open Fixed-layout Document — via `ofd2pdf` / server tool)
- **Optional high-fidelity Office round-trips** (complex Word/PowerPoint/Excel layouts where desktop LibreOffice surpasses mobile Apache POI fidelity)

## Expected Server Endpoints
Configure your server base URL in **Settings > Conversion server** (HTTPS strongly recommended).

1. **Health Check**:
   - `GET /health` -> HTTP `200 OK` (JSON or plain text, e.g. `{"status":"ok","engines":["libreoffice","ghostscript"]}`)
   - Used by the **Test connection** button in Settings.

2. **Convert Endpoint**:
   - `POST /convert` (`multipart/form-data`)
   - Form fields:
     - `file`: uploaded source document binary
     - `sourceFormat`: lowercase extension (e.g., `pub`, `ps`, `ofd`, `docx`)
     - `targetFormat`: lowercase target extension (e.g., `pdf`, `docx`, `xlsx`, `pptx`)
   - Response: HTTP `200 OK` with the converted binary body and matching `Content-Type`.

## Security Recommendations
- Always terminate TLS (HTTPS) in front of your server (e.g., Caddy, Nginx, or Tailscale). Android's `network_security_config.xml` blocks cleartext HTTP by default.
- Delete temporary uploaded files immediately after returning the HTTP response.
- Restrict access to your private LAN/VPN or protect the endpoint behind a reverse-proxy authentication token.
