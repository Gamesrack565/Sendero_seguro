package com.senderoseguro.server.ia

import com.senderoseguro.server.comunidad.Geo
import com.senderoseguro.server.plataforma.consultar
import com.senderoseguro.server.plataforma.consultarUno
import com.senderoseguro.server.plataforma.ejecutar
import com.senderoseguro.server.plataforma.instante
import com.senderoseguro.server.plataforma.transaccion
import com.senderoseguro.server.plataforma.uuid
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.UUID
import javax.sql.DataSource
import kotlin.math.abs
import kotlin.math.cos

/**
 * IA-3 Moderación asistida (RF-20, CU-30): al recibir un reporte calcula la probabilidad de que sea duplicado de otro
 * cercano, de que traiga datos personales y de que sea ofensivo o spam. Solo sugiere: nunca publica ni rechaza.
 *
 * Datos personales y ofensivo: la mayor probabilidad entre el modelo de texto y los patrones (teléfonos, correos,
 * placas, CURP, nombres comunes, groserías, enlaces). Duplicado: regresión sobre la similitud del texto (TF-IDF de
 * IA-1), la distancia, las horas entre ambos y si son del mismo tipo, contra los reportes a [ModeloDuplicado.radioM]
 * metros y [ModeloDuplicado.ventanaHoras] horas.
 */
class ModeracionIa3(private val dataSource: DataSource, private val registro: RegistroModelos) {
    private val log = LoggerFactory.getLogger(ModeracionIa3::class.java)
    private val archivo = registro.archivos.moderacion
    private val ofensivo = ModeloTexto(archivo.ofensivo)
    private val personales = ModeloTexto(archivo.datosPersonales)
    private val similitud = ModeloTexto(registro.archivos.clasificador.texto())
    private val patronesPersonales = archivo.patrones.datosPersonales.map { Triple(it.nombre, Regex(it.regex), it.probabilidad) }
    private val patronesOfensivo = archivo.patrones.ofensivo.map { Triple(it.nombre, Regex(it.regex), it.probabilidad) }

    data class Texto(val probabilidad: Double, val encontrados: List<String>, val fragmento: String?)
    data class Analisis(
        val duplicado: Double, val duplicadoDe: UUID?, val duplicadoDeFolio: String?,
        val personales: Texto, val ofensivo: Texto, val sugerencia: String,
    )

    /** Lo mismo que `analizar_texto_ia3` de Python. */
    fun analizarTexto(texto: String): Pair<Texto, Texto> {
        val norm = ModeloTexto.normalizar(texto)
        fun grupo(modelo: ModeloTexto, patrones: List<Triple<String, Regex, Double>>): Texto {
            var p = modelo.probabilidades(texto)[1]
            val encontrados = mutableListOf<String>()
            var fragmento: String? = null
            for ((nombre, rx, prob) in patrones) {
                val m = rx.find(norm) ?: continue
                p = maxOf(p, prob)
                if (nombre !in encontrados) encontrados += nombre
                if (fragmento == null) fragmento = m.value.trim()
            }
            return Texto(p, encontrados, fragmento)
        }
        return grupo(personales, patronesPersonales) to grupo(ofensivo, patronesOfensivo)
    }

    /** Analiza otra vez un reporte ya guardado (por ejemplo, después de cambiar de modelo). */
    fun analizar(reporteId: UUID) = dataSource.transaccion { conn -> analizar(conn, reporteId) }

    /**
     * Analiza el reporte dentro de la transacción que lo guarda y deja el resultado en `analisis_reporte_ia`. Va en
     * un savepoint: si algo falla se deshace solo el análisis y el Administrador revisa sin sugerencias.
     */
    fun analizar(conn: java.sql.Connection, reporteId: UUID) {
        val estado = registro.estado("IA-3") ?: return
        if (!estado.seCalcula) return
        val punto = conn.setSavepoint()
        runCatching {
            val inicio = System.nanoTime()
            run {
                val r = conn.consultarUno(
                    """SELECT descripcion, latitud::double precision AS lat, longitud::double precision AS lon, recibido_en, tipo_incidente_id
                       FROM reporte WHERE id = ?""", reporteId,
                ) { Fila(reporteId, null, it.getString(1), Geo.Punto(it.getDouble(2), it.getDouble(3)), it.instante("recibido_en")!!, it.getInt(5)) }
                    ?: return@run
                val d = archivo.duplicado
                val dLat = d.radioM / 111_320.0
                val dLon = d.radioM / (111_320.0 * cos(Math.toRadians(r.p.lat)).coerceAtLeast(0.01))
                val vecinos = conn.consultar(
                    """SELECT id, folio, descripcion, latitud::double precision AS lat, longitud::double precision AS lon, recibido_en, tipo_incidente_id
                       FROM reporte
                       WHERE id <> ? AND estado <> 'RECHAZADO'
                         AND latitud BETWEEN ? AND ? AND longitud BETWEEN ? AND ?
                         AND recibido_en BETWEEN ? AND ?""",
                    reporteId, r.p.lat - dLat, r.p.lat + dLat, r.p.lon - dLon, r.p.lon + dLon,
                    r.en.minus(Duration.ofHours(d.ventanaHoras.toLong())), r.en.plus(Duration.ofHours(d.ventanaHoras.toLong())),
                ) { Fila(it.uuid("id"), it.getString("folio"), it.getString("descripcion"), Geo.Punto(it.getDouble("lat"), it.getDouble("lon")), it.instante("recibido_en")!!, it.getInt("tipo_incidente_id")) }
                val vr = similitud.vector(r.texto)
                var mejor: Pair<Fila, Double>? = null
                for (v in vecinos) {
                    val dist = Geo.distanciaM(r.p, v.p)
                    if (dist > d.radioM) continue
                    val p = probDuplicado(ModeloTexto.coseno(vr, similitud.vector(v.texto)), dist, abs(Duration.between(v.en, r.en).toMinutes()) / 60.0, r.tipo == v.tipo)
                    if (mejor == null || p > mejor.second) mejor = v to p
                }
                val (pers, ofe) = analizarTexto(r.texto)
                val umbral = estado.parametro("umbral_aviso", 0.5)
                val dup = mejor?.second ?: 0.0
                val sugerencia = sugerencia(dup, mejor?.first?.folio, pers, ofe, umbral)
                val ms = ((System.nanoTime() - inicio) / 1_000_000).toInt()
                val detalle = buildJsonObject {
                    put("datosPersonales", JsonArray(pers.encontrados.map(::JsonPrimitive)))
                    pers.fragmento?.let { put("fragmentoDatosPersonales", it) }
                    put("ofensivo", JsonArray(ofe.encontrados.map(::JsonPrimitive)))
                    ofe.fragmento?.let { put("fragmentoOfensivo", it) }
                    put("aplicado", estado.activo)
                }
                conn.ejecutar(
                    """INSERT INTO analisis_reporte_ia (reporte_id, modelo_id, prob_duplicado, duplicado_de_id, prob_datos_personales,
                                                        prob_ofensivo, sugerencia, latencia_ms, detalle)
                       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                       ON CONFLICT (reporte_id, modelo_id) DO UPDATE SET prob_duplicado = EXCLUDED.prob_duplicado,
                         duplicado_de_id = EXCLUDED.duplicado_de_id, prob_datos_personales = EXCLUDED.prob_datos_personales,
                         prob_ofensivo = EXCLUDED.prob_ofensivo, sugerencia = EXCLUDED.sugerencia, latencia_ms = EXCLUDED.latencia_ms,
                         detalle = EXCLUDED.detalle, analizado_en = now()""",
                    reporteId, estado.id.toShort(), redondear(dup), mejor?.takeIf { it.second >= umbral }?.first?.id,
                    redondear(pers.probabilidad), redondear(ofe.probabilidad), sugerencia.take(200), ms, detalle.toString(),
                )
            }
            conn.releaseSavepoint(punto)
        }.onFailure {
            conn.rollback(punto)
            log.warn("IA-3: no se pudo analizar el reporte {}", reporteId, it)
        }
    }

    private data class Fila(val id: UUID, val folio: String?, val texto: String, val p: Geo.Punto, val en: java.time.Instant, val tipo: Int)

    internal fun probDuplicado(coseno: Double, distanciaM: Double, horas: Double, mismoTipo: Boolean): Double {
        val d = archivo.duplicado
        val mt = if (mismoTipo) 1.0 else 0.0
        val x = doubleArrayOf(coseno, distanciaM / 400.0, horas / 72.0, mt, coseno * mt)
        return ModeloTexto.sigmoide(d.sesgo + x.indices.sumOf { d.pesos[it] * x[it] })
    }

    private fun sugerencia(dup: Double, folio: String?, pers: Texto, ofe: Texto, umbral: Double): String {
        val partes = mutableListOf<String>()
        if (dup >= umbral && folio != null) partes += "posible duplicado de $folio: considera unirlo"
        if (pers.probabilidad >= umbral) {
            partes += "trae datos personales" + (if (pers.encontrados.isEmpty()) "" else " (${pers.encontrados.joinToString(", ")})") + ": publícalo ocultándolos"
        }
        if (ofe.probabilidad >= umbral) {
            partes += "lenguaje ofensivo o spam" + (if (ofe.encontrados.isEmpty()) "" else " (${ofe.encontrados.joinToString(", ")})") + ": revisa si debe rechazarse"
        }
        return if (partes.isEmpty()) "Sin observaciones: revisa el contenido antes de publicar." else partes.joinToString("; ").replaceFirstChar { it.uppercase() } + "."
    }

    private fun redondear(p: Double) = Math.round(p.coerceIn(0.0, 1.0) * 100) / 100.0
}
