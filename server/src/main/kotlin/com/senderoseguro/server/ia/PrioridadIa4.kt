package com.senderoseguro.server.ia

import com.senderoseguro.server.comunidad.Geo
import com.senderoseguro.server.plataforma.consultar
import com.senderoseguro.server.plataforma.consultarUno
import com.senderoseguro.server.plataforma.dobleONulo
import com.senderoseguro.server.plataforma.ejecutar
import com.senderoseguro.server.plataforma.instante
import com.senderoseguro.server.plataforma.uuid
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.time.Duration
import java.util.UUID
import kotlin.math.cos
import kotlin.math.ln

/**
 * IA-4 Priorización de alertas (RF-10, RF-11, CU-15, CU-17): puntaje de urgencia de 0 a 100 con sus motivos, en
 * línea, al registrar la alerta y cada vez que cambia algo que lo afecta (relato, posible coacción).
 *
 * Si el modelo está INACTIVO, falla o tarda más de `timeout_ms` (200 ms), la alerta se queda sin `prioridad_ia` y la
 * consola la ordena por la prioridad del catálogo y su antigüedad. EN_PRUEBA calcula y lo anota en la
 * retroalimentación, pero tampoco cambia el orden. La alerta nunca espera a la IA: el cálculo va dentro de un
 * savepoint y cualquier error se deshace sin tocar el registro.
 */
class PrioridadIa4(private val registro: RegistroModelos) {
    private val log = LoggerFactory.getLogger(PrioridadIa4::class.java)
    private val m = registro.archivos.prioridad

    data class Resultado(val prioridad: Int, val motivos: List<String>, val latenciaMs: Int)

    /** Calcula y guarda la prioridad de [alertaId] en la transacción de [conn]. */
    fun calcular(conn: Connection, alertaId: UUID) {
        val estado = registro.estado("IA-4") ?: return
        if (!estado.seCalcula) return
        val limiteMs = estado.parametro("timeout_ms", 200.0)
        val punto = conn.setSavepoint()
        try {
            val r = puntuar(conn, alertaId) ?: run { conn.releaseSavepoint(punto); return }
            val aTiempo = r.latenciaMs <= limiteMs
            val aplicar = aTiempo && estado.activo
            if (aplicar) {
                conn.ejecutar(
                    "UPDATE alerta SET prioridad_ia = ?, prioridad_modelo_id = ?, prioridad_motivos = ?::jsonb WHERE id = ?",
                    r.prioridad.toShort(), estado.id.toShort(), JsonArray(r.motivos.map(::JsonPrimitive)).toString(), alertaId,
                )
            } else {
                conn.ejecutar("UPDATE alerta SET prioridad_ia = NULL, prioridad_modelo_id = NULL, prioridad_motivos = '[]'::jsonb WHERE id = ?", alertaId)
            }
            conn.ejecutar(
                """INSERT INTO retroalimentacion_ia (modelo_id, alerta_id, sugerencia, confianza, latencia_ms, uso_respaldo, apta_entrenamiento)
                   SELECT ?, a.id, ?, ?, ?, ?, u.acepta_entrenamiento_ia FROM alerta a JOIN usuario u ON u.id = a.usuario_id WHERE a.id = ?""",
                estado.id.toShort(), "Prioridad ${r.prioridad}" + (if (aTiempo) "" else " (tardó ${r.latenciaMs} ms)"),
                r.prioridad / 100.0, r.latenciaMs, !aplicar, alertaId,
            )
            conn.releaseSavepoint(punto)
        } catch (e: Exception) {
            conn.rollback(punto)
            log.warn("IA-4: no se pudo calcular la prioridad de {}; queda la del catálogo", alertaId, e)
        }
    }

    /** Los rasgos de la alerta en el orden de `prioridad.json` y el puntaje. Null si la alerta no existe. */
    internal fun puntuar(conn: Connection, alertaId: UUID): Resultado? {
        val inicio = System.nanoTime()
        val a = conn.consultarUno(
            """SELECT a.activada_en, a.detonador::text AS detonador, a.canal_recepcion::text AS canal, a.nivel_bateria,
                      a.coaccion_detectada, a.descripcion, a.trayecto_id IS NOT NULL AS en_trayecto,
                      tv.prioridad, tv.categoria::text AS categoria, tv.es_generica,
                      u.latitud::double precision AS lat, u.longitud::double precision AS lon, u.precision_m::double precision AS precision_m
               FROM alerta a
               JOIN tipo_incidente_version tv ON tv.version_catalogo_id = a.version_catalogo_id AND tv.tipo_incidente_id = a.tipo_incidente_id
               LEFT JOIN LATERAL (SELECT latitud, longitud, precision_m FROM ubicacion_alerta WHERE alerta_id = a.id ORDER BY capturada_en LIMIT 1) u ON true
               WHERE a.id = ?""",
            alertaId,
        ) {
            Datos(
                activada = it.instante("activada_en")!!, detonador = it.getString("detonador"), canal = it.getString("canal"),
                bateria = (it.getObject("nivel_bateria") as Number?)?.toInt(), coaccion = it.getBoolean("coaccion_detectada"),
                descripcion = it.getString("descripcion"), enTrayecto = it.getBoolean("en_trayecto"), prioridad = it.getInt("prioridad"),
                categoria = it.getString("categoria"), generica = it.getBoolean("es_generica"),
                lat = it.dobleONulo("lat"), lon = it.dobleONulo("lon"), precision = it.dobleONulo("precision_m"),
            )
        } ?: return null
        val activada = a.activada; val prioridad = a.prioridad; val categoria = a.categoria; val detonador = a.detonador
        val bateria = a.bateria; val lat = a.lat; val lon = a.lon; val precision = a.precision; val descripcion = a.descripcion
        val hora = activada.atZone(ZONA_MX).hour
        val franja = hora / 3

        var nivelZona: String? = null
        var riesgo = 0.0
        var cercanas = 0
        if (lat != null && lon != null) {
            conn.consultarUno(
                """SELECT p.riesgo::double precision, p.nivel::text FROM pronostico_riesgo p JOIN capa_riesgo c ON c.id = p.capa_id AND c.es_vigente
                   WHERE p.celda = ? AND p.franja = ? AND NOT p.solo_historico""",
                Geo.geohash(lat, lon), franja.toShort(),
            ) { riesgo = it.getDouble(1); nivelZona = it.getString(2) }
            val d = 500.0
            val dLat = d / 111_320.0
            val dLon = d / (111_320.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.01))
            cercanas = conn.consultar(
                """SELECT o.id, u.latitud::double precision AS lat, u.longitud::double precision AS lon
                   FROM alerta o JOIN LATERAL (SELECT latitud, longitud FROM ubicacion_alerta WHERE alerta_id = o.id ORDER BY capturada_en DESC LIMIT 1) u ON true
                   WHERE o.id <> ? AND o.estado IN ('ENVIADA','ASIGNADA','ESCALADA','ACUSADA','EN_ATENCION')
                     AND o.activada_en BETWEEN ? AND ?
                     AND u.latitud BETWEEN ? AND ? AND u.longitud BETWEEN ? AND ?""",
                alertaId, activada.minus(Duration.ofMinutes(30)), activada.plus(Duration.ofMinutes(30)),
                lat - dLat, lat + dLat, lon - dLon, lon + dLon,
            ) { Geo.Punto(it.getDouble("lat"), it.getDouble("lon")) to it.uuid("id") }
                .count { Geo.distanciaM(Geo.Punto(lat, lon), it.first) <= d }
        }
        val arma = descripcion != null && ARMA.containsMatchIn(ModeloTexto.normalizar(descripcion))
        val x = doubleArrayOf(
            uno(prioridad == 1), uno(prioridad == 2), uno(prioridad == 3), uno(prioridad >= 4),
            uno(categoria == "FISICO"), uno(categoria == "SOCIAL"), uno(categoria == "DIGITAL"), uno(a.generica),
            uno(a.coaccion), riesgo, uno(hora >= 21 || hora < 6), ln(1.0 + minOf(cercanas, MAX_CERCANAS)),
            uno(bateria != null && bateria < 15), uno(a.canal != "INTERNET"),
            uno(detonador == "CAIDA" || detonador == "TEMPORIZADOR"), uno(detonador == "VOZ" || detonador == "ATAJO_FISICO"),
            uno(arma), uno(precision != null && precision > 100), uno(a.enTrayecto),
        )
        check(x.size == m.pesos.size) { "prioridad.json no tiene los rasgos que arma el servidor" }
        val aportes = x.indices.map { it to m.pesos[it] * x[it] }
        val z = m.sesgo + aportes.sumOf { it.second }
        val p = ModeloTexto.sigmoide(z)
        val motivos = aportes.filter { it.second > 0.3 }.sortedByDescending { it.second }.take(4).map { (i, _) ->
            when (m.rasgos[i]) {
                "riesgo_zona" -> "Zona con riesgo ${nivelZona?.lowercase() ?: "pronosticado"} en este horario (IA-2)"
                "alertas_cercanas" -> "$cercanas ${if (cercanas == 1) "alerta activa" else "alertas activas"} a menos de 500 m"
                "bateria_baja" -> "Batería baja ($bateria %)"
                else -> m.motivos[i]
            }
        }
        return Resultado(m.puntaje(z).coerceIn(0, 100), motivos, ((System.nanoTime() - inicio) / 1_000_000).toInt())
    }

    private data class Datos(
        val activada: java.time.Instant, val detonador: String, val canal: String, val bateria: Int?, val coaccion: Boolean,
        val descripcion: String?, val enTrayecto: Boolean, val prioridad: Int, val categoria: String?, val generica: Boolean,
        val lat: Double?, val lon: Double?, val precision: Double?,
    )

    private fun uno(b: Boolean) = if (b) 1.0 else 0.0

    companion object {
        /** El modelo se entrenó con 0 a 3 alertas cercanas: más que eso cuenta como 3. */
        const val MAX_CERCANAS = 3

        val ARMA = Regex("\\b(?:arma|armad[oa]s?|pistola|cuchillo|navaja|machete|fierro|picahielo|desarmador|balazos?|disparos?|balacera)\\b")
    }
}
