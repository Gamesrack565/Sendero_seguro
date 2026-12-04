import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { CheckCircle2, PhoneCall, ShieldAlert } from 'lucide-react';
import { useSendero } from '../context/SenderoContext';
import { OperationalMap } from '../components/OperationalMap';
import { AlcorLogo } from '../components/AlcorLogo';
import { apiConfig } from '../services/apiClient';
import type { Alerta } from '../types/domain';

/** Respuesta pública de `GET /enlace/{token}` (sin datos del perfil). */
interface EnlacePublico {
  tipo: string;
  primerNombre: string;
  estado: string;
  venceEn: string;
  activa: boolean;
  ultimaUbicacion?: { latitud: number; longitud: number; precisionM?: number; fuente: string; capturadaEn: string } | null;
}

// X-01. Página web pública de enlace de ubicación (pág. 57, CU-16, RF-9)
// Expira al cerrarse la alerta y NO muestra matrícula ni datos del perfil.
export const PublicTrackingPage: React.FC = () =>
  apiConfig.useMock ? <PublicTrackingSimulado /> : <PublicTrackingServidor />;

const Expirado: React.FC = () => (
  <div style={{ minHeight: '100vh', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 24 }}>
    <div className="card card-pad" style={{ maxWidth: 440, width: '100%', textAlign: 'center' }}>
      <div style={{ display: 'flex', justifyContent: 'center' }}><AlcorLogo forma="completo" alto={84} /></div>
      <h2 style={{ marginTop: 14 }}>Enlace de ubicación expirado o inválido</h2>
      <p style={{ color: 'var(--text-secondary)', fontSize: 14 }}>
        Este enlace temporal de seguimiento ya no está vigente: la alerta se cerró o se canceló.
      </p>
    </div>
  </div>
);

/** Con servidor: pide el enlace cada pocos segundos mientras la alerta siga activa. */
const PublicTrackingServidor: React.FC = () => {
  const { token } = useParams<{ token: string }>();
  const [datos, setDatos] = useState<EnlacePublico | null>(null);
  const [estado, setEstado] = useState<'cargando' | 'ok' | 'expirado' | 'sin_conexion'>('cargando');
  const [actualizado, setActualizado] = useState<Date | null>(null);

  useEffect(() => {
    let vivo = true;
    let espera: ReturnType<typeof setTimeout>;
    const pedir = async () => {
      try {
        const r = await fetch(`${apiConfig.apiBaseUrl}/enlace/${encodeURIComponent(token ?? '')}`, { headers: { Accept: 'application/json' } });
        if (!vivo) return;
        if (r.status === 404 || r.status === 410) {
          setEstado('expirado');
          return;
        }
        if (!r.ok) throw new Error(String(r.status));
        const d = (await r.json()) as EnlacePublico;
        setDatos(d);
        setEstado('ok');
        setActualizado(new Date());
        if (d.activa) espera = setTimeout(pedir, 8000);
      } catch {
        if (!vivo) return;
        setEstado((e) => (e === 'ok' ? e : 'sin_conexion'));
        espera = setTimeout(pedir, 8000);
      }
    };
    void pedir();
    return () => {
      vivo = false;
      clearTimeout(espera);
    };
  }, [token]);

  if (estado === 'expirado') return <Expirado />;
  if (!datos) {
    return (
      <div style={{ minHeight: '100vh', display: 'flex', alignItems: 'center', justifyContent: 'center', color: 'var(--text-secondary)' }}>
        {estado === 'sin_conexion' ? 'Sin conexión con Sendero Seguro; reintentando…' : 'Cargando ubicación…'}
      </div>
    );
  }

  const u = datos.ultimaUbicacion;
  const alertaMapa = {
    id: token ?? 'enlace',
    folio: '',
    estado: 'ASIGNADA',
    tipo_nombre: datos.tipo,
    prioridad_ia: 90,
    prioridad_catalogo: 1,
    ubicaciones: u
      ? [{ id: 1, latitud: u.latitud, longitud: u.longitud, precision_m: u.precisionM ?? 0, fuente: u.fuente, capturada_en: u.capturadaEn, mapX: 50, mapY: 50 }]
      : [],
  } as unknown as Alerta;
  const hora = (iso: string) => new Date(iso).toLocaleTimeString('es-MX', { hour: '2-digit', minute: '2-digit' });
  const fechaHora = (iso: string) =>
    new Date(iso).toLocaleString('es-MX', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });

  return (
    <div style={{ minHeight: '100vh', background: '#f4f2ee', display: 'flex', flexDirection: 'column', alignItems: 'center', padding: '28px 16px' }}>
      <div style={{ maxWidth: 460, width: '100%' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 10, fontWeight: 700, marginBottom: 14 }}>
          <AlcorLogo alto={22} />
          <span>Sendero Seguro · Ubicación de tu contacto</span>
        </div>
        <div className="card" style={{ overflow: 'hidden' }}>
          <div style={{ background: datos.activa ? '#a1141c' : '#1e6b3a', color: '#ffffff', padding: '18px 20px' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 4 }}>
              {datos.activa ? <ShieldAlert size={20} /> : <CheckCircle2 size={20} />}
              <strong style={{ fontSize: 18 }}>
                {datos.activa ? `${datos.primerNombre} necesita ayuda` : 'Esta alerta ya fue atendida'}
              </strong>
            </div>
            <div style={{ fontSize: 13.5, opacity: 0.92 }}>
              {datos.tipo === 'TRAYECTO' ? 'Trayecto compartido' : 'Alerta de emergencia'} · {datos.estado}
            </div>
          </div>
          {datos.activa ? (
            <div style={{ padding: 18 }}>
              {u ? (
                <OperationalMap mode="public" selectedAlerta={alertaMapa} height={260} />
              ) : (
                <p style={{ color: 'var(--text-secondary)' }}>Todavía no hay ubicación.</p>
              )}
              <div style={{ marginTop: 14, display: 'flex', flexDirection: 'column', gap: 8, fontSize: 13.5 }}>
                <div>
                  <strong>Estado:</strong> {datos.estado}
                </div>
                {u && (
                  <div className="mono" style={{ fontSize: 12.5, color: 'var(--text-secondary)' }}>
                    Última ubicación: {hora(u.capturadaEn)}
                    {u.precisionM != null ? ` · ±${Math.round(u.precisionM)} m` : ''} ·{' '}
                    <a href={`https://www.google.com/maps?q=${u.latitud},${u.longitud}`} target="_blank" rel="noreferrer">
                      abrir en Maps
                    </a>
                  </div>
                )}
                <div style={{ fontSize: 12, color: 'var(--text-muted)', paddingTop: 8, borderTop: '1px solid var(--border-light)' }}>
                  Se actualiza sola{actualizado ? ` (última vez ${hora(actualizado.toISOString())})` : ''}. El enlace vence el{' '}
                  {fechaHora(datos.venceEn)} o en cuanto se cierre la alerta. Por privacidad no muestra datos del perfil.
                </div>
              </div>
              <div style={{ display: 'flex', gap: 10, marginTop: 16 }}>
                <a href="tel:911" className="btn btn-primary" style={{ flex: 1 }}>
                  <PhoneCall size={15} />
                  Llamar al 911
                </a>
              </div>
            </div>
          ) : (
            <div style={{ padding: 24, textAlign: 'center', color: 'var(--text-secondary)', fontSize: 13 }}>
              La ubicación en vivo dejó de compartirse en cuanto la alerta fue cerrada o cancelada.
            </div>
          )}
        </div>
      </div>
    </div>
  );
};

const PublicTrackingSimulado: React.FC = () => {
  const { token } = useParams<{ token: string }>();
  const { alertas } = useSendero();

  const alerta = alertas.find((a) => a.token_seguimiento === token);

  if (!alerta) {
    return (
      <div
        style={{
          minHeight: '100vh',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: 24,
        }}
      >
        <div className="card card-pad" style={{ maxWidth: 440, width: '100%', textAlign: 'center' }}>
          <div style={{ display: 'flex', justifyContent: 'center' }}><AlcorLogo forma="completo" alto={84} /></div>
          <h2 style={{ marginTop: 14 }}>Enlace de ubicación expirado o inválido</h2>
          <p style={{ color: 'var(--text-secondary)', fontSize: 14 }}>
            Este enlace temporal de seguimiento ya no está vigente.
          </p>
          <Link to="/login" className="btn btn-primary btn-sm">
            Ir a Sendero Seguro
          </Link>
        </div>
      </div>
    );
  }

  const cerrada = alerta.estado === 'CERRADA' || alerta.estado === 'CANCELADA';
  const lastLoc = alerta.ubicaciones[alerta.ubicaciones.length - 1];

  return (
    <div
      style={{
        minHeight: '100vh',
        background: '#f4f2ee',
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        padding: '28px 16px',
      }}
    >
      <div style={{ maxWidth: 460, width: '100%' }}>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            marginBottom: 14,
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: 10, fontWeight: 700 }}>
            <AlcorLogo alto={22} />
            <span>Sendero Seguro · Enlace de ubicación (X-01)</span>
          </div>
          <span className="pill pill-gray mono">ss.ipn.mx/a/{alerta.token_seguimiento}</span>
        </div>

        <div className="card" style={{ overflow: 'hidden' }}>
          {/* Cabecera roja o verde si ya cerró */}
          <div
            style={{
              background: cerrada ? '#1e6b3a' : '#a1141c',
              color: '#ffffff',
              padding: '18px 20px',
            }}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 4 }}>
              {cerrada ? <CheckCircle2 size={20} /> : <ShieldAlert size={20} />}
              <strong style={{ fontSize: 18 }}>
                {cerrada
                  ? 'Esta alerta ya fue atendida'
                  : `${alerta.emisor_nombre_corto} necesita ayuda`}
              </strong>
            </div>
            <div style={{ fontSize: 13.5, opacity: 0.92 }}>
              {cerrada
                ? 'El enlace de ubicación en vivo ha expirado automáticamente.'
                : `${alerta.tipo_nombre} · ${alerta.activada_en.slice(11, 16)}`}
            </div>
          </div>

          {!cerrada ? (
            <div style={{ padding: 18 }}>
              <OperationalMap mode="public" selectedAlerta={alerta} height={240} />

              <div
                style={{
                  marginTop: 14,
                  display: 'flex',
                  flexDirection: 'column',
                  gap: 8,
                  fontSize: 13.5,
                }}
              >
                <div>
                  <strong>Estado:</strong>{' '}
                  {alerta.acusada_en
                    ? `Unidad ${alerta.unidad_asignada_nombre} en camino (acuse recibido)`
                    : `Asignada a ${alerta.unidad_asignada_nombre} · esperando acuse`}
                </div>
                {lastLoc && (
                  <div className="mono" style={{ fontSize: 12.5, color: 'var(--text-secondary)' }}>
                    Última ubicación: {lastLoc.capturada_en} · ±{lastLoc.precision_m} m ({lastLoc.fuente})
                  </div>
                )}
                <div
                  style={{
                    fontSize: 12,
                    color: 'var(--text-muted)',
                    paddingTop: 8,
                    borderTop: '1px solid var(--border-light)',
                  }}
                >
                  Por privacidad (RF-9), esta vista pública no muestra matrícula ni datos del perfil.
                  Al cerrar la alerta mostrará «Esta alerta ya fue atendida».
                </div>
              </div>

              <div style={{ display: 'flex', gap: 10, marginTop: 16 }}>
                <a href="tel:911" className="btn btn-primary" style={{ flex: 1 }}>
                  <PhoneCall size={15} />
                  Llamar al 911
                </a>
              </div>
            </div>
          ) : (
            <div style={{ padding: 24, textAlign: 'center', color: 'var(--text-secondary)' }}>
              <p style={{ margin: '0 0 10px 0', fontSize: 15, fontWeight: 600, color: 'var(--text-primary)' }}>
                «Esta alerta ya fue atendida»
              </p>
              <p style={{ margin: 0, fontSize: 13 }}>
                La ubicación en vivo dejó de compartirse en cuanto la alerta fue cerrada o cancelada.
              </p>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
