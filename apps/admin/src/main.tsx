import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import '@medicalfield/ui/globals.css';
import { ThemeProvider } from '@medicalfield/ui';
import { App } from './App.tsx';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <ThemeProvider>
      <App />
    </ThemeProvider>
  </StrictMode>,
);
