package com.senderoseguro.server.ia

import com.senderoseguro.server.comunidad.Geo
import com.senderoseguro.server.plataforma.consultar
import com.senderoseguro.server.plataforma.instante
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.sql.Connection
import java.time.Duration
import java.time.Instant
import kotlin.math.ln
import kotlin.math.min

/**
 * IA-2 Riesgo por zona (RF-22, RF-23, CU-33 a CU-35). Con cada versión de la capa de riesgo pronostica, para cada
 * celda de ~150 m (geohash de 7) y cada franja de 3 horas, la probabilidad de que haya al menos un reporte en los
 * próximos [ArchivoRiesgo.horizonteDias] días. Los rasgos salen de los reportes publicados (pesados con el
 * `peso_riesgo` de su tipo) y de las alertas; son los mismos que usa `ia/sintetico_numericos.py`.
 *
 * Una celda con menos de `min_reportes_celda` reportes en ella y sus vecinas (90 días) queda con `solo_historico`:
 * la app y la consola muestran sus reportes, no un pronóstico.
 */
class PronosticoIa2(private val registro: RegistroModelos) {
    private val m = registro.archivos.riesgo

    data class Celda(val celda: String, val franja: Int, val riesgo: Double, val nivel: String, val soloHistorico: Boolean,
                     val reportes30d: Int, val motivos: List<String>, val centro: Geo.Punto)

    private data class Reporte(val celda: String, val franja: Int, val peso: Double, val en: Instant)

    /** Calcula y guarda el pronóstico de la capa [capaId]. Regresa cuántas filas guardó (0 si el modelo está INACTIVO). */
    fun calcular(conn: Connection, capaId: Int, ahora: Instant = Instant.now()): Int {
        val estado = registro.estado("IA-2") ?: return 0
        if (!estado.seCalcula) return 0
        val minimo = estado.parametro("min_reportes_celda", 3.0)
        val reportes = conn.consultar(
            """SELECT r.latitud::double precision AS lat, r.longitud::double precision AS lon, r.creado_en, tv.peso_riesgo::double precision AS peso
               FROM reporte_publico p
               JOIN reporte r ON r.id = p.reporte_id
               JOIN tipo_incidente_version tv ON tv.version_catalogo_id = r.version_catalogo_id AND tv.tipo_incidente_id = r.tipo_incidente_id
               WHERE p.retirado_en IS NULL AND r.creado_en > ? AND r.creado_en <= ?""",
            ahora.minus(Duration.ofDays(90)), ahora,
        ) { val en = it.instante("creado_en")!!; Reporte(Geo.geohash(it.getDouble("lat"), it.getDouble("lon")), franja(en), it.getDouble("peso"), en) }
        if (reportes.isEmpty()) return 0
        val alertas = conn.consultar(
            """SELECT DISTINCT ON (a.id) u.latitud::double precision AS lat, u.longitud::double precision AS lon
               FROM alerta a JOIN ubicacion_alerta u ON u.alerta_id = a.id
               WHERE a.activada_en > ? AND a.estado <> 'CANCELADA'
               ORDER BY a.id, u.capturada_en""",
            ahora.minus(Duration.ofDays(30)),
        ) { Geo.geohash(it.getDouble("lat"), it.getDouble("lon")) }.groupingBy { it }.eachCount()

        val porCelda = reportes.groupBy { it.celda }
        val candidatas = porCelda.keys.flatMap { vecinas(it) + it }.toSet()
        val filas = mutableListOf<Celda>()
        for (c in candidatas) {
            filas += pronosticar(c, porCelda, alertas, ahora, minimo)
        }
        val sql = """INSERT INTO pronostico_riesgo (capa_id, celda, franja, modelo_id, riesgo, nivel, solo_historico, num_reportes_30d,
                                                    motivos, centro_latitud, centro_longitud)
                     VALUES (?, ?, ?, ?, ?, ?::riesgo_nivel, ?, ?, ?::jsonb, ?, ?)"""
        conn.prepareStatement(sql).use { ps ->
            for (f in filas) {
                ps.setInt(1, capaId); ps.setString(2, f.celda); ps.setShort(3, f.franja.toShort()); ps.setShort(4, estado.id.toShort())
                ps.setDouble(5, Math.round(f.riesgo * 1000) / 1000.0); ps.setString(6, f.nivel); ps.setBoolean(7, f.soloHistorico)
                ps.setInt(8, f.reportes30d); ps.setString(9, JsonArray(f.motivos.map(::JsonPrimitive)).toString())
                ps.setDouble(10, Math.round(f.centro.lat * 1e6) / 1e6); ps.setDouble(11, Math.round(f.centro.lon * 1e6) / 1e6)
                ps.addBatch()
            }
            ps.executeBatch()
        }
        return filas.size
    }

    private fun pronosticar(c: String, porCelda: Map<String, List<Reporte>>, alertas: Map<String, Int>, ahora: Instant, minimo: Double): List<Celda> {
        val propios = porCelda[c].orEmpty()
        val desde7 = ahora.minus(Duration.ofDays(7)); val desde30 = ahora.minus(Duration.ofDays(30))
        val w7 = propios.filter { it.en > desde7 }.sumOf { it.peso }
        val w30 = propios.filter { it.en > desde30 }.sumOf { it.peso }
        val vec = vecinas(c)
        val w30v = vec.sumOf { v -> porCelda[v].orEmpty().filter { it.en > desde30 }.sumOf { it.peso } }
        val ultimo = propios.maxOfOrNull { it.en }
        val sin = if (ultimo == null) 1.0 else min(Duration.between(ultimo, ahora).toDays().toDouble(), 90.0) / 90.0
        val a30 = (alertas[c] ?: 0).toDouble()
        val enZona = propios.size + vec.sumOf { porCelda[it].orEmpty().size }
        val reportes30 = propios.count { it.en > desde30 }
        val centro = Geo.centro(c)
        return (0 until 8).map { f ->
            val w90f = propios.filter { it.franja == f }.sumOf { it.peso }
            val x = doubleArrayOf(ln(1 + w7), ln(1 + w30), ln(1 + w90f), ln(1 + w30v), ln(1 + a30), sin) +
                DoubleArray(8) { if (it == f) 1.0 else 0.0 }
            val aportes = x.indices.map { it to m.pesos[it] * x[it] }
            val riesgo = ModeloTexto.sigmoide(m.sesgo + aportes.sumOf { it.second })
            val nivel = when { riesgo >= m.umbralAlto -> "ALTO"; riesgo >= m.umbralMedio -> "MEDIO"; else -> "BAJO" }
            val motivos = aportes.filter { it.second > 0.05 }.sortedByDescending { it.second }.take(3).mapNotNull { (i, _) ->
                when (m.rasgos[i]) {
                    "w7" -> "${reportes(propios.count { it.en > desde7 })} en la última semana"
                    "w30" -> "${reportes(reportes30)} en 30 días"
                    "w90_franja" -> "${reportes(propios.count { it.franja == f })} en este horario (90 días)"
                    "w30_vecinas" -> "Reportes en las calles de alrededor"
                    "alertas30" -> "${a30.toInt()} ${if (a30.toInt() == 1) "alerta" else "alertas"} en 30 días"
                    else -> if (m.rasgos[i].startsWith("franja_")) "Horario con más incidentes" else null
                }
            }
            Celda(c, f, riesgo, nivel, enZona < minimo, reportes30, motivos, centro)
        }
    }

    companion object {
        /** Tamaño de una celda de geohash de 7 caracteres, en grados (17 bits de latitud y 18 de longitud). */
        private const val LADO_LAT = 180.0 / (1 shl 17)
        private const val LADO_LON = 360.0 / (1 shl 18)

        fun franja(en: Instant): Int = en.atZone(ZONA_MX).hour / 3

        fun vecinas(celda: String): List<String> {
            val c = Geo.centro(celda)
            return buildList {
                for (dy in -1..1) for (dx in -1..1) if (dx != 0 || dy != 0) add(Geo.geohash(c.lat + dy * LADO_LAT, c.lon + dx * LADO_LON))
            }
        }

        /** Valor del tramo para la ruta segura según el nivel pronosticado (la misma escala que las zonas). */
        fun valorTramo(nivel: String): Double = when (nivel) { "ALTO" -> 1.0; "MEDIO" -> 0.6; else -> 0.0 }
    }
}

private fun reportes(n: Int) = if (n == 1) "1 reporte" else "$n reportes"
