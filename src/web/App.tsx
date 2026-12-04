import React, { useEffect, useState } from 'react';
import { QRCodeSVG } from 'qrcode.react';

const App = () => {
  const [status, setStatus] = useState<any>(null);

  useEffect(() => {
    fetch('http://localhost:5000/api/status')
      .then(res => res.json())
      .then(data => setStatus(data));
  }, []);

  return (
    <div style={{ padding: '40px', fontFamily: 'sans-serif' }}>
      <h1>AirShare 3.0.0</h1>
      {status && (
        <div style={{ display: 'flex', gap: '40px' }}>
          <div style={{ flex: 1 }}>
            <p><strong>Connection Details:</strong></p>
            <p>Pairing Code: <strong>{status.pairingCode}</strong></p>
            <p>Scan the code on your Android device to connect.</p>
          </div>
          <div style={{ padding: '20px', border: '1px solid #ccc' }}>
            <QRCodeSVG value={`http://${status.addresses[0]}:5000/pair?code=${status.pairingCode}`} size={200} />
          </div>
        </div>
      )}
    </div>
  );
};

export default App;
