package com.senderoseguro.server.ia

import com.senderoseguro.server.cuentas.errorValidacion
import com.senderoseguro.server.plataforma.ApiException
import com.senderoseguro.server.plataforma.Bitacora
import com.senderoseguro.server.plataforma.UsuarioToken
import com.senderoseguro.server.plataforma.consultar
import com.senderoseguro.server.plataforma.consultarUno
import com.senderoseguro.server.plataforma.dobleONulo
import com.senderoseguro.server.plataforma.ejecutar
import com.senderoseguro.server.plataforma.instante
import com.senderoseguro.server.plataforma.transaccion
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

/** Zona horaria de las franjas de 3 horas y del horario nocturno. */
val ZONA_MX: ZoneId = ZoneId.of("America/Mexico_City")

/**
 * Estado de los modelos en `modelo_ia` (W-10, CU-08 y CU-37).
 *
 * El servidor solo puede ejecutar los modelos que trae ([ArchivosModelos]); al arrancar los da de alta con sus métricas.
 * El estado decide qué se hace con cada uno:
 * - ACTIVO: se usa su resultado.
 * - EN_PRUEBA: se calcula y se guarda en la retroalimentación, pero se sigue usando el respaldo (para comparar).
 * - INACTIVO: no se calcula; se usa el respaldo (las reglas o el catálogo).
 */
class RegistroModelos(private val dataSource: DataSource, val archivos: ArchivosModelos = ArchivosModelos.incluidos) {

    data class Estado(val id: Int, val identificador: String, val estado: String, val umbral: Double?, val parametros: JsonObject) {
        val activo get() = estado == "ACTIVO"
        val seCalcula get() = estado != "INACTIVO"
        fun parametro(clave: String, defecto: Double): Double =
            (parametros[clave] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: defecto
    }

    private class Fijo(val nombre: String, val ejecucion: String, val umbral: Double?, val parametros: String)

    private val fijos = mapOf(
        "IA-1" to Fijo("Clasificación asistida", "MIXTO", 0.70, "{}"),
        "IA-2" to Fijo("Riesgo predictivo por zona", "SERVIDOR", null, """{"celda_m": 150, "franjas": 8, "min_reportes_celda": 3}"""),
        "IA-3" to Fijo("Moderación asistida", "SERVIDOR", null, """{"umbral_aviso": 0.5}"""),
        "IA-4" to Fijo("Priorización de alertas", "SERVIDOR", null, """{"timeout_ms": 200}"""),
    )
    private val cache = ConcurrentHashMap<String, Pair<Long, Estado?>>()

    /** Da de alta los modelos incluidos (o actualiza sus métricas). Se llama al arrancar. */
    fun sincronizar() = dataSource.transaccion { conn ->
        conn.consultarUno("SELECT pg_advisory_xact_lock(hashtext('sendero_modelos_ia'))") { }
        for (a in archivos.todos) {
            val f = fijos.getValue(a.codigo)
            val entrenado = LocalDate.parse(a.entrenadoEn).atStartOfDay(ZONA_MX).toInstant()
            val metricas = buildJsonObject {
                a.metricas.forEach { (k, v) -> put(k, v) }
                put("datos", a.datos); put("ejemplos", a.ejemplosEntrenamiento)
            }
            conn.ejecutar(
                """INSERT INTO modelo_ia (codigo, nombre, identificador, ejecucion, estado, umbral_confianza, parametros,
                                          metricas_validacion, entrenado_en, proximo_reentrenamiento_en, activado_en)
                   SELECT ?, ?, ?, ?::ia_ejecucion, CASE WHEN x.hay THEN 'EN_PRUEBA' ELSE 'ACTIVO' END::ia_estado, ?, ?::jsonb,
                          ?::jsonb, ?, ? , CASE WHEN x.hay THEN NULL ELSE now() END
                   FROM (SELECT EXISTS (SELECT 1 FROM modelo_ia WHERE codigo = ? AND estado = 'ACTIVO') AS hay) x
                   ON CONFLICT (identificador) DO UPDATE
                     SET metricas_validacion = EXCLUDED.metricas_validacion, entrenado_en = EXCLUDED.entrenado_en""",
                a.codigo, f.nombre, a.identificador, f.ejecucion, f.umbral, f.parametros, metricas.toString(),
                java.sql.Timestamp.from(entrenado), java.sql.Timestamp.from(entrenado.plusSeconds(30L * 86_400)), a.codigo,
            )
        }
        cache.clear()
    }

    /** El estado del modelo incluido de [codigo] (se lee de la base cada 30 s como máximo). */
    fun estado(codigo: String): Estado? {
        val ahora = System.currentTimeMillis()
        cache[codigo]?.let { (expira, e) -> if (expira > ahora) return e }
        val identificador = archivos.todos.first { it.codigo == codigo }.identificador
        val e = runCatching {
            dataSource.connection.use { conn ->
                conn.consultarUno(
                    "SELECT id, identificador, estado::text, umbral_confianza, parametros::text FROM modelo_ia WHERE identificador = ?",
                    identificador,
                ) { Estado(it.getInt(1), it.getString(2), it.getString(3), it.dobleONulo("umbral_confianza"), Json.parseToJsonElement(it.getString(5)).jsonObject) }
            }
        }.getOrNull()
        cache[codigo] = ahora + 30_000 to e
        return e
    }

    // ---------------------------------------------------------------- W-10

    fun listar(): List<ModeloIaJson> = dataSource.connection.use { conn ->
        val incluidos = archivos.todos.map { it.identificador }.toSet()
        conn.consultar(
            """SELECT m.id, m.codigo, m.nombre, m.identificador, m.ejecucion::text, m.estado::text, m.umbral_confianza,
                      m.parametros::text, m.metricas_validacion::text, m.entrenado_en, m.proximo_reentrenamiento_en, m.activado_en,
                      v.sugerencias, v.aceptadas, v.pct_aceptadas::double precision AS pct_aceptadas,
                      v.latencia_media_ms::double precision AS latencia_media_ms, v.latencia_p95_ms, v.pct_respaldo::double precision AS pct_respaldo,
                      (SELECT count(*) FROM retroalimentacion_ia r WHERE r.modelo_id = m.id AND r.apta_entrenamiento) AS aptas
               FROM modelo_ia m JOIN v_ia_metricas v ON v.modelo_id = m.id
               ORDER BY m.codigo, (m.estado = 'ACTIVO') DESC, (m.estado = 'EN_PRUEBA') DESC, m.id DESC""",
        ) {
            ModeloIaJson(
                id = it.getInt("id"), codigo = it.getString("codigo"), nombre = it.getString("nombre"),
                identificador = it.getString("identificador"), ejecucion = it.getString("ejecucion"), estado = it.getString("estado"),
                umbralConfianza = it.dobleONulo("umbral_confianza"),
                parametros = Json.parseToJsonElement(it.getString("parametros")).jsonObject,
                metricasValidacion = Json.parseToJsonElement(it.getString("metricas_validacion")).jsonObject,
                entrenadoEn = it.instante("entrenado_en")?.toString(),
                proximoReentrenamientoEn = it.instante("proximo_reentrenamiento_en")?.toString(),
                activadoEn = it.instante("activado_en")?.toString(),
                disponible = it.getString("identificador") in incluidos,
                operacion = MetricasOperacion(
                    sugerencias = it.getLong("sugerencias"), aceptadas = it.getLong("aceptadas"),
                    pctAceptadas = it.dobleONulo("pct_aceptadas"), latenciaMediaMs = it.dobleONulo("latencia_media_ms"),
                    latenciaP95Ms = it.dobleONulo("latencia_p95_ms"), pctRespaldo = it.dobleONulo("pct_respaldo"),
                    aptasEntrenamiento = it.getLong("aptas"),
                ),
            )
        }
    }

    /** CU-37: umbral de IA-1, parámetros (por ejemplo el mínimo de reportes por celda de IA-2) o estado. */
    fun cambiar(admin: UsuarioToken, id: Int, c: CambioModeloIa, ip: String?): ModeloIaJson {
        val errores = buildMap {
            if (c.estado == null && c.umbralConfianza == null && c.parametros == null) put("cuerpo", "Manda estado, umbralConfianza o parametros")
            if (c.estado != null && c.estado !in setOf("ACTIVO", "EN_PRUEBA", "INACTIVO")) put("estado", "Debe ser ACTIVO, EN_PRUEBA o INACTIVO")
            if (c.umbralConfianza != null && c.umbralConfianza !in 0.5..0.95) put("umbralConfianza", "Debe estar entre 0.50 y 0.95")
            c.parametros?.forEach { (k, v) ->
                val n = (v as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
                when (k) {
                    "min_reportes_celda" -> if (n == null || n !in 1.0..10.0) put("parametros.$k", "Debe estar entre 1 y 10")
                    "timeout_ms" -> if (n == null || n !in 20.0..2000.0) put("parametros.$k", "Debe estar entre 20 y 2000")
                    "umbral_aviso" -> if (n == null || n !in 0.1..0.99) put("parametros.$k", "Debe estar entre 0.1 y 0.99")
                    "celda_m", "franjas" -> put("parametros.$k", "No se puede cambiar: lo fija el modelo entrenado")
                    else -> put("parametros.$k", "Parámetro desconocido")
                }
            }
        }
        if (errores.isNotEmpty()) throw errorValidacion(errores)
        dataSource.transaccion { conn ->
            val (codigo, identificador) = conn.consultarUno("SELECT codigo, identificador FROM modelo_ia WHERE id = ? FOR UPDATE", id.toShort()) {
                it.getString(1) to it.getString(2)
            } ?: throw ApiException(HttpStatusCode.NotFound, "NO_ENCONTRADO", "El modelo no existe")
            if (c.umbralConfianza != null && codigo != "IA-1") throw errorValidacion(mapOf("umbralConfianza" to "Solo IA-1 tiene umbral de confianza"))
            if (c.estado != null && c.estado != "INACTIVO" && archivos.todos.none { it.identificador == identificador }) {
                throw ApiException(HttpStatusCode.Conflict, "MODELO_NO_DISPONIBLE", "Este servidor no trae $identificador: solo puede quedar INACTIVO")
            }
            if (c.estado == "ACTIVO") {
                conn.ejecutar("UPDATE modelo_ia SET estado = 'EN_PRUEBA' WHERE codigo = ? AND estado = 'ACTIVO' AND id <> ?", codigo, id.toShort())
            }
            conn.ejecutar(
                """UPDATE modelo_ia SET estado = COALESCE(?::ia_estado, estado),
                          activado_en = CASE WHEN ? = 'ACTIVO' AND estado <> 'ACTIVO' THEN now() ELSE activado_en END,
                          umbral_confianza = COALESCE(?, umbral_confianza),
                          parametros = parametros || ?::jsonb
                   WHERE id = ?""",
                c.estado, c.estado, c.umbralConfianza, (c.parametros ?: JsonObject(emptyMap())).toString(), id.toShort(),
            )
            Bitacora.registrar(conn, "CAMBIAR_MODELO_IA", admin.usuarioId, "modelo_ia", identificador,
                buildJsonObject {
                    c.estado?.let { put("estado", it) }; c.umbralConfianza?.let { put("umbralConfianza", it) }
                    c.parametros?.let { put("parametros", it) }
                }, ip)
        }
        cache.clear()
        return listar().first { it.id == id }
    }

    /** Las últimas sugerencias frente a la decisión de la persona, el operador o el Administrador. */
    fun retroalimentacion(codigo: String?, limite: Int): List<RetroalimentacionJson> = dataSource.connection.use { conn ->
        if (codigo != null && codigo !in fijos) throw errorValidacion(mapOf("codigo" to "Debe ser IA-1, IA-2, IA-3 o IA-4"))
        conn.consultar(
            """SELECT r.id, m.codigo, m.identificador, r.sugerencia, r.decision_humana, r.confianza, r.aceptada, r.latencia_ms,
                      r.uso_respaldo, r.apta_entrenamiento, r.creada_en, a.folio AS alerta, p.folio AS reporte
               FROM retroalimentacion_ia r JOIN modelo_ia m ON m.id = r.modelo_id
               LEFT JOIN alerta a ON a.id = r.alerta_id LEFT JOIN reporte p ON p.id = r.reporte_id
               WHERE (?::text IS NULL OR m.codigo = ?)
               ORDER BY r.creada_en DESC, r.id DESC LIMIT ?""",
            codigo, codigo, limite.coerceIn(1, 200),
        ) {
            RetroalimentacionJson(
                id = it.getLong("id"), codigo = it.getString("codigo"), modelo = it.getString("identificador"),
                sugerencia = it.getString("sugerencia"), decisionHumana = it.getString("decision_humana"),
                confianza = it.dobleONulo("confianza"), aceptada = it.getObject("aceptada") as Boolean?,
                latenciaMs = (it.getObject("latencia_ms") as Number?)?.toInt(), usoRespaldo = it.getBoolean("uso_respaldo"),
                aptaEntrenamiento = it.getBoolean("apta_entrenamiento"), creadaEn = it.instante("creada_en").toString(),
                folio = it.getString("alerta") ?: it.getString("reporte"),
            )
        }
    }

    /**
     * Ejemplos para reentrenar IA-1 con `ia/entrenar.py --retroalimentacion archivo.json`: solo los aptos (la persona
     * aceptó «usar mis reportes para mejorar la IA») y con la decisión humana. Sin datos de quién los escribió.
     */
    fun ejemplosIa1(): List<EjemploEntrenamiento> = dataSource.connection.use { conn ->
        conn.consultar(
            """SELECT COALESCE(a.descripcion, p.descripcion) AS texto, t.codigo
               FROM retroalimentacion_ia r JOIN modelo_ia m ON m.id = r.modelo_id AND m.codigo = 'IA-1'
               JOIN tipo_incidente t ON t.id = r.decision_tipo_id
               LEFT JOIN alerta a ON a.id = r.alerta_id LEFT JOIN reporte p ON p.id = r.reporte_id
               WHERE r.apta_entrenamiento AND COALESCE(a.descripcion, p.descripcion) IS NOT NULL
               ORDER BY r.id""",
        ) { EjemploEntrenamiento(it.getString("texto"), it.getString("codigo")) }
    }
}
