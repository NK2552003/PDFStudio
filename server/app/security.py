"""Authentication, rate limiting, path confinement, magic-byte & zip-bomb validation."""

from __future__ import annotations

import hmac
import re
import threading
import time
import zipfile
from collections import deque
from dataclasses import dataclass
from pathlib import Path
from typing import Deque, Dict, Iterable, Optional, Set, Tuple


class SecurityError(Exception):
    """Typed security rejection carrying HTTP status and safe machine error code."""

    def __init__(self, status_code: int, code: str, message: str, retry_after: Optional[int] = None):
        super().__init__(message)
        self.status_code = status_code
        self.code = code
        self.message = message
        self.retry_after = retry_after


# Supported operations and their allowed input extensions
OPERATION_ALLOWED_EXTENSIONS: Dict[str, Set[str]] = {
    "office_to_pdf": {
        "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "odt", "ods", "odp", "odg", "rtf", "pub", "wps",
    },
    "ps_to_pdf": {"ps", "eps"},
    "ofd_to_pdf": {"ofd"},
    "pdf_to_docx": {"pdf"},
    "pdf_to_xlsx": {"pdf"},
    "pdf_to_pptx": {"pdf"},
    "pdf_linearize": {"pdf"},
    "pdf_to_pdfa": {"pdf"},
    "pdf_repair": {"pdf"},
}

OPERATION_OUTPUT_EXTENSION: Dict[str, str] = {
    "office_to_pdf": "pdf",
    "ps_to_pdf": "pdf",
    "ofd_to_pdf": "pdf",
    "pdf_to_docx": "docx",
    "pdf_to_xlsx": "xlsx",
    "pdf_to_pptx": "pptx",
    "pdf_linearize": "pdf",
    "pdf_to_pdfa": "pdf",
    "pdf_repair": "pdf",
}

OPERATION_OUTPUT_MIME: Dict[str, str] = {
    "office_to_pdf": "application/pdf",
    "ps_to_pdf": "application/pdf",
    "ofd_to_pdf": "application/pdf",
    "pdf_to_docx": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "pdf_to_xlsx": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "pdf_to_pptx": "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "pdf_linearize": "application/pdf",
    "pdf_to_pdfa": "application/pdf",
    "pdf_repair": "application/pdf",
}

# Macro-enabled extensions are always rejected as hostile input
BLOCKED_MACRO_EXTENSIONS: Set[str] = {
    "docm", "xlsm", "pptm", "dotm", "xltm", "potm", "ppam", "xlam",
    "exe", "dll", "sh", "bat", "cmd", "js", "vbs", "scr",
}

OLE2_MAGIC = b"\xD0\xCF\x11\xE0\xA1\xB1\x1A\xE1"
ZIP_MAGICS = (b"PK\x03\x04", b"PK\x05\x06", b"PK\x07\x08")
EPS_BINARY_MAGIC = b"\xC5\xD0\xD3\xC6"
PDF_MAGIC = b"%PDF-"
RTF_MAGIC = b"{\\rtf"

OLE2_EXTENSIONS = {"doc", "xls", "ppt", "pub", "wps"}
ZIP_CONTAINER_EXTENSIONS = {"docx", "xlsx", "pptx", "odt", "ods", "odp", "odg", "ofd"}

_SAFE_NAME_RE = re.compile(r"[^A-Za-z0-9._-]+")


def verify_bearer_token(
    authorization_header: Optional[str],
    valid_tokens: Iterable[str],
    allow_anonymous: bool = False,
) -> str:
    """Validate Bearer token using constant-time comparison against all valid tokens."""
    tokens = list(valid_tokens)
    if allow_anonymous and not tokens:
        return "anonymous"

    if not authorization_header:
        raise SecurityError(401, "AUTH_MISSING", "Missing Authorization Bearer token.")

    parts = authorization_header.strip().split(" ", 1)
    if len(parts) != 2 or parts[0].lower() != "bearer" or not parts[1].strip():
        raise SecurityError(401, "AUTH_INVALID_FORMAT", "Authorization header must use Bearer scheme.")

    provided = parts[1].strip().encode("utf-8")
    matched_id: Optional[str] = None
    # Always compare against every configured token to avoid timing leakage on token count/position
    for idx, candidate in enumerate(tokens):
        if hmac.compare_digest(provided, candidate.encode("utf-8")):
            matched_id = f"token_{idx}"

    if matched_id is None:
        raise SecurityError(401, "AUTH_INVALID", "Invalid API token.")
    return matched_id


class SlidingWindowRateLimiter:
    """Thread-safe per-key sliding-window limiter (default 60s window)."""

    def __init__(self, window_seconds: float = 60.0):
        self._window = window_seconds
        self._buckets: Dict[str, Deque[float]] = {}
        self._lock = threading.Lock()

    def check_and_record(self, key: str, limit: int, now: Optional[float] = None) -> Tuple[bool, int]:
        ts = time.monotonic() if now is None else now
        cutoff = ts - self._window
        with self._lock:
            q = self._buckets.setdefault(key, deque())
            while q and q[0] <= cutoff:
                q.popleft()
            if len(q) >= limit:
                retry_after = max(1, int(self._window - (ts - q[0])) + 1)
                return False, retry_after
            q.append(ts)
            return True, 0

    def is_limited(self, key: str, limit: int, now: Optional[float] = None) -> Tuple[bool, int]:
        ts = time.monotonic() if now is None else now
        cutoff = ts - self._window
        with self._lock:
            q = self._buckets.get(key)
            if not q:
                return False, 0
            while q and q[0] <= cutoff:
                q.popleft()
            if len(q) >= limit:
                retry_after = max(1, int(self._window - (ts - q[0])) + 1)
                return True, retry_after
            return False, 0


def sanitize_filename(raw_name: str, fallback_ext: str = "bin") -> Tuple[str, str]:
    """
    Strip directory traversal, control chars, and unsafe characters.
    Returns (safe_basename, lowercase_extension_without_dot).
    """
    if not raw_name or "\x00" in raw_name:
        raise SecurityError(400, "INVALID_FILENAME", "Filename contains invalid characters.")

    if ".." in raw_name or "/" in raw_name or "\\" in raw_name:
        raise SecurityError(400, "PATH_TRAVERSAL", "Path separators and traversal sequences are not allowed.")

    cleaned = _SAFE_NAME_RE.sub("_", raw_name.strip()).strip("._")
    if not cleaned:
        cleaned = f"upload.{fallback_ext}"

    if "." not in cleaned:
        raise SecurityError(400, "MISSING_EXTENSION", "Uploaded file must include a valid file extension.")

    stem, ext = cleaned.rsplit(".", 1)
    ext = ext.lower()
    if ext in BLOCKED_MACRO_EXTENSIONS:
        raise SecurityError(
            415,
            "MACRO_OR_EXECUTABLE_BLOCKED",
            f"Macro-enabled or executable file type '.{ext}' is blocked for security.",
        )
    safe_stem = (stem[:80] or "input").strip("._") or "input"
    return f"{safe_stem}.{ext}", ext


def ensure_confined_path(base_dir: Path, target_path: Path) -> Path:
    """Verify target_path stays strictly inside base_dir after symlink/relative resolution."""
    resolved_base = base_dir.resolve()
    resolved_target = target_path.resolve()
    try:
        resolved_target.relative_to(resolved_base)
    except ValueError as exc:
        raise SecurityError(400, "PATH_ESCAPE", "Resolved path escapes job sandbox.") from exc
    if resolved_target == resolved_base:
        raise SecurityError(400, "PATH_ESCAPE", "Resolved path must reference a file inside the sandbox.")
    return resolved_target


@dataclass(frozen=True)
class ValidatedInput:
    safe_name: str
    extension: str
    size_bytes: int


def validate_operation_and_file(
    operation: str,
    file_path: Path,
    original_filename: str,
    max_upload_bytes: int,
    max_unzip_bytes: int,
    max_unzip_ratio: float,
    max_zip_entries: int,
) -> ValidatedInput:
    """
    Validate operation, filename, size, magic bytes, container integrity,
    zip-bomb thresholds, and embedded VBA macros. Never trusts client MIME headers.
    """
    if operation not in OPERATION_ALLOWED_EXTENSIONS:
        raise SecurityError(400, "UNSUPPORTED_OPERATION", f"Unsupported operation '{operation}'.")

    safe_name, ext = sanitize_filename(original_filename)
    if ext not in OPERATION_ALLOWED_EXTENSIONS[operation]:
        raise SecurityError(
            415,
            "EXTENSION_OPERATION_MISMATCH",
            f"Extension '.{ext}' is not accepted for operation '{operation}'.",
        )

    if not file_path.exists() or not file_path.is_file():
        raise SecurityError(400, "EMPTY_UPLOAD", "Uploaded file is missing.")

    size_bytes = file_path.stat().st_size
    if size_bytes <= 0:
        raise SecurityError(400, "EMPTY_UPLOAD", "Uploaded file is empty (0 bytes).")
    if size_bytes > max_upload_bytes:
        raise SecurityError(
            413,
            "FILE_TOO_LARGE",
            f"File exceeds maximum allowed size of {max_upload_bytes // (1024 * 1024)} MB.",
        )

    with file_path.open("rb") as fh:
        header = fh.read(1024)

    _validate_magic_bytes(ext, header)

    if ext in ZIP_CONTAINER_EXTENSIONS:
        _inspect_zip_container(
            file_path=file_path,
            ext=ext,
            compressed_file_size=size_bytes,
            max_unzip_bytes=max_unzip_bytes,
            max_unzip_ratio=max_unzip_ratio,
            max_zip_entries=max_zip_entries,
        )

    return ValidatedInput(safe_name=safe_name, extension=ext, size_bytes=size_bytes)


def _validate_magic_bytes(ext: str, header: bytes) -> None:
    if ext == "pdf":
        if PDF_MAGIC not in header:
            raise SecurityError(415, "MAGIC_MISMATCH", "File content does not match PDF signature.")
        return

    if ext == "rtf":
        if not header.lstrip().startswith(RTF_MAGIC):
            raise SecurityError(415, "MAGIC_MISMATCH", "File content does not match RTF signature.")
        return

    if ext in {"ps", "eps"}:
        stripped = header.lstrip()
        if not (stripped.startswith(b"%!") or header.startswith(EPS_BINARY_MAGIC)):
            raise SecurityError(415, "MAGIC_MISMATCH", "File content does not match PostScript/EPS signature.")
        return

    if ext in OLE2_EXTENSIONS:
        if header.startswith(OLE2_MAGIC):
            return
        if ext == "wps" and header.startswith(ZIP_MAGICS):
            return
        raise SecurityError(415, "MAGIC_MISMATCH", f"File content does not match legacy '.{ext}' signature.")

    if ext in ZIP_CONTAINER_EXTENSIONS:
        if not header.startswith(ZIP_MAGICS):
            raise SecurityError(415, "MAGIC_MISMATCH", f"File content does not match '.{ext}' container signature.")
        return

    raise SecurityError(415, "MAGIC_MISMATCH", f"Unable to verify file signature for '.{ext}'.")


def _inspect_zip_container(
    file_path: Path,
    ext: str,
    compressed_file_size: int,
    max_unzip_bytes: int,
    max_unzip_ratio: float,
    max_zip_entries: int,
) -> None:
    """Guard against zip bombs, zip-slip entry paths, wrong container types, and VBA macros."""
    try:
        zf = zipfile.ZipFile(file_path, "r")
    except zipfile.BadZipFile as exc:
        raise SecurityError(415, "CORRUPT_ARCHIVE", f"Invalid or corrupted '.{ext}' archive.") from exc

    with zf:
        infos = zf.infolist()
        if len(infos) == 0:
            raise SecurityError(415, "CORRUPT_ARCHIVE", "Archive contains no entries.")
        if len(infos) > max_zip_entries:
            raise SecurityError(
                413,
                "ZIP_BOMB_ENTRIES",
                f"Archive exceeds maximum entry count ({max_zip_entries}).",
            )

        total_uncompressed = 0
        names: Set[str] = set()
        for info in infos:
            name = info.filename
            names.add(name)
            norm_lower = name.lower().replace("\\", "/")

            if norm_lower.startswith("/") or ".." in norm_lower.split("/"):
                raise SecurityError(400, "ZIP_SLIP_DETECTED", "Archive contains unsafe traversal entry path.")

            if (
                "vbaproject.bin" in norm_lower
                or norm_lower.endswith(".vba")
                or "/basic/" in norm_lower
                or "/scripts/" in norm_lower
                or "activex/" in norm_lower
            ):
                raise SecurityError(
                    415,
                    "MACROS_BLOCKED",
                    "Files containing embedded macros or scripts are blocked for security.",
                )

            total_uncompressed += max(0, info.file_size)
            if total_uncompressed > max_unzip_bytes:
                raise SecurityError(
                    413,
                    "ZIP_BOMB_SIZE",
                    "Archive expanded size exceeds safety ceiling.",
                )

        effective_compressed = max(1, compressed_file_size)
        ratio = total_uncompressed / float(effective_compressed)
        if total_uncompressed >= 1024 * 1024 and ratio > max_unzip_ratio:
            raise SecurityError(
                413,
                "ZIP_BOMB_RATIO",
                f"Archive compression ratio ({ratio:.1f}x) exceeds safety limit ({max_unzip_ratio:.0f}x).",
            )

        lower_names = {n.lower() for n in names}
        if ext in {"docx", "xlsx", "pptx"}:
            if "[content_types].xml" not in lower_names:
                raise SecurityError(415, "CONTAINER_MISMATCH", f"Archive is not a valid OOXML '.{ext}' document.")
            expected_prefix = {"docx": "word/", "xlsx": "xl/", "pptx": "ppt/"}[ext]
            if not any(n.startswith(expected_prefix) for n in lower_names):
                raise SecurityError(415, "CONTAINER_MISMATCH", f"OOXML package does not match '.{ext}'.")
        elif ext in {"odt", "ods", "odp", "odg"}:
            if "content.xml" not in lower_names:
                raise SecurityError(415, "CONTAINER_MISMATCH", f"Archive is not a valid OpenDocument '.{ext}' file.")
        elif ext == "ofd":
            if "ofd.xml" not in lower_names:
                raise SecurityError(415, "CONTAINER_MISMATCH", "Archive is not a valid OFD document (missing OFD.xml).")


def size_bucket(size_bytes: int) -> str:
    """Coarse size bucket for privacy-safe structured logs (no exact file sizes/names)."""
    mb = size_bytes / (1024 * 1024)
    if mb < 0.1:
        return "<100KB"
    if mb < 1.0:
        return "100KB-1MB"
    if mb < 5.0:
        return "1MB-5MB"
    if mb < 20.0:
        return "5MB-20MB"
    return ">20MB"
