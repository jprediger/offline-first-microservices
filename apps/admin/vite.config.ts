import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

// Em produção o admin é servido pelo gateway (mesma origem da API).
// Em `npm run dev`, as chamadas são repassadas ao gateway local.
const gateway = process.env.API_BASE_URL ?? 'http://localhost';

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5174,
    proxy: {
      '^/(health|auth|profissional|medicamento|pessoa|prontuario|atendimento|ficha)(/|$)': gateway,
      '^/log(\\?|$)': gateway, // POST /log e GET /log?... (auditoria)
    },
  },
});
