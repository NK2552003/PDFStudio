# Changelog

## 1.0.0 (Phases 1–8 Complete)

### Phase 8 — Extras, System Integration & Release Hardening
- **PDF Printer (`PdfToolsPrintService`)**: Virtual Android printer *"PDF Tools – Save as PDF"* streaming print jobs off-thread into the private library with source app, timestamp, and page count, immediate result screen (Open, Save to…, Share, Use in another tool), and setup guide with live Enabled/Not enabled detection.
- **File Manager & History**: 4-tab manager (Recents, Results, Favorites, Library), search, sort (Date/Name/Size), multi-select (Share, Delete, Merge, Compress), rename, details, graceful SAF expiration notice, and storage cleanup preview dialog.
- **Share Targets, Shortcuts, Widget & Quick Tile**: Multi-MIME `ACTION_VIEW`/`SEND`/`SEND_MULTIPLE` landing in *"What do you want to do?"* sheet, 4 static + 2 dynamic shortcuts, Jetpack Glance home-screen widget, and Quick Settings Tile for Scan to PDF.
- **Security & Privacy**: Biometric/PIN App Lock + separate Invoices lock + timeout setting, `allowBackup="false"`, HTTPS-only `network_security_config.xml`, minimized `file_paths.xml`, `noBackupFilesDir` scratch folder, opt-in sanitized `GlobalCrashHandler`, debug `StrictMode`.
- **Complete Settings & 3-Screen Onboarding**: Full 11-section Settings screen with unified JSON Backup & Restore (settings + favorites + invoices), Open-Source Licenses, Privacy Policy, Terms, FAQ, and sanitized diagnostics export.
- **Release Hardening**: R8 minify + resource shrinking, AAB ABI/density/language splits, 16 KB ELF page alignment (`useLegacyPackaging = false`), Baseline & Startup Profiles, Play targetSdk 36, Android 14+ `foregroundServiceType="dataSync"`, EN/HI 100% string parity, and fuzz/audit test suite.

### Phases 1–7
- Phase 1: Design system, 11-category `ToolRegistry`, home screen, adaptive layouts, EN/HI localization.
- Phase 2: Organize & Security PDF engines (Merge, Split, Extract, Remove, Sort, Rotate, Protect, Unlock, Sign, Redact, Metadata, Password Generator).
- Phase 3: Edit, Optimize & Repair tools (Canvas editor, Annotate, Watermark, Page Numbers, Header/Footer, Overlay, Compress, Grayscale, Invert, Linearize, Repair, Rasterize, Flatten, PDF/A).
- Phase 4: Create & Print tools (Compose/Write PDF, Camera Scan & Deskew, Webpage to PDF, Images/Collage/Card, Form Creator, Job Application PDF, Booklet/Poster/Halve, Bookmarks, Extract Images/Text).
- Phase 5: On-device & Server Conversion engines + Offline ML Kit/Tesseract OCR.
- Phase 6: Complete `BigDecimal` Invoice & Quote suite (ZUGFeRD/Factur-X, GST/VAT/Sales Tax, EPC & UPI QR, Room catalog/clients/drafts).
- Phase 7: Built-in Hybrid PDF Viewer/Reader + View & Check tools (Compare PDFs, FTS4 Multi-PDF Search, Check PDF/A, Verify Signatures, Viewer Preferences).
