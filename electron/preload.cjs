
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('airshare', {
  selectFiles: () => ipcRenderer.invoke('airshare:select-files'),
});
