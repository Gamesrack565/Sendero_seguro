package com.senderoseguro.server.ia

import kotlinx.serialization.Serializable
import java.text.Normalizer
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Los números de un modelo de texto como los exporta `ia/entrenar.py`. */
@Serializable
data class DatosModeloTexto(
    val clases: List<String>,
    val vocabulario: List<String>,
    val idf: List<Double>,
    val pesos: List<List<Double>>,
    val sesgo: List<Double>,
)

/**
 * Regresión logística sobre TF-IDF (IA-1 e IA-3). Hace exactamente lo mismo que `ia/comun.py`: normalizar, sacar
 * palabras, pares de palabras y trozos de 3 y 4 letras, TF-IDF sublineal con norma L2 y softmax. Las pruebas
 * comparan contra los casos que calculó Python (`ia/casos.json`).
 */
class ModeloTexto(datos: DatosModeloTexto) {
    val clases: List<String> = datos.clases
    private val indice = HashMap<String, Int>(datos.vocabulario.size * 2).apply {
        datos.vocabulario.forEachIndexed { i, r -> put(r, i) }
    }
    private val idf = datos.idf.toDoubleArray()
    private val pesos = datos.pesos.map { it.toDoubleArray() }
    private val sesgo = datos.sesgo.toDoubleArray()

    init {
        require(idf.size == indice.size && pesos.size == clases.size && pesos.all { it.size == idf.size } && sesgo.size == clases.size) {
            "El modelo de texto no es consistente"
        }
    }

    /** Vector TF-IDF disperso: índice del rasgo → valor. */
    fun vector(texto: String): Map<Int, Double> {
        val cuentas = HashMap<Int, Int>()
        for (r in rasgos(texto)) indice[r]?.let { cuentas[it] = (cuentas[it] ?: 0) + 1 }
        val v = HashMap<Int, Double>(cuentas.size * 2)
        var norma = 0.0
        for ((i, c) in cuentas) {
            val x = (1.0 + ln(c.toDouble())) * idf[i]
            v[i] = x
            norma += x * x
        }
        if (norma > 0) {
            val n = sqrt(norma)
            for (k in v.keys) v[k] = v[k]!! / n
        }
        return v
    }

    /** Probabilidad de cada clase, en el orden de [clases]. */
    fun probabilidades(texto: String): DoubleArray {
        val v = vector(texto)
        val puntajes = DoubleArray(clases.size) { k -> sesgo[k] + v.entries.sumOf { (i, x) -> x * pesos[k][i] } }
        val m = puntajes.max()
        val e = puntajes.map { exp(it - m) }
        val s = e.sum()
        return DoubleArray(e.size) { e[it] / s }
    }

    companion object {
        private val TOKEN = Regex("[a-z0-9]+")
        private val MARCAS = Regex("\\p{Mn}+")

        fun normalizar(texto: String): String =
            MARCAS.replace(Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD), "").trim()

        fun palabras(texto: String): List<String> = TOKEN.findAll(normalizar(texto)).map { it.value }.toList()

        fun rasgos(texto: String): List<String> {
            val ps = palabras(texto)
            val salida = ArrayList<String>(ps.size * 12)
            for (p in ps) {
                salida += "w:$p"
                if (p.length >= 3) {
                    val marcada = "_${p}_"
                    for (n in 3..4) for (i in 0..marcada.length - n) salida += "c:" + marcada.substring(i, i + n)
                }
            }
            for (i in 0 until ps.size - 1) salida += "b:${ps[i]}_${ps[i + 1]}"
            return salida
        }

        fun coseno(a: Map<Int, Double>, b: Map<Int, Double>): Double {
            val (chico, grande) = if (a.size <= b.size) a to b else b to a
            return chico.entries.sumOf { (i, x) -> x * (grande[i] ?: 0.0) }
        }

        /**
         * Coseno entre dos textos con todos sus rasgos (tf sublineal y norma L2, sin vocabulario): para duplicados de
         * IA-3, porque el vocabulario de IA-1 deja fuera los lugares y objetos. Igual que `similitud` de `ia/comun.py`.
         */
        fun similitud(a: String, b: String): Double {
            fun vec(t: String): Map<String, Double> {
                val v = rasgos(t).groupingBy { it }.eachCount().mapValues { 1.0 + ln(it.value.toDouble()) }
                val n = sqrt(v.values.sumOf { it * it }).takeIf { it > 0 } ?: 1.0
                return v.mapValues { it.value / n }
            }
            val x = vec(a)
            val y = vec(b)
            val (chico, grande) = if (x.size <= y.size) x to y else y to x
            return chico.entries.sumOf { (k, v) -> v * (grande[k] ?: 0.0) }
        }

        fun sigmoide(z: Double): Double = 1.0 / (1.0 + exp(-z))
    }
}
