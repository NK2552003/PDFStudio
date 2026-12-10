# Google Play Store Listing Draft

## App Title (max 30 chars)
`PDF Tools` (9 chars — compliant, no emojis, no buzzwords, no ALL CAPS)

## Short Description (max 80 chars)
`Private, offline PDF editor, scanner, converter, reader, and invoice maker.` (75 chars)

## Full Description
PDF Tools puts every essential PDF utility on your phone — completely offline and private by default.

**Organize & Edit**
- Merge, split, extract, reorder, rotate, crop, and halve PDF pages
- Annotate, highlight, draw, add watermarks, page numbers, headers, footers, and overlays
- Create PDFs from scratch, rich text, camera scans with automatic deskew, webpages, images, collages, cards, and fillable forms

**Compress, Repair & OCR**
- Shrink PDF size with presets or custom DPI/JPEG quality
- Convert to grayscale, invert for night reading, web-optimize, flatten, rasterize, repair damaged PDFs, and export archival PDF/A
- Offline OCR (ML Kit & Tesseract) to turn scans into searchable PDFs

**Security & Privacy**
- AES-256 password protection, unlock, visual & PKCS#12 digital signatures, permanent redaction, metadata removal, and strong password generator
- Biometric / device PIN App Lock with separate Invoices lock

**Convert & Invoice**
- On-device conversions between PDF and Images (JPG, PNG, WEBP, HEIC, SVG, TIFF), DOCX/XLSX/PPTX/ODF, Markdown, RTF, HTML, EPUB, and EML
- Optional self-hosted server support for PUB, PS, OFD, and LibreOffice high-fidelity Office exports
- Full offline invoice generator with GST/VAT/tax breakdown, ZUGFeRD/Factur-X XML, EPC/UPI QR codes, client catalog, and JSON backup

**Reader, Printer & File Manager**
- Fast PDF reader with zoom, night mode, full-text search, bookmarks, and Continue Reading
- Virtual Android PrintService ("PDF Tools – Save as PDF") saving straight into your private library
- 4-tab File Manager (Recents, Results, Favorites, Library) with batch actions and storage cleanup

**Zero Accounts. Zero Ads. Zero Trackers.**
All processing happens locally on your device. No sign-in required.

## Data Safety Form Summary
- **Does your app collect or share any required user data types?** **No** (default offline configuration).
- **Is all user data encrypted in transit?** Yes (HTTPS enforced by `network_security_config.xml` if user configures an optional self-hosted server).
- **Account creation / deletion:** Not applicable (no accounts or remote storage).
- **Permissions declared:**
  - `CAMERA` (optional, runtime — Camera Scan / Edit PDF photo)
  - `POST_NOTIFICATIONS` (optional, Android 13+ runtime — background job notifications)
  - `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_DATA_SYNC` (WorkManager long-running PDF jobs)
  - `INTERNET` (optional — Webpage to PDF and user-configured self-hosted server only)
  - Zero broad storage permissions (`READ_EXTERNAL_STORAGE` / `MANAGE_EXTERNAL_STORAGE` are NOT requested; SAF & Photo Picker only).
