import { useState, useEffect, useCallback } from 'react';
import {
  Send,
  Download,
  RefreshCw,
  Settings,
  QrCode,
  Wifi,
  WifiOff,
  Smartphone,
  Monitor,
  History,
  ShieldCheck,
  AlertCircle,
  X,
  LoaderCircle,
  Plus,
  FolderOpen,
  FileText,
  Trash2,
  Play,
  Pause,
  CheckCircle2,
  MonitorSmartphone,
} from 'lucide-react';
import {
  checkHealth,
  generatePairingPin,
  verifyPin,
  getSessions,
  disconnectPhoneSession,
  isAuthenticated,
  listShares,
  listSharesHost,
  shareFile,
  removeShare,
  getDownloadUrl,
  downloadFile,
  cancelDownload,
} from '../services/api';
import type { SharedFile } from '../types';
import type { ConnectionState } from '../types';
import TransferView from './TransferView';
import PairingView from './PairingView';
import HostDashboard from './HostDashboard';

interface ConnectedDevice {
  id: string;
  deviceName: string;
  active: boolean;
  createdAt: string;
  lastActivity: string;
}

type DashboardTab = 'send' | 'receive' | 'history' | 'settings';

export default function DashboardView() {
  const [serverOnline, setServerOnline] = useState(false);
  const [connectionState, setConnectionState] =
    useState<ConnectionState>('disconnected');
  const [connectedDevices, setConnectedDevices] =
    useState<ConnectedDevice[]>([]);
  const [activeTab, setActiveTab] = useState<DashboardTab>('send');
  const [pairingOpen, setPairingOpen] = useState(false);
  const [loading, setLoading] = useState(false);

  const isHostBrowser =
    typeof window !== 'undefined' &&
    /^(localhost|127\.0\.0\.1)$/.test(window.location.hostname);

  // ---------- Connection & health monitoring ----------

  const checkConnection = useCallback(async () => {
    try {
      await checkHealth();
      setServerOnline(true);

      if (!isHostBrowser) {
        setConnectionState(
          isAuthenticated() ? 'connected' : 'disconnected'
        );
      }
    } catch {
      setServerOnline(false);
      setConnectionState('error');
      setConnectedDevices([]);
    }
  }, [isHostBrowser]);

  useEffect(() => {
    void checkConnection();
    const interval = window.setInterval(() => void checkConnection(), 10000);
    return () => window.clearInterval(interval);
  }, [checkConnection]);

  // PC: refresh paired device list from server.
  useEffect(() => {
    if (!isHostBrowser || !serverOnline) {
      setConnectedDevices([]);
      return;
    }

    let cancelled = false;

    const refreshDevices = async () => {
      try {
        const sessions = await getSessions();
        if (cancelled) return;

        const activeDevices = sessions.filter((session) => session.active);
        setConnectedDevices(activeDevices);
        setConnectionState(
          activeDevices.length > 0 ? 'connected' : 'disconnected'
        );
      } catch {
        // Non-fatal; keep pairing/transfer UI usable.
      }
    };

    void refreshDevices();
    const interval = window.setInterval(() => void refreshDevices(), 2000);
    return () => {
      cancelled = true;
      window.clearInterval(interval);
    };
  }, [isHostBrowser, serverOnline]);

  const handleGeneratePairing = () => {
    setPairingOpen(true);
  };

  const handleDisconnect = async () => {
    setLoading(true);
    try {
      if (isHostBrowser) {
        const response = await fetch('/api/pair/sessions', {
          method: 'DELETE',
          credentials: 'same-origin',
        });
        if (!response.ok) throw new Error('Unable to disconnect paired devices.');
        setConnectedDevices([]);
        setConnectionState('disconnected');
      } else {
        await disconnectPhoneSession();
        setConnectionState('disconnected');
      }
    } catch (error) {
      console.error('Disconnect failed:', error);
    } finally {
      setLoading(false);
    }
  };

  const handlePaired = () => {
    setConnectionState('connected');
    setPairingOpen(false);
  };

  return (
    <div className="app">
      <header className="header">
        <div className="header-brand">
          <span className="header-title">AirShare.</span>
        </div>

        <div className="header-status">
          <span
            className={`status-dot ${
              connectionState === 'connected'
                ? 'connected'
                : connectionState === 'error'
                  ? 'error'
                  : ''
            }`}
          />
          {connectionState === 'connected' ? (
            <>
              <Wifi size={16} />
              <span>Connected</span>
              <button
                className="btn btn-secondary btn-small"
                onClick={() => void handleDisconnect()}
                disabled={loading}
                title="Disconnect paired device"
              >
                {loading ? <LoaderCircle size={14} /> : 'Disconnect'}
              </button>
            </>
          ) : connectionState === 'error' ? (
            <>
              <WifiOff size={16} />
              <span>Server offline</span>
            </>
          ) : (
            <span>Not paired</span>
          )}
          {!isHostBrowser && connectionState !== 'connected' && (
            <button
              className="btn btn-secondary btn-small"
              onClick={handleGeneratePairing}
              disabled={loading || !serverOnline}
              title="Pair with PC"
            >
              <Smartphone size={14} />
              Pair
            </button>
          )}
        </div>
      </header>

      <main className="main-content">
        {/* Pairing modal (PC triggers QR display) */}
        {pairingOpen && (
          <div className="modal-overlay" onClick={() => setPairingOpen(false)}>
            <div className="modal" onClick={(e) => e.stopPropagation()}>
              <PairingView
                serverOnline={serverOnline}
                onPaired={handlePaired}
              />
              <button
                className="btn btn-secondary btn-small"
                onClick={() => setPairingOpen(false)}
                style={{ marginTop: 16 }}
              >
                <X size={16} />
                Close
              </button>
            </div>
          </div>
        )}

        {!isHostBrowser ? (
          // ============ PHONE VIEW ============
          connectionState === 'connected' ? (
            <PhoneDashboard />
          ) : (
            <PairingView
              serverOnline={serverOnline}
              onPaired={handlePaired}
            />
          )
        ) : (
          // ============ PC VIEW ============
          connectionState === 'connected' && connectedDevices.length > 0 ? (
            <PCDashboard
              connectedDevices={connectedDevices}
              onTabChange={setActiveTab}
              activeTab={activeTab}
            />
          ) : (
            <div className="card fade-in">
              <div className="pairing-container">
                <Monitor size={56} color="var(--accent)" />
                <h2>Pair Your Devices</h2>
                <p className="text-secondary text-center" style={{ maxWidth: 400 }}>
                  Connect your Android phone and Windows PC to start transferring
                  files wirelessly.
                </p>
                <div
                  style={{
                    display: 'flex',
                    gap: 16,
                    flexWrap: 'wrap',
                    justifyContent: 'center',
                  }}
                >
                  <button
                    className="btn btn-primary"
                    onClick={handleGeneratePairing}
                    disabled={loading || !serverOnline}
                  >
                    <QrCode size={18} />
                    Show QR Code
                  </button>
                  <button
                    className="btn btn-secondary"
                    onClick={() => setPairingOpen(true)}
                    disabled={loading || !serverOnline}
                  >
                    <Smartphone size={18} />
                    Pair Phone
                  </button>
                </div>
              </div>
            </div>
          )
        )}
      </main>

      <footer className="app-footer">
        <span className="footer-credit">
          Built with <span aria-label="love">♥</span> in India
        </span>
        <a
          className="footer-portfolio-link"
          href="https://molli-portfolio.vercel.app/"
          target="_blank"
          rel="noopener noreferrer"
          aria-label="Visit Akhil's portfolio (opens in a new tab)"
        >
          by AKHIL
          <span className="footer-external-icon" aria-hidden="true">↗</span>
        </a>
        <span className="footer-version">AirShare · v2.0.0</span>
      </footer>
    </div>
  );
}

// ========================================================================
// PHONE DASHBOARD
// ========================================================================

function PhoneDashboard() {
  const [shares, setShares] = useState<SharedFile[]>([]);
  const [loading, setLoading] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const [activeDownloads, setActiveDownloads] = useState<Set<string>>(
    new Set()
  );
  const [downloadProgress, setDownloadProgress] = useState<Record<string, any>>(
    {}
  );
  const [notice, setNotice] = useState('');

  useEffect(() => {
    void loadShares();
  }, [refreshKey]);

  const loadShares = async () => {
    setLoading(true);
    try {
      const data = await listShares();
      setShares(data);
      setNotice('');
    } catch (err) {
      setNotice(
        err instanceof Error ? err.message : 'Failed to load shared files.'
      );
    } finally {
      setLoading(false);
    }
  };

  const handleRefresh = () => setRefreshKey((k) => k + 1);

  const handleDownload = async (share: SharedFile) => {
    if (activeDownloads.has(share.id)) {
      cancelDownload(share.id);
      setActiveDownloads((prev) => {
        const next = new Set(prev);
        next.delete(share.id);
        return next;
      });
      return;
    }

    setActiveDownloads((prev) => {
      const next = new Set(prev);
      next.add(share.id);
      return next;
    });

    const downloadUrl = getDownloadUrl(share.id);

    try {
      await downloadFile(
        share.id,
        share.fileName,
        share.fileSize,
        {
          onProgress: (progress) => {
            setDownloadProgress((prev) => ({
              ...prev,
              [share.id]: progress,
            }));
          },
          onComplete: () => {
            setDownloadProgress((prev) => {
              const next = { ...prev };
              delete next[share.id];
              return next;
            });
            setActiveDownloads((prev) => {
              const next = new Set(prev);
              next.delete(share.id);
              return next;
            });
            setNotice(`${share.fileName} downloaded successfully.`);
            void loadShares();
          },
          onError: (shareId, error) => {
            setDownloadProgress((prev) => {
              const next = { ...prev };
              if (next[shareId]) {
                next[shareId] = { ...next[shareId], status: 'failed' };
              }
              return next;
            });
            setActiveDownloads((prev) => {
              const next = new Set(prev);
              next.delete(shareId);
              return next;
            });
            setNotice(`Download failed: ${error.message}`);
          },
        }
      );
    } catch (err) {
      setActiveDownloads((prev) => {
        const next = new Set(prev);
        next.delete(share.id);
        return next;
      });
      setNotice(
        err instanceof Error ? err.message : 'Download failed to start.'
      );
    }
  };

  const formatBytes = (bytes: number): string => {
    if (!Number.isFinite(bytes) || bytes < 0) return '0 B';
    if (bytes < 1024) return `${bytes} B`;
    const units = ['KB', 'MB', 'GB', 'TB'];
    let size = bytes / 1024;
    let unit = 0;
    while (size >= 1024 && unit < units.length - 1) {
      size /= 1024;
      unit++;
    }
    return `${size.toFixed(1)} ${units[unit]}`;
  };

  return (
    <div className="fade-in" style={{ display: 'grid', gap: 20 }}>
      {/* Header actions */}
      <section className="card" style={{ padding: 24 }}>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 12,
            flexWrap: 'wrap',
          }}
        >
          <div>
            <h2 style={{ margin: 0, fontSize: '1.25rem' }}>Available files</h2>
            <p className="text-secondary text-small" style={{ margin: '4px 0 0' }}>
              Files shared from your PC. Tap to download.
            </p>
          </div>
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: 10,
              flexWrap: 'wrap',
            }}
          >
            <button
              className="btn btn-secondary btn-small"
              onClick={handleRefresh}
              disabled={loading}
              title="Refresh file list"
            >
              {loading ? (
                <LoaderCircle size={14} />
              ) : (
                <RefreshCw size={16} />
              )}
              Refresh
            </button>
          </div>
        </div>
      </section>

      {notice && (
        <p
          role="status"
          className="text-small"
          style={{
            margin: '0 20px 12px',
            overflowWrap: 'anywhere',
            color: 'var(--text-secondary)',
          }}
        >
          {notice}
        </p>
      )}

      {/* File list */}
      <section className="card" style={{ padding: 0 }}>
        {loading && shares.length === 0 && (
          <div style={{ padding: 32, textAlign: 'center' }}>
            <LoaderCircle size={28} style={{ opacity: 0.6 }} />
            <p className="text-secondary text-small" style={{ marginTop: 10 }}>
              Loading shared files…
            </p>
          </div>
        )}

        {!loading && shares.length === 0 && (
          <div style={{ padding: 40, textAlign: 'center' }}>
            <Download size={48} style={{ opacity: 0.5, marginBottom: 14 }} />
            <h3 style={{ margin: '0 0 8px' }}>No shared files</h3>
            <p className="text-secondary text-small">
              Your PC hasn't shared any files yet. Use the PC app to send files
              to this phone.
            </p>
          </div>
        )}

        {!loading && shares.length > 0 && (
          <div className="file-list">
            {shares.map((share) => {
              const isDownloading = activeDownloads.has(share.id);
              const progress = downloadProgress[share.id];
              const busy = isDownloading && progress && progress.status === 'downloading';

              return (
                <div className="file-item" key={share.id}>
                  <div className="file-icon">
                    {busy ? (
                      <LoaderCircle size={22} />
                    ) : progress?.status === 'completed' ? (
                      <CheckCircle2 size={22} color="var(--success)" />
                    ) : (
                      <Download size={22} />
                    )}
                  </div>

                  <div className="file-info" style={{ minWidth: 0 }}>
                    <div className="file-name" title={share.fileName}>
                      {share.fileName}
                    </div>
                    <div className="file-meta">
                      {formatBytes(share.fileSize)}
                    </div>

                    {(busy || progress?.status === 'completed') && (
                      <>
                        <div
                          className="progress-bar"
                          aria-label={`${Math.round(progress?.progress || 0)}%`}
                          style={{ marginTop: 9 }}
                        >
                          <div
                            className={`progress-fill ${
                              progress?.status === 'completed' ? 'completed' : ''
                            }`}
                            style={{
                              width: `${Math.min(progress?.progress || 0, 100)}%`,
                            }}
                          />
                        </div>
                        <div className="progress-stats">
                          <span>
                            {Math.round(progress?.progress || 0)}%
                          </span>
                          {busy && progress?.speed > 0 && (
                            <span>
                              {(progress.speed / 1024 / 1024).toFixed(1)} MB/s
                            </span>
                          )}
                          {busy && progress?.eta > 0 && (
                            <span>About {Math.ceil(progress.eta)}s left</span>
                          )}
                        </div>
                      </>
                    )}
                  </div>

                  <div className="file-actions">
                    {busy ? (
                      <button
                        className="btn btn-secondary btn-small"
                        onClick={() => handleDownload(share)}
                        title="Cancel download"
                        aria-label={`Cancel ${share.fileName}`}
                      >
                        <Pause size={16} />
                      </button>
                    ) : (
                      <button
                        className="btn btn-primary btn-small"
                        onClick={() => handleDownload(share)}
                        title={progress?.status === 'completed' ? 'Downloaded' : 'Download'}
                        aria-label={`Download ${share.fileName}`}
                      >
                        {progress?.status === 'completed' ? (
                          <CheckCircle2 size={16} />
                        ) : (
                          <Download size={16} />
                        )}
                      </button>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>

      {/* Info card */}
      <section
        className="card"
        style={{
          display: 'flex',
          flexWrap: 'wrap',
          gap: 18,
          alignItems: 'flex-start',
          padding: 20,
        }}
      >
        <ShieldCheck size={26} color="var(--success)" />
        <div style={{ flex: 1, minWidth: 220 }}>
          <h3 style={{ margin: '0 0 6px' }}>Private local transfers</h3>
          <p className="text-secondary text-small" style={{ margin: 0 }}>
            File data travels directly from your PC to this phone over your
            local Wi-Fi. No cloud storage is used.
          </p>
        </div>
      </section>
    </div>
  );
}

// ========================================================================
// PC DASHBOARD
// ========================================================================

function PCDashboard({
  connectedDevices,
  onTabChange,
  activeTab,
}: {
  connectedDevices: ConnectedDevice[];
  onTabChange: (tab: DashboardTab) => void;
  activeTab: DashboardTab;
}) {
  return (
    <div className="fade-in" style={{ display: 'grid', gap: 20 }}>
      {/* Connection status banner */}
      <section className="card" style={{ padding: 20 }}>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 12,
            flexWrap: 'wrap',
          }}
        >
          <Monitor size={26} color="var(--accent)" />
          <div style={{ flex: 1, minWidth: 0 }}>
            <h2 style={{ margin: 0, fontSize: '1.1rem' }}>Connected device</h2>
            <p className="text-secondary text-small" style={{ margin: '4px 0 0' }}>
              {connectedDevices.length === 1
                ? connectedDevices[0].deviceName
                : `${connectedDevices.length} devices connected`}
            </p>
          </div>
          <span className="status-dot connected" title="Connected" />
        </div>
      </section>

      {/* Main action cards: Send & Receive */}
      <section
        className="stats-grid"
        style={{
          gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
          gap: 16,
        }}
      >
        <div className="card" style={{ padding: 0, display: 'flex', flexDirection: 'column', height: '100%' }}>
          <div style={{ padding: 32, display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 16, flex: 1 }}>
            <Send size={44} color="var(--accent)" style={{ flexShrink: 0 }} />
            <h3 style={{ margin: 0, fontSize: '1.25rem' }}>Send files to phone</h3>
            <p className="text-secondary text-small" style={{ textAlign: 'center', margin: 0 }}>
              Select files on this PC and send them wirelessly to your paired
              phone.
            </p>
          </div>
          <button
            className="btn btn-primary"
            style={{ margin: '20px 24px 24px', width: 'auto', padding: '12px 24px' }}
            onClick={() => onTabChange('send')}
          >
            <Plus size={16} /> Select files
          </button>
        </div>

        <div className="card" style={{ padding: 0, display: 'flex', flexDirection: 'column', height: '100%' }}>
          <div style={{ padding: 32, display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 16, flex: 1 }}>
            <Download size={44} color="var(--accent)" style={{ flexShrink: 0 }} />
            <h3 style={{ margin: 0, fontSize: '1.25rem' }}>Receive files from phone</h3>
            <p className="text-secondary text-small" style={{ textAlign: 'center', margin: 0 }}>
              Incoming transfers from your phone appear here as they arrive.
            </p>
          </div>
          <button
            className="btn btn-primary"
            style={{ margin: '20px 24px 24px', width: 'auto', padding: '12px 24px' }}
            onClick={() => onTabChange('receive')}
          >
            <Download size={16} /> View incoming
          </button>
        </div>
      </section>

      {/* Tab content */}
      {activeTab === 'send' && <SendFilesView connectedDevices={connectedDevices} />}
      {activeTab === 'receive' && <HostDashboard />}
      {activeTab === 'history' && <TransferHistoryView />}
      {activeTab === 'settings' && <SettingsView />}
    </div>
  );
}

// ========================================================================
// SEND FILES VIEW (PC â†’ Android)
// ========================================================================

function SendFilesView({ connectedDevices }: { connectedDevices: ConnectedDevice[] }) {
  const [selectedFiles, setSelectedFiles] = useState<{
    path: string;
    name: string;
    size: number;
  }[]>([]);
  const [isSharing, setIsSharing] = useState(false);
  const [isDragging, setIsDragging] = useState(false);
  const [shares, setShares] = useState<SharedFile[]>([]);
  const [sharesLoading, setSharesLoading] = useState(false);
  const [shareRefreshKey, setShareRefreshKey] = useState(0);
  const [notice, setNotice] = useState('');

  const MAX_FILE_SIZE = 24 * 1024 * 1024 * 1024;

  useEffect(() => {
    void loadShares();
  }, [shareRefreshKey]);

  const loadShares = async () => {
    setSharesLoading(true);
    try {
      const data = await listSharesHost();
      setShares(data);
    } catch {
      // Non-fatal; shares list is optional context.
    } finally {
      setSharesLoading(false);
    }
  };

  const pickFiles = async () => {
    if (typeof window === 'undefined' || !('airshare' in window)) {
      setNotice('File picker is only available in the desktop app.');
      return;
    }

    try {
      const result = await (window as any).airshare.selectFiles();

      if (result.canceled || !result.files || result.files.length === 0) {
        return;
      }

      const incoming = result.files as { path: string; name: string; size: number }[];
    const accepted: typeof selectedFiles = [];
    const rejected: string[] = [];

    for (const file of incoming) {
      if (file.size > MAX_FILE_SIZE) {
        rejected.push(`${file.name} exceeds the 24 GB limit.`);
        continue;
      }
      accepted.push(file);
    }

    if (accepted.length > 0) {
      setSelectedFiles((current) => [...current, ...accepted]);
      setNotice(
        `${accepted.length} file${accepted.length === 1 ? '' : 's'} selected for sharing.`
      );
    }
    if (rejected.length > 0) {
      setNotice(rejected.join(' '));
    }
    } catch (err) {
      setNotice(
        err instanceof Error ? err.message : 'Failed to select files.'
      );
    }
  };

  const removeFile = (index: number) => {
    setSelectedFiles((current) => current.filter((_, i) => i !== index));
  };

  const clearFiles = () => {
    setSelectedFiles([]);
    setNotice('');
  };

  const startSharing = async () => {
    if (selectedFiles.length === 0 || isSharing) return;
    setIsSharing(true);
    setNotice('');

    let successCount = 0;
    let failCount = 0;

    for (const file of selectedFiles) {
      try {
        await shareFile(file.path);
        successCount++;
      } catch (err) {
        failCount++;
        console.error(`Failed to share ${file.name}:`, err);
      }
    }

    setIsSharing(false);
    setNotice(
      `${successCount} file${successCount === 1 ? '' : 's'} shared. ${failCount > 0 ? `${failCount} failed.` : ''}`
    );
    if (successCount > 0) {
      setSelectedFiles([]);
      setShareRefreshKey((k) => k + 1);
    }
  };

  const totalBytes = selectedFiles.reduce((sum, f) => sum + f.size, 0);

  return (
    <div className="fade-in" style={{ display: 'grid', gap: 20 }}>
      <section className="card">
        <div className="card-header">
          <div>
            <h2 className="card-title">
              <Send size={20} />
              Send files to your phone
            </h2>
            <p className="text-secondary text-small">
              Choose files on this PC to share wirelessly with your paired
              phone. Maximum 24 GB per file.
            </p>
          </div>
        </div>

        <div
          className={`dropzone ${isDragging ? 'dragover' : ''}`}
          role="button"
          tabIndex={0}
          onClick={pickFiles}
          onKeyDown={(event) => {
            if (event.key === 'Enter' || event.key === ' ') {
              event.preventDefault();
              pickFiles();
            }
          }}
          onDragOver={(event) => {
            event.preventDefault();
            setIsDragging(true);
          }}
          onDragLeave={() => setIsDragging(false)}
          onDrop={(event) => {
            event.preventDefault();
            setIsDragging(false);
          }}
        >
          <Send size={42} className="dropzone-icon" />
          <div className="dropzone-text">
            Click to select files
          </div>
          <div className="dropzone-hint">
            Maximum 24 GB per file. Desktop app required for file selection.
          </div>
        </div>

        {selectedFiles.length > 0 && (
          <div style={{ padding: '0 24px', display: 'grid', gap: 8 }}>
            {selectedFiles.map((file, index) => (
              <div
                key={index}
                className="file-item"
                style={{ padding: 10, gap: 10 }}
              >
                <div className="file-icon">
                  <FileText size={20} />
                </div>
                <div className="file-info" style={{ minWidth: 0 }}>
                  <div className="file-name" title={file.name} style={{ overflowWrap: 'anywhere' }}>
                    {file.name}
                  </div>
                  <div className="file-meta">
                    {(file.size / 1024 / 1024 / 1024).toFixed(2)} GB
                  </div>
                </div>
                <button
                  className="btn btn-secondary btn-small"
                  onClick={() => removeFile(index)}
                  title="Remove file"
                  aria-label={`Remove ${file.name}`}
                >
                  <X size={16} />
                </button>
              </div>
            ))}
          </div>
        )}

        <div
          style={{
            display: 'flex',
            flexWrap: 'wrap',
            gap: 12,
            marginTop: 18,
            alignItems: 'center',
          }}
        >
          <button
            className="btn btn-primary"
            onClick={startSharing}
            disabled={isSharing || selectedFiles.length === 0}
          >
            {isSharing ? (
              <LoaderCircle size={17} />
            ) : (
              <Send size={17} />
            )}
            {isSharing ? 'Sharing…' : 'Share selected files'}
          </button>

          <button
            className="btn btn-secondary"
            onClick={clearFiles}
            disabled={selectedFiles.length === 0}
          >
            Clear selection
          </button>

          {notice && (
            <p
              className="text-small"
              style={{
                color: 'var(--text-secondary)',
                overflowWrap: 'anywhere',
                marginLeft: 12,
              }}
            >
              {notice}
            </p>
          )}
        </div>

        <div className="stats-grid" style={{ marginTop: 20 }}>
          <div className="stat-card">
            <div className="stat-label">Files selected</div>
            <div className="stat-value">{selectedFiles.length}</div>
          </div>
          <div className="stat-card">
            <div className="stat-label">Selected size</div>
            <div className="stat-value">
              {totalBytes > 0 ? (totalBytes / 1024 / 1024 / 1024).toFixed(2) + ' GB' : '0 B'}
            </div>
          </div>
        </div>
      </section>

      {/* Currently shared files (for management) */}
      <section className="card">
        <div className="card-header">
          <h2 className="card-title">
            <Download size={20} />
            Currently shared
          </h2>
          <span className="text-small text-secondary">
            {sharesLoading ? 'Loading…' : `${shares.length} file(s) available`}
          </span>
        </div>

        {sharesLoading && shares.length === 0 && (
          <div style={{ padding: 24, textAlign: 'center' }}>
            <LoaderCircle size={20} style={{ opacity: 0.6 }} />
          </div>
        )}

        {!sharesLoading && shares.length === 0 && (
          <div className="empty-state" style={{ padding: 32 }}>
            <Download size={36} />
            <p>No files currently shared.</p>
            <p className="text-small text-secondary">
              Select files above to share them with your phone.
            </p>
          </div>
        )}

        {!sharesLoading && shares.length > 0 && (
          <div className="file-list">
            {shares.map((share) => (
              <div className="file-item" key={share.id} style={{ padding: 10, gap: 10 }}>
                <div className="file-icon">
                  <Download size={20} />
                </div>
                <div className="file-info" style={{ minWidth: 0 }}>
                  <div className="file-name" title={share.fileName} style={{ overflowWrap: 'anywhere' }}>
                    {share.fileName}
                  </div>
                  <div className="file-meta">
                    {(share.fileSize / 1024 / 1024 / 1024).toFixed(2)} GB
                  </div>
                </div>
                <button
                  className="btn btn-secondary btn-small"
                  onClick={() => {
                    void removeShare(share.id).then(() => {
                      setShareRefreshKey((k) => k + 1);
                    });
                  }}
                  title="Stop sharing"
                >
                  <X size={16} />
                </button>
              </div>
            ))}
          </div>
        )}
      </section>
    </div>
  );
}

// ========================================================================
// TRANSFER HISTORY VIEW
// ========================================================================

function TransferHistoryView() {
  return (
    <section className="card fade-in" style={{ padding: 24 }}>
      <div className="card-header">
        <h2 className="card-title">
          <History size={20} />
          Transfer history
        </h2>
      </div>

      <div style={{ textAlign: 'center', padding: 40 }}>
        <History size={48} style={{ opacity: 0.5, marginBottom: 14 }} />
        <h3 style={{ margin: '0 0 8px' }}>No transfer history yet</h3>
        <p className="text-secondary text-small">
          Completed transfers will appear here.
        </p>
      </div>
    </section>
  );
}

// ========================================================================
// SETTINGS VIEW
// ========================================================================

function SettingsView() {
  return (
    <section className="card fade-in" style={{ padding: 24 }}>
      <div className="card-header">
        <h2 className="card-title">
          <Settings size={20} />
          Settings
        </h2>
      </div>

      <div style={{ display: 'grid', gap: 16, marginTop: 16 }}>
        <div style={{ border: '1px solid var(--border)', borderRadius: 'var(--radius-md)', padding: 16 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 12, marginBottom: 12 }}>
            <ShieldCheck size={20} color="var(--accent)" />
            <strong>Security</strong>
          </div>
          <p className="text-secondary text-small">
            All transfers are encrypted and travel over your local Wi-Fi
            network. No data is stored in the cloud.
          </p>
        </div>

        <div style={{ border: '1px solid var(--border)', borderRadius: 'var(--radius-md)', padding: 16 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 12, marginBottom: 12 }}>
            <Smartphone size={20} color="var(--accent)" />
            <strong>Device pairing</strong>
          </div>
          <p className="text-secondary text-small">
            Pair your phone using a QR code or 6-digit PIN. Pairing expires
            after 5 minutes.
          </p>
        </div>

        <div style={{ border: '1px solid var(--border)', borderRadius: 'var(--radius-md)', padding: 16 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 12, marginBottom: 12 }}>
            <FolderOpen size={20} color="var(--accent)" />
            <strong>Storage location</strong>
          </div>
          <p className="text-secondary text-small">
            Received files are saved to the AirShare storage folder on your PC.
          </p>
        </div>
      </div>
    </section>
  );
}
