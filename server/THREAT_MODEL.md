# PDF Tools Conversion Server — Threat Model (One-Page Summary)

## 1. Security Posture & Trust Boundaries
Every uploaded file is treated as **hostile, untrusted input** capable of exploiting parser bugs in LibreOffice, Ghostscript, Java/OFDRW, or Python libraries.

```
[Android App] --(HTTPS + Bearer Token + optional SPKI Pin)--> [Caddy Edge TLS]
                                                                    | (internal Docker bridge)
                                                                    v
                                                       [FastAPI API + Validator]
                                                                    | (per-job tmpfs dir, setsid)
                                                                    v
                                              [Isolated Converter Worker (NO network)]
```

## 2. Threats & Implemented Controls

| Threat | Attack Vector | Control Implemented |
|---|---|---|
| **Unauthorized use / Abuse** | Unauthenticated uploads, token guessing | Fail-closed startup (`PUBLIC_MODE=true` requires ≥16-char `API_TOKENS`); constant-time `hmac.compare_digest` across all tokens; per-IP auth failure lockout (`429`); per-token & per-IP sliding-window rate limits; per-token concurrency cap |
| **Traffic Interception (MITM)** | Plaintext uploads on public Wi-Fi | Caddy automatic HTTPS + HSTS; Android enforces `https://` for all non-LAN hosts, warns on LAN `http://`, and supports optional SHA-256 certificate pinning |
| **Hostile Document Parsers / RCE** | Crafted DOC/DOCX/PS/OFD triggering macros, PostScript file ops, or memory corruption | LibreOffice macros & external links disabled via hardened `registrymodifications.xcu`; Ghostscript forced to `-dSAFER -dNOOUTERSAVE`; macro-bearing extensions (`.docm`/`.xlsm`/`.pptm`) and internal `vbaProject.bin` / scripts rejected before invocation; every worker runs as non-root UID `10001`, `read_only: true`, `cap_drop: [ALL]`, `no-new-privileges:true`, default seccomp |
| **SSRF / Data Exfiltration by Malicious Docs** | External image/link/DDE fetches inside Office/HTML/SVG/PS files | `converter` container is attached **only** to `converter-internal` (`internal: true` Docker bridge with zero outbound internet route); proxy env vars cleared; LibreOffice remote link updates disabled |
| **Zip Bombs / Resource Exhaustion (DoS)** | 42.zip renamed to `.docx`, giant uploads, infinite PS loops | Streaming 64 KiB upload directly to disk with hard `MAX_UPLOAD_BYTES` (`413`) and upload timeout (`408`); pre-conversion ZIP inspection capping expanded bytes (`250 MB`), compression ratio (`100x`), and entry count (`2000`); hard job timeout (`120s`) killing the entire POSIX process group (`os.setsid` + `os.killpg(SIGKILL)`); Docker CPU/RAM limits |
| **Path Traversal / Zip-Slip** | Filenames like `../../etc/passwd` or archive entries with `../` | Strict filename sanitizer rejecting `/`, `\`, `..`, and NUL bytes; `Path.resolve().relative_to(work_dir)` confinement check; archive entry traversal check; canonicalized `input.<ext>` filenames |
| **MIME Spoofing** | Malicious binary uploaded with forged `Content-Type` | Client MIME header ignored completely; magic bytes (`%PDF-`, `OLE2`, `PK`, `%!PS`, `{\rtf`) and OOXML/ODF/OFD internal manifests verified before queuing |
| **Data Retention & Privacy Leakage** | Residual documents on disk or sensitive names in logs | Per-job `tmpfs` (RAM-backed) directory; input deleted immediately upon conversion; output deleted immediately after full stream download and hard-reaped after TTL (`10 min`); logs emit **only** `job_id`, `operation`, `size_bucket`, `duration_ms`, `status`, `error_code` (never filenames or content) |

## 3. Residual Risks & Operator Responsibilities
- **Zero-day kernel/container escapes:** Keep Docker Engine, host kernel, and container base images updated regularly (`docker compose pull && docker compose up -d --build`).
- **Operator trust:** Because files are decrypted at Caddy TLS termination to run converters, users should only connect to a conversion server they personally operate or explicitly trust.
- **Ghostscript AGPL-3.0:** Operators offering this server publicly to third parties must satisfy AGPL-3.0 §13 source availability requirements.
