-- Los modelos de ejemplo de la semilla dejan su lugar a los entrenados con ia/entrenar.py. El servidor da de alta
-- los que trae (resources/ia) al arrancar: el primero de cada función queda ACTIVO y los demás EN_PRUEBA.
UPDATE modelo_ia SET estado = 'INACTIVO'
 WHERE identificador IN ('clasificador-v2.3', 'riesgo-v1.0', 'moderacion-v1.2', 'prioridad-v0.9');

-- Lo que encontró IA-3 (tipos de dato personal, groserías y el fragmento a resaltar) para mostrarlo en W-05.
ALTER TABLE analisis_reporte_ia ADD COLUMN detalle jsonb NOT NULL DEFAULT '{}'::jsonb;

-- La retroalimentación se consulta por alerta o reporte al reentrenar y al mostrar W-10.
CREATE INDEX ix_retro_alerta ON retroalimentacion_ia (alerta_id) WHERE alerta_id IS NOT NULL;
CREATE INDEX ix_retro_reporte ON retroalimentacion_ia (reporte_id) WHERE reporte_id IS NOT NULL;
