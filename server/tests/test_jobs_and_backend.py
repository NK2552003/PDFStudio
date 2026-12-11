"""Integration tests for JobManager, real Ghostscript execution, process-group kill, concurrency, and cleanup."""

from __future__ import annotations

import asyncio
import json
import logging
import os
import shutil
import sys
import tempfile
import time
import unittest
from pathlib import Path
from typing import Any, Callable, Dict

SERVER_ROOT = Path(__file__).resolve().parents[1]
if str(SERVER_ROOT) not in sys.path:
    sys.path.insert(0, str(SERVER_ROOT))

from app.config import ServerSettings  # noqa: E402
from app.converters import (  # noqa: E402
    ConversionExecutionError,
    ConverterBackend,
    SubprocessConverterBackend,
)
from app.jobs import JobManager  # noqa: E402
from app.security import SecurityError  # noqa: E402

# Pure vector PostScript (font-independent so Ghostscript runs identically with or without Base-35 fonts)
SAMPLE_POSTSCRIPT = b"""%!PS-Adobe-3.0
%%BoundingBox: 0 0 612 792
newpath
72 720 moveto
540 720 lineto
540 120 lineto
72 120 lineto
closepath
2 setlinewidth
stroke
newpath
140 600 moveto
470 600 lineto
470 300 lineto
140 300 lineto
closepath
0.85 0.90 0.98 setrgbcolor
fill
showpage
%%EOF
"""


class _LogCaptureHandler(logging.Handler):
    def __init__(self) -> None:
        super().__init__()
        self.messages: list[str] = []

    def emit(self, record: logging.LogRecord) -> None:
        self.messages.append(record.getMessage())


class _SlowBlockingBackend(ConverterBackend):
    """Fake backend used to test concurrency limits and cooperative cancellation."""

    def __init__(self, delay_seconds: float = 0.5) -> None:
        self.delay_seconds = delay_seconds

    async def run(
        self,
        operation: str,
        input_path: Path,
        output_path: Path,
        work_dir: Path,
        options: Dict[str, Any],
        timeout_seconds: int,
        cancel_event: asyncio.Event,
        on_progress: Callable[[int], None],
    ) -> Path:
        on_progress(25)
        steps = max(1, int(self.delay_seconds / 0.05))
        for _ in range(steps):
            if cancel_event.is_set():
                raise ConversionExecutionError("JOB_CANCELLED", "Cancelled")
            await asyncio.sleep(0.05)
        output_path.write_bytes(b"%PDF-1.4\n%%EOF\n")
        on_progress(100)
        return output_path


class TestJobsAndBackend(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.temp_root = Path(self._tmp.name)

    async def asyncTearDown(self) -> None:
        self._tmp.cleanup()

    def _make_settings(self, **overrides: Any) -> ServerSettings:
        defaults = dict(
            public_mode=True,
            api_tokens=frozenset({"test-token-0123456789abcdef"}),
            temp_root=self.temp_root,
            max_concurrency=2,
            max_concurrent_per_token=2,
            job_timeout_seconds=30,
            job_ttl_seconds=60,
        )
        defaults.update(overrides)
        return ServerSettings(**defaults)

    @unittest.skipUnless(shutil.which("gs") is not None, "Ghostscript (gs) not installed")
    async def test_real_ghostscript_ps_to_pdf_and_pdfa_plus_zero_leftover_files(self) -> None:
        log_handler = _LogCaptureHandler()
        jobs_logger = logging.getLogger("pdftools.conversion.jobs")
        jobs_logger.addHandler(log_handler)
        jobs_logger.setLevel(logging.INFO)

        settings = self._make_settings()
        manager = JobManager(settings, backend=SubprocessConverterBackend(settings))
        await manager.start()
        try:
            # 1) Convert real PostScript -> PDF via Ghostscript -dSAFER
            job_id, work_dir = manager.create_job_dir()
            staged = work_dir / "staged.ps"
            staged.write_bytes(SAMPLE_POSTSCRIPT)

            secret_filename = "TOP_SECRET_CONFIDENTIAL_TAX_2026.ps"
            await manager.submit_job(
                job_id=job_id,
                work_dir=work_dir,
                staged_input_path=staged,
                original_filename=secret_filename,
                operation="ps_to_pdf",
                options={},
                token_id="token_0",
            )

            # Wait for completion
            deadline = time.monotonic() + 20.0
            while time.monotonic() < deadline:
                rec = manager.get_job(job_id, "token_0")
                if rec.status in {"done", "failed"}:
                    break
                await asyncio.sleep(0.05)

            rec = manager.get_job(job_id, "token_0")
            self.assertEqual(rec.status, "done", f"Ghostscript failed: {rec.error_message}")
            self.assertFalse(rec.input_path.exists(), "Uploaded input must be deleted right after conversion")
            self.assertTrue(rec.output_path.exists())
            pdf_bytes = rec.output_path.read_bytes()
            self.assertTrue(pdf_bytes.startswith(b"%PDF-"), "Output must be a valid PDF")
            self.assertGreater(len(pdf_bytes), 500)

            # Post-download immediate wipe
            manager.mark_downloaded_and_delete(job_id, "token_0")
            self.assertFalse(work_dir.exists(), "Job directory must be wiped immediately after download")

            # 2) Convert generated PDF -> PDF/A-2B via Ghostscript -dSAFER -dPDFA=2
            job_id2, work_dir2 = manager.create_job_dir()
            staged_pdf = work_dir2 / "staged.pdf"
            staged_pdf.write_bytes(pdf_bytes)
            await manager.submit_job(
                job_id=job_id2,
                work_dir=work_dir2,
                staged_input_path=staged_pdf,
                original_filename="archive.pdf",
                operation="pdf_to_pdfa",
                options={"pdfa_level": "2b"},
                token_id="token_0",
            )
            deadline = time.monotonic() + 20.0
            while time.monotonic() < deadline:
                rec2 = manager.get_job(job_id2, "token_0")
                if rec2.status in {"done", "failed"}:
                    break
                await asyncio.sleep(0.05)
            rec2 = manager.get_job(job_id2, "token_0")
            self.assertEqual(rec2.status, "done", f"PDF/A failed: {rec2.error_message}")
            self.assertTrue(rec2.output_path.read_bytes().startswith(b"%PDF-"))
            manager.mark_downloaded_and_delete(job_id2, "token_0")

            # Verify zero files remain in temp_root
            self.assertEqual(list(self.temp_root.iterdir()), [], "Zero temporary files may remain")

            # Verify privacy-safe structured logs never contain the secret filename
            self.assertGreater(len(log_handler.messages), 0)
            for msg in log_handler.messages:
                self.assertNotIn(secret_filename, msg)
                parsed = json.loads(msg)
                self.assertIn("job_id", parsed)
                self.assertIn("operation", parsed)
                self.assertIn("size_bucket", parsed)
        finally:
            jobs_logger.removeHandler(log_handler)
            await manager.stop()

    async def test_timeout_kills_entire_process_group_including_grandchildren(self) -> None:
        child_pid_file = self.temp_root / "child.pid"
        # Spawn a Python script that forks a sleeping child process in the same process group
        script = (
            "import os, subprocess, sys, time; "
            "p = subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(60)']); "
            f"open({str(child_pid_file)!r}, 'w').write(str(p.pid)); "
            "time.sleep(60)"
        )
        backend = SubprocessConverterBackend(self._make_settings())
        with self.assertRaises(ConversionExecutionError) as ctx:
            await backend._exec_sandboxed(
                cmd=[sys.executable, "-c", script],
                work_dir=self.temp_root,
                timeout_seconds=1,
                cancel_event=asyncio.Event(),
            )
        self.assertEqual(ctx.exception.code, "CONVERSION_TIMEOUT")

        # Give OS a brief moment to reap the SIGKILLed child process
        await asyncio.sleep(0.15)
        self.assertTrue(child_pid_file.exists(), "Grandchild PID should have been written before timeout")
        grandchild_pid = int(child_pid_file.read_text().strip())
        # Verify grandchild process is dead (os.kill(pid, 0) raises ProcessLookupError)
        with self.assertRaises(ProcessLookupError):
            os.kill(grandchild_pid, 0)

    async def test_per_token_concurrency_limit_and_cancel_and_ttl_reaper(self) -> None:
        settings = self._make_settings(max_concurrency=2, max_concurrent_per_token=2, job_ttl_seconds=10)
        manager = JobManager(settings, backend=_SlowBlockingBackend(delay_seconds=0.6))
        await manager.start()
        try:
            # Submit 2 jobs for token_0 -> succeeds
            ids = []
            for idx in range(2):
                jid, wdir = manager.create_job_dir()
                f = wdir / "in.ps"
                f.write_bytes(SAMPLE_POSTSCRIPT)
                await manager.submit_job(jid, wdir, f, f"f{idx}.ps", "ps_to_pdf", {}, "token_0")
                ids.append(jid)

            # 3rd concurrent job for same token -> 429 CONCURRENCY_LIMIT
            jid3, wdir3 = manager.create_job_dir()
            f3 = wdir3 / "in.ps"
            f3.write_bytes(SAMPLE_POSTSCRIPT)
            with self.assertRaises(SecurityError) as ctx:
                await manager.submit_job(jid3, wdir3, f3, "f3.ps", "ps_to_pdf", {}, "token_0")
            self.assertEqual(ctx.exception.status_code, 429)
            self.assertFalse(wdir3.exists(), "Rejected job dir must be wiped immediately")

            # Cancel first job -> immediately wipes dir & frees concurrency slot
            await manager.cancel_and_delete(ids[0], "token_0")
            with self.assertRaises(SecurityError):
                manager.get_job(ids[0], "token_0")

            # Wait for 2nd job to finish, then expire via TTL reaper
            for _ in range(40):
                rec = manager.get_job(ids[1], "token_0")
                if rec.status == "done":
                    break
                await asyncio.sleep(0.05)
            rec = manager.get_job(ids[1], "token_0")
            self.assertEqual(rec.status, "done")
            purged = manager.purge_expired_now(now=rec.expires_at + 1.0)
            self.assertEqual(purged, 1)
            self.assertEqual(list(self.temp_root.iterdir()), [])
        finally:
            await manager.stop()


if __name__ == "__main__":
    unittest.main()
