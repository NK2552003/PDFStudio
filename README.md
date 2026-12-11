# PDF Tools

A privacy-first, 100% on-device Android PDF suite built with Kotlin, Jetpack Compose, Material 3, Room, WorkManager, and Hilt.

## Highlights
- **Complete On-Device Suite**: Organize, Edit, Sign, Redact, Compress, Repair, OCR, Convert, Create, Invoice (with GST/VAT/ZUGFeRD/Factur-X & UPI QR), Read, Compare, Verify, and Print.
- **Privacy by Default**: No account, no sign-in, no ads, zero analytics trackers, `allowBackup="false"`, HTTPS-only `network_security_config.xml`, and private `noBackupFilesDir` scratch storage that auto-cleans after jobs.
- **System Integration**:
  - Android `PrintService` virtual printer (**PDF Tools – Save as PDF**) saving printed documents directly into the private app library for immediate post-processing.
  - Multi-format Share & View targets (`ACTION_VIEW`, `ACTION_SEND`, `ACTION_SEND_MULTIPLE`) opening a smart **"What do you want to do?"** tool picker.
  - 4 static launcher shortcuts + 2 dynamic most-used shortcuts, Jetpack Glance home-screen widget, and Quick Settings Tile for Scan to PDF.
  - Biometric / device PIN App Lock with configurable timeout plus separate Invoices lock.
- **Optional Self-Hosted Server**: Only `PUB`, `PS`, `OFD`, and optional LibreOffice high-fidelity Office conversions require connecting your own server (see `CONTRIBUTING_SERVER.md`).

## Architecture
- `:app` — Application shell, `MainActivity`, `PdfToolsNavGraph`, `PdfToolsPrintService`, Glance Widget, Quick Tile, Shortcuts, Biometric Lock.
- `:core:data` — `ToolRegistry`, Room database (v4 with explicit migrations), DataStore preferences & full JSON backup/restore.
- `:core:ui` — Material 3 Design Tokens, Motion system, reusable scaffolds & components, EN & HI localization.
- `:core:pdf` — PDFBox-Android / OpenPDF / Bouncy Castle processing engines, Hybrid viewer renderer, PDF/A & signature checks, `PdfToolWorker`, `GlobalCrashHandler`.
- `:core:convert` — On-device Office (POI), ODF, Markdown, RTF, HTML, EPUB, EML, SVG, TIFF, WEBP/HEIC/JPG/PNG converters + optional self-hosted HTTP client.
- `:core:ocr` — Offline ML Kit Text Recognition & Tesseract4Android + OpenCV scan deskew/enhancement.
- `:core:invoice` — `BigDecimal` invoice & tax engine, Room catalog/clients/drafts/templates, ZUGFeRD/Factur-X XML, EPC & UPI QR.
- `:feature:*` — Modular Compose UI screens (`home`, `organize`, `security`, `edit`, `optimize`, `create`, `invoices`, `convert`, `viewer`, `viewcheck`, `extras`).

## Build & Test
```bash
./gradlew :app:assembleDebug
./gradlew :core:pdf:testDebugUnitTest :core:convert:testDebugUnitTest :core:invoice:testDebugUnitTest :core:ocr:testDebugUnitTest :app:testDebugUnitTest
./gradlew :app:bundleRelease
```

## Release Signing Environment Variables
Set the following environment variables for signed release AAB builds (never commit keystores or secrets):
- `KEYSTORE_PATH` — path to your upload keystore (`.jks`)
- `STORE_PASSWORD` — keystore password
- `KEY_PASSWORD` — key password (alias `upload`)

## Publishing a GitHub Release
Run the **Release** workflow manually from the default branch and provide a new semantic version and release notes. The workflow verifies the Android build, tests, and lint, increments `versionCode`, updates `versionName` and `CHANGELOG.md`, creates a `v<version>` tag, and publishes the signed APK as a GitHub Release asset.

Configure these repository Actions secrets before publishing:
- `ANDROID_KEYSTORE_BASE64` — base64-encoded upload keystore (`.jks`)
- `STORE_PASSWORD` — keystore password
- `KEY_PASSWORD` — key password for alias `upload`

The workflow commits the release version and changelog directly to the default branch, so the workflow token must be allowed to push there.
