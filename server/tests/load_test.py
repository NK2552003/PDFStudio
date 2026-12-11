"""20-parallel-job load test against the real JobManager + Ghostscript backend.

Reports wall time, throughput (jobs/s), p50/p95 latency, peak RSS memory, and leftover temp count.
"""

from __future__ import annotations

import asyncio
import json
import resource
import shutil
import statistics
import sys
import tempfile
import time
from pathlib import Path

SERVER_ROOT = Path(__file__).resolve().parents[1]
if str(SERVER_ROOT) not in sys.path:
    sys.path.insert(0, str(SERVER_ROOT))

from app.config import ServerSettings  # noqa: E402
from app.converters import SubprocessConverterBackend  # noqa: E402
from app.jobs import JobManager  # noqa: E402

# Pure vector 2-page PostScript fixture (runs cleanly on Ghostscript with or without Base-35 fonts)
PS_FIXTURE = b"""%!PS-Adobe-3.0
%%BoundingBox: 0 0 612 792
newpath
72 720 moveto 540 720 lineto 540 120 lineto 72 120 lineto closepath
1.5 setlinewidth stroke
newpath
120 620 moveto 490 620 lineto 490 520 lineto 120 520 lineto closepath
0.15 0.35 0.72 setrgbcolor fill
showpage
newpath
306 396 180 0 360 arc
0.10 0.55 0.45 setrgbcolor stroke
newpath
90 150 moveto 522 150 lineto 522 250 lineto 90 250 lineto closepath
0.92 0.94 0.96 setrgbcolor fill
showpage
%%EOF
"""


async def run_load_test(num_jobs: int = 20, worker_concurrency: int = 4) -> dict:
    if shutil.which("gs") is None:
        raise RuntimeError("Ghostscript (gs) is required to run the live load test.")

    with tempfile.TemporaryDirectory(prefix="pdftools_load_") as tmp_str:
        temp_root = Path(tmp_str)
        settings = ServerSettings(
            public_mode=True,
            api_tokens=frozenset({"load-test-token-0123456789abcdef"}),
            temp_root=temp_root,
            max_concurrency=worker_concurrency,
            max_concurrent_per_token=num_jobs,
            job_timeout_seconds=60,
            job_ttl_seconds=120,
        )
        manager = JobManager(settings, backend=SubprocessConverterBackend(settings))
        await manager.start()

        async def _execute_one(idx: int) -> tuple[bool, float, int]:
            t_start = time.perf_counter()
            job_id, work_dir = manager.create_job_dir()
            staged = work_dir / f"load_{idx}.ps"
            staged.write_bytes(PS_FIXTURE)
            await manager.submit_job(
                job_id=job_id,
                work_dir=work_dir,
                staged_input_path=staged,
                original_filename=f"doc_{idx}.ps",
                operation="ps_to_pdf",
                options={},
                token_id="token_0",
            )
            while True:
                rec = manager.get_job(job_id, "token_0")
                if rec.status in {"done", "failed"}:
                    break
                await asyncio.sleep(0.02)

            ok = rec.status == "done" and rec.output_path.exists()
            out_bytes = rec.output_path.read_bytes() if ok else b""
            ok = ok and out_bytes.startswith(b"%PDF-")
            manager.mark_downloaded_and_delete(job_id, "token_0")
            elapsed_ms = (time.perf_counter() - t_start) * 1000.0
            return ok, elapsed_ms, len(out_bytes)

        t_wall_start = time.perf_counter()
        try:
            results = await asyncio.gather(*(_execute_one(i) for i in range(num_jobs)))
        finally:
            await manager.stop()

        wall_seconds = time.perf_counter() - t_wall_start
        leftover_entries = list(temp_root.iterdir())

        successes = sum(1 for ok, _, _ in results if ok)
        latencies_ms = sorted(ms for _, ms, _ in results)
        p50_ms = statistics.median(latencies_ms)
        p95_index = min(len(latencies_ms) - 1, int(round(0.95 * (len(latencies_ms) - 1))))
        p95_ms = latencies_ms[p95_index]
        # ru_maxrss is in KiB on Linux
        self_rss_mb = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024.0
        child_rss_mb = resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss / 1024.0

        summary = {
            "jobs_total": num_jobs,
            "jobs_succeeded": successes,
            "worker_concurrency": worker_concurrency,
            "wall_time_seconds": round(wall_seconds, 3),
            "throughput_jobs_per_sec": round(successes / wall_seconds, 2) if wall_seconds > 0 else 0.0,
            "latency_p50_ms": round(p50_ms, 1),
            "latency_p95_ms": round(p95_ms, 1),
            "latency_max_ms": round(latencies_ms[-1], 1),
            "peak_rss_python_mb": round(self_rss_mb, 1),
            "peak_rss_worker_child_mb": round(child_rss_mb, 1),
            "leftover_temp_files": len(leftover_entries),
        }
        if successes != num_jobs or leftover_entries:
            raise AssertionError(f"Load test failed: {summary}")
        return summary


def main() -> None:
    report = asyncio.run(run_load_test(num_jobs=20, worker_concurrency=4))
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
