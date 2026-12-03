import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { createServer } from 'http';
import { app } from '../index.js';
import { authService } from '../services/auth.service.js';
import type { AddressInfo } from 'net';

/**
 * Integration tests for the transfer API routes, including cancellation.
 * Spins up the real Express app on an ephemeral port and makes HTTP requests
 * with a valid JWT token obtained through the pairing flow.
 */

describe('Transfer API routes', () => {
  let server: ReturnType<typeof createServer>;
  let baseUrl: string;
  let token: string;
  let sessionId: string;

  beforeEach(async () => {
    server = createServer(app);
    await new Promise<void>((resolve) => server.listen(0, resolve));
    const addr = server.address() as AddressInfo;
    baseUrl = `http://127.0.0.1:${addr.port}`;

    // Set up a valid pairing PIN and verify it to get a real JWT token.
    authService.generatePin();
    const pinInfo = authService.getCurrentPin();
    const pin = pinInfo?.pin;

    if (!pin) {
      throw new Error('No pairing PIN generated');
    }

    const result = authService.verifyPin(pin, 'Test Device', '127.0.0.1');

    if (!result.success || !result.token || !result.session) {
      throw new Error('Failed to set up test pairing session');
    }

    token = result.token;
    sessionId = result.session.id;
  });

  afterEach(async () => {
    await new Promise<void>((resolve) => server.close(resolve));
  });

  const apiFetch = async (
    path: string,
    options: RequestInit = {}
  ): Promise<Response> => {
    return fetch(`${baseUrl}${path}`, {
      ...options,
      headers: {
        ...(options.headers || {}),
        Authorization: `Bearer ${token}`,
      },
    });
  };

  it('cancels an active transfer via DELETE /api/transfers/:id', async () => {
    // Create a transfer
    const createRes = await apiFetch('/api/transfers', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        fileName: 'cancel-me.bin',
        fileSize: 1024,
        mimeType: 'application/octet-stream',
        chunkSize: 1024,
      }),
    });

    expect(createRes.ok).toBe(true);
    const createData = await createRes.json();
    const transferId = createData.data.id;

    // Cancel it
    const cancelRes = await apiFetch(`/api/transfers/${transferId}`, {
      method: 'DELETE',
    });

    expect(cancelRes.ok).toBe(true);
    const cancelData = await cancelRes.json();
    expect(cancelData.success).toBe(true);

    // Verify status
    const statusRes = await apiFetch(`/api/transfers/${transferId}/status`);

    expect(statusRes.ok).toBe(true);
    const statusData = await statusRes.json();
    expect(statusData.data.status).toBe('cancelled');
  });

  it('returns 404 when cancelling a non-existent transfer', async () => {
    const res = await apiFetch('/api/transfers/non-existent-id', {
      method: 'DELETE',
    });

    expect(res.status).toBe(404);
  });

  it('rejects chunks for a cancelled transfer', async () => {
    const createRes = await apiFetch('/api/transfers', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        fileName: 'cancel-chunks.bin',
        fileSize: 1024,
        mimeType: 'application/octet-stream',
        chunkSize: 1024,
      }),
    });

    expect(createRes.ok).toBe(true);
    const transferId = (await createRes.json()).data.id;

    // Cancel it first
    await apiFetch(`/api/transfers/${transferId}`, { method: 'DELETE' });

    // Then try to upload a chunk — should be rejected
    const chunkRes = await apiFetch(
      `/api/transfers/${transferId}/chunks/0`,
      {
        method: 'PUT',
        body: Buffer.alloc(1024),
        headers: {
          'Content-Type': 'application/octet-stream',
        },
      }
    );

    expect(chunkRes.status).toBe(400);
  });
});
