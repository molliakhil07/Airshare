import express from 'express';
import http from 'http';
import { WebSocketServer, WebSocket } from 'ws';
import path from 'path';
import fs from 'fs-extra';
import cors from 'cors';
import os from 'os';
import crypto from 'crypto';
import multer from 'multer';

const app = express();
const server = http.createServer(app);
const wss = new WebSocketServer({ server });

app.use(cors());
app.use(express.json());

// Storage path for received files
const STORAGE_DIR = path.join(process.cwd(), 'storage');
fs.ensureDirSync(STORAGE_DIR);

// Temp path for chunks
const TEMP_DIR = path.join(STORAGE_DIR, '.temp');
fs.ensureDirSync(TEMP_DIR);

let pairingCode = Math.floor(100000 + Math.random() * 900000).toString();
const activeSessions = new Set<string>();

// Get local IP addresses
export function getLocalIpAddresses(): string[] {
  const interfaces = os.networkInterfaces();
  const addresses: string[] = [];
  for (const k in interfaces) {
    for (const k2 of interfaces[k] || []) {
      if (k2.family === 'IPv4' && !k2.internal) {
        addresses.push(k2.address);
      }
    }
  }
  return addresses.length > 0 ? addresses : ['127.0.0.1'];
}

// API Routes
app.get('/api/status', (req, res) => {
  res.json({
    status: 'online',
    addresses: getLocalIpAddresses(),
    pairingCode,
  });
});

app.post('/api/pair', (req, res) => {
  const { code } = req.body;
  if (code === pairingCode) {
    const token = crypto.randomBytes(16).toString('hex');
    activeSessions.add(token);
    res.json({ success: true, token });
  } else {
    res.status(401).json({ success: false, message: 'Invalid pairing code' });
  }
});

// Middleware to check authentication
const authenticate = (req: any, res: any, next: any) => {
  const token = req.headers['x-auth-token'] || req.query.token;
  if (activeSessions.has(token as string)) {
    next();
  } else {
    res.status(403).json({ error: 'Unauthorized' });
  }
};

// List files available on Windows to download to Android
app.get('/api/files', authenticate, async (req, res) => {
  try {
    const files = await fs.readdir(STORAGE_DIR);
    const fileList = [];
    for (const file of files) {
      if (file === '.temp') continue;
      const filePath = path.join(STORAGE_DIR, file);
      const stats = await fs.stat(filePath);
      if (stats.isFile()) {
        fileList.push({
          name: file,
          size: stats.size,
          updatedAt: stats.mtimeMs,
        });
      }
    }
    res.json({ files: fileList });
  } catch (err: any) {
    res.status(500).json({ error: err.message });
  }
});

// Chunked Upload Endpoint supporting up to 124GB files without RAM exhaustion
app.post('/api/upload/chunk', authenticate, async (req, res) => {
  const transferId = req.headers['x-transfer-id'] as string;
  const chunkIndex = parseInt(req.headers['x-chunk-index'] as string, 10);
  const totalChunks = parseInt(req.headers['x-total-chunks'] as string, 10);
  const fileName = req.headers['x-file-name'] as string;

  if (!transferId || isNaN(chunkIndex) || !fileName) {
    return res.status(400).json({ error: 'Missing headers' });
  }

  const fileTempDir = path.join(TEMP_DIR, transferId);
  await fs.ensureDir(fileTempDir);
  const chunkPath = path.join(fileTempDir, `chunk_${chunkIndex}`);

  const writeStream = fs.createWriteStream(chunkPath);
  req.pipe(writeStream);

  writeStream.on('finish', async () => {
    try {
      const files = await fs.readdir(fileTempDir);
      if (files.length === totalChunks) {
        // Handle duplicate filenames safely
        let finalPath = path.join(STORAGE_DIR, fileName);
        if (await fs.pathExists(finalPath)) {
          const ext = path.extname(fileName);
          const base = path.basename(fileName, ext);
          finalPath = path.join(STORAGE_DIR, `${base}_${Date.now()}${ext}`);
        }

        const finalStream = fs.createWriteStream(finalPath);
        for (let i = 0; i < totalChunks; i++) {
          const cPath = path.join(fileTempDir, `chunk_${i}`);
          const data = await fs.readFile(cPath);
          finalStream.write(data);
          await fs.remove(cPath);
        }
        finalStream.end();

        finalStream.on('finish', async () => {
          await fs.remove(fileTempDir);
          broadcastWebSocket({ type: 'TRANSFER_COMPLETE', transferId, fileName });
        });
      }
      res.json({ success: true, chunkIndex });
    } catch (err: any) {
      res.status(500).json({ error: err.message });
    }
  });

  writeStream.on('error', (err) => {
    res.status(500).json({ error: err.message });
  });
});

// Download Endpoint for PC -> Mobile
app.get('/api/download/:fileName', authenticate, (req, res) => {
  const fileName = req.params.fileName;
  const filePath = path.join(STORAGE_DIR, fileName);

  if (!fs.existsSync(filePath)) {
    return res.status(404).send('File not found');
  }

  res.download(filePath, fileName);
});

// WebSocket Connection
const clients = new Set<WebSocket>();

wss.on('connection', (ws) => {
  clients.add(ws);

  ws.on('message', (message) => {
    try {
      const data = JSON.parse(message.toString());
      broadcastWebSocket(data, ws);
    } catch (e) {}
  });

  ws.on('close', () => {
    clients.delete(ws);
  });
});

function broadcastWebSocket(data: any, ignoreWs?: WebSocket) {
  const msg = JSON.stringify(data);
  clients.forEach((client) => {
    if (client !== ignoreWs && client.readyState === WebSocket.OPEN) {
      client.send(msg);
    }
  });
}

export function startServer(port = 5000) {
  // Serve static web app after API routes
  const webPath = path.join(__dirname, '../dist');
  app.use(express.static(webPath));

  // Fallback to index.html for SPA routing
  app.get('*', (req, res) => {
    res.sendFile(path.join(webPath, 'index.html'));
  });

  server.listen(port, () => {
    console.log(`AirShare Server running on port ${port}`);
  });
}
