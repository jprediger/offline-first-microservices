import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import { VitePWA } from 'vite-plugin-pwa';
import tailwindcss from '@tailwindcss/vite';

// O client roda fora da VM. Para não reintroduzir CORS, o navegador só fala com a
// própria origem (localhost) e o servidor do Vite repassa as rotas da API ao gateway.
// Vale para `npm run dev` e para `npm run preview` (build de produção com service worker).
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const gateway = env.API_BASE_URL || 'http://localhost';
  const proxy = {
    '^/(health|auth|profissional|medicamento|pessoa|prontuario|atendimento|ficha)(/|$)': gateway,
    '^/log(\\?|$)': gateway, // POST /log (logs do client) e GET /log?... (auditoria)
  };

  return {
    plugins: [
      react(),
      tailwindcss(),
      VitePWA({
        registerType: 'autoUpdate',
        manifest: {
          name: 'MedicalField · Socorrista',
          short_name: 'MedicalField',
          lang: 'pt-BR',
          display: 'standalone',
          theme_color: '#b91c1c',
          background_color: '#ffffff',
        },
        workbox: {
          // Só o app shell vai para o cache (com a fonte, senão offline ela cai para a do sistema).
          // Os dados offline ficam no IndexedDB (Dexie).
          globPatterns: ['**/*.{js,css,html,woff2}'],
          navigateFallbackDenylist: [/^\/(health|auth|profissional|medicamento|pessoa|prontuario|atendimento|ficha|log)(\/|$)/],
        },
      }),
    ],
    server: { port: 5173, proxy },
    preview: { port: 4173, proxy },
  };
});
