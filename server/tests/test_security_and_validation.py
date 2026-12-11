"""Unit & security tests for PDF Tools conversion server validation, auth, rate limits, and anti-abuse."""

from __future__ import annotations

import os
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

SERVER_ROOT = Path(__file__).resolve().parents[1]
if str(SERVER_ROOT) not in sys.path:
    sys.path.insert(0, str(SERVER_ROOT))

from app.config import ServerSettings  # noqa: E402
from app.security import (  # noqa: E402
    OLE2_MAGIC,
    SecurityError,
    SlidingWindowRateLimiter,
    ensure_confined_path,
    sanitize_filename,
    size_bucket,
    validate_operation_and_file,
    verify_bearer_token,
)


def _make_zip(path: Path, entries: dict[str, bytes], compress_type: int = zipfile.ZIP_DEFLATED) -> Path:
    with zipfile.ZipFile(path, "w", compression=compress_type) as zf:
        for name, data in entries.items():
            zf.writestr(name, data)
    return path


class TestConfigAndAuth(unittest.TestCase):
    def test_fail_closed_in_public_mode_without_tokens(self) -> None:
        settings = ServerSettings(public_mode=True, allow_anonymous=False, api_tokens=frozenset())
        with self.assertRaises(RuntimeError):
            settings.validate()

    def test_fail_closed_on_short_token(self) -> None:
        settings = ServerSettings(public_mode=True, api_tokens=frozenset({"short"}))
        with self.assertRaises(RuntimeError):
            settings.validate()

    def test_valid_public_config_passes(self) -> None:
        settings = ServerSettings(
            public_mode=True,
            api_tokens=frozenset({"0123456789abcdef0123456789abcdef"}),
        )
        settings.validate()

    def test_constant_time_multi_token_bearer_auth(self) -> None:
        tokens = ["alpha-token-000000001", "beta-token-0000000002"]
        self.assertEqual(verify_bearer_token("Bearer alpha-token-000000001", tokens), "token_0")
        self.assertEqual(verify_bearer_token("bearer beta-token-0000000002", tokens), "token_1")

        with self.assertRaises(SecurityError) as ctx:
            verify_bearer_token(None, tokens)
        self.assertEqual(ctx.exception.status_code, 401)

        with self.assertRaises(SecurityError) as ctx2:
            verify_bearer_token("Basic dXNlcjpwYXNz", tokens)
        self.assertEqual(ctx2.exception.status_code, 401)

        with self.assertRaises(SecurityError) as ctx3:
            verify_bearer_token("Bearer wrong-token-000000000", tokens)
        self.assertEqual(ctx3.exception.status_code, 401)

    def test_sliding_window_rate_limit_and_brute_force_lockout(self) -> None:
        limiter = SlidingWindowRateLimiter(window_seconds=60.0)
        t0 = 1000.0
        for _ in range(5):
            ok, retry = limiter.check_and_record("ip:1.2.3.4", limit=5, now=t0)
            self.assertTrue(ok)
            self.assertEqual(retry, 0)

        ok, retry = limiter.check_and_record("ip:1.2.3.4", limit=5, now=t0 + 1.0)
        self.assertFalse(ok)
        self.assertGreaterEqual(retry, 1)

        # Window expiry clears lockout
        ok_after, _ = limiter.check_and_record("ip:1.2.3.4", limit=5, now=t0 + 61.0)
        self.assertTrue(ok_after)


class TestPathTraversalAndFileValidation(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_path_traversal_filenames_rejected(self) -> None:
        for hostile in [
            "../../etc/passwd.ps",
            "..\\..\\windows\\win.ini",
            "/etc/shadow.pdf",
            "doc\x00.pdf",
            "noextension",
        ]:
            with self.assertRaises(SecurityError):
                sanitize_filename(hostile)

    def test_ensure_confined_path_blocks_escape_and_symlink(self) -> None:
        sandbox = self.tmp / "job_1"
        sandbox.mkdir()
        outside = self.tmp / "secret.txt"
        outside.write_text("secret")

        with self.assertRaises(SecurityError):
            ensure_confined_path(sandbox, sandbox / ".." / "secret.txt")

        link = sandbox / "evil.pdf"
        os.symlink(outside, link)
        with self.assertRaises(SecurityError):
            ensure_confined_path(sandbox, link)

        inside = sandbox / "input.pdf"
        inside.write_bytes(b"%PDF-1.4\n")
        self.assertEqual(ensure_confined_path(sandbox, inside), inside.resolve())

    def test_macro_extensions_and_embedded_vba_rejected(self) -> None:
        for ext in ("docm", "xlsm", "pptm", "exe", "sh"):
            with self.assertRaises(SecurityError) as ctx:
                sanitize_filename(f"invoice.{ext}")
            self.assertEqual(ctx.exception.status_code, 415)

        # Spoofed .docx containing embedded word/vbaProject.bin
        macro_docx = _make_zip(
            self.tmp / "macro.docx",
            {
                "[Content_Types].xml": b"<Types/>",
                "word/document.xml": b"<w:document/>",
                "word/vbaProject.bin": b"\x00\x01VBA_PAYLOAD",
            },
        )
        with self.assertRaises(SecurityError) as ctx:
            validate_operation_and_file(
                operation="office_to_pdf",
                file_path=macro_docx,
                original_filename="macro.docx",
                max_upload_bytes=10 * 1024 * 1024,
                max_unzip_bytes=50 * 1024 * 1024,
                max_unzip_ratio=100.0,
                max_zip_entries=2000,
            )
        self.assertEqual(ctx.exception.status_code, 415)
        self.assertIn("MACRO", ctx.exception.code)

    def test_zip_bomb_rejected_by_ratio_and_entry_count(self) -> None:
        # High compression ratio bomb: 2 MiB of zeros compresses to ~2 KiB (> 500x ratio)
        bomb = _make_zip(
            self.tmp / "bomb.docx",
            {
                "[Content_Types].xml": b"<Types/>",
                "word/document.xml": b"0" * (2 * 1024 * 1024),
            },
        )
        with self.assertRaises(SecurityError) as ctx:
            validate_operation_and_file(
                operation="office_to_pdf",
                file_path=bomb,
                original_filename="bomb.docx",
                max_upload_bytes=10 * 1024 * 1024,
                max_unzip_bytes=50 * 1024 * 1024,
                max_unzip_ratio=50.0,
                max_zip_entries=2000,
            )
        self.assertEqual(ctx.exception.status_code, 413)
        self.assertIn("ZIP_BOMB", ctx.exception.code)

        # Entry count bomb
        many_entries = {"[Content_Types].xml": b"<Types/>"}
        for i in range(60):
            many_entries[f"word/p_{i}.xml"] = b"<x/>"
        entry_bomb = _make_zip(self.tmp / "many.docx", many_entries)
        with self.assertRaises(SecurityError) as ctx2:
            validate_operation_and_file(
                operation="office_to_pdf",
                file_path=entry_bomb,
                original_filename="many.docx",
                max_upload_bytes=10 * 1024 * 1024,
                max_unzip_bytes=50 * 1024 * 1024,
                max_unzip_ratio=100.0,
                max_zip_entries=25,
            )
        self.assertEqual(ctx2.exception.status_code, 413)

    def test_magic_byte_spoofing_and_oversized_upload_rejected(self) -> None:
        spoofed_ps = self.tmp / "fake.ps"
        spoofed_ps.write_bytes(b"\x89PNG\r\n\x1a\nNOT_POSTSCRIPT")
        with self.assertRaises(SecurityError) as ctx:
            validate_operation_and_file(
                operation="ps_to_pdf",
                file_path=spoofed_ps,
                original_filename="fake.ps",
                max_upload_bytes=1024 * 1024,
                max_unzip_bytes=10 * 1024 * 1024,
                max_unzip_ratio=100.0,
                max_zip_entries=2000,
            )
        self.assertEqual(ctx.exception.status_code, 415)

        oversized = self.tmp / "big.ps"
        oversized.write_bytes(b"%!PS-Adobe-3.0\n" + (b"A" * 4096))
        with self.assertRaises(SecurityError) as ctx2:
            validate_operation_and_file(
                operation="ps_to_pdf",
                file_path=oversized,
                original_filename="big.ps",
                max_upload_bytes=1024,
                max_unzip_bytes=10 * 1024 * 1024,
                max_unzip_ratio=100.0,
                max_zip_entries=2000,
            )
        self.assertEqual(ctx2.exception.status_code, 413)

    def test_valid_ps_pub_ofd_docx_accepted(self) -> None:
        ps = self.tmp / "ok.ps"
        ps.write_bytes(b"%!PS-Adobe-3.0\nshowpage\n")
        v1 = validate_operation_and_file("ps_to_pdf", ps, "ok.ps", 10_000_000, 50_000_000, 100.0, 2000)
        self.assertEqual(v1.extension, "ps")

        pub = self.tmp / "flyer.pub"
        pub.write_bytes(OLE2_MAGIC + b"\x00" * 64)
        v2 = validate_operation_and_file("office_to_pdf", pub, "flyer.pub", 10_000_000, 50_000_000, 100.0, 2000)
        self.assertEqual(v2.extension, "pub")

        ofd = _make_zip(self.tmp / "invoice.ofd", {"OFD.xml": b"<ofd:OFD/>", "Doc_0/Document.xml": b"<doc/>"})
        v3 = validate_operation_and_file("ofd_to_pdf", ofd, "invoice.ofd", 10_000_000, 50_000_000, 100.0, 2000)
        self.assertEqual(v3.extension, "ofd")

        docx = _make_zip(
            self.tmp / "report.docx",
            {"[Content_Types].xml": b"<Types/>", "word/document.xml": b"<w:document/>"},
        )
        v4 = validate_operation_and_file("office_to_pdf", docx, "report.docx", 10_000_000, 50_000_000, 100.0, 2000)
        self.assertEqual(v4.extension, "docx")

    def test_size_bucket_never_reveals_exact_size(self) -> None:
        self.assertEqual(size_bucket(1234), "<100KB")
        self.assertEqual(size_bucket(500_000), "100KB-1MB")
        self.assertEqual(size_bucket(3_000_000), "1MB-5MB")
        self.assertEqual(size_bucket(12_000_000), "5MB-20MB")
        self.assertEqual(size_bucket(30_000_000), ">20MB")


if __name__ == "__main__":
    unittest.main()
