package com.senderoseguro.server.ia

import com.senderoseguro.server.plataforma.consultarUno
import com.senderoseguro.server.plataforma.ejecutar
import java.sql.Connection
import java.util.UUID

/**
 * IA-1 en el servidor (E3: «teléfono y servidor»). El teléfono clasifica el relato sin internet; el servidor lo hace
 * con el mismo modelo cuando un reporte o una descripción llega sin sugerencia (una versión vieja de la app, la PWA o
 * un modelo que no cargó). La persona siempre elige el tipo: la sugerencia solo se guarda junto a su decisión.
 */
class ClasificacionIa1(private val registro: RegistroModelos) {
    private val modelo = ModeloTexto(registro.archivos.clasificador.texto())

    data class Sugerencia(val codigo: String, val confianza: Double, val latenciaMs: Int)

    /** La clase más probable y su probabilidad, o null si el modelo está INACTIVO o no supera el umbral de W-10. */
    fun sugerir(texto: String): Sugerencia? {
        val estado = registro.estado("IA-1") ?: return null
        if (!estado.seCalcula || texto.isBlank()) return null
        val inicio = System.nanoTime()
        val p = modelo.probabilidades(texto)
        val k = p.indices.maxBy { p[it] }
        val ms = ((System.nanoTime() - inicio) / 1_000_000).toInt()
        if (modelo.clases[k] == "GENERICA" || p[k] < (estado.umbral ?: 0.70)) return null
        return Sugerencia(modelo.clases[k], p[k], ms)
    }

    /** Las probabilidades de cada código (las usa IA-4 para saber de qué trata el relato). */
    fun probabilidades(texto: String): Map<String, Double> {
        val p = modelo.probabilidades(texto)
        return modelo.clases.indices.associate { modelo.clases[it] to p[it] }
    }

    /**
     * Guarda en `retroalimentacion_ia` la sugerencia frente al tipo que eligió la persona, para el reporte [reporteId].
     * [apta] es el consentimiento de la persona; [latenciaMs] es nula si la sugerencia vino del teléfono.
     */
    fun registrarReporte(
        conn: Connection, reporteId: UUID, sugeridoId: Int, confianza: Double, elegidoId: Int, latenciaMs: Int?, apta: Boolean,
    ) {
        conn.ejecutar(
            """INSERT INTO retroalimentacion_ia (modelo_id, reporte_id, sugerencia, sugerencia_tipo_id, decision_humana,
                                                decision_tipo_id, confianza, aceptada, latencia_ms, apta_entrenamiento)
               SELECT m.id, ?, COALESCE(s.nombre, 'Tipo ' || ?), ?, d.nombre, ?, ?, ?, ?, ?
               FROM modelo_ia m
               LEFT JOIN LATERAL (SELECT tv.nombre FROM tipo_incidente_version tv JOIN version_catalogo v ON v.id = tv.version_catalogo_id
                                  WHERE tv.tipo_incidente_id = ? ORDER BY (v.estado = 'PUBLICADA') DESC, v.id DESC LIMIT 1) s ON true
               LEFT JOIN LATERAL (SELECT tv.nombre FROM tipo_incidente_version tv JOIN version_catalogo v ON v.id = tv.version_catalogo_id
                                  WHERE tv.tipo_incidente_id = ? ORDER BY (v.estado = 'PUBLICADA') DESC, v.id DESC LIMIT 1) d ON true
               WHERE m.codigo = 'IA-1'
               ORDER BY (m.estado = 'ACTIVO') DESC, m.id DESC LIMIT 1""",
            reporteId, sugeridoId, sugeridoId.toShort(), elegidoId.toShort(), confianza.coerceIn(0.0, 1.0), sugeridoId == elegidoId,
            latenciaMs, apta, sugeridoId.toShort(), elegidoId.toShort(),
        )
    }

    companion object {
        fun tipoId(conn: Connection, codigo: String): Int? =
            conn.consultarUno("SELECT id FROM tipo_incidente WHERE codigo = ?", codigo) { it.getInt(1) }
    }
}
