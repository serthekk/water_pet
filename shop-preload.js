'use strict';
// Preload for the Shop window ONLY. Channel names must match main.js.
const { contextBridge, ipcRenderer } = require('electron');

// Colour theme from main (themes.js): CSS variables on <html>.
ipcRenderer.on('theme', (_e, t) => {
  const root = document.documentElement;
  for (const [k, v] of Object.entries(t.vars)) root.style.setProperty(`--${k}`, v);
  root.classList.toggle('dark', !!t.dark);
});
// Clicked while Windows hasn't given this window the keyboard: bring it to the front.
window.addEventListener('pointerdown', () => { if (!document.hasFocus()) ipcRenderer.send('window:claim-focus'); }, true);

contextBridge.exposeInMainWorld('shopApi', {
  get: () => ipcRenderer.invoke('shop:get'),
  buy: (id) => ipcRenderer.invoke('shop:buy', String(id)),
  companion: (id) => ipcRenderer.invoke('shop:companion', String(id || '')),
  say: (id) => ipcRenderer.send('shop:say', String(id)),
  onChanged: (cb) => ipcRenderer.on('shop:changed', (_e, d) => cb(d)),
  report: (type, data) => ipcRenderer.send('report', 'shop:' + String(type), data),
});
