// Capa de cliente API REST + WebSocket para conectarse al backend Kotlin (Ktor)
// Según Figura ARQ-01 y ARQ-02 (págs. 3–5): HTTPS REST + WSS para actualización en vivo de la consola.
//
// Modo simulado (VITE_USE_MOCK=true, por defecto): no se hace ninguna petición; SenderoContext usa mockData.
// Modo conectado (VITE_USE_MOCK=false): se llama al servidor real. Las rutas pueden ser absolutas
// (https://.../api/v1) o relativas (/api/v1, pasando por el proxy de Vite en desarrollo).

export interface ApiConfig {
  useMock: boolean;
  apiBaseUrl: string;
  wsUrl: string;
}

export const apiConfig: ApiConfig = {
  useMock: (import.meta.env.VITE_USE_MOCK ?? 'true') !== 'false',
  apiBaseUrl: (import.meta.env.VITE_API_BASE_URL ?? '/api/v1').replace(/\/+$/, ''),
  wsUrl: import.meta.env.VITE_WS_URL ?? '/api/v1/ws/consola',
};

/** Mensaje que manda el servidor por /ws/consola: {"tipo","ts","datos"}. */
export interface WsEventoConsola {
  tipo: string; // alerta.nueva, alerta.estado, alerta.escalada, alerta.ubicacion, alerta.sin_acuse, ping, fin...
  ts?: string;
  datos?: Record<string, unknown>;
}

/** Error del servidor con el formato del contrato: {codigo, mensaje, detalle}. */
export class ErrorServidor extends Error {
  constructor(
    public status: number,
    public codigo: string,
    mensaje: string,
    public detalle?: Record<string, unknown>
  ) {
    super(mensaje);
  }
}

function urlWebSocket(base: string): string {
  if (/^wss?:\/\//i.test(base)) return base;
  if (/^https?:\/\//i.test(base)) return base.replace(/^http/i, 'ws');
  const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  return `${proto}//${window.location.host}${base.startsWith('/') ? '' : '/'}${base}`;
}

class ConsolaApiClient {
  private token: string | null = null;
  private socket: WebSocket | null = null;
  /** Se llama si el servidor responde 401 (sesión vencida o revocada). */
  onSesionVencida: (() => void) | null = null;

  setToken(jwt: string | null) {
    this.token = jwt;
  }

  getToken(): string | null {
    return this.token;
  }

  async request<T>(method: string, path: string, body?: unknown): Promise<T | null> {
    if (apiConfig.useMock) {
      // En modo local/mock el estado es gestionado por SenderoContext con latencia realista
      return null;
    }

    let res: Response;
    try {
      res = await fetch(`${apiConfig.apiBaseUrl}${path}`, {
        method,
        headers: {
          ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
          ...(this.token ? { Authorization: `Bearer ${this.token}` } : {}),
        },
        body: body !== undefined ? JSON.stringify(body) : undefined,
      });
    } catch {
      throw errorSinConexion();
    }

    const texto = await res.text();
    if (!res.ok) {
      let codigo = `HTTP_${res.status}`;
      let mensaje = `El servidor respondió ${res.status}.`;
      let detalle: Record<string, unknown> | undefined;
      try {
        const err = JSON.parse(texto) as { codigo?: string; mensaje?: string; detalle?: Record<string, unknown> };
        codigo = err.codigo ?? codigo;
        mensaje = err.mensaje ?? mensaje;
        detalle = err.detalle;
      } catch {
        // cuerpo no JSON
      }
      if (res.status === 401 && path !== '/auth/login' && this.onSesionVencida) this.onSesionVencida();
      throw new ErrorServidor(res.status, codigo, mensaje, detalle);
    }
    if (!texto) return null;
    return JSON.parse(texto) as T;
  }

  /** Descarga un archivo de la API (CSV, PDF) con el nombre que manda el servidor. */
  async descargar(path: string): Promise<{ blob: Blob; nombre: string }> {
    let res: Response;
    try {
      res = await fetch(`${apiConfig.apiBaseUrl}${path}`, {
        headers: this.token ? { Authorization: `Bearer ${this.token}` } : {},
      });
    } catch {
      throw errorSinConexion();
    }
    if (!res.ok) {
      let mensaje = `El servidor respondió ${res.status}.`;
      try {
        mensaje = ((await res.json()) as { mensaje?: string }).mensaje ?? mensaje;
      } catch {
        // cuerpo no JSON
      }
      if (res.status === 401 && this.onSesionVencida) this.onSesionVencida();
      throw new ErrorServidor(res.status, `HTTP_${res.status}`, mensaje);
    }
    const disposicion = res.headers.get('Content-Disposition') ?? '';
    const nombre = /filename="?([^";]+)"?/.exec(disposicion)?.[1] ?? 'archivo';
    return { blob: await res.blob(), nombre };
  }

  connectWebSocket(onEvent: (evt: WsEventoConsola) => void, onStatus: (connected: boolean) => void) {
    if (apiConfig.useMock) {
      onStatus(true);
      return () => onStatus(false);
    }

    let cerrado = false;
    let reintento: ReturnType<typeof setTimeout> | null = null;
    let espera = 2000;

    const abrir = () => {
      const ws = new WebSocket(`${urlWebSocket(apiConfig.wsUrl)}?token=${encodeURIComponent(this.token ?? '')}`);
      this.socket = ws;
      ws.onopen = () => {
        espera = 2000;
        onStatus(true);
      };
      ws.onclose = () => {
        onStatus(false);
        if (!cerrado) {
          // Reconexión con espera creciente (máx. 30 s)
          reintento = setTimeout(abrir, espera);
          espera = Math.min(espera * 2, 30000);
        }
      };
      ws.onerror = () => onStatus(false);
      ws.onmessage = (msg) => {
        try {
          const parsed = JSON.parse(msg.data) as WsEventoConsola;
          // El servidor cierra si no recibe nada en 2 pings: contestamos cada ping.
          if (parsed.tipo === 'ping') {
            ws.send(JSON.stringify({ tipo: 'pong' }));
            return;
          }
          onEvent(parsed);
        } catch {
          // Ignorar trama malformada
        }
      };
    };
    abrir();

    return () => {
      cerrado = true;
      if (reintento) clearTimeout(reintento);
      this.socket?.close();
      this.socket = null;
      onStatus(false);
    };
  }
}

export const consolaApi = new ConsolaApiClient();

/** Sin internet en el dispositivo no es lo mismo que un servidor que no responde: se dice cuál de las dos pasa. */
function errorSinConexion(): ErrorServidor {
  if (typeof navigator !== 'undefined' && !navigator.onLine) {
    return new ErrorServidor(0, 'SIN_CONEXION', 'No tienes internet. Esto necesita conexión; inténtalo cuando vuelva la señal.');
  }
  return new ErrorServidor(0, 'SIN_CONEXION', 'No hay respuesta del servidor. Revisa tu red o inténtalo en un momento.');
}
