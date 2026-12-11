"""Async job queue, per-job temp isolation, privacy-safe logging, and TTL reaper."""

from __future__ import annotations

import asyncio
import json
import logging
import shutil
import time
import uuid
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, Optional

from .config import ServerSettings
from .converters import (
    ConversionExecutionError,
    ConverterBackend,
    SubprocessConverterBackend,
    expected_output_filename,
)
from .security import (
    OPERATION_OUTPUT_MIME,
    SecurityError,
    ensure_confined_path,
    size_bucket,
    validate_operation_and_file,
)

logger = logging.getLogger("pdftools.conversion.jobs")


@dataclass
class JobRecord:
    job_id: str
    token_id: str
    operation: str
    status: str  # queued | running | done | failed | cancelled
    progress: int
    created_at: float
    expires_at: float
    input_size_bucket: str
    work_dir: Path
    input_path: Path
    output_path: Path
    output_mime: str
    options: Dict[str, Any] = field(default_factory=dict)
    started_at: Optional[float] = None
    finished_at: Optional[float] = None
    output_size_bytes: int = 0
    error_code: Optional[str] = None
    error_message: Optional[str] = None
    cancel_event: asyncio.Event = field(default_factory=asyncio.Event)

    def to_status_dict(self) -> Dict[str, Any]:
        return {
            "job_id": self.job_id,
            "operation": self.operation,
            "status": self.status,
            "progress": self.progress,
            "output_mime": self.output_mime if self.status == "done" else None,
            "output_size_bytes": self.output_size_bytes if self.status == "done" else None,
            "error_code": self.error_code,
            "error_message": self.error_message,
            "expires_in_seconds": max(0, int(self.expires_at - time.monotonic())),
        }


class JobManager:
    """Manages conversion jobs with bounded concurrency, isolation, and guaranteed cleanup."""

    def __init__(
        self,
        settings: ServerSettings,
        backend: Optional[ConverterBackend] = None,
    ):
        self._settings = settings
        self._backend: ConverterBackend = backend or SubprocessConverterBackend(settings)
        self._jobs: Dict[str, JobRecord] = {}
        self._queue: asyncio.Queue[str] = asyncio.Queue()
        self._active_per_token: Dict[str, int] = {}
        self._workers: list[asyncio.Task[None]] = []
        self._reaper_task: Optional[asyncio.Task[None]] = None
        self._running = False
        self._settings.temp_root.mkdir(parents=True, exist_ok=True)

    @property
    def settings(self) -> ServerSettings:
        return self._settings

    async def start(self) -> None:
        if self._running:
            return
        self._running = True
        self._settings.temp_root.mkdir(parents=True, exist_ok=True)
        for idx in range(self._settings.max_concurrency):
            task = asyncio.create_task(self._worker_loop(idx), name=f"conv-worker-{idx}")
            self._workers.append(task)
        self._reaper_task = asyncio.create_task(self._reaper_loop(), name="conv-ttl-reaper")

    async def stop(self) -> None:
        self._running = False
        for record in list(self._jobs.values()):
            record.cancel_event.set()
        for task in self._workers:
            task.cancel()
        if self._reaper_task:
            self._reaper_task.cancel()
        await asyncio.gather(*self._workers, return_exceptions=True)
        if self._reaper_task:
            await asyncio.gather(self._reaper_task, return_exceptions=True)
        self._workers.clear()
        self._reaper_task = None
        for job_id in list(self._jobs.keys()):
            self._wipe_job(job_id)

    def create_job_dir(self) -> tuple[str, Path]:
        job_id = uuid.uuid4().hex
        work_dir = (self._settings.temp_root / job_id).resolve()
        ensure_confined_path(self._settings.temp_root, work_dir)
        work_dir.mkdir(parents=True, exist_ok=True)
        return job_id, work_dir

    async def submit_job(
        self,
        job_id: str,
        work_dir: Path,
        staged_input_path: Path,
        original_filename: str,
        operation: str,
        options: Dict[str, Any],
        token_id: str,
    ) -> JobRecord:
        active_for_token = self._active_per_token.get(token_id, 0)
        if active_for_token >= self._settings.max_concurrent_per_token:
            shutil.rmtree(work_dir, ignore_errors=True)
            raise SecurityError(
                429,
                "CONCURRENCY_LIMIT",
                f"Maximum concurrent jobs ({self._settings.max_concurrent_per_token}) reached for this token.",
                retry_after=5,
            )

        try:
            validated = validate_operation_and_file(
                operation=operation,
                file_path=staged_input_path,
                original_filename=original_filename,
                max_upload_bytes=self._settings.max_upload_bytes,
                max_unzip_bytes=self._settings.max_unzip_bytes,
                max_unzip_ratio=self._settings.max_unzip_ratio,
                max_zip_entries=self._settings.max_zip_entries,
            )
        except Exception:
            shutil.rmtree(work_dir, ignore_errors=True)
            raise

        canonical_input = ensure_confined_path(work_dir, work_dir / f"input.{validated.extension}")
        if staged_input_path.resolve() != canonical_input:
            shutil.move(str(staged_input_path), str(canonical_input))

        output_path = ensure_confined_path(work_dir, work_dir / expected_output_filename(operation))
        now = time.monotonic()
        record = JobRecord(
            job_id=job_id,
            token_id=token_id,
            operation=operation,
            status="queued",
            progress=5,
            created_at=now,
            expires_at=now + self._settings.job_ttl_seconds,
            input_size_bucket=size_bucket(validated.size_bytes),
            work_dir=work_dir,
            input_path=canonical_input,
            output_path=output_path,
            output_mime=OPERATION_OUTPUT_MIME[operation],
            options=options,
        )
        self._jobs[job_id] = record
        self._active_per_token[token_id] = active_for_token + 1
        await self._queue.put(job_id)

        self._log_event(
            job_id=job_id,
            operation=operation,
            bucket=record.input_size_bucket,
            duration_ms=0,
            status="queued",
            error_code=None,
        )
        return record

    def get_job(self, job_id: str, token_id: str) -> JobRecord:
        record = self._jobs.get(job_id)
        if record is None or record.token_id != token_id:
            raise SecurityError(404, "JOB_NOT_FOUND", "Job not found or already deleted.")
        return record

    async def cancel_and_delete(self, job_id: str, token_id: str) -> None:
        record = self.get_job(job_id, token_id)
        record.cancel_event.set()
        if record.status in {"queued", "running"}:
            record.status = "cancelled"
            record.error_code = "JOB_CANCELLED"
            record.error_message = "Job cancelled by client."
            self._decrement_token_active(record.token_id)
        self._wipe_job(job_id)
        self._log_event(
            job_id=job_id,
            operation=record.operation,
            bucket=record.input_size_bucket,
            duration_ms=int((time.monotonic() - record.created_at) * 1000),
            status="cancelled",
            error_code="JOB_CANCELLED",
        )

    def mark_downloaded_and_delete(self, job_id: str, token_id: str) -> None:
        record = self._jobs.get(job_id)
        if record is not None and record.token_id == token_id:
            self._wipe_job(job_id)

    def purge_expired_now(self, now: Optional[float] = None) -> int:
        ts = time.monotonic() if now is None else now
        expired_ids = [
            jid for jid, rec in list(self._jobs.items())
            if ts >= rec.expires_at and rec.status != "running"
        ]
        for jid in expired_ids:
            self._wipe_job(jid)
        return len(expired_ids)

    async def _worker_loop(self, worker_index: int) -> None:
        while self._running:
            try:
                job_id = await self._queue.get()
            except asyncio.CancelledError:
                break

            record = self._jobs.get(job_id)
            if record is None or record.cancel_event.is_set() or record.status == "cancelled":
                self._queue.task_done()
                continue

            record.status = "running"
            record.started_at = time.monotonic()
            record.progress = 10

            def _on_progress(pct: int) -> None:
                record.progress = max(record.progress, min(99, pct))

            try:
                out_file = await self._backend.run(
                    operation=record.operation,
                    input_path=record.input_path,
                    output_path=record.output_path,
                    work_dir=record.work_dir,
                    options=record.options,
                    timeout_seconds=self._settings.job_timeout_seconds,
                    cancel_event=record.cancel_event,
                    on_progress=_on_progress,
                )
                if record.cancel_event.is_set() or not out_file.exists():
                    raise ConversionExecutionError("JOB_CANCELLED", "Job cancelled before completion.")

                record.output_size_bytes = out_file.stat().st_size
                record.status = "done"
                record.progress = 100
                record.finished_at = time.monotonic()
                record.expires_at = record.finished_at + self._settings.job_ttl_seconds
                # Delete uploaded source immediately after successful conversion
                self._delete_input_file(record)
            except ConversionExecutionError as exc:
                if record.status != "cancelled":
                    record.status = "cancelled" if exc.code == "JOB_CANCELLED" else "failed"
                    record.error_code = exc.code
                    record.error_message = exc.message
                    record.finished_at = time.monotonic()
                self._delete_input_file(record)
                if record.status == "cancelled":
                    self._wipe_job(job_id)
            except Exception:
                if record.status != "cancelled":
                    record.status = "failed"
                    record.error_code = "INTERNAL_CONVERSION_ERROR"
                    record.error_message = "Unexpected error during document conversion."
                    record.finished_at = time.monotonic()
                self._delete_input_file(record)
            finally:
                if record.status != "cancelled":
                    self._decrement_token_active(record.token_id)
                dur_ms = int((time.monotonic() - (record.started_at or record.created_at)) * 1000)
                self._log_event(
                    job_id=record.job_id,
                    operation=record.operation,
                    bucket=record.input_size_bucket,
                    duration_ms=dur_ms,
                    status=record.status,
                    error_code=record.error_code,
                )
                self._queue.task_done()

    async def _reaper_loop(self) -> None:
        while self._running:
            try:
                await asyncio.sleep(15)
                self.purge_expired_now()
            except asyncio.CancelledError:
                break

    def _decrement_token_active(self, token_id: str) -> None:
        cur = self._active_per_token.get(token_id, 0)
        if cur <= 1:
            self._active_per_token.pop(token_id, None)
        else:
            self._active_per_token[token_id] = cur - 1

    def _delete_input_file(self, record: JobRecord) -> None:
        try:
            if record.input_path.exists():
                record.input_path.unlink(missing_ok=True)
        except OSError:
            pass

    def _wipe_job(self, job_id: str) -> None:
        record = self._jobs.pop(job_id, None)
        if record is None:
            return
        shutil.rmtree(record.work_dir, ignore_errors=True)

    @staticmethod
    def _log_event(
        job_id: str,
        operation: str,
        bucket: str,
        duration_ms: int,
        status: str,
        error_code: Optional[str],
    ) -> None:
        # Strictly privacy-safe JSON log: zero filenames, zero content, zero tokens, zero IPs
        payload = {
            "job_id": job_id,
            "operation": operation,
            "size_bucket": bucket,
            "duration_ms": duration_ms,
            "status": status,
            "error_code": error_code,
        }
        logger.info(json.dumps(payload, separators=(",", ":")))
