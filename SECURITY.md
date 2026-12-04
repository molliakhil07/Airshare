# Security Design

AirShare 3.0.0 implements security through:

- **Secure Pairing**: Uses a dynamic 6-digit code for pairing sessions.
- **Token-based Authentication**: Each session uses a unique 16-byte random token for API access.
- **Isolated File Access**: The server restricts access to files only through authorized tokens.
- **Path Traversal Protection**: Filenames are sanitized, and all file operations are relative to an isolated storage directory.
- **Chunked Transfer Verification**: Supports large-file integrity checks (verification mechanism to be expanded).
- **No Cloud Dependencies**: All data transfers occur locally between devices.
