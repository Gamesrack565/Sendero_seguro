# Sendero Seguro · Consola Web (Operador de atención y Administrador)

Aplicación web SPA desarrollada en **React + Vite + TypeScript** fiel a las vistas de diseño (**W-01 a W-10**) y a las especificaciones del documento técnico *Proyecto: Sendero Seguro — Diseño* (págs. 3–59).

## Ejecución local

```bash
npm install
npm run dev
```

Abre en tu navegador: `http://localhost:5173`

Para compilación de producción y verificación de tipos:

```bash
npm run typecheck
npm run build
```

## Cuentas de prueba (contraseña: `Password123`)

| Usuario / Matrícula | Rol | Comportamiento esperado (W-01) |
|---|---|---|
| `E-48211` (Ricardo Méndez Soto) | `OPERADOR` | Entra a Consola Operador (**W-02, W-03, W-04**), Unidad `P-214 · Seguridad IPN` |
| `E-30117` (Sofía Aguilar Peña) | `ADMINISTRADOR` | Entra a Consola Administración (**W-02 a W-10** y **Bitácora**) |
| `2024630902` (Ana Fuentes Rivas) | `INTEGRANTE` | Rechazo de acceso con mensaje para usar app móvil (registrado en bitácora) |
| `2023630417` (Mariana López) | `COORDINADOR` | Rechazo de acceso con mensaje para usar app móvil (registrado en bitácora) |
| `2022630155` (Luis Ibarra Ramos) | `INTEGRANTE` | Cuenta `BLOQUEADA_TEMPORAL` tras 5 intentos fallidos |

## Vistas y salidas implementadas

- **W-01. Inicio de sesión web**: Validación de credenciales, límite de 5 intentos (`BLOQUEADA_TEMPORAL`), rechazo a perfiles `INTEGRANTE`/`COORDINADOR` y registro en bitácora.
- **W-02. Dashboard de alertas**: Cola ordenada por prioridad **IA-4** con motivos visibles, respaldo automático por prioridad de catálogo y antigüedad si IA-4 supera 200 ms, indicadores del turno, simulador de alerta Prioridad 1 (aviso global en cualquier vista del operador) y mapa dual (**Operativo estilizado v42** + **Leaflet/OpenStreetMap real**).
- **W-03. Detalle y atención de alerta**: Mapa de trayectoria GNSS cada 10 s, datos del emisor, historial inmutable `evento_alerta`, panel de atención con validación de unidad asignada (`ACUSAR RECIBO` detiene escalamiento y habilita transiciones válidas E-01, catálogo de resultados y observaciones ≤ 1000 caracteres), cadena de escalamiento con cronómetro en vivo y avisos a la red de apoyo.
- **W-04. Tablero y exportación**: Filtros por periodo (≤ 12 meses), tipo, estado y zona sin datos personales, KPIs, gráfica diaria interactiva, barra por canal de recepción y tipos más frecuentes.
  - **X-02 (Exportar CSV)**: Descarga UTF-8 con las columnas exactas sin identidad personal (`folio,activada_en,tipo,categoria,estado_final,canal_recepcion,seg_a_acuse,nivel_escalamiento,zona,corporacion,unidad`).
  - **X-03 (Exportar PDF)**: Vista previa e impresión tamaño carta del *Reporte Estadístico* con filtros aplicados, alertas por semana, tabla por tipo y pie con responsable.
- **W-05. Moderación de reportes (IA-3)**: Cola `PENDIENTE`, resaltado de datos personales detectados, puntajes IA-3 (`moderacion-v1.2`), enlace al posible duplicado (`REP-2026-000388`), acciones de publicación/rechazo conectadas a `retroalimentacion_ia` y consulta de identidad protegida (**CU-31**) con justificación obligatoria ≥ 20 caracteres registrada en bitácora.
- **W-06. Catálogo de incidentes**: Edición en borrador `v8 · BORRADOR`, validación **A-08** (impide publicar si un tipo activo de alerta no tiene regla de canalización), enlace directo a W-07 (`Asignar regla`) y publicación de versión.
- **W-07. Canalización y escalamiento**: Reglas por tipo, canal destinatario activo, tiempo máximo de acuse (`30–600 s`) y cadena ordenada sin destinos repetidos.
- **W-08. Corporaciones y unidades**: Pestañas `Corporaciones` y `Unidades`, cambio de estado operativo y alta de nuevas unidades y corporaciones.
- **W-09. Usuarios y perfiles**: Búsqueda desde 3 caracteres, asignación de perfil/unidad con motivo obligatorio (≥ 10 caracteres), cierre de sesiones activas, desbloqueo y suspensión.
- **W-10. Supervisión de modelos IA**: Tarjetas de **IA-1** a **IA-4**, ajuste de umbral de confianza (`0.50–0.95`) y mínimo de reportes por celda, activación de `prioridad-v0.9`, tabla viva de `retroalimentacion_ia` y botón de reentrenamiento con confirmación.
- **X-01. Enlace público de seguimiento** (`/seguimiento/:token`): Vista sin matrícula ni perfil que muestra «Esta alerta ya fue atendida» al cerrarse la alerta.
- **Bitácora de auditoría** (`/bitacora`): Registro de solo inserción con verificación de cadena **SHA-256** (RNF16).

## Aplicación Web Progresiva (PWA)

La consola está configurada como **PWA instalable con soporte sin conexión** mediante `vite-plugin-pwa` (Workbox):

- **Manifiesto web** (`manifest.webmanifest`) con accesos directos a *Alertas activas* (`/alertas`) y *Tablero* (`/tablero`), modo `standalone` e iconos dedicados (`192×192`, `512×512`, `maskable` y `apple-touch-icon`).
- **Service Worker + Caché offline**: precarga automática de la interfaz, caché local de fuentes y caché de teselas de OpenStreetMap (`CacheFirst`) para consultar mapas visitados sin internet.
- **Botón «Instalar app»**: integrado en la pantalla de inicio de sesión (**W-01**) y en la barra superior de la consola.
- **Indicador de modo sin conexión y actualización**: barra superior de modo offline (`navigator.onLine`), persistencia local (`localStorage`) y notificación automática cuando hay una nueva versión lista para actualizar.

Para probar la PWA compilada en modo producción (recomendado para validar el Service Worker completo en Chrome/Edge DevTools → *Application*):

```bash
npm run build
npm run preview
```

## Integración con el servidor (Módulo 4, Ktor en Azure)

La consola tiene dos modos. El diseño y las pantallas son los mismos en ambos; solo cambia de dónde salen los datos.

| Comando | Datos |
|---|---|
| `npm run dev` | Simulados (`mockData`), como siempre. Es el modo por defecto. |
| `npm run dev:azure` | Servidor de Azure. |
| `npm run dev:servidor` | Servidor en tu compu (`.\gradlew.bat :server:run`). |

En desarrollo las llamadas pasan por el proxy de Vite (`/api` hacia el servidor), así que funciona en cualquier puerto sin CORS. Publicada (Netlify), la web llama directo a Azure y el servidor debe tener su dominio en `CORS_ORIGENES`.

### Versión publicada

**https://sendero-seguro.netlify.app** — consola conectada al servidor de Azure (cuentas de prueba arriba, contraseña `Password123`).

Se publicó a mano con Netlify Drop (el repo es de otra cuenta y Netlify no lo ve), así que **no se actualiza sola con cada push**. Para volver a publicarla, desde `web` en PowerShell:

```
$env:VITE_USE_MOCK = "false"
$env:VITE_API_BASE_URL = "https://sendero-seguro-bse3efh5ddexczcx.mexicocentral-01.azurewebsites.net/api/v1"
$env:VITE_WS_URL = "wss://sendero-seguro-bse3efh5ddexczcx.mexicocentral-01.azurewebsites.net/api/v1/ws/consola"
npm.cmd run build
Set-Content dist\_redirects "/*  /index.html  200"
Remove-Item Env:VITE_USE_MOCK, Env:VITE_API_BASE_URL, Env:VITE_WS_URL
```

y arrastra la carpeta `dist` en Netlify → proyecto `sendero-seguro` → Deploys. Si el dueño del repo conecta Netlify con GitHub (rama `web-conectada`, carpeta base `web`), `netlify.toml` ya trae la configuración y se publica sola.

En Azure, `CORS_ORIGENES` = `https://sendero-seguro.netlify.app,http://localhost:5173,http://localhost:4173,https://gamesrack565.github.io`. Si la web cambia de dominio, hay que agregarlo ahí (la variable reemplaza la lista completa).

### Qué se hizo

- **Servidor:** CORS para la consola (`plataforma/Cors.kt`, `cors.origenes` o variable `CORS_ORIGENES`). Desplegado en Azure.
- **Web:** `src/services/servidor.ts` (llamadas y conversión de datos), `apiClient.ts` (errores, WebSocket con reconexión y `pong`), `SenderoContext.tsx` (modo conectado), proxy en `vite.config.ts`, `.env.servidor-azure`, `.env.servidor-local` y `netlify.toml`.
- **Conectado al servidor:** login y logout, alertas en vivo por WebSocket, detalle con línea de tiempo, acuse, cambio de estado y cierre, moderación (publicar, rechazar, consultar identidad), corporaciones y unidades, usuarios (perfil, suspender, desbloquear), bitácora (la integridad la verifica el servidor), catálogo, canalización y tablero.
- **Datos de ejemplo:** las cuentas, unidades, alertas y reportes de la simulación se cargaron en la base de Azure (scripts `datos-demo.sql` y `limpiar-datos-demo.sql`, fuera del repo). Cuentas y contraseña: las de la tabla de arriba.

### Qué se subió

- Rama `modulo3-backend`: el CORS del servidor.
- Rama `web-conectada` (sale de `aplicacion-web`): la consola conectada, este README y `netlify.toml`.
- Netlify: https://sendero-seguro.netlify.app (publicada a mano).

### Qué falta

- **Sigue simulado** porque el servidor aún no lo tiene: Modelos IA (W-10), prioridad IA-4 de la cola y análisis IA-3 de los reportes. Los reportes que no vienen de la simulación muestran IA-3 en 0.
- **Exportar CSV/PDF** se genera en el navegador; el servidor ya tiene `GET /estadisticas/exportar?formato=csv|pdf`, falta conectarlo.
- **Sin conexión:** en modo conectado la interfaz abre desde caché, pero las acciones (acusar, cerrar, moderar) necesitan internet; no se guardan para mandarlas después.
- **Retirar un reporte publicado:** el servidor lo permite (`RETIRAR`), la web no tiene botón.
- **Contraseña `Password123`:** visible en el login de la versión publicada; cualquiera con el link puede entrar como administrador. Cambiarla antes de usar datos reales.
- El administrador no puede cambiar el estado de una unidad (el servidor solo deja al operador de esa unidad). Catálogo y canalización solo se editan si existe una versión BORRADOR.
