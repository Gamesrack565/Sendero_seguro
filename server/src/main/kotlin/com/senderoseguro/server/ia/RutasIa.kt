package com.senderoseguro.server.ia

import com.senderoseguro.server.administracion.cuerpo
import com.senderoseguro.server.cuentas.errorValidacion
import com.senderoseguro.server.plataforma.AUTH_JWT
import com.senderoseguro.server.plataforma.ApiException
import com.senderoseguro.server.plataforma.Rol
import com.senderoseguro.server.plataforma.consultar
import com.senderoseguro.server.plataforma.consultarUno
import com.senderoseguro.server.plataforma.exigirRol
import com.senderoseguro.server.plataforma.instante
import com.senderoseguro.server.plataforma.ipCliente
import com.senderoseguro.server.plataforma.usuarioActual
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import javax.sql.DataSource

@Serializable
data class CeldaPronostico(
    val celda: String,
    val latitud: Double,
    val longitud: Double,
    val riesgo: Double,
    val nivel: String,
    val soloHistorico: Boolean,
    val reportes30d: Int,
    val motivos: List<String>,
)

@Serializable
data class PronosticoRiesgo(
    val version: Int,
    val generadaEn: String,
    val modelo: String,
    val franja: Int,
    val horizonteDias: Int,
    val celdas: List<CeldaPronostico>,
    val leyenda: String,
)

/**
 * Modelos de IA:
 * - W-10 (Administrador): `GET /ia/modelos`, `PATCH /ia/modelos/{id}`, `GET /ia/retroalimentacion`,
 *   `GET /ia/entrenamiento/ia-1` (ejemplos con consentimiento para reentrenar).
 * - App: `GET /ia/ia-1` (umbral y estado de IA-1) y `GET /mapas/riesgo/pronostico?franja=` (IA-2; sin franja, la actual).
 */
fun Route.rutasIa(registro: RegistroModelos, dataSource: DataSource) {
    authenticate(AUTH_JWT) {
        get("/ia/modelos") {
            call.exigirRol(Rol.ADMINISTRADOR)
            call.respond(io { registro.listar() })
        }
        patch("/ia/modelos/{id}") {
            val u = call.exigirRol(Rol.ADMINISTRADOR)
            val id = call.parameters["id"]?.toIntOrNull() ?: throw ApiException(HttpStatusCode.NotFound, "NO_ENCONTRADO", "El modelo no existe")
            val cambio = call.cuerpo<CambioModeloIa>()
            val ip = call.ipCliente()
            call.respond(io { registro.cambiar(u, id, cambio, ip) })
        }
        get("/ia/retroalimentacion") {
            call.exigirRol(Rol.ADMINISTRADOR)
            val codigo = call.request.queryParameters["codigo"]
            val limite = call.request.queryParameters["limite"]?.toIntOrNull() ?: 50
            call.respond(io { registro.retroalimentacion(codigo, limite) })
        }
        get("/ia/entrenamiento/ia-1") {
            call.exigirRol(Rol.ADMINISTRADOR)
            call.respond(io { registro.ejemplosIa1() })
        }
        get("/ia/ia-1") {
            call.usuarioActual()
            val e = io { registro.estado("IA-1") }
                ?: throw ApiException(HttpStatusCode.ServiceUnavailable, "ERROR_INTERNO", "IA-1 no está dado de alta")
            call.respond(Ia1Vigente(e.identificador, e.estado, e.umbral ?: 0.70))
        }
        get("/mapas/riesgo/pronostico") {
            call.usuarioActual()
            val franja = call.request.queryParameters["franja"]?.let {
                it.toIntOrNull()?.takeIf { f -> f in 0..7 } ?: throw errorValidacion(mapOf("franja" to "Debe estar entre 0 y 7"))
            } ?: PronosticoIa2.franja(Instant.now())
            call.respond(io { pronostico(dataSource, registro, franja) })
        }
    }
}

private fun pronostico(dataSource: DataSource, registro: RegistroModelos, franja: Int): PronosticoRiesgo = dataSource.connection.use { conn ->
    val (capa, version, en) = conn.consultarUno("SELECT id, version, generada_en FROM capa_riesgo WHERE es_vigente") {
        Triple(it.getInt(1), it.getInt(2), it.instante("generada_en").toString())
    } ?: throw ApiException(HttpStatusCode.NotFound, "SIN_CAPA", "Todavía no hay capa de riesgo")
    val celdas = conn.consultar(
        """SELECT celda, centro_latitud::double precision AS lat, centro_longitud::double precision AS lon, riesgo::double precision AS riesgo,
                  nivel::text AS nivel, solo_historico, num_reportes_30d, motivos::text AS motivos
           FROM pronostico_riesgo WHERE capa_id = ? AND franja = ? ORDER BY riesgo DESC""",
        capa, franja.toShort(),
    ) {
        CeldaPronostico(
            it.getString("celda").trim(), it.getDouble("lat"), it.getDouble("lon"), it.getDouble("riesgo"), it.getString("nivel"),
            it.getBoolean("solo_historico"), it.getInt("num_reportes_30d"),
            Json.parseToJsonElement(it.getString("motivos")).jsonArray.map { m -> m.jsonPrimitive.content },
        )
    }
    val m = registro.archivos.riesgo
    PronosticoRiesgo(
        version, en, m.identificador, franja, m.horizonteDias, celdas,
        "Pronóstico orientativo de IA-2 con reportes publicados. Las celdas con pocos reportes muestran solo el histórico.",
    )
}

private suspend fun <T> io(bloque: () -> T): T = withContext(Dispatchers.IO) { bloque() }
