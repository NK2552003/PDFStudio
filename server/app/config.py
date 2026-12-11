"""Environment-backed configuration with fail-closed security defaults."""

from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path
from typing import FrozenSet


def _parse_bool(name: str, default: bool) -> bool:
    raw = os.getenv(name)
    if raw is None:
        return default
    return raw.strip().lower() in {"1", "true", "yes", "on"}


def _parse_int(name: str, default: int, minimum: int = 1) -> int:
    raw = os.getenv(name)
    if raw is None or not raw.strip():
        return default
    value = int(raw.strip())
    if value < minimum:
        raise ValueError(f"{name} must be >= {minimum}, got {value}")
    return value


def _parse_tokens(raw: str | None) -> FrozenSet[str]:
    if not raw:
        return frozenset()
    tokens = [tok.strip() for tok in raw.split(",") if tok.strip()]
    return frozenset(tokens)


@dataclass(frozen=True)
class ServerSettings:
    """Validated runtime settings for the PDF Tools conversion server."""

    host: str = "0.0.0.0"
    port: int = 8080
    public_mode: bool = True
    allow_anonymous: bool = False
    api_tokens: FrozenSet[str] = field(default_factory=frozenset)

    # Resource & safety limits
    max_upload_bytes: int = 50 * 1024 * 1024  # 50 MiB default
    max_pages: int = 300
    job_timeout_seconds: int = 120
    job_ttl_seconds: int = 600  # 10 minutes max retention
    max_concurrency: int = max(1, min(os.cpu_count() or 2, 4))
    max_concurrent_per_token: int = 2
    rate_limit_per_min_token: int = 30
    rate_limit_per_min_ip: int = 60
    auth_fail_limit_per_min_ip: int = 15
    request_body_timeout_seconds: int = 120

    # Zip / decompression-bomb protection (OOXML, ODF, OFD)
    max_unzip_bytes: int = 250 * 1024 * 1024  # 250 MiB expanded ceiling
    max_unzip_ratio: float = 100.0
    max_zip_entries: int = 2000

    # Storage & optional Redis queue
    temp_root: Path = Path("/tmp/pdftools-jobs")
    redis_url: str = ""

    # Tool binary paths (overrideable in tests/containers)
    soffice_bin: str = "soffice"
    gs_bin: str = "gs"
    qpdf_bin: str = "qpdf"
    ofdrw_jar: str = "/opt/ofdrw/ofdrw-cli.jar"
    java_bin: str = "java"

    def validate(self) -> None:
        """Fail closed if public mode is active without configured API tokens."""
        if self.public_mode and not self.api_tokens:
            raise RuntimeError(
                "Refusing to start in PUBLIC_MODE without API_TOKENS. "
                "Set API_TOKENS (comma-separated bearer tokens) or explicitly set "
                "PUBLIC_MODE=false and ALLOW_ANONYMOUS=true for isolated local testing."
            )
        if not self.allow_anonymous and not self.api_tokens:
            raise RuntimeError(
                "Authentication is required unless ALLOW_ANONYMOUS=true is explicitly set. "
                "Configure API_TOKENS before starting the server."
            )
        for token in self.api_tokens:
            if len(token) < 16:
                raise RuntimeError("Each token in API_TOKENS must be at least 16 characters.")

    @classmethod
    def from_env(cls) -> "ServerSettings":
        settings = cls(
            host=os.getenv("SERVER_HOST", "0.0.0.0"),
            port=_parse_int("SERVER_PORT", 8080, minimum=1),
            public_mode=_parse_bool("PUBLIC_MODE", True),
            allow_anonymous=_parse_bool("ALLOW_ANONYMOUS", False),
            api_tokens=_parse_tokens(os.getenv("API_TOKENS")),
            max_upload_bytes=_parse_int("MAX_UPLOAD_BYTES", 50 * 1024 * 1024, minimum=1024),
            max_pages=_parse_int("MAX_PAGES", 300, minimum=1),
            job_timeout_seconds=_parse_int("JOB_TIMEOUT_SECONDS", 120, minimum=5),
            job_ttl_seconds=_parse_int("JOB_TTL_SECONDS", 600, minimum=10),
            max_concurrency=_parse_int(
                "MAX_CONCURRENCY", max(1, min(os.cpu_count() or 2, 4)), minimum=1
            ),
            max_concurrent_per_token=_parse_int("MAX_CONCURRENT_PER_TOKEN", 2, minimum=1),
            rate_limit_per_min_token=_parse_int("RATE_LIMIT_PER_MIN_TOKEN", 30, minimum=1),
            rate_limit_per_min_ip=_parse_int("RATE_LIMIT_PER_MIN_IP", 60, minimum=1),
            auth_fail_limit_per_min_ip=_parse_int("AUTH_FAIL_LIMIT_PER_MIN_IP", 15, minimum=1),
            request_body_timeout_seconds=_parse_int("REQUEST_BODY_TIMEOUT_SECONDS", 120, minimum=5),
            max_unzip_bytes=_parse_int("MAX_UNZIP_BYTES", 250 * 1024 * 1024, minimum=1024 * 1024),
            max_unzip_ratio=float(os.getenv("MAX_UNZIP_RATIO", "100.0")),
            max_zip_entries=_parse_int("MAX_ZIP_ENTRIES", 2000, minimum=10),
            temp_root=Path(os.getenv("TEMP_ROOT", "/tmp/pdftools-jobs")),
            redis_url=os.getenv("REDIS_URL", "").strip(),
            soffice_bin=os.getenv("SOFFICE_BIN", "soffice"),
            gs_bin=os.getenv("GS_BIN", "gs"),
            qpdf_bin=os.getenv("QPDF_BIN", "qpdf"),
            ofdrw_jar=os.getenv("OFDRW_JAR", "/opt/ofdrw/ofdrw-cli.jar"),
            java_bin=os.getenv("JAVA_BIN", "java"),
        )
        settings.validate()
        return settings
