/**
 * Sesión y última copia de los datos de la consola guardadas en el dispositivo (modo conectado).
 *
 * La sesión sobrevive a cerrar la PWA (en iPhone, sessionStorage se borra al cerrar la app de la pantalla de
 * inicio) y dura lo que dure el token del servidor. La copia permite consultar sin conexión lo último que se
 * vio; no admite cambios: todo cambio va al servidor. Ambas se borran al cerrar sesión o si el token vence.
 */
import type { Usuario } from '../types/domain';

const SESION_KEY = 'sendero_seguro_sesion_servidor_v2';
const COPIA_KEY = 'sendero_seguro_copia_servidor_v1';
const SESION_ANTERIOR_KEY = 'sendero_seguro_sesion_servidor_v1';

export interface SesionGuardada {
  token: string;
  usuario: Usuario;
}

/** Segundos de expiración del JWT (claim «exp»), o null si no se puede leer. */
function expiracionToken(token: string): number | null {
  try {
    const carga = token.split('.')[1];
    if (!carga) return null;
    const json = JSON.parse(atob(carga.replace(/-/g, '+').replace(/_/g, '/')));
    return typeof json.exp === 'number' ? json.exp : null;
  } catch {
    return null;
  }
}

export function leerSesion(): SesionGuardada | null {
  try {
    window.sessionStorage.removeItem(SESION_ANTERIOR_KEY);
    const raw = window.localStorage.getItem(SESION_KEY);
    if (!raw) return null;
    const s = JSON.parse(raw) as SesionGuardada;
    const exp = expiracionToken(s.token);
    if (exp !== null && exp * 1000 <= Date.now()) {
      borrarTodo();
      return null;
    }
    return s;
  } catch {
    return null;
  }
}

export function guardarSesion(sesion: SesionGuardada): void {
  try {
    window.localStorage.setItem(SESION_KEY, JSON.stringify(sesion));
  } catch {
    // sin almacenamiento: la sesión dura lo que la pestaña
  }
}

export interface CopiaDatos<T> {
  usuarioId: string;
  /** Cuándo se bajaron por última vez del servidor (ISO). */
  actualizadoEn: string;
  datos: T;
}

export function leerCopia<T>(usuarioId: string): CopiaDatos<T> | null {
  try {
    const raw = window.localStorage.getItem(COPIA_KEY);
    if (!raw) return null;
    const c = JSON.parse(raw) as CopiaDatos<T>;
    return c.usuarioId === usuarioId ? c : null;
  } catch {
    return null;
  }
}

export function guardarCopia<T>(copia: CopiaDatos<T>): void {
  try {
    window.localStorage.setItem(COPIA_KEY, JSON.stringify(copia));
  } catch {
    // almacenamiento lleno o restringido: sin copia, la consola sigue en línea igual
  }
}

/** Al cerrar sesión o al vencer el token no queda nada de la cuenta en el dispositivo. */
export function borrarTodo(): void {
  try {
    window.localStorage.removeItem(SESION_KEY);
    window.localStorage.removeItem(COPIA_KEY);
    window.sessionStorage.removeItem(SESION_ANTERIOR_KEY);
  } catch {
    // nada
  }
}
