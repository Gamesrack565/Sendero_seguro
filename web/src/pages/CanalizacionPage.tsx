import React, { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { AlertCircle, CheckCircle2, Plus, X } from 'lucide-react';
import { useSendero } from '../context/SenderoContext';
import { DestinoEscalamiento, PasoEscalamiento } from '../types/domain';
import { apiConfig } from '../services/apiClient';

const CONECTADO = !apiConfig.useMock;
const COORDINADOR = 'Coordinador del círculo de la emisora';

interface OpcionDestino {
  etiqueta: string;
  corporacion_id?: number;
  operador_id?: string;
}

// W-07. Canalización y escalamiento (pág. 53, CU-09, RF-4, RF-12, P16)
export const CanalizacionPage: React.FC = () => {
  const {
    versionesCatalogo,
    tiposCatalogo,
    reglasCanalizacion,
    corporaciones,
    users,
    guardarReglaCanalizacion,
  } = useSendero();

  // Destinos reales: corporaciones activas, operadores activos y el coordinador del círculo de la emisora.
  // El servidor solo acepta CORPORACION, OPERADOR y COORDINADOR_CIRCULO.
  const opcionesDestino = (tipo: DestinoEscalamiento): OpcionDestino[] => {
    if (tipo === 'CORPORACION')
      return corporaciones.filter((c) => c.activa).map((c) => ({ etiqueta: c.nombre, corporacion_id: c.id }));
    if (tipo === 'OPERADOR')
      return users
        .filter((u) => u.rol === 'OPERADOR' && u.estado === 'ACTIVA')
        .map((u) => ({ etiqueta: u.nombre, operador_id: u.id }));
    if (tipo === 'ADMINISTRADOR') return [{ etiqueta: 'Guardia del sistema' }];
    return [{ etiqueta: COORDINADOR }];
  };
  const claveOpcion = (o: { corporacion_id?: number; operador_id?: string; etiqueta_destino?: string; etiqueta?: string }) =>
    o.corporacion_id != null ? `c${o.corporacion_id}` : o.operador_id ? `o${o.operador_id}` : 'x';
  const [searchParams] = useSearchParams();

  const borrador = versionesCatalogo.find((v) => v.estado === 'BORRADOR');
  const vigente = versionesCatalogo.find((v) => v.estado === 'PUBLICADA');
  // Sin borrador abierto se muestran las reglas vigentes sin poder editarlas.
  const version = borrador ?? vigente;
  const tiposAlerta = useMemo(
    () =>
      tiposCatalogo.filter(
        (t) =>
          t.version_catalogo_id === version?.id &&
          t.activo &&
          (t.aplica_a === 'ALERTA' || t.aplica_a === 'AMBOS')
      ),
    [tiposCatalogo, version]
  );

  const paramTipo = Number(searchParams.get('tipo'));
  const [selectedTipoId, setSelectedTipoId] = useState<number>(
    paramTipo && tiposAlerta.some((t) => t.tipo_incidente_id === paramTipo) ? paramTipo : 6
  );

  const selectedTipo =
    tiposAlerta.find((t) => t.tipo_incidente_id === selectedTipoId) ?? tiposAlerta[0];

  const reglaActual = useMemo(
    () =>
      reglasCanalizacion.find(
        (r) =>
          r.version_catalogo_id === version?.id &&
          r.tipo_incidente_id === selectedTipo?.tipo_incidente_id
      ),
    [reglasCanalizacion, version, selectedTipo]
  );

  const [corporacionId, setCorporacionId] = useState<number>(2);
  const [tiempoAcuse, setTiempoAcuse] = useState<number>(60);
  const [pasos, setPasos] = useState<PasoEscalamiento[]>([]);
  const [feedback, setFeedback] = useState<{ tipo: 'ok' | 'err'; texto: string } | null>(null);

  const loadFromSelected = () => {
    if (reglaActual) {
      setCorporacionId(reglaActual.corporacion_destino_id);
      setTiempoAcuse(reglaActual.tiempo_max_acuse_seg);
      setPasos(reglaActual.pasos.map((p) => ({ ...p })));
    } else {
      // Tipo sin regla: se propone una cadena base con las corporaciones que existen.
      const activas = corporaciones.filter((c) => c.activa);
      setCorporacionId(activas[0]?.id ?? 0);
      setTiempoAcuse(60);
      setPasos([
        ...(activas[1] ? [{ id: 1, orden: 1, destino_tipo: 'CORPORACION' as const, corporacion_id: activas[1].id, etiqueta_destino: activas[1].nombre }] : []),
        { id: 2, orden: 2, destino_tipo: 'COORDINADOR_CIRCULO', etiqueta_destino: COORDINADOR },
      ]);
    }
    setFeedback(null);
  };

  useEffect(() => {
    loadFromSelected();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedTipo?.tipo_incidente_id, reglaActual?.id]);

  const handlePasoTipoChange = (index: number, tipo: DestinoEscalamiento) => {
    const o = opcionesDestino(tipo)[0];
    setPasos((prev) =>
      prev.map((p, i) =>
        i === index
          ? { ...p, destino_tipo: tipo, etiqueta_destino: o?.etiqueta ?? '', corporacion_id: o?.corporacion_id, operador_id: o?.operador_id }
          : p
      )
    );
  };

  const handlePasoDestinoChange = (index: number, clave: string) => {
    setPasos((prev) =>
      prev.map((p, i) => {
        if (i !== index) return p;
        const o = opcionesDestino(p.destino_tipo).find((x) => claveOpcion(x) === clave);
        return o ? { ...p, etiqueta_destino: o.etiqueta, corporacion_id: o.corporacion_id, operador_id: o.operador_id } : p;
      })
    );
  };

  const handleRemovePaso = (index: number) => {
    setPasos((prev) =>
      prev.filter((_, i) => i !== index).map((p, i) => ({ ...p, orden: i + 1 }))
    );
  };

  const handleAddPaso = () => {
    const o = opcionesDestino('CORPORACION')[0];
    setPasos((prev) => [
      ...prev,
      {
        id: Date.now(),
        orden: prev.length + 1,
        destino_tipo: 'CORPORACION',
        etiqueta_destino: o?.etiqueta ?? '',
        corporacion_id: o?.corporacion_id,
      },
    ]);
  };

  const handleGuardar = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!borrador || !selectedTipo) return;

    const res = await guardarReglaCanalizacion({
      version_catalogo_id: borrador.id,
      tipo_incidente_id: selectedTipo.tipo_incidente_id,
      corporacion_destino_id: corporacionId,
      tiempo_max_acuse_seg: Number(tiempoAcuse),
      pasos: pasos.map((p, idx) => ({ ...p, orden: idx + 1 })),
    });

    if (!res.ok) {
      setFeedback({ tipo: 'err', texto: res.error ?? 'Error al guardar regla.' });
      return;
    }
    setFeedback({
      tipo: 'ok',
      texto: `Regla de canalización guardada para «${selectedTipo.nombre}» en v${borrador.numero}. La validación A-08 ya se actualizó.`,
    });
  };

  const getCorpName = (id: number) =>
    corporaciones.find((c) => c.id === id)?.nombre ?? 'Corporación';

  return (
    <div>
      {/* Header */}
      <div className="page-header">
        <div className="page-header-left" style={{ alignItems: 'center' }}>
          <h1 className="page-title">Canalización y escalamiento</h1>
          {borrador ? (
            <span className="pill pill-amber">editando v{borrador.numero} · BORRADOR</span>
          ) : vigente ? (
            <span className="page-subtitle">
              Mostrando v{vigente.numero} PUBLICADA. Abre un borrador en Catálogo para editar.
            </span>
          ) : null}
        </div>
      </div>

      {feedback && (
        <div
          className={feedback.tipo === 'ok' ? 'alert-banner-green' : 'alert-banner-red'}
          style={{ marginBottom: 16 }}
        >
          {feedback.tipo === 'ok' ? <CheckCircle2 size={16} /> : <AlertCircle size={16} />}
          <span>{feedback.texto}</span>
        </div>
      )}

      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'minmax(270px, 340px) minmax(0, 1fr)',
          gap: 20,
          alignItems: 'start',
        }}
      >
        {/* Lista izquierda: Reglas por tipo */}
        <section className="card" style={{ overflow: 'hidden' }}>
          <div
            style={{
              padding: '14px 16px',
              borderBottom: '1px solid var(--border-light)',
              fontWeight: 800,
              fontSize: 15,
            }}
          >
            Reglas por tipo
          </div>
          <div>
            {tiposAlerta.map((t) => {
              const regla = reglasCanalizacion.find(
                (r) =>
                  r.version_catalogo_id === version?.id &&
                  r.tipo_incidente_id === t.tipo_incidente_id
              );
              const active = selectedTipo?.tipo_incidente_id === t.tipo_incidente_id;
              return (
                <button
                  key={t.tipo_incidente_id}
                  type="button"
                  onClick={() => setSelectedTipoId(t.tipo_incidente_id)}
                  style={{
                    width: '100%',
                    textAlign: 'left',
                    border: 'none',
                    borderBottom: '1px solid #efede8',
                    padding: '13px 16px',
                    background: active ? '#e6eef7' : '#ffffff',
                    cursor: 'pointer',
                    display: 'block',
                  }}
                >
                  <div style={{ fontWeight: 700, fontSize: 14, color: 'var(--text-primary)', marginBottom: 4 }}>
                    {t.nombre}
                  </div>
                  {regla ? (
                    <div style={{ fontSize: 12.5, color: 'var(--text-secondary)' }}>
                      {getCorpName(regla.corporacion_destino_id)} · acuse{' '}
                      <span className="mono">{regla.tiempo_max_acuse_seg} s</span> ·{' '}
                      {regla.pasos.length} {regla.pasos.length === 1 ? 'nivel' : 'niveles'}
                    </div>
                  ) : (
                    <div style={{ fontSize: 12.5, fontWeight: 700, color: '#a51c1c' }}>
                      Sin regla
                    </div>
                  )}
                </button>
              );
            })}
          </div>
        </section>

        {/* Panel derecho de configuración */}
        {selectedTipo && (
          <section className="card-blue-panel">
            <h2 style={{ margin: '0 0 18px 0', fontSize: 20, fontWeight: 800 }}>
              {selectedTipo.nombre}
            </h2>

            <form onSubmit={handleGuardar}>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 16 }}>
                <div className="form-field">
                  <label htmlFor="can-corp" className="form-label">
                    Canal destinatario
                  </label>
                  <select
                    id="can-corp"
                    className="form-select"
                    value={corporacionId}
                    onChange={(e) => setCorporacionId(Number(e.target.value))}
                  >
                    {corporaciones
                      .filter((c) => c.activa)
                      .map((c) => (
                        <option key={c.id} value={c.id}>
                          {c.nombre}
                        </option>
                      ))}
                  </select>
                </div>

                <div className="form-field">
                  <label htmlFor="can-acuse" className="form-label">
                    Tiempo máximo de acuse (s)
                  </label>
                  <input
                    id="can-acuse"
                    type="number"
                    min={30}
                    max={600}
                    className="form-input mono"
                    value={tiempoAcuse}
                    onChange={(e) => setTiempoAcuse(Number(e.target.value))}
                    required
                  />
                </div>
              </div>

              <p className="form-help" style={{ marginTop: 0, marginBottom: 20 }}>
                La alerta se asigna a la unidad disponible más cercana del canal que atienda este
                tipo (A-02). Rango válido: 30–600 s.
              </p>

              <div style={{ fontWeight: 800, fontSize: 14, marginBottom: 12 }}>
                Cadena de escalamiento si nadie acusa
              </div>

              <div style={{ display: 'flex', flexDirection: 'column', gap: 10, marginBottom: 14 }}>
                {pasos.map((paso, idx) => (
                  <div
                    key={paso.id}
                    style={{
                      display: 'grid',
                      gridTemplateColumns: '28px 1fr 1.3fr 38px',
                      gap: 10,
                      alignItems: 'center',
                    }}
                  >
                    <span
                      style={{
                        width: 26,
                        height: 26,
                        borderRadius: '50%',
                        background: '#14171f',
                        color: '#e3e0da',
                        fontSize: 12,
                        fontWeight: 700,
                        display: 'inline-flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                      }}
                    >
                      {idx + 1}
                    </span>

                    <select
                      className="form-select"
                      value={paso.destino_tipo}
                      onChange={(e) =>
                        handlePasoTipoChange(idx, e.target.value as DestinoEscalamiento)
                      }
                    >
                      <option value="CORPORACION">CORPORACION</option>
                      <option value="COORDINADOR_CIRCULO">COORDINADOR</option>
                      {!CONECTADO && <option value="ADMINISTRADOR">ADMINISTRADOR</option>}
                      <option value="OPERADOR">OPERADOR</option>
                    </select>

                    <select
                      className="form-select"
                      value={claveOpcion(paso)}
                      onChange={(e) => handlePasoDestinoChange(idx, e.target.value)}
                    >
                      {opcionesDestino(paso.destino_tipo).map((o) => (
                        <option key={claveOpcion(o)} value={claveOpcion(o)}>
                          {o.etiqueta}
                        </option>
                      ))}
                    </select>

                    <button
                      type="button"
                      className="btn btn-outline"
                      style={{ padding: 8, height: 40 }}
                      onClick={() => handleRemovePaso(idx)}
                      aria-label={`Quitar nivel ${idx + 1}`}
                    >
                      <X size={15} />
                    </button>
                  </div>
                ))}
              </div>

              <button
                type="button"
                onClick={handleAddPaso}
                style={{
                  border: '1.5px dashed var(--primary-blue)',
                  background: '#f4f2ee',
                  color: 'var(--primary-blue)',
                  borderRadius: 10,
                  padding: '9px 16px',
                  fontWeight: 700,
                  fontSize: 13.5,
                  display: 'inline-flex',
                  alignItems: 'center',
                  gap: 6,
                  cursor: 'pointer',
                  marginBottom: 14,
                }}
              >
                <Plus size={15} />
                Agregar nivel
              </button>

              <p className="form-help" style={{ margin: '0 0 18px 0' }}>
                Cada nivel espera el mismo tiempo de acuse. Si se agota la cadena, la alerta queda
                marcada «sin_acuse» y se avisa a la emisora.
              </p>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
                <button type="button" className="btn btn-outline" onClick={loadFromSelected}>
                  Descartar
                </button>
                <button type="submit" className="btn btn-primary" disabled={!borrador}>
                  Guardar regla
                </button>
              </div>
            </form>
          </section>
        )}
      </div>
    </div>
  );
};
