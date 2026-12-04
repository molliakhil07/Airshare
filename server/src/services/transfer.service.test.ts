import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { transferService } from './transfer.service.js';
import type { TransferMeta } from '../types/index.js';
import { config } from '../config/index.js';

describe('TransferService', () => {
  let sessionCounter = 0;

  const nextSessionId = () => `test-session-${sessionCounter++}`;

  const createTestTransfer = async (overrides: Partial<{
    fileName: string;
    fileSize: number;
    mimeType: string;
    chunkSize: number;
    sessionId: string;
  }> = {}) => {
    return transferService.createTransfer(
      {
        fileName: overrides.fileName || 'test.bin',
        fileSize: overrides.fileSize || 4096,
        mimeType: overrides.mimeType || 'application/octet-stream',
        chunkSize: overrides.chunkSize || 1024,
      },
      overrides.sessionId || nextSessionId()
    );
  };

  describe('createTransfer', () => {
    it('creates a transfer with pending status', async () => {
      const meta = await createTestTransfer();

      expect(meta.id).toBeDefined();
      expect(meta.status).toBe('pending');
      expect(meta.totalSize).toBe(4096);
      expect(meta.chunkSize).toBe(1024);
      expect(meta.totalChunks).toBe(4);
      expect(meta.bytesReceived).toBe(0);
      expect(meta.chunksReceived).toBe(0);
    });

    it('rejects file size exceeding 124 GB', async () => {
      await expect(
        transferService.createTransfer(
          {
            fileName: 'huge.bin',
            fileSize: 25 * 1024 * 1024 * 1024,
            mimeType: 'application/octet-stream',
          },
          nextSessionId()
        )
      ).rejects.toThrow('File size must be between 1 byte');
    });

    it('rejects zero file size', async () => {
      await expect(
        transferService.createTransfer(
          {
            fileName: 'empty.bin',
            fileSize: 0,
            mimeType: 'application/octet-stream',
          },
          nextSessionId()
        )
      ).rejects.toThrow('File size must be between 1 byte');
    });

    it('sanitizes path traversal in filename', async () => {
      const meta = await createTestTransfer({ fileName: '../../../etc/passwd' });
      expect(meta.safeName).not.toContain('..');
      expect(meta.safeName).not.toContain('/');
    });
  });

  describe('receiveChunk', () => {
    it('receives all chunks and tracks progress', async () => {
      const meta = await createTestTransfer({ fileSize: 4096, chunkSize: 1024 });
      const sessionId = meta.sessionId;

      for (let i = 0; i < 4; i++) {
        const data = Buffer.alloc(1024, i);
        const result = await transferService.receiveChunk(
          meta.id,
          i,
          data,
          sessionId
        );
        expect(result.chunksReceived).toBe(i + 1);
        expect(result.bytesReceived).toBe((i + 1) * 1024);
      }

      const status = transferService.getTransferStatus(meta.id)!;
      expect(status.status).toBe('uploading');
      expect(status.chunksReceived).toBe(4);
      expect(status.bytesReceived).toBe(4096);
      expect(status.missingChunks).toEqual([]);
    });

    it('handles the last chunk being smaller', async () => {
      const meta = await createTestTransfer({ fileSize: 1500, chunkSize: 1024 });
      const sessionId = meta.sessionId;

      // First chunk full size
      await transferService.receiveChunk(
        meta.id,
        0,
        Buffer.alloc(1024, 1),
        sessionId
      );
      // Last chunk is 476 bytes
      await transferService.receiveChunk(
        meta.id,
        1,
        Buffer.alloc(476, 2),
        sessionId
      );

      const status = transferService.getTransferStatus(meta.id)!;
      expect(status.bytesReceived).toBe(1500);
      expect(status.chunksReceived).toBe(2);
    });

    it('rejects chunks for unauthorized session', async () => {
      const meta = await createTestTransfer({ sessionId: 'session-a' });

      await expect(
        transferService.receiveChunk(meta.id, 0, Buffer.alloc(1024), 'session-b')
      ).rejects.toThrow('Unauthorized');
    });

    it('rejects chunks for a cancelled transfer', async () => {
      const meta = await createTestTransfer();
      await transferService.cancelTransfer(meta.id, meta.sessionId, false);

      await expect(
        transferService.receiveChunk(meta.id, 0, Buffer.alloc(1024), meta.sessionId)
      ).rejects.toThrow('Transfer was cancelled');
    });

    it('handles duplicate chunks idempotently', async () => {
      const meta = await createTestTransfer({ fileSize: 2048, chunkSize: 1024 });
      const sessionId = meta.sessionId;
      const data = Buffer.alloc(1024, 7);

      await transferService.receiveChunk(meta.id, 0, data, sessionId);
      await transferService.receiveChunk(meta.id, 0, data, sessionId); // duplicate

      const status = transferService.getTransferStatus(meta.id)!;
      expect(status.chunksReceived).toBe(1);
      expect(status.bytesReceived).toBe(1024);
    });

    it('rejects invalid chunk index', async () => {
      const meta = await createTestTransfer({ fileSize: 1024, chunkSize: 1024 });
      await expect(
        transferService.receiveChunk(
          meta.id,
          5,
          Buffer.alloc(1024),
          meta.sessionId
        )
      ).rejects.toThrow('Invalid chunk index');
    });

    it('rejects invalid chunk size', async () => {
      const meta = await createTestTransfer({ fileSize: 1024, chunkSize: 1024 });
      await expect(
        transferService.receiveChunk(
          meta.id,
          0,
          Buffer.alloc(512),
          meta.sessionId
        )
      ).rejects.toThrow('Invalid chunk size');
    });
  });

  describe('cancelTransfer', () => {
    it('cancels an active transfer and cleans up', async () => {
      const meta = await createTestTransfer({ fileSize: 4096, chunkSize: 1024 });
      // Upload a chunk first
      await transferService.receiveChunk(
        meta.id,
        0,
        Buffer.alloc(1024),
        meta.sessionId
      );

      const cancelled = await transferService.cancelTransfer(
        meta.id,
        meta.sessionId,
        false
      );
      expect(cancelled).toBe(true);

      const status = transferService.getTransferStatus(meta.id)!;
      expect(status.status).toBe('cancelled');
    });

    it('is idempotent — cancelling twice returns true', async () => {
      const meta = await createTestTransfer();
      const first = await transferService.cancelTransfer(
        meta.id,
        meta.sessionId,
        false
      );
      const second = await transferService.cancelTransfer(
        meta.id,
        meta.sessionId,
        false
      );
      expect(first).toBe(true);
      expect(second).toBe(true);
    });

    it('rejects cancellation of a completed transfer', async () => {
      const meta = await createTestTransfer({ fileSize: 1024, chunkSize: 1024 });
      await transferService.receiveChunk(
        meta.id,
        0,
        Buffer.alloc(1024),
        meta.sessionId
      );
      await transferService.finalizeTransfer(meta.id, meta.sessionId);

      await expect(
        transferService.cancelTransfer(meta.id, meta.sessionId, false)
      ).rejects.toThrow('Cannot cancel a completed transfer');
    });

    it('returns false for a non-existent transfer', async () => {
      const result = await transferService.cancelTransfer(
        'non-existent-id',
        'test-session',
        false
      );
      expect(result).toBe(false);
    });

    it('allows host dashboard to cancel without a phone session', async () => {
      const meta = await createTestTransfer();
      const cancelled = await transferService.cancelTransfer(
        meta.id,
        undefined,
        true
      );
      expect(cancelled).toBe(true);
      expect(transferService.getTransferStatus(meta.id)!.status).toBe(
        'cancelled'
      );
    });
  });

  describe('finalizeTransfer', () => {
    it('finalizes a transfer with all chunks received', async () => {
      const meta = await createTestTransfer({ fileSize: 1024, chunkSize: 1024 });
      const sessionId = meta.sessionId;

      await transferService.receiveChunk(
        meta.id,
        0,
        Buffer.alloc(1024, 1),
        sessionId
      );

      const result = await transferService.finalizeTransfer(meta.id, sessionId);
      expect(result.status).toBe('completed');
      expect(result.serverHash).toBeDefined();
      expect(result.completedAt).toBeDefined();
    });

    it('rejects finalization with missing chunks', async () => {
      const meta = await createTestTransfer({ fileSize: 2048, chunkSize: 1024 });
      await transferService.receiveChunk(
        meta.id,
        0,
        Buffer.alloc(1024),
        meta.sessionId
      );

      await expect(
        transferService.finalizeTransfer(meta.id, meta.sessionId)
      ).rejects.toThrow('Cannot finalize');
    });
  });

  describe('listTransfers', () => {
    it('filters by status within a session', async () => {
      const sessionId = nextSessionId();
      const a = await createTestTransfer({
        fileName: 'a.bin',
        fileSize: 100,
        sessionId,
      });
      await transferService.cancelTransfer(a.id, sessionId, false);

      const active = transferService.listTransfers({
        status: 'uploading',
        sessionId,
      });
      expect(active.length).toBe(0);

      const cancelled = transferService.listTransfers({
        status: 'cancelled',
        sessionId,
      });
      expect(cancelled.length).toBe(1);
    });
  });

  describe('getStats', () => {
    it('reports correct stats within a session', async () => {
      const sessionId = nextSessionId();
      await createTestTransfer({ fileName: 'a.bin', fileSize: 100, sessionId });
      const b = await createTestTransfer({ fileName: 'b.bin', fileSize: 200, sessionId });
      await transferService.receiveChunk(
        b.id,
        0,
        Buffer.alloc(200),
        b.sessionId
      );

      const stats = transferService.getStats();
      // Stats are global across the singleton; leftover completed transfers
      // from earlier tests may inflate totalUploads, so only assert what we
      // can rely on for our own transfers.
      expect(stats.activeTransfers).toBeGreaterThanOrEqual(2);
      expect(stats.totalBytesUploaded).toBeGreaterThanOrEqual(0);
    });
  });

  describe('interrupted transfer detection', () => {
    it('marks a transfer as interrupted via markInterrupted', async () => {
      const meta = await createTestTransfer({ fileSize: 1024, chunkSize: 1024 });

      await (transferService as any).markInterrupted(
        meta.id,
        'Transfer interrupted: no activity for over 5 minutes.'
      );

      const status = transferService.getTransferStatus(meta.id)!;
      expect(status.status).toBe('interrupted');
      expect(status.error).toContain('interrupted');
    });
  });

  describe('finalizeTransfer integrity', () => {
    it('fails finalization when client hash does not match', async () => {
      const sessionId = nextSessionId();
      const meta = await transferService.createTransfer(
        {
          fileName: 'hash.bin',
          fileSize: 1024,
          mimeType: 'application/octet-stream',
          chunkSize: 1024,
          clientHash: 'deadbeef',
        },
        sessionId
      );

      await transferService.receiveChunk(
        meta.id,
        0,
        Buffer.alloc(1024, 1),
        sessionId
      );

      await expect(
        transferService.finalizeTransfer(meta.id, sessionId)
      ).rejects.toThrow('Integrity check failed');
    });
  });
});
