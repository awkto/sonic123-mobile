// SPDX-License-Identifier: MIT
// The only bridge between the page and the main process: app/host.js uses it as window.DesktopHost.
'use strict';
const { contextBridge, ipcRenderer } = require('electron');
const call = (name) => (...a) => ipcRenderer.invoke('host:' + name, ...a);
let full = false;
ipcRenderer.on('fullscreen', (e, on) => { full = on; });
if (process.isMainFrame) contextBridge.exposeInMainWorld('DesktopHost', {
  read: call('read'), write: call('write'), remove: call('remove'), list: call('list'),
  hasData: call('hasData'), pickData: call('pickData'), pickFolder: call('pickFolder'), openDataFolder: call('openDataFolder'),
  canMakeArt: call('canMakeArt'), makeArt: call('makeArt'),
  setFullscreen: call('setFullscreen'), isFullscreen: () => full, quit: call('quit'),
  onClosing: (cb) => { ipcRenderer.on('closing', () => cb()); },
  onFullscreen: (cb) => { ipcRenderer.on('fullscreen', (e, on) => cb(on)); }
});
