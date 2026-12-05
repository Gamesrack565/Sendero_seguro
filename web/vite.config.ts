import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import { VitePWA } from 'vite-plugin-pwa';

// Modo conectado: `npm run dev:servidor` (servidor en esta compu) o `npm run dev:azure`.
// Las peticiones a /api pasan por este proxy hacia PROXY_SERVIDOR, así el navegador no necesita CORS en desarrollo.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const destino = env.PROXY_SERVIDOR || 'http://localhost:8080';
  // El proxy quita el encabezado Origin: así el servidor no aplica CORS aunque Vite abra en otro puerto (5174...).
  const sinOrigen = (proxy: { on: (evento: string, fn: (req: { removeHeader: (h: string) => void }) => void) => void }) => {
    proxy.on('proxyReq', (req) => req.removeHeader('origin'));
    proxy.on('proxyReqWs', (req) => req.removeHeader('origin'));
  };
  return {
    plugins: [
      react(),
      VitePWA({
        registerType: 'prompt',
        includeAssets: [
          'favicon.svg',
          'favicon.png',
          'alcor-mark.svg',
          'alcor-mark-blanco.svg',
          'alcor-logo.svg',
          'alcor-logo-blanco.svg',
          'apple-touch-icon.png',
          'pwa-192x192.png',
          'pwa-512x512.png',
          'maskable-512x512.png',
        ],
        manifest: {
          id: '/',
          name: 'Sendero Seguro · Centro de atención de alertas',
          short_name: 'Sendero Seguro',
          description:
            'Consola web progresiva (PWA) para operadores de atención y administradores del sistema Sendero Seguro · IPN.',
          lang: 'es-MX',
          start_url: '/',
          scope: '/',
          display: 'standalone',
          orientation: 'any',
          theme_color: '#14171f',
          background_color: '#f4f2ee',
          categories: ['security', 'utilities', 'productivity'],
          icons: [
            {
              src: '/pwa-192x192.png',
              sizes: '192x192',
              type: 'image/png',
              purpose: 'any',
            },
            {
              src: '/pwa-512x512.png',
              sizes: '512x512',
              type: 'image/png',
              purpose: 'any',
            },
            {
              src: '/maskable-512x512.png',
              sizes: '512x512',
              type: 'image/png',
              purpose: 'maskable',
            },
          ],
          shortcuts: [
            {
              name: 'Alertas activas',
              short_name: 'Alertas',
              description: 'Abrir la cola de atención de alertas en vivo (W-02)',
              url: '/alertas',
              icons: [{ src: '/pwa-192x192.png', sizes: '192x192' }],
            },
            {
              name: 'Tablero estadístico',
              short_name: 'Tablero',
              description: 'Consultar indicadores y exportaciones CSV/PDF (W-04)',
              url: '/tablero',
              icons: [{ src: '/pwa-192x192.png', sizes: '192x192' }],
            },
          ],
        },
        workbox: {
          globPatterns: ['**/*.{js,css,html,ico,png,svg,woff2}'],
          navigateFallback: '/index.html',
          navigateFallbackDenylist: [/^\/api\//],
          runtimeCaching: [
            {
              urlPattern: /^https:\/\/fonts\.googleapis\.com\/.*/i,
              handler: 'CacheFirst',
              options: {
                cacheName: 'google-fonts-css',
                expiration: {
                  maxEntries: 10,
                  maxAgeSeconds: 60 * 60 * 24 * 365,
                },
              },
            },
            {
              urlPattern: /^https:\/\/fonts\.gstatic\.com\/.*/i,
              handler: 'CacheFirst',
              options: {
                cacheName: 'google-fonts-webfonts',
                expiration: {
                  maxEntries: 20,
                  maxAgeSeconds: 60 * 60 * 24 * 365,
                },
              },
            },
            {
              urlPattern: /^https:\/\/[a-c]\.tile\.openstreetmap\.org\/.*/i,
              handler: 'CacheFirst',
              options: {
                cacheName: 'osm-map-tiles',
                expiration: {
                  maxEntries: 250,
                  maxAgeSeconds: 60 * 60 * 24 * 14,
                },
                cacheableResponse: { statuses: [0, 200] },
              },
            },
          ],
        },
        devOptions: {
          enabled: true,
          type: 'module',
        },
      }),
    ],
    server: {
      port: 5173,
      host: true,
      proxy: {
        '/api': { target: destino, changeOrigin: true, ws: true, secure: true, configure: sinOrigen },
      },
    },
    preview: {
      proxy: {
        '/api': { target: destino, changeOrigin: true, ws: true, secure: true, configure: sinOrigen },
      },
    },
  };
});
