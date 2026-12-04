# AirShare 3.0.0

AirShare is a private, fast, wireless file-sharing application that connects a Windows PC and an Android phone.

## Features
- Bidirectional transfer between Windows PC and Android phones.
- Support for files up to 124 GB.
- QR-code based pairing.
- Local network transfer via Wi-Fi.
- Secure session-based authentication.

## Getting Started

1. Ensure your PC and Android phone are on the same local Wi-Fi network.
2. Launch AirShare on your Windows PC.
3. Open the connection URL or scan the QR code displayed on your PC screen using Chrome on your Android device.

## Architecture

- **Desktop**: Electron application running a local Express.js backend.
- **Mobile**: Responsive web interface served by the desktop application.
- **Transfer**: Stream-based chunked transfers supporting large files.

## Documentation
- See `ARCHITECTURE.md` for internal design.
- See `SECURITY.md` for security implementation details.
