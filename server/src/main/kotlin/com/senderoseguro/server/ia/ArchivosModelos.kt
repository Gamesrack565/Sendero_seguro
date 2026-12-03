package com.senderoseguro.server.ia

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Datos comunes de los cuatro archivos de `resources/ia`. */
interface ArchivoModelo {
    val codigo: String
    val identificador: String
    val entrenadoEn: String
    val datos: String
    val ejemplosEntrenamiento: Int
    val metricas: JsonObject
}

@Serializable
data class ArchivoClasificador(
    override val codigo: String,
    override val identificador: String,
    override val entrenadoEn: String,
    override val datos: String,
    override val ejemplosEntrenamiento: Int,
    override val metricas: JsonObject,
    val clases: List<String>,
    val vocabulario: List<String>,
    val idf: List<Double>,
    val pesos: List<List<Double>>,
    val sesgo: List<Double>,
) : ArchivoModelo {
    fun texto() = DatosModeloTexto(clases, vocabulario, idf, pesos, sesgo)
}

@Serializable
data class ArchivoRiesgo(
    override val codigo: String,
    override val identificador: String,
    override val entrenadoEn: String,
    override val datos: String,
    override val ejemplosEntrenamiento: Int,
    override val metricas: JsonObject,
    val rasgos: List<String>,
    val pesos: List<Double>,
    val sesgo: Double,
    val umbralMedio: Double,
    val umbralAlto: Double,
    val horizonteDias: Int,
) : ArchivoModelo

@Serializable
data class Patron(val nombre: String, val regex: String, val probabilidad: Double)

@Serializable
data class PatronesModeracion(val datosPersonales: List<Patron>, val ofensivo: List<Patron>)

@Serializable
data class ModeloDuplicado(val rasgos: List<String>, val pesos: List<Double>, val sesgo: Double, val radioM: Int, val ventanaHoras: Int)

@Serializable
data class ArchivoModeracion(
    override val codigo: String,
    override val identificador: String,
    override val entrenadoEn: String,
    override val datos: String,
    override val ejemplosEntrenamiento: Int,
    override val metricas: JsonObject,
    val ofensivo: DatosModeloTexto,
    val datosPersonales: DatosModeloTexto,
    val patrones: PatronesModeracion,
    val duplicado: ModeloDuplicado,
) : ArchivoModelo

@Serializable
data class ArchivoPrioridad(
    override val codigo: String,
    override val identificador: String,
    override val entrenadoEn: String,
    override val datos: String,
    override val ejemplosEntrenamiento: Int,
    override val metricas: JsonObject,
    val rasgos: List<String>,
    val motivos: List<String>,
    val pesos: List<Double>,
    val sesgo: Double,
    /** Percentiles 0..100 de la puntuación del modelo en el entrenamiento (ver [puntaje]). */
    val cuantiles: List<Double> = emptyList(),
) : ArchivoModelo {
    /**
     * Prioridad 0–100: el percentil de la alerta entre todas (interpolado), no la probabilidad de «muy urgente», que
     * se pega a 0 en casi todas. Igual que `percentil` de `ia/entrenar.py`.
     */
    fun puntaje(z: Double): Int {
        if (cuantiles.size != 101) return Math.round(100 * ModeloTexto.sigmoide(z)).toInt()
        if (z <= cuantiles.first()) return 0
        if (z >= cuantiles.last()) return 100
        val k = (0 until 100).last { cuantiles[it] <= z }
        val ancho = cuantiles[k + 1] - cuantiles[k]
        return kotlin.math.floor(k + (if (ancho > 0) (z - cuantiles[k]) / ancho else 0.0) + 0.5).toInt()
    }
}

/** Los modelos que trae esta versión del servidor (los genera `ia/entrenar.py`). */
class ArchivosModelos(
    val clasificador: ArchivoClasificador,
    val riesgo: ArchivoRiesgo,
    val moderacion: ArchivoModeracion,
    val prioridad: ArchivoPrioridad,
) {
    val todos: List<ArchivoModelo> get() = listOf(clasificador, riesgo, moderacion, prioridad)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        private inline fun <reified T> leer(nombre: String): T {
            val texto = ArchivosModelos::class.java.getResourceAsStream("/ia/$nombre")?.use { it.readBytes().decodeToString() }
                ?: error("Falta el modelo /ia/$nombre en los recursos del servidor")
            return json.decodeFromString(texto)
        }

        /** Se leen una sola vez: los cuatro juntos pesan menos de 1 MB. */
        val incluidos: ArchivosModelos by lazy {
            ArchivosModelos(leer("clasificador.json"), leer("riesgo.json"), leer("moderacion.json"), leer("prioridad.json"))
        }
    }
}
