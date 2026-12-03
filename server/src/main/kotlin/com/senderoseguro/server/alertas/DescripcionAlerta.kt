package com.senderoseguro.server.alertas

import com.senderoseguro.server.cuentas.errorValidacion
import com.senderoseguro.server.dispersion.AlertasRecibidas
import com.senderoseguro.server.ia.ClasificacionIa1
import com.senderoseguro.server.ia.PrioridadIa4
import com.senderoseguro.server.plataforma.ApiException
import com.senderoseguro.server.plataforma.consultarUno
import com.senderoseguro.server.plataforma.ejecutar
import com.senderoseguro.server.plataforma.transaccion
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import javax.sql.DataSource

/** Qué, dónde, quién y cuándo que IA-1 extrajo del relato (alerta.descripcion_detalle). */
@Serializable
data class DesgloseRelato(val que: String? = null, val donde: String? = null, val quien: String? = null, val cuando: String? = null)

/** Lo que sugirió IA-1 en el teléfono y si la persona lo aceptó (retroalimentacion_ia). */
@Serializable
data class SugerenciaIA1(val tipoIncidenteId: Int, val confianza: Double, val aceptada: Boolean, val latenciaMs: Long? = null)

/** Cuerpo de `PATCH /alertas/{id}` (A-06). Todo es opcional; lo que no viene no cambia. */
@Serializable
data class DescripcionNueva(
    val tipoIncidenteId: Int? = null,
    val descripcion: String? = null,
    val descripcionDetalle: DesgloseRelato? = null,
    val sugerencia: SugerenciaIA1? = null,
)

@Serializable
data class AlertaDescrita(val id: String, val folio: String, val tipoIncidenteId: Int, val tipoIncidente: String, val descripcion: String?)

/**
 * A-06 (CU-13, RF-6): la alerta salió como genérica y la persona agrega después el relato y el tipo, sin retrasar el
 * envío. Solo quien la envió y mientras sigue activa. El tipo se busca en la versión del catálogo de la alerta o en la
 * publicada. Si viene la sugerencia de IA-1, queda en `retroalimentacion_ia` con la decisión de la persona; si no viene
 * y hay relato, el servidor la calcula con el mismo modelo. Después se recalcula la prioridad (IA-4).
 */
class DescripcionAlerta(
    private val dataSource: DataSource,
    private val ia1: ClasificacionIa1? = null,
    private val prioridad: PrioridadIa4? = null,
) {

    fun actualizar(usuarioId: UUID, alertaRuta: String, d: DescripcionNueva): AlertaDescrita {
        val idTelefono = runCatching { UUID.fromString(alertaRuta) }.getOrNull() ?: throw noEncontrada()
        validar(d)
        return dataSource.transaccion { conn ->
            val alertaId = AlertasRecibidas.delTelefono(conn, usuarioId, idTelefono) ?: throw noEncontrada()
            val (estado, versionAlerta) = conn.consultarUno(
                "SELECT estado::text, version_catalogo_id FROM alerta WHERE id = ? FOR UPDATE", alertaId,
            ) { it.getString(1) to it.getInt(2) }!!
            if (estado in TERMINADAS) throw ApiException(HttpStatusCode.Conflict, "CONFLICTO", "La alerta ya terminó ($estado)")

            val tipo = d.tipoIncidenteId?.let { pedido ->
                conn.consultarUno(
                    """SELECT tv.tipo_incidente_id, tv.version_catalogo_id
                       FROM tipo_incidente_version tv JOIN version_catalogo v ON v.id = tv.version_catalogo_id
                       WHERE tv.activo AND tv.aplica_a IN ('ALERTA', 'AMBOS') AND tv.tipo_incidente_id = ?
                         AND (v.id = ? OR v.estado = 'PUBLICADA')
                       ORDER BY (v.id = ?) DESC LIMIT 1""",
                    pedido, versionAlerta, versionAlerta,
                ) { it.getInt(1) to it.getInt(2) }
                    ?: throw errorValidacion(mapOf("tipoIncidenteId" to "No es un tipo de alerta del catálogo"))
            }
            val detalle = d.descripcionDetalle?.let { x ->
                buildJsonObject {
                    x.que?.let { put("que", it.trim()) }; x.donde?.let { put("donde", it.trim()) }
                    x.quien?.let { put("quien", it.trim()) }; x.cuando?.let { put("cuando", it.trim()) }
                }.toString()
            }
            // Sin sugerencia del teléfono, la del servidor (con su latencia; la decisión es el tipo que eligió la persona).
            val sugerencia = d.sugerencia ?: d.descripcion?.takeIf { it.isNotBlank() }?.let { texto ->
                ia1?.sugerir(texto)?.let { s ->
                    ClasificacionIa1.tipoId(conn, s.codigo)?.let { SugerenciaIA1(it, s.confianza, d.tipoIncidenteId == it, s.latenciaMs.toLong()) }
                }
            }
            val sugerido = sugerencia?.tipoIncidenteId?.takeIf { id ->
                conn.consultarUno("SELECT 1 FROM tipo_incidente WHERE id = ?", id) { true } != null
            }

            conn.ejecutar(
                """UPDATE alerta SET
                     tipo_incidente_id    = COALESCE(?, tipo_incidente_id),
                     version_catalogo_id  = COALESCE(?, version_catalogo_id),
                     descripcion          = COALESCE(?, descripcion),
                     descripcion_detalle  = COALESCE(?::jsonb, descripcion_detalle),
                     tipo_sugerido_id     = COALESCE(?, tipo_sugerido_id),
                     confianza_sugerencia = COALESCE(?, confianza_sugerencia)
                   WHERE id = ?""",
                tipo?.first, tipo?.second, d.descripcion?.trim()?.ifEmpty { null }, detalle,
                sugerido, sugerido?.let { sugerencia?.confianza }, alertaId,
            )

            // El nombre del tipo vive en su versión del catálogo: el de la alerta o, si no está ahí, el publicado.
            val nombreTipo = { id: Int ->
                conn.consultarUno(
                    """SELECT tv.nombre FROM tipo_incidente_version tv JOIN version_catalogo v ON v.id = tv.version_catalogo_id
                       WHERE tv.tipo_incidente_id = ? ORDER BY (v.id = ?) DESC, (v.estado = 'PUBLICADA') DESC, v.id DESC LIMIT 1""",
                    id, versionAlerta,
                ) { it.getString(1) }
            }
            if (sugerencia != null && sugerido != null) {
                val nombreSugerido = nombreTipo(sugerido) ?: "Tipo $sugerido"
                val decision = tipo?.first
                val nombreDecision = decision?.let(nombreTipo)
                conn.ejecutar(
                    """INSERT INTO retroalimentacion_ia (modelo_id, alerta_id, sugerencia, sugerencia_tipo_id, decision_humana,
                                                        decision_tipo_id, confianza, aceptada, latencia_ms, apta_entrenamiento)
                       SELECT m.id, ?, ?, ?, ?, ?, ?, ?, ?, ? AND u.acepta_entrenamiento_ia
                       FROM modelo_ia m, alerta a JOIN usuario u ON u.id = a.usuario_id
                       WHERE m.codigo = 'IA-1' AND a.id = ?
                       ORDER BY (m.estado = 'ACTIVO') DESC, m.id DESC LIMIT 1""",
                    alertaId, nombreSugerido.take(200), sugerido, nombreDecision?.take(200), decision,
                    sugerencia.confianza, sugerencia.aceptada || decision == sugerido, sugerencia.latenciaMs?.toInt(),
                    decision != null, alertaId,
                )
            }
            prioridad?.calcular(conn, alertaId)

            conn.consultarUno(
                """SELECT a.folio, a.tipo_incidente_id, tv.nombre, a.descripcion
                   FROM alerta a JOIN tipo_incidente_version tv
                     ON tv.tipo_incidente_id = a.tipo_incidente_id AND tv.version_catalogo_id = a.version_catalogo_id
                   WHERE a.id = ?""",
                alertaId,
            ) { AlertaDescrita(alertaId.toString(), it.getString(1), it.getInt(2), it.getString(3), it.getString(4)) }!!
        }
    }

    private fun validar(d: DescripcionNueva) {
        val errores = mutableMapOf<String, String>()
        if (d.tipoIncidenteId == null && d.descripcion == null && d.descripcionDetalle == null) {
            errores["cuerpo"] = "Manda al menos tipoIncidenteId, descripcion o descripcionDetalle"
        }
        if ((d.descripcion?.trim()?.length ?: 0) > MAX_DESCRIPCION) errores["descripcion"] = "Máximo $MAX_DESCRIPCION caracteres"
        d.descripcionDetalle?.let { x ->
            listOf("que" to x.que, "donde" to x.donde, "quien" to x.quien, "cuando" to x.cuando).forEach { (k, v) ->
                if ((v?.length ?: 0) > 200) errores["descripcionDetalle.$k"] = "Máximo 200 caracteres"
            }
        }
        d.sugerencia?.let { if (it.confianza !in 0.0..1.0) errores["sugerencia.confianza"] = "Debe estar entre 0 y 1" }
        if (errores.isNotEmpty()) throw errorValidacion(errores)
    }

    private fun noEncontrada() = ApiException(HttpStatusCode.NotFound, "NO_ENCONTRADO", "La alerta no existe")

    private companion object {
        // E3, A-06: el texto transcrito tiene máximo 500 caracteres.
        const val MAX_DESCRIPCION = 500
        val TERMINADAS = setOf("ATENDIDA", "CERRADA", "CANCELADA", "EXPIRADA")
    }
}
