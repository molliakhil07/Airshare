# Transfer Architecture

AirShare 3.0.0 uses a stream-based chunking architecture to support files up to 124 GB:

1. **Chunking**: Files are broken into smaller chunks on the client side (e.g., 5MB per chunk).
2. **Sequential Upload**: Chunks are uploaded individually and written to a temporary server directory.
3. **Assembly**: Once all chunks are confirmed as received, the server assembles them into the final file in the storage directory.
4. **Cleanup**: Temporary chunks are deleted immediately after assembly to save disk space.

This design ensures minimal memory usage on both the client (browser) and the server (Node.js).
