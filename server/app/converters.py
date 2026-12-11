"""Isolated subprocess conversion workers with process-group timeouts and sandboxing."""

from __future__ import annotations

import asyncio
import os
import shutil
import signal
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Protocol

from .config import ServerSettings
from .security import OPERATION_OUTPUT_EXTENSION, ensure_confined_path


class ConversionExecutionError(Exception):
    """Error raised when a converter subprocess fails, times out, or is cancelled."""

    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


@dataclass(frozen=True)
class EngineDescriptor:
    operation: str
    tool: str
    license: str
    copyleft_network_note: str


SUPPORTED_ENGINES: List[EngineDescriptor] = [
    EngineDescriptor(
        operation="office_to_pdf",
        tool="LibreOffice headless (soffice)",
        license="MPL-2.0",
        copyleft_network_note="File-level copyleft only; no network source-disclosure obligation.",
    ),
    EngineDescriptor(
        operation="ps_to_pdf",
        tool="Ghostscript (gs -dSAFER)",
        license="AGPL-3.0",
        copyleft_network_note="AGPL-3.0 §13 applies if offered as a public network service; personal/private self-hosting has no third-party distribution.",
    ),
    EngineDescriptor(
        operation="ofd_to_pdf",
        tool="OFDRW Converter CLI (OpenJDK)",
        license="Apache-2.0",
        copyleft_network_note="Permissive Apache-2.0 license.",
    ),
    EngineDescriptor(
        operation="pdf_to_docx",
        tool="LibreOffice Writer PDF import (headless)",
        license="MPL-2.0",
        copyleft_network_note="Avoids AGPL PyMuPDF/pdf2docx; MPL-2.0 has no AGPL network obligation.",
    ),
    EngineDescriptor(
        operation="pdf_to_xlsx",
        tool="pdfplumber + openpyxl",
        license="MIT",
        copyleft_network_note="Permissive MIT license.",
    ),
    EngineDescriptor(
        operation="pdf_to_pptx",
        tool="LibreOffice Impress PDF import (headless)",
        license="MPL-2.0",
        copyleft_network_note="File-level copyleft only; no network source-disclosure obligation.",
    ),
    EngineDescriptor(
        operation="pdf_linearize",
        tool="qpdf --linearize",
        license="Apache-2.0",
        copyleft_network_note="Permissive Apache-2.0 license.",
    ),
    EngineDescriptor(
        operation="pdf_to_pdfa",
        tool="Ghostscript (gs -dSAFER -dPDFA)",
        license="AGPL-3.0",
        copyleft_network_note="AGPL-3.0 §13 applies if offered as a public network service; personal/private self-hosting has no third-party distribution.",
    ),
    EngineDescriptor(
        operation="pdf_repair",
        tool="qpdf structural repair",
        license="Apache-2.0",
        copyleft_network_note="Permissive Apache-2.0 license.",
    ),
]


HARDENED_LO_REGISTRY_XML = """<?xml version="1.0" encoding="UTF-8"?>
<oor:items xmlns:oor="http://openoffice.org/2001/registry"
           xmlns:xs="http://www.w3.org/2001/XMLSchema">
  <item oor:path="/org.openoffice.Office.Common/Security/Scripting">
    <prop oor:name="DisableMacrosExecution" oor:op="fuse">
      <value>true</value>
    </prop>
    <prop oor:name="MacroSecurityLevel" oor:op="fuse">
      <value>3</value>
    </prop>
    <prop oor:name="BlockUntrustedRefererLinks" oor:op="fuse">
      <value>true</value>
    </prop>
  </item>
  <item oor:path="/org.openoffice.Office.Calc/Content/Update">
    <prop oor:name="Link" oor:op="fuse">
      <value>2</value>
    </prop>
  </item>
  <item oor:path="/org.openoffice.Office.Writer/Content/Update">
    <prop oor:name="Link" oor:op="fuse">
      <value>2</value>
    </prop>
  </item>
</oor:items>
"""


class ConverterBackend(Protocol):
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
        ...


class SubprocessConverterBackend:
    """Runs hardened converter subprocesses in isolated process groups."""

    def __init__(self, settings: ServerSettings):
        self._settings = settings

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
        ensure_confined_path(work_dir, input_path)
        ensure_confined_path(work_dir, output_path)
        on_progress(15)

        if operation == "office_to_pdf":
            return await self._run_libreoffice(
                input_path=input_path,
                output_path=output_path,
                work_dir=work_dir,
                convert_to="pdf",
                infilter=None,
                timeout_seconds=timeout_seconds,
                cancel_event=cancel_event,
                on_progress=on_progress,
            )
        if operation == "ps_to_pdf":
            return await self._run_ghostscript_ps(
                input_path, output_path, work_dir, timeout_seconds, cancel_event, on_progress
            )
        if operation == "pdf_to_pdfa":
            level = str(options.get("pdfa_level", "2")).strip()
            pdfa_num = "1" if level.startswith("1") else ("3" if level.startswith("3") else "2")
            return await self._run_ghostscript_pdfa(
                input_path, output_path, work_dir, pdfa_num, timeout_seconds, cancel_event, on_progress
            )
        if operation == "ofd_to_pdf":
            return await self._run_ofdrw(
                input_path, output_path, work_dir, timeout_seconds, cancel_event, on_progress
            )
        if operation == "pdf_linearize":
            return await self._run_qpdf(
                input_path, output_path, work_dir, ["--linearize"], timeout_seconds, cancel_event, on_progress
            )
        if operation == "pdf_repair":
            return await self._run_qpdf(
                input_path, output_path, work_dir, ["--warning-exit-0"], timeout_seconds, cancel_event, on_progress
            )
        if operation == "pdf_to_docx":
            return await self._run_libreoffice(
                input_path=input_path,
                output_path=output_path,
                work_dir=work_dir,
                convert_to="docx",
                infilter="writer_pdf_import",
                timeout_seconds=timeout_seconds,
                cancel_event=cancel_event,
                on_progress=on_progress,
            )
        if operation == "pdf_to_pptx":
            return await self._run_libreoffice(
                input_path=input_path,
                output_path=output_path,
                work_dir=work_dir,
                convert_to="pptx",
                infilter="impress_pdf_import",
                timeout_seconds=timeout_seconds,
                cancel_event=cancel_event,
                on_progress=on_progress,
            )
        if operation == "pdf_to_xlsx":
            return await self._run_pdf_to_xlsx(
                input_path, output_path, work_dir, timeout_seconds, cancel_event, on_progress
            )

        raise ConversionExecutionError("UNSUPPORTED_OPERATION", f"No converter registered for '{operation}'.")

    def _prepare_lo_profile(self, work_dir: Path) -> Path:
        profile_dir = work_dir / "lo_profile"
        user_dir = profile_dir / "user"
        user_dir.mkdir(parents=True, exist_ok=True)
        (user_dir / "registrymodifications.xcu").write_text(HARDENED_LO_REGISTRY_XML, encoding="utf-8")
        return profile_dir

    async def _run_libreoffice(
        self,
        input_path: Path,
        output_path: Path,
        work_dir: Path,
        convert_to: str,
        infilter: Optional[str],
        timeout_seconds: int,
        cancel_event: asyncio.Event,
        on_progress: Callable[[int], None],
    ) -> Path:
        soffice = shutil.which(self._settings.soffice_bin)
        if not soffice:
            raise ConversionExecutionError("ENGINE_UNAVAILABLE", "LibreOffice binary is not available on this host.")

        profile_dir = self._prepare_lo_profile(work_dir)
        out_dir = work_dir / "lo_out"
        out_dir.mkdir(parents=True, exist_ok=True)

        cmd = [
            soffice,
            f"-env:UserInstallation=file://{profile_dir.as_posix()}",
            "--headless",
            "--nologo",
            "--nodefault",
            "--norestore",
            "--nofirststartwizard",
            "--nolockcheck",
        ]
        if infilter:
            cmd.append(f"--infilter={infilter}")
        cmd.extend(["--convert-to", convert_to, "--outdir", str(out_dir), str(input_path)])

        on_progress(35)
        await self._exec_sandboxed(cmd, work_dir, timeout_seconds, cancel_event)
        on_progress(85)

        expected = out_dir / f"{input_path.stem}.{convert_to}"
        if not expected.exists():
            candidates = sorted(out_dir.glob(f"*.{convert_to}"))
            if not candidates:
                raise ConversionExecutionError("CONVERSION_FAILED", "LibreOffice produced no output file.")
            expected = candidates[0]

        shutil.move(str(expected), str(output_path))
        on_progress(95)
        return output_path

    async def _run_ghostscript_ps(
        self,
        input_path: Path,
        output_path: Path,
        work_dir: Path,
        timeout_seconds: int,
        cancel_event: asyncio.Event,
        on_progress: Callable[[int], None],
    ) -> Path:
        gs = shutil.which(self._settings.gs_bin)
        if not gs:
            raise ConversionExecutionError("ENGINE_UNAVAILABLE", "Ghostscript binary is not available on this host.")

        cmd = [
            gs,
            "-dSAFER",
            "-dBATCH",
            "-dNOPAUSE",
            "-dNOOUTERSAVE",
            "-sDEVICE=pdfwrite",
            "-dCompatibilityLevel=1.6",
            "-dPDFSETTINGS=/prepress",
            f"-sOutputFile={output_path}",
            str(input_path),
        ]
        on_progress(35)
        await self._exec_sandboxed(cmd, work_dir, timeout_seconds, cancel_event)
        on_progress(95)
        return output_path

    async def _run_ghostscript_pdfa(
        self,
        input_path: Path,
        output_path: Path,
        work_dir: Path,
        pdfa_level: str,
        timeout_seconds: int,
        cancel_event: asyncio.Event,
        on_progress: Callable[[int], None],
    ) -> Path:
        gs = shutil.which(self._settings.gs_bin)
        if not gs:
            raise ConversionExecutionError("ENGINE_UNAVAILABLE", "Ghostscript binary is not available on this host.")

        cmd = [
            gs,
            "-dSAFER",
            f"-dPDFA={pdfa_level}",
            "-dBATCH",
            "-dNOPAUSE",
            "-dNOOUTERSAVE",
            "-sProcessColorModel=DeviceRGB",
            "-sColorConversionStrategy=RGB",
            "-sDEVICE=pdfwrite",
            "-dPDFACompatibilityPolicy=1",
            f"-sOutputFile={output_path}",
            str(input_path),
        ]
        on_progress(35)
        await self._exec_sandboxed(cmd, work_dir, timeout_seconds, cancel_event)
        on_progress(95)
        return output_path

    async def _run_qpdf(
        self,
        input_path: Path,
        output_path: Path,
        work_dir: Path,
        extra_args: List[str],
        timeout_seconds: int,
        cancel_event: asyncio.Event,
        on_progress: Callable[[int], None],
    ) -> Path:
        qpdf = shutil.which(self._settings.qpdf_bin)
        if not qpdf:
            raise ConversionExecutionError("ENGINE_UNAVAILABLE", "qpdf binary is not available on this host.")

        cmd = [qpdf, *extra_args, str(input_path), str(output_path)]
        on_progress(35)
        await self._exec_sandboxed(cmd, work_dir, timeout_seconds, cancel_event)
        on_progress(95)
        return output_path

    async def _run_ofdrw(
        self,
        input_path: Path,
        output_path: Path,
        work_dir: Path,
        timeout_seconds: int,
        cancel_event: asyncio.Event,
        on_progress: Callable[[int], None],
    ) -> Path:
        java = shutil.which(self._settings.java_bin)
        jar = Path(self._settings.ofdrw_jar)
        if not java or not jar.exists():
            raise ConversionExecutionError(
                "ENGINE_UNAVAILABLE",
                "OFDRW Java CLI is not installed in this environment (included in the Docker image).",
            )
        cmd = [
            java,
            "-Xmx512m",
            "-Djava.awt.headless=true",
            "-jar",
            str(jar),
            str(input_path),
            str(output_path),
        ]
        on_progress(35)
        await self._exec_sandboxed(cmd, work_dir, timeout_seconds, cancel_event)
        on_progress(95)
        return output_path

    async def _run_pdf_to_xlsx(
        self,
        input_path: Path,
        output_path: Path,
        work_dir: Path,
        timeout_seconds: int,
        cancel_event: asyncio.Event,
        on_progress: Callable[[int], None],
    ) -> Path:
        """Runs MIT-licensed pdfplumber + openpyxl inside an isolated child python process."""
        helper = (
            "import sys, pdfplumber, openpyxl; "
            "wb = openpyxl.Workbook(); wb.remove(wb.active); "
            "with pdfplumber.open(sys.argv[1]) as pdf: "
            "  idx = 0\n"
            "  for p_i, page in enumerate(pdf.pages, 1):\n"
            "    tables = page.extract_tables() or []\n"
            "    for t in tables:\n"
            "      idx += 1\n"
            "      ws = wb.create_sheet(title=f'Table_{idx}'[:31])\n"
            "      for row in t:\n"
            "        ws.append([(c or '').strip() for c in row])\n"
            "  if idx == 0:\n"
            "    ws = wb.create_sheet(title='ExtractedText')\n"
            "    with pdfplumber.open(sys.argv[1]) as pdf2:\n"
            "      for p_i, page in enumerate(pdf2.pages, 1):\n"
            "        for line in (page.extract_text() or '').splitlines():\n"
            "          ws.append([p_i, line])\n"
            "wb.save(sys.argv[2])"
        )
        cmd = ["python3", "-I", "-c", helper, str(input_path), str(output_path)]
        on_progress(35)
        await self._exec_sandboxed(cmd, work_dir, timeout_seconds, cancel_event)
        on_progress(95)
        return output_path

    async def _exec_sandboxed(
        self,
        cmd: List[str],
        work_dir: Path,
        timeout_seconds: int,
        cancel_event: asyncio.Event,
    ) -> None:
        """
        Execute converter in its own POSIX session (`os.setsid`) with sanitized environment
        and guaranteed whole-process-group SIGKILL on timeout or cancellation.
        """
        env = {
            "PATH": os.environ.get("PATH", "/usr/local/bin:/usr/bin:/bin"),
            "HOME": str(work_dir),
            "TMPDIR": str(work_dir),
            "LANG": "C.UTF-8",
            "LC_ALL": "C.UTF-8",
            "http_proxy": "",
            "https_proxy": "",
            "HTTP_PROXY": "",
            "HTTPS_PROXY": "",
        }
        proc = await asyncio.create_subprocess_exec(
            *cmd,
            cwd=str(work_dir),
            env=env,
            stdin=asyncio.subprocess.DEVNULL,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
            preexec_fn=os.setsid,
        )

        wait_task = asyncio.create_task(proc.communicate())
        cancel_task = asyncio.create_task(cancel_event.wait())
        try:
            done, _ = await asyncio.wait(
                {wait_task, cancel_task},
                timeout=timeout_seconds,
                return_when=asyncio.FIRST_COMPLETED,
            )

            if not done:
                _kill_process_group(proc)
                wait_task.cancel()
                raise ConversionExecutionError(
                    "CONVERSION_TIMEOUT",
                    f"Conversion exceeded hard timeout of {timeout_seconds}s.",
                )

            if cancel_task in done and cancel_event.is_set():
                _kill_process_group(proc)
                wait_task.cancel()
                raise ConversionExecutionError("JOB_CANCELLED", "Conversion job was cancelled.")

            await wait_task
            if proc.returncode != 0:
                raise ConversionExecutionError(
                    "CONVERTER_EXIT_NONZERO",
                    f"Converter process exited with status {proc.returncode}.",
                )
        finally:
            cancel_task.cancel()
            if proc.returncode is None:
                _kill_process_group(proc)


def _kill_process_group(proc: asyncio.subprocess.Process) -> None:
    if proc.pid is None:
        return
    try:
        os.killpg(proc.pid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    except PermissionError:
        try:
            proc.kill()
        except ProcessLookupError:
            pass


def expected_output_filename(operation: str) -> str:
    ext = OPERATION_OUTPUT_EXTENSION.get(operation, "pdf")
    return f"result.{ext}"
