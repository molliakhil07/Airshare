export interface DeviceInfo {
  id: string;
  name: string;
  type: 'windows' | 'android' | 'browser';
  ip: string;
  lastSeen: number;
}

export interface TransferProgress {
  id: string;
  fileName: string;
  fileSize: number;
  transferredBytes: number;
  speed: number; // bytes per second
  eta: number; // seconds
  progress: number; // 0 - 100
  status: 'queued' | 'transferring' | 'completed' | 'failed' | 'cancelled';
  direction: 'upload' | 'download';
  error?: string;
}

export interface ServerStatus {
  port: number;
  addresses: string[];
  pairingCode: string;
  qrCodeUrl: string;
  connectedDevices: DeviceInfo[];
}
