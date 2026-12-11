# Conversion Server Privacy Statement

This notice applies **only** when you configure a self-hosted conversion server in **Settings > Conversion server** and choose a server-backed tool (`PUB`, `PS`, `OFD`) or explicitly opt into **High quality (server)** / **Retry with server**.

1. **Default is 100% On-Device:** Without a configured server URL, PDF Tools never transmits your documents over the network.
2. **Where Your File Goes:** When you approve a server conversion, the selected file is uploaded over encrypted HTTPS (with your configured API token) **exclusively to the server URL you entered**. PDF Tools has no default cloud server and never sends files to us or any third party.
3. **Temporary Processing Only:** The reference conversion server stores uploaded files in a temporary in-memory (`tmpfs`) job directory, deletes the input immediately after conversion, deletes the output immediately after your device downloads it, and automatically purges any uncollected job after its configured TTL (default 10 minutes).
4. **Minimal Non-Content Logs:** The reference server records only technical metadata (anonymous job ID, operation type, coarse size bucket, duration, status, and error code). Filenames, document contents, and API tokens are never logged.
5. **Operator Control:** Because the server is self-hosted, actual server-side handling is controlled by whoever operates that server. Only configure a server you operate or trust.
6. **Your Control:** You can enable **"Ask before sending files to the server"** (on by default), restrict large uploads (> 20 MB) to Wi-Fi, pin your server's TLS certificate, or clear the server URL at any time to return to strictly offline mode.
