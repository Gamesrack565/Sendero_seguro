// Modo conectado: lee los datos del servidor (Ktor, /api/v1) y los convierte a los tipos de la consola.
// Solo se usa cuando VITE_USE_MOCK=false. Lo que el servidor todavía no tiene (IA-3, IA-4, modelos IA)
// sigue saliendo de mockData.

import {
  Alerta,
  AlertaEstado,
  AvisoRedApoyo,
  CanalRecepcion,
  Corporacion,
  EntradaBitacora,
  EscalamientoNivelEstado,
  EventoAlerta,
  FuenteUbicacion,
  IncidenteCategoria,
  NotificacionEstado,
  ReglaCanalizacion,
  RegistroEstadisticoAlerta,
  ReporteComunitario,
  TipoIncidenteVersion,
  UbicacionAlerta,
  UnidadAtencion,
  UnidadEstado,
  Usuario,
  UsuarioEstado,
  UsuarioRol,
  VersionCatalogo,
} from '../types/domain';
import { consolaApi, ErrorServidor } from './apiClient';
import { INITIAL_REPORTES } from '../data/mockData';

// ---------- JSON del servidor (mismos nombres que openapi.yaml) ----------

export interface UsuarioSalidaJson {
  id: string;
  nombre: string;
  telefonoMovil: string;
  identificadorInstitucional: string;
  escuelaId?: number;
  carreraAdscripcion?: string;
  rol: string;
  estado: string;
  aceptaEntrenamientoIa?: boolean;
}
export interface SesionJson {
  token: string;
  expiraEn: string;
  usuario: UsuarioSalidaJson;
}
interface UsuarioAdminJson {
  id: string;
  nombre: string;
  identificador: string;
  telefono: string;
  escuela: string;
  rol: string;
  estado: string;
  unidadId?: string;
  unidad?: string;
}
interface CorporacionJson {
  id: number;
  nombre: string;
  tipo: string;
  canalCodigo: string;
  activa: boolean;
  unidades: number;
}
interface UnidadJson {
  id: string;
  corporacionId: number;
  corporacion: string;
  nombre: string;
  estado: string;
  activa: boolean;
  tipos: string[];
  latitud?: number;
  longitud?: number;
  ubicacionEn?: string;
  operadores?: { usuarioId: string; nombre: string; activo: boolean }[];
}
interface UbicacionJson {
  latitud: number;
  longitud: number;
  precisionM?: number;
  fuente: string;
  capturadaEn: string;
}
interface AlertaResumenJson {
  id: string;
  folio: string;
  estado: string;
  tipoIncidente: { id: number; nombre: string; categoria?: string; esGenerica: boolean };
  prioridad: number;
  canalRecepcion: string;
  activadaEn: string;
  acuseLimiteEn?: string;
  nivelEscalamiento: number;
  sinAcuse: boolean;
  ultimaUbicacion?: UbicacionJson;
}
interface AlertaDetalleJson extends AlertaResumenJson {
  emisor?: { nombre: string; telefonoMovil: string; identificadorInstitucional: string; escuela: string };
  descripcion?: string;
  detonador: string;
  prioridadMotivos?: string[];
  asignaciones?: {
    unidadId: string;
    unidadNombre: string;
    corporacion: string;
    rol: string;
    nivelEscalamiento: number;
    distanciaM?: number;
    asignadaEn: string;
    liberadaEn?: string;
  }[];
  registradaEn: string;
  acusadaEn?: string;
  cerradaEn?: string;
  resultadoCierre?: string;
  canceladaEn?: string;
}
interface EventoTimelineJson {
  tipo: string;
  ocurridoEn: string;
  actor?: string;
  estadoAnterior?: string;
  estadoNuevo?: string;
  detalle?: Record<string, unknown>;
}
interface ReporteModeracionJson {
  id: string;
  folio: string;
  tipoIncidenteId: number;
  tipo: string;
  categoria?: string;
  descripcion: string;
  latitud: number;
  longitud: number;
  celda: string;
  latitudPublica: number;
  longitudPublica: number;
  autor: string;
  esAnonimo: boolean;
  estado: string;
  creadoEn: string;
  recibidoEn: string;
  evidencias: unknown[];
  tipoSugeridoId?: number;
  confianzaSugerencia?: number;
  decisiones?: { decision: string; motivo?: string; decididoEn: string; unidoAFolio?: string }[];
}
interface RegistroBitacoraJson {
  id: number;
  ocurridaEn: string;
  usuarioId?: string;
  accion: string;
  entidad?: string;
  entidadId?: string;
  detalle: Record<string, unknown>;
  ip?: string;
  hash: string;
}
interface Pagina<T> {
  elementos: T[];
  siguienteCursor: string | null;
}
interface TipoCatalogoJson {
  id: number;
  codigo: string;
  nombre: string;
  categoria?: string;
  prioridad: number;
  aplicaA: string;
  datosMinimos: string[];
  esGenerica: boolean;
  activo?: boolean;
  pesoRiesgo?: number;
}
interface VersionResumenJson {
  id: number;
  numero: number;
  estado: string;
  creadaEn: string;
  publicadaEn?: string;
}
interface VersionDetalleJson {
  version: VersionResumenJson;
  tipos: {
    tipo: TipoCatalogoJson;
    regla?: {
      corporacionId: number;
      corporacion: string;
      tiempoMaxAcuseSeg: number;
      pasos: { orden: number; destinoTipo: string; corporacionId?: number; corporacion?: string; operadorId?: string }[];
    };
  }[];
}

// ---------- Utilidades ----------

const api = <T>(method: string, path: string, body?: unknown) => consolaApi.request<T>(method, path, body);

export function mensajeDeError(e: unknown): string {
  if (e instanceof ErrorServidor || e instanceof Error) return e.message;
  return 'Ocurrió un error inesperado.';
}

function horaLocal(iso?: string): string {
  if (!iso) return '';
  return new Date(iso).toTimeString().slice(0, 8);
}
function fechaLocal(iso?: string): string {
  if (!iso) return '';
  const d = new Date(iso);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${d.toTimeString().slice(0, 8)}`;
}
function haceTexto(iso?: string): string {
  if (!iso) return 'sin fecha';
  const seg = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 1000));
  if (seg < 60) return `hace ${seg} s`;
  if (seg < 3600) return `hace ${Math.round(seg / 60)} min`;
  if (seg < 86400) return `hace ${Math.round(seg / 3600)} h`;
  return `hace ${Math.round(seg / 86400)} d`;
}
function nombreCorto(nombre: string): string {
  return nombre.split(/\s+/).slice(0, 2).join(' ');
}
const CATEGORIAS: IncidenteCategoria[] = ['FISICO', 'SOCIAL', 'DIGITAL'];
function categoria(c?: string): IncidenteCategoria | undefined {
  return CATEGORIAS.includes(c as IncidenteCategoria) ? (c as IncidenteCategoria) : undefined;
}
const prioridad15 = (p: number) => Math.min(5, Math.max(1, Math.round(p))) as 1 | 2 | 3 | 4 | 5;

/** Coordenadas 0–100 para el mapa estilizado, con Zacatenco al centro. */
function aMapa(lat: number, lon: number) {
  const x = ((lon + 99.162) / 0.032) * 100;
  const y = ((19.515 - lat) / 0.026) * 100;
  return { mapX: Number(Math.min(95, Math.max(5, x)).toFixed(1)), mapY: Number(Math.min(95, Math.max(5, y)).toFixed(1)) };
}
function zonaDe(lat?: number): { zona: string; macro: string } {
  if (lat === undefined) return { zona: 'Sin ubicación', macro: 'Zacatenco' };
  return lat >= 19.495 ? { zona: 'Zacatenco', macro: 'Zacatenco' } : { zona: 'Lindavista', macro: 'Lindavista' };
}

// ---------- Sesión ----------

export async function iniciarSesion(usuario: string, contrasena: string): Promise<SesionJson> {
  const s = await api<SesionJson>('POST', '/auth/login', { usuario, contrasena });
  if (!s) throw new Error('Respuesta vacía del servidor.');
  return s;
}
export async function cerrarSesion(): Promise<void> {
  await api('POST', '/auth/logout').catch(() => undefined);
}
export function usuarioDeSesion(u: UsuarioSalidaJson, unidadId?: string): Usuario {
  return {
    id: u.id,
    nombre: u.nombre,
    nombre_corto: nombreCorto(u.nombre),
    telefono_movil: u.telefonoMovil,
    identificador_institucional: u.identificadorInstitucional,
    tipo_comunidad: 'PERSONAL',
    escuela: '',
    carrera_adscripcion: u.carreraAdscripcion,
    password: '',
    rol: u.rol as UsuarioRol,
    estado: u.estado as UsuarioEstado,
    intentos_fallidos: 0,
    unidad_id: unidadId,
    acepta_entrenamiento_ia: Boolean(u.aceptaEntrenamientoIa),
  };
}

// ---------- Catálogo ----------

export interface CatalogoCargado {
  versiones: VersionCatalogo[];
  tipos: TipoIncidenteVersion[];
  reglas: ReglaCanalizacion[];
}

function tipoVersion(versionId: number, t: TipoCatalogoJson): TipoIncidenteVersion {
  return {
    version_catalogo_id: versionId,
    tipo_incidente_id: t.id,
    codigo: t.codigo,
    es_generica: t.esGenerica,
    nombre: t.nombre,
    categoria: categoria(t.categoria),
    prioridad: prioridad15(t.prioridad),
    aplica_a: t.aplicaA as TipoIncidenteVersion['aplica_a'],
    datos_minimos: t.datosMinimos as TipoIncidenteVersion['datos_minimos'],
    peso_riesgo: t.pesoRiesgo ?? 1,
    activo: t.activo ?? true,
  };
}

/** Administrador: versiones publicada y borrador con sus tipos y reglas. Otros perfiles: solo el catálogo vigente. */
export async function cargarCatalogo(esAdmin: boolean): Promise<CatalogoCargado> {
  if (!esAdmin) {
    const v = await api<{ versionCatalogoId: number; numero: number; publicadaEn: string; tipos: TipoCatalogoJson[] }>(
      'GET',
      '/catalogo'
    );
    if (!v) return { versiones: [], tipos: [], reglas: [] };
    return {
      versiones: [{ id: v.versionCatalogoId, numero: v.numero, estado: 'PUBLICADA', creada_en: '', publicada_en: fechaLocal(v.publicadaEn) }],
      tipos: v.tipos.map((t) => tipoVersion(v.versionCatalogoId, t)),
      reglas: [],
    };
  }
  const versiones = (await api<VersionResumenJson[]>('GET', '/catalogo/versiones')) ?? [];
  const aCargar = versiones.filter((v) => v.estado === 'PUBLICADA' || v.estado === 'BORRADOR');
  const detalles = await Promise.all(aCargar.map((v) => api<VersionDetalleJson>('GET', `/catalogo/versiones/${v.numero}`)));
  const tipos: TipoIncidenteVersion[] = [];
  const reglas: ReglaCanalizacion[] = [];
  let idRegla = 1;
  for (const d of detalles) {
    if (!d) continue;
    for (const { tipo, regla } of d.tipos) {
      tipos.push(tipoVersion(d.version.id, tipo));
      if (regla) {
        reglas.push({
          id: idRegla++,
          version_catalogo_id: d.version.id,
          tipo_incidente_id: tipo.id,
          corporacion_destino_id: regla.corporacionId,
          tiempo_max_acuse_seg: regla.tiempoMaxAcuseSeg,
          pasos: regla.pasos.map((p, i) => ({
            id: i + 1,
            orden: p.orden,
            destino_tipo: p.destinoTipo as ReglaCanalizacion['pasos'][number]['destino_tipo'],
            corporacion_id: p.corporacionId,
            etiqueta_destino:
              p.corporacion ?? (p.destinoTipo === 'COORDINADOR_CIRCULO' ? 'Coordinador del círculo' : p.destinoTipo === 'OPERADOR' ? 'Operador de guardia' : p.destinoTipo),
          })),
        });
      }
    }
  }
  return {
    versiones: versiones.map((v) => ({
      id: v.id,
      numero: v.numero,
      estado: v.estado as VersionCatalogo['estado'],
      creada_en: fechaLocal(v.creadaEn),
      publicada_en: v.publicadaEn ? fechaLocal(v.publicadaEn) : undefined,
    })),
    tipos,
    reglas,
  };
}

export async function guardarTipo(numero: number, t: TipoIncidenteVersion): Promise<void> {
  await api('PUT', `/catalogo/versiones/${numero}/tipos/${encodeURIComponent(t.codigo)}`, {
    nombre: t.nombre,
    categoria: t.categoria ?? null,
    prioridad: t.prioridad,
    aplicaA: t.aplica_a,
    datosMinimos: t.datos_minimos,
    pesoRiesgo: t.peso_riesgo,
    activo: t.activo,
  });
}
export async function guardarRegla(numero: number, codigo: string, r: Omit<ReglaCanalizacion, 'id'>): Promise<void> {
  await api('PUT', `/catalogo/versiones/${numero}/reglas/${encodeURIComponent(codigo)}`, {
    corporacionId: r.corporacion_destino_id,
    tiempoMaxAcuseSeg: r.tiempo_max_acuse_seg,
    pasos: r.pasos.map((p) => ({ destinoTipo: p.destino_tipo, corporacionId: p.corporacion_id ?? null })),
  });
}
export async function publicarVersion(numero: number): Promise<void> {
  await api('POST', `/catalogo/versiones/${numero}/publicar`);
}
export async function crearBorrador(): Promise<void> {
  await api('POST', '/catalogo/versiones');
}

// ---------- Corporaciones, unidades y usuarios ----------

export async function cargarCorporaciones(): Promise<Corporacion[]> {
  const lista = (await api<CorporacionJson[]>('GET', '/corporaciones')) ?? [];
  return lista.map((c) => ({
    id: c.id,
    nombre: c.nombre,
    tipo: c.tipo as Corporacion['tipo'],
    canal_codigo: c.canalCodigo,
    activa: c.activa,
  }));
}

function unidadDe(u: UnidadJson, tipos: TipoIncidenteVersion[]): UnidadAtencion {
  const porCodigo = new Map(tipos.map((t) => [t.codigo, t]));
  const ids = u.tipos.map((c) => porCodigo.get(c)?.tipo_incidente_id).filter((x): x is number => x !== undefined);
  const cats = new Set(
    u.tipos.map((c) => porCodigo.get(c)?.categoria).filter(Boolean).map((c) => (c === 'FISICO' ? 'Físico' : c === 'SOCIAL' ? 'Social' : 'Digital'))
  );
  const ops = (u.operadores ?? []).filter((o) => o.activo);
  return {
    id: u.id,
    corporacion_id: u.corporacionId,
    nombre: u.nombre,
    estado: u.estado as UnidadEstado,
    ultima_latitud: u.latitud ?? 19.5047,
    ultima_longitud: u.longitud ?? -99.1468,
    ultima_ubicacion_texto: u.ubicacionEn ? haceTexto(u.ubicacionEn) : 'sin ubicación',
    atiende_resumen: Array.from(cats).join(', ') || u.tipos.join(', ') || '—',
    tipos_incidente_ids: ids,
    operadores_nombres: ops.length ? ops.map((o) => o.nombre) : ['Sin asignar'],
    operadores_ids: ops.map((o) => o.usuarioId),
    activa: u.activa,
  };
}

export async function cargarUnidades(tipos: TipoIncidenteVersion[]): Promise<UnidadAtencion[]> {
  const lista = (await api<UnidadJson[]>('GET', '/unidades')) ?? [];
  return lista.map((u) => unidadDe(u, tipos));
}
export async function cargarMiUnidad(tipos: TipoIncidenteVersion[]): Promise<UnidadAtencion | null> {
  try {
    const u = await api<UnidadJson>('GET', '/unidades/mia');
    return u ? unidadDe(u, tipos) : null;
  } catch {
    return null;
  }
}
export async function cambiarEstadoMiUnidad(estado: UnidadEstado): Promise<void> {
  await api('PATCH', '/unidades/mia', { estado });
}
export async function crearUnidad(corporacionId: number, nombre: string, tiposCodigos: string[]): Promise<string> {
  const u = await api<UnidadJson>('POST', '/unidades', { corporacionId, nombre, tipos: tiposCodigos });
  return u?.id ?? '';
}
export async function asignarOperadores(unidadId: string, operadores: string[]): Promise<void> {
  await api('PUT', `/unidades/${unidadId}/operadores`, { operadores });
}
export async function crearCorporacion(nombre: string, tipo: string, canalCodigo: string): Promise<void> {
  await api('POST', '/corporaciones', { nombre, tipo, canalCodigo });
}

const ROLES: UsuarioRol[] = ['ADMINISTRADOR', 'OPERADOR', 'COORDINADOR', 'INTEGRANTE'];
/** El servidor pide `buscar` o `rol`: se piden los cuatro perfiles y se juntan. */
export async function cargarUsuarios(): Promise<Usuario[]> {
  const listas = await Promise.all(ROLES.map((rol) => api<UsuarioAdminJson[]>('GET', `/usuarios?rol=${rol}&limite=200`)));
  return listas.flatMap((l) => l ?? []).map((u) => ({
    id: u.id,
    nombre: u.nombre,
    nombre_corto: nombreCorto(u.nombre),
    telefono_movil: u.telefono,
    identificador_institucional: u.identificador,
    tipo_comunidad: u.rol === 'INTEGRANTE' || u.rol === 'COORDINADOR' ? 'ALUMNO' : 'PERSONAL',
    escuela: u.escuela,
    password: '',
    rol: u.rol as UsuarioRol,
    estado: u.estado as UsuarioEstado,
    intentos_fallidos: 0,
    unidad_id: u.unidadId,
    acepta_entrenamiento_ia: false,
  }));
}
export async function cambiarPerfil(id: string, rol: UsuarioRol, unidadId: string | undefined, motivo: string): Promise<void> {
  await api('PATCH', `/usuarios/${id}/perfil`, { rol, unidadId: unidadId ?? null, motivo });
}
export async function cambiarEstadoCuenta(id: string, estado: UsuarioEstado, motivo: string): Promise<void> {
  await api('PATCH', `/usuarios/${id}/estado`, { estado, motivo });
}

// ---------- Alertas ----------

function ubicacionDe(u: UbicacionJson, id: number): UbicacionAlerta {
  return {
    id,
    latitud: u.latitud,
    longitud: u.longitud,
    precision_m: Math.round(u.precisionM ?? 0),
    fuente: (u.fuente as FuenteUbicacion) ?? 'GNSS',
    capturada_en: horaLocal(u.capturadaEn),
    ...aMapa(u.latitud, u.longitud),
  };
}

function historialDe(eventos: EventoTimelineJson[]): EventoAlerta[] {
  return eventos.map((e, i) => {
    const d = e.detalle ?? {};
    let detalle = '';
    let punto: EventoAlerta['tipo_punto'] = 'info';
    switch (e.tipo) {
      case 'CAMBIO_ESTADO':
        detalle = `${e.estadoAnterior ?? '—'} → ${e.estadoNuevo ?? '—'}${e.actor ? ` · ${e.actor}` : ''}`;
        punto = ['ACUSADA', 'EN_ATENCION', 'ATENDIDA', 'CERRADA'].includes(e.estadoNuevo ?? '') ? 'exito' : e.estadoNuevo === 'ESCALADA' ? 'alerta' : 'info';
        break;
      case 'ASIGNACION':
        detalle = `Asignada a ${String(d.unidad ?? d.unidadNombre ?? 'unidad')}${d.distanciaM ? `, ${Math.round(Number(d.distanciaM))} m` : ''}`;
        punto = 'alerta';
        break;
      case 'ESCALAMIENTO':
        detalle = `Escalamiento nivel ${String(d.nivel ?? '?')} → ${String(d.corporacion ?? d.operador ?? d.destino ?? '')}${d.motivo ? ` (${String(d.motivo)})` : ''}`;
        punto = 'alerta';
        break;
      case 'NOTIFICACION':
        detalle = `Aviso ${String(d.tipo ?? '')} por ${String(d.canal ?? '')}: ${String(d.estado ?? '')}${d.destinatario ? ` · ${String(d.destinatario)}` : ''}`;
        break;
      case 'CANCELACION':
      case 'INTENTO_CANCELACION':
        detalle = `Intento de cancelación${d.metodo ? ` (${String(d.metodo)})` : ''}${d.exitoso === false ? ': rechazado' : ''}`;
        punto = 'alerta';
        break;
      default:
        detalle = `${e.tipo}${e.actor ? ` · ${e.actor}` : ''}`;
    }
    return {
      id: i + 1,
      hora: horaLocal(e.ocurridoEn),
      estado_anterior: e.estadoAnterior as AlertaEstado | undefined,
      estado_nuevo: (e.estadoNuevo ?? e.estadoAnterior ?? 'ENVIADA') as AlertaEstado,
      detalle,
      tipo_punto: punto,
    };
  });
}

function redApoyoDe(eventos: EventoTimelineJson[]): AvisoRedApoyo[] {
  return eventos
    .filter((e) => e.tipo === 'NOTIFICACION' && e.detalle?.tipo === 'RED_APOYO')
    .map((e, i) => {
      const d = e.detalle ?? {};
      const canal = String(d.canal ?? 'PUSH');
      return {
        id: `ra-${i}`,
        nombre: String(d.destinatario ?? `Contacto ${i + 1}`),
        canal: (canal === 'SMS' ? 'SMS' : canal === 'PUSH' ? 'PUSH' : 'CIRCULO') as AvisoRedApoyo['canal'],
        estado: String(d.estado ?? 'PENDIENTE') as NotificacionEstado,
        etiqueta_estado: String(d.estado ?? 'PENDIENTE'),
      };
    });
}

const ACTIVAS: AlertaEstado[] = ['ENVIADA', 'ASIGNADA', 'ESCALADA', 'ACUSADA', 'EN_ATENCION'];

export function alertaDe(r: AlertaResumenJson, det?: AlertaDetalleJson | null, eventos?: EventoTimelineJson[] | null): Alerta {
  const ahora = Date.now();
  const asign = det?.asignaciones ?? [];
  const actual = [...asign].reverse().find((a) => !a.liberadaEn) ?? asign[asign.length - 1];
  const ubic = r.ultimaUbicacion ? [ubicacionDe(r.ultimaUbicacion, 1)] : [];
  const { zona } = zonaDe(r.ultimaUbicacion?.latitud);
  const acusada = det?.acusadaEn;
  const limite = r.acuseLimiteEn ? Math.round((new Date(r.acuseLimiteEn).getTime() - ahora) / 1000) : undefined;
  const pendiente = !acusada && ACTIVAS.includes(r.estado as AlertaEstado);
  const cadena: EscalamientoNivelEstado[] = asign.map((a, i) => {
    const esUltima = i === asign.length - 1;
    return {
      nivel: a.nivelEscalamiento,
      destino_nombre: `${a.unidadNombre} · ${a.corporacion}`,
      estado: esUltima && pendiente ? 'pendiente' : esUltima && acusada ? 'detenido' : 'avisado',
      segundos_restantes: esUltima && pendiente && limite !== undefined ? Math.max(0, limite) : undefined,
    };
  });
  return {
    id: r.id,
    folio: r.folio,
    token_seguimiento: '',
    usuario_id: '',
    emisor_nombre: det?.emisor?.nombre ?? '—',
    emisor_nombre_corto: det?.emisor ? nombreCorto(det.emisor.nombre) : '—',
    emisor_matricula: det?.emisor?.identificadorInstitucional ?? '',
    emisor_escuela: det?.emisor?.escuela ?? '',
    emisor_telefono: det?.emisor?.telefonoMovil ?? '',
    tipo_incidente_id: r.tipoIncidente.id,
    tipo_nombre: r.tipoIncidente.nombre,
    categoria: categoria(r.tipoIncidente.categoria),
    // El servidor manda una puntuación 0–100: la de IA-4 o, sin ella, (6 − prioridad del catálogo) × 20
    prioridad_catalogo: prioridad15(6 - r.prioridad / 20),
    clasificacion_origen: det ? `detonador ${det.detonador}` : undefined,
    descripcion: det?.descripcion ?? '',
    zona_nombre: zona,
    zona_celda: r.ultimaUbicacion ? `${r.ultimaUbicacion.latitud.toFixed(4)}, ${r.ultimaUbicacion.longitud.toFixed(4)}` : '—',
    distancia_m: Math.round(actual?.distanciaM ?? 0),
    unidad_asignada_id: actual?.unidadId ?? '',
    unidad_asignada_nombre: actual?.unidadNombre ?? 'Sin unidad',
    corporacion_nombre: actual?.corporacion ?? '—',
    prioridad_ia: null, // IA-4 todavía no está en el servidor
    prioridad_motivos: det?.prioridadMotivos ?? [],
    estado: r.estado as AlertaEstado,
    canal_recepcion: r.canalRecepcion as CanalRecepcion,
    nivel_escalamiento: r.nivelEscalamiento,
    sin_acuse: r.sinAcuse,
    segundos_transcurridos_inicial: Math.max(0, Math.round((ahora - new Date(r.activadaEn).getTime()) / 1000)),
    activada_en: r.activadaEn,
    registrada_en: det?.registradaEn ?? r.activadaEn,
    acusada_en: acusada,
    acusada_por: acusada ? actual?.unidadNombre : undefined,
    cerrada_en: det?.cerradaEn ?? det?.canceladaEn,
    resultado_cierre: det?.resultadoCierre,
    ubicaciones: ubic,
    historial: eventos ? historialDe(eventos) : [],
    escalamiento_cadena: cadena,
    red_apoyo: eventos ? redApoyoDe(eventos) : [],
  };
}

export async function cargarAlertaCompleta(id: string): Promise<Alerta | null> {
  const [det, tl] = await Promise.all([
    api<AlertaDetalleJson>('GET', `/alertas/${id}`),
    api<{ eventos: EventoTimelineJson[] }>('GET', `/alertas/${id}/timeline`).catch(() => null),
  ]);
  if (!det) return null;
  return alertaDe(det, det, tl?.eventos ?? []);
}

/**
 * Lista de alertas (hasta 200, de la más nueva a la más vieja). Las activas se piden completas
 * (detalle + línea de tiempo); las demás quedan con el resumen y se completan al abrirlas.
 */
export async function cargarAlertas(): Promise<Alerta[]> {
  const pagina = await api<Pagina<AlertaResumenJson>>('GET', '/alertas?limite=200');
  const lista = pagina?.elementos ?? [];
  return Promise.all(
    lista.map(async (r) => {
      if (!ACTIVAS.includes(r.estado as AlertaEstado)) return alertaDe(r);
      try {
        return (await cargarAlertaCompleta(r.id)) ?? alertaDe(r);
      } catch {
        return alertaDe(r);
      }
    })
  );
}

export async function acusar(id: string): Promise<void> {
  await api('POST', `/alertas/${id}/acuse`);
}
export async function cambiarEstadoAlerta(id: string, estado: AlertaEstado, resultadoCierre?: string, observaciones?: string): Promise<void> {
  await api('PATCH', `/alertas/${id}/estado`, {
    estado,
    ...(resultadoCierre ? { resultadoCierre } : {}),
    ...(observaciones ? { observaciones } : {}),
  });
}

// ---------- Reportes (moderación) ----------

// El servidor todavía no manda el análisis IA-3 ni la escuela del autor: se toman de la simulación
// (mismo folio). Un reporte que no está en la simulación lleva el análisis en cero.
const SIMULADOS = new Map(INITIAL_REPORTES.map((r) => [r.folio, r]));
const SIN_IA = {
  modelo_identificador: 'moderacion-v1.2',
  prob_duplicado: 0,
  prob_datos_personales: 0,
  prob_ofensivo: 0,
  sugerencia: 'revisar el contenido antes de publicar.',
};

function reporteDe(r: ReporteModeracionJson, tiposPorId: Map<number, string>): ReporteComunitario {
  const ultima = r.decisiones?.[r.decisiones.length - 1];
  const sim = SIMULADOS.get(r.folio);
  const etiquetas: ReporteComunitario['etiquetas_ia'] = [];
  if (r.tipoSugeridoId && r.confianzaSugerencia !== undefined) {
    etiquetas.push({
      texto: `IA-1 sugirió «${tiposPorId.get(r.tipoSugeridoId) ?? r.tipoSugeridoId}» (${Math.round(r.confianzaSugerencia * 100)} %)`,
      tono: 'ia',
    });
  }
  return {
    id: r.id,
    folio: r.folio,
    tipo_incidente_id: r.tipoIncidenteId,
    tipo_nombre: r.tipo,
    categoria: categoria(r.categoria) ?? 'FISICO',
    descripcion: r.descripcion,
    latitud: r.latitud,
    longitud: r.longitud,
    ubicacion_publica: `${r.latitudPublica.toFixed(4)}, ${r.longitudPublica.toFixed(4)} (celda ${r.celda})`,
    celda: r.celda,
    es_anonimo: r.esAnonimo,
    autor_protegido: sim
      ? { ...sim.autor_protegido, nombre: r.autor }
      : { nombre: r.autor, matricula: '—', escuela: '', telefono: '' },
    estado: r.estado as ReporteComunitario['estado'],
    fecha_texto: fechaLocal(r.creadoEn),
    hace_texto: haceTexto(r.recibidoEn),
    etiquetas_ia: etiquetas.length === 0 && sim ? sim.etiquetas_ia : etiquetas,
    tiene_evidencia_foto: r.evidencias.length > 0,
    analisis_ia: sim ? { ...sim.analisis_ia } : { ...SIN_IA },
    motivo_decision: ultima?.motivo,
  };
}

export async function cargarReportes(tipos: TipoIncidenteVersion[]): Promise<ReporteComunitario[]> {
  const tiposPorId = new Map(tipos.map((t) => [t.tipo_incidente_id, t.nombre]));
  const estados = ['PENDIENTE', 'PUBLICADO', 'RECHAZADO'];
  const listas = await Promise.all(estados.map((e) => api<ReporteModeracionJson[]>('GET', `/moderacion/reportes?estado=${e}&limite=100`)));
  return listas.flatMap((l) => l ?? []).map((r) => reporteDe(r, tiposPorId));
}
export async function decidirReporte(id: string, decision: 'PUBLICAR' | 'RECHAZAR', motivo?: string, ocultaDatosPersonales = false): Promise<void> {
  await api('POST', `/reportes/${id}/decision`, { decision, motivo: motivo ?? null, ocultaDatosPersonales });
}
export async function consultarIdentidad(id: string, justificacion: string) {
  return api<{ usuarioId: string; nombre: string; identificador: string; telefono: string; escuela: string }>(
    'POST',
    `/reportes/${id}/identidad`,
    { justificacion }
  );
}

// ---------- Bitácora ----------

export async function cargarBitacora(usuarios: Usuario[]): Promise<{ entradas: EntradaBitacora[]; integra: boolean | null }> {
  const [pagina, verif] = await Promise.all([
    api<Pagina<RegistroBitacoraJson>>('GET', '/bitacora?limite=200'),
    api<{ integra: boolean }>('GET', '/bitacora/verificar').catch(() => null),
  ]);
  const porId = new Map(usuarios.map((u) => [u.id, u]));
  // El servidor manda del más nuevo al más viejo; la pantalla espera el orden de inserción.
  const filas = [...(pagina?.elementos ?? [])].reverse();
  const entradas = filas.map((b, i) => {
    const u = b.usuarioId ? porId.get(b.usuarioId) : undefined;
    return {
      id: b.id,
      ocurrida_en: fechaLocal(b.ocurridaEn),
      usuario_nombre: u?.nombre ?? (b.usuarioId ? 'Usuario' : 'Sistema'),
      usuario_rol: u?.rol ?? (b.usuarioId ? '—' : 'SISTEMA'),
      accion: b.accion,
      entidad: b.entidad ?? '',
      entidad_id: b.entidadId ?? '',
      detalle: b.detalle,
      ip: b.ip ?? '',
      hash_prev: i > 0 ? filas[i - 1].hash : '',
      hash: b.hash,
    };
  });
  return { entradas, integra: verif ? verif.integra : null };
}

// ---------- Tablero (W-04) ----------

/** Mediana de segundos al acuse de los últimos `dias` días, calculada por el servidor. */
export async function cargarMedianaAcuse(dias = 30): Promise<number | null> {
  const hoy = new Date();
  const desde = new Date(hoy);
  desde.setDate(desde.getDate() - (dias - 1));
  const f = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
  const r = await api<{ medianaAcuseSeg?: number | null }>('GET', `/estadisticas/alertas?desde=${f(desde)}&hasta=${f(hoy)}`);
  return r?.medianaAcuseSeg ?? null;
}

/** Registros del tablero calculados a partir de las alertas de los últimos 30 días. */
export function estadisticasDe(alertas: Alerta[]): RegistroEstadisticoAlerta[] {
  const hoy = new Date();
  hoy.setHours(0, 0, 0, 0);
  return alertas
    .map((a) => {
      const d = new Date(a.activada_en);
      d.setHours(0, 0, 0, 0);
      const dias = Math.round((hoy.getTime() - d.getTime()) / 86400000);
      const lat = a.ubicaciones[a.ubicaciones.length - 1]?.latitud;
      const { zona, macro } = zonaDe(lat);
      return {
        folio: a.folio,
        activada_en: a.activada_en,
        tipo: a.tipo_nombre,
        categoria: a.categoria ?? 'GENERICA',
        estado_final: a.estado,
        canal_recepcion: a.canal_recepcion,
        seg_a_acuse: a.acusada_en ? Math.max(0, Math.round((new Date(a.acusada_en).getTime() - new Date(a.activada_en).getTime()) / 1000)) : 0,
        nivel_escalamiento: a.nivel_escalamiento,
        zona,
        zona_macro: macro,
        corporacion: a.corporacion_nombre,
        unidad: a.unidad_asignada_nombre,
        dia_indice: 29 - dias,
      };
    })
    .filter((r) => r.dia_indice >= 0 && r.dia_indice <= 29);
}
