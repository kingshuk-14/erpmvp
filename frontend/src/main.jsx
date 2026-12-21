import React from 'react';
import { createRoot } from 'react-dom/client';
import { HashRouter } from 'react-router-dom';
import App from './App.jsx';
import './styles/tokens.css';
import './styles.css';
import './styles/components.css';
import './styles/charts.css';
import './styles/tiles.css';
import './styles/shell.css';
import { applyPrefs } from './platform/prefs.js';

applyPrefs();

createRoot(document.getElementById('root')).render(
  <React.StrictMode><HashRouter><App /></HashRouter></React.StrictMode>,
);

if ('serviceWorker' in navigator && import.meta.env.PROD) window.addEventListener('load', () => { navigator.serviceWorker.register('./sw.js').catch(() => { /* the app works without it */ }); });
