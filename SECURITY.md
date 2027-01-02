# Security Policy

## Reporting a Vulnerability

If you discover a security issue in **BYD Pulse**, please **do not open a public GitHub issue**.

Instead, report it privately via GitHub's **Private Vulnerability Reporting**:
https://github.com/BYDPulse/BYDPulse/security/advisories/new

Include:
- Affected version (e.g. `v2027.1.2`) and vehicle/DiLink firmware
- Steps to reproduce or proof of concept
- Potential impact

We will acknowledge reports within a few days and coordinate a fix before public disclosure.

## Supported Versions

Only the latest stable release (and active pre-release cycle) receive security fixes:

| Version | Supported |
|---|---|
| `2027.1.x` | ✅ |
| Older releases | ❌ (please update via OTA or GitHub Releases) |

## Security & Safety Design Notes

- **No root / no destructive operations**: BYD Pulse never writes ECUs, firmware, coding, or fault codes.
- **Hardware safety gate**: Physical movement (seats, windows, tailgate Open/Close) and drive-mode writes require Park + stationary (`Seats.mayMove(gear, speed)`).
- **OTA integrity**: In-app updates verify the downloaded APK's SHA-256 checksum immediately before `pm install -r`.
- **Watchdog & shortcut integrity**: Staged scripts and helper APKs verify SHA-256 before execution/installation.
- **Local QR servers**: Temporary LAN servers (`ReportServer`, ABRP setup) run only while the dialog is open and require a random 96-bit pairing token (`?k=...`) on every request.
- **ADB authentication**: Local loopback ADB (`127.0.0.1:5555`) uses RSA-2048 + `NONEwithRSA` strictly as required by Android's `adbd` protocol.
- **Secrets excluded from plaintext backups**: API tokens/credentials (such as `abrp_token` and `abrp_api_key`) are excluded from external-storage snapshots.
