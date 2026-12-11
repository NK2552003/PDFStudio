"""FastAPI /v1 HTTP API for the PDF Tools self-hostable conversion server."""

from __future__ import annotations

import json
import logging
import re
import shutil
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any, Dict, Iterator, Optional

from fastapi import Depends, FastAPI, File, Form, Header, HTTPException, Request, Response, UploadFile
from fastapi.responses import JSONResponse, StreamingResponse

from . import __version__
from .config import ServerSettings
from .converters import SUPPORTED_ENGINES, ConverterBackend
from .jobs import JobManager
from .security import (
    OPERATION_ALLOWED_EXTENSIONS,
    SecurityError,
    SlidingWindowRateLimiter,
    ensure_confined_path,
    verify_bearer_token,
)

logging.basicConfig(level=logging.INFO, format="%(message)s")

_RANGE_RE = re.compile(r"^bytes=(\d*)-(\d*)$")


def create_app(
    settings: Optional[ServerSettings] = None,
    backend: Optional[ConverterBackend] = None,
) -> FastAPI:
    cfg = settings or ServerSettings.from_env()
    cfg.validate()
    manager = JobManager(cfg, backend=backend)
    ip_limiter = SlidingWindowRateLimiter(window_seconds=60.0)
    token_limiter = SlidingWindowRateLimiter(window_seconds=60.0)
    auth_fail_limiter = SlidingWindowRateLimiter(window_seconds=60.0)

    @asynccontextmanager
    async def lifespan(_app: FastAPI):
        await manager.start()
        try:
            yield
        finally:
            await manager.stop()

    app = FastAPI(
        title="PDF Tools Conversion Server",
        version=__version__,
        docs_url=None if cfg.public_mode else "/docs",
        redoc_url=None,
        lifespan=lifespan,
    )
    app.state.settings = cfg
    app.state.job_manager = manager

    @app.exception_handler(SecurityError)
    async def _security_error_handler(_req: Request, exc: SecurityError) -> JSONResponse:
        headers = {"Retry-After": str(exc.retry_after)} if exc.retry_after else {}
        return JSONResponse(
            status_code=exc.status_code,
            content={"detail": {"code": exc.code, "message": exc.message}},
            headers=headers,
        )

    def _client_ip(request: Request) -> str:
        forwarded = request.headers.get("x-forwarded-for")
        if forwarded:
            return forwarded.split(",")[0].strip()
        return request.client.host if request.client else "unknown"

    def _authenticate(
        request: Request,
        authorization: Optional[str] = Header(default=None),
    ) -> str:
        ip = _client_ip(request)
        locked, retry_after = auth_fail_limiter.is_limited(ip, cfg.auth_fail_limit_per_min_ip)
        if locked:
            raise SecurityError(
                429,
                "AUTH_LOCKED_OUT",
                "Too many failed authentication attempts. Please retry later.",
                retry_after=retry_after,
            )

        try:
            token_id = verify_bearer_token(
                authorization_header=authorization,
                valid_tokens=cfg.api_tokens,
                allow_anonymous=cfg.allow_anonymous and not cfg.public_mode,
            )
        except SecurityError:
            auth_fail_limiter.check_and_record(ip, cfg.auth_fail_limit_per_min_ip)
            raise

        ok_ip, retry_ip = ip_limiter.check_and_record(ip, cfg.rate_limit_per_min_ip)
        if not ok_ip:
            raise SecurityError(429, "RATE_LIMIT_IP", "Per-IP rate limit exceeded.", retry_after=retry_ip)

        ok_tok, retry_tok = token_limiter.check_and_record(token_id, cfg.rate_limit_per_min_token)
        if not ok_tok:
            raise SecurityError(429, "RATE_LIMIT_TOKEN", "Per-token rate limit exceeded.", retry_after=retry_tok)

        return token_id

    @app.get("/v1/health")
    async def health() -> Dict[str, Any]:
        return {
            "status": "ok",
            "version": __version__,
            "auth_required": not (cfg.allow_anonymous and not cfg.public_mode),
        }

    @app.get("/v1/capabilities")
    async def capabilities(_token_id: str = Depends(_authenticate)) -> Dict[str, Any]:
        return {
            "version": __version__,
            "operations": sorted(OPERATION_ALLOWED_EXTENSIONS.keys()),
            "extensions_by_operation": {k: sorted(v) for k, v in OPERATION_ALLOWED_EXTENSIONS.items()},
            "engines": [
                {
                    "operation": e.operation,
                    "tool": e.tool,
                    "license": e.license,
                    "copyleft_network_note": e.copyleft_network_note,
                }
                for e in SUPPORTED_ENGINES
            ],
            "limits": {
                "max_upload_bytes": cfg.max_upload_bytes,
                "max_pages": cfg.max_pages,
                "job_timeout_seconds": cfg.job_timeout_seconds,
                "job_ttl_seconds": cfg.job_ttl_seconds,
                "max_concurrency": cfg.max_concurrency,
                "max_concurrent_per_token": cfg.max_concurrent_per_token,
            },
        }

    @app.post("/v1/jobs", status_code=202)
    async def create_job(
        operation: str = Form(...),
        options: str = Form(default="{}"),
        file: UploadFile = File(...),
        token_id: str = Depends(_authenticate),
    ) -> Dict[str, Any]:
        try:
            parsed_options = json.loads(options) if options.strip() else {}
            if not isinstance(parsed_options, dict):
                raise ValueError("options must be a JSON object")
        except ValueError as exc:
            raise SecurityError(400, "INVALID_OPTIONS", "Options field must be a valid JSON object.") from exc

        job_id, work_dir = manager.create_job_dir()
        staged_path = ensure_confined_path(work_dir, work_dir / "staged_upload.bin")

        # Stream multipart upload directly to disk in 64 KiB chunks while enforcing max_upload_bytes
        written = 0
        try:
            with staged_path.open("wb") as out_fh:
                while True:
                    chunk = await file.read(64 * 1024)
                    if not chunk:
                        break
                    written += len(chunk)
                    if written > cfg.max_upload_bytes:
                        raise SecurityError(
                            413,
                            "FILE_TOO_LARGE",
                            f"Upload exceeds maximum limit of {cfg.max_upload_bytes // (1024 * 1024)} MB.",
                        )
                    out_fh.write(chunk)
        except Exception:
            shutil.rmtree(work_dir, ignore_errors=True)
            raise
        finally:
            await file.close()

        record = await manager.submit_job(
            job_id=job_id,
            work_dir=work_dir,
            staged_input_path=staged_path,
            original_filename=file.filename or "upload.bin",
            operation=operation.strip(),
            options=parsed_options,
            token_id=token_id,
        )
        return record.to_status_dict()

    @app.get("/v1/jobs/{job_id}")
    async def get_job_status(
        job_id: str,
        token_id: str = Depends(_authenticate),
    ) -> Dict[str, Any]:
        record = manager.get_job(job_id, token_id)
        return record.to_status_dict()

    @app.get("/v1/jobs/{job_id}/result")
    async def download_job_result(
        job_id: str,
        range_header: Optional[str] = Header(default=None, alias="Range"),
        token_id: str = Depends(_authenticate),
    ) -> Response:
        record = manager.get_job(job_id, token_id)
        if record.status != "done" or not record.output_path.exists():
            raise HTTPException(
                status_code=409,
                detail={"code": "JOB_NOT_READY", "message": f"Job status is '{record.status}'."},
            )

        out_path: Path = ensure_confined_path(record.work_dir, record.output_path)
        total_size = out_path.stat().st_size

        start = 0
        end = total_size - 1
        status_code = 200
        headers: Dict[str, str] = {
            "Accept-Ranges": "bytes",
            "Cache-Control": "no-store",
            "X-Content-Type-Options": "nosniff",
        }

        if range_header:
            match = _RANGE_RE.match(range_header.strip())
            if not match:
                raise HTTPException(status_code=416, detail={"code": "INVALID_RANGE", "message": "Invalid Range header."})
            start_s, end_s = match.groups()
            start = int(start_s) if start_s else 0
            end = int(end_s) if end_s else total_size - 1
            if start < 0 or start >= total_size or end < start or end >= total_size:
                raise HTTPException(status_code=416, detail={"code": "RANGE_NOT_SATISFIABLE", "message": "Range out of bounds."})
            status_code = 206
            headers["Content-Range"] = f"bytes {start}-{end}/{total_size}"

        length = (end - start) + 1
        headers["Content-Length"] = str(length)
        is_final_chunk = end == total_size - 1

        def _iter_file() -> Iterator[bytes]:
            completed = False
            try:
                with out_path.open("rb") as fh:
                    fh.seek(start)
                    remaining = length
                    while remaining > 0:
                        chunk = fh.read(min(64 * 1024, remaining))
                        if not chunk:
                            break
                        remaining -= len(chunk)
                        yield chunk
                completed = True
            finally:
                # Wipe immediately once the final byte of the converted output has been streamed
                if completed and is_final_chunk:
                    manager.mark_downloaded_and_delete(job_id, token_id)

        return StreamingResponse(
            _iter_file(),
            status_code=status_code,
            media_type=record.output_mime,
            headers=headers,
        )

    @app.delete("/v1/jobs/{job_id}", status_code=204)
    async def delete_job(
        job_id: str,
        token_id: str = Depends(_authenticate),
    ) -> Response:
        await manager.cancel_and_delete(job_id, token_id)
        return Response(status_code=204)

    return app


app = None
if __name__ != "__main__":
    try:
        app = create_app()
    except RuntimeError:
        # Allows importing module in unit tests before setting env vars; uvicorn fails closed via factory
        app = None
