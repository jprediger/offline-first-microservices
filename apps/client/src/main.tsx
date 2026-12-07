import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { registerSW } from 'virtual:pwa-register';
import { clearSession, loadSession } from '@medicalfield/shared';
import '@medicalfield/ui/globals.css';
import { ThemeProvider } from '@medicalfield/ui';
import { ClinicalFacade } from './data/clinical-facade.ts';
import { ConnectivityMonitor } from './sync/connectivity.ts';
import { SyncEngine, recordRequestsLocally } from './sync/sync-engine.ts';
import { App } from './ui/App.tsx';

registerSW({ immediate: true });

// Montagem: um monitor, um motor de sync e a fachada que as telas usam.
const monitor = new ConnectivityMonitor();
const engine = new SyncEngine(
  monitor,
  () => loadSession()?.token ?? null,
  () => clearSession(), // 401: pede login de novo; a fila continua intacta
);
const facade = new ClinicalFacade(engine);
recordRequestsLocally();
void engine.start();

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <ThemeProvider>
      <App monitor={monitor} engine={engine} facade={facade} />
    </ThemeProvider>
  </StrictMode>,
);
