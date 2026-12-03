package com.escom.sendero_seguro.emergencias

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.Normalizer
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** El modelo IA-1 tal como lo exporta `ia/entrenar.py` (assets/ia/clasificador.json). */
@Serializable
data class ArchivoModeloIA1(
    val identificador: String,
    val clases: List<String>,
    val vocabulario: List<String>,
    val idf: List<Double>,
    val pesos: List<List<Double>>,
    val sesgo: List<Double>,
)

/**
 * Regresión logística sobre TF-IDF, igual que `ia/comun.py` y que el servidor (ModeloTexto.kt): normaliza, saca
 * palabras, pares de palabras y trozos de 3 y 4 letras, aplica TF-IDF sublineal con norma L2 y softmax. Corre en el
 * teléfono sin internet en menos de un milisegundo.
 */
class ModeloTextoIA(archivo: ArchivoModeloIA1) {
    val identificador = archivo.identificador
    val clases: List<String> = archivo.clases
    private val indice = HashMap<String, Int>(archivo.vocabulario.size * 2).apply {
        archivo.vocabulario.forEachIndexed { i, r -> put(r, i) }
    }
    private val idf = archivo.idf.toDoubleArray()
    private val pesos = archivo.pesos.map { it.toDoubleArray() }
    private val sesgo = archivo.sesgo.toDoubleArray()

    init {
        require(idf.size == indice.size && pesos.size == clases.size && pesos.all { it.size == idf.size }) {
            "El modelo IA-1 no es consistente"
        }
    }

    fun probabilidades(texto: String): DoubleArray {
        val cuentas = HashMap<Int, Int>()
        for (r in rasgos(texto)) indice[r]?.let { cuentas[it] = (cuentas[it] ?: 0) + 1 }
        val v = HashMap<Int, Double>(cuentas.size * 2)
        var norma = 0.0
        for ((i, c) in cuentas) {
            val x = (1.0 + ln(c.toDouble())) * idf[i]
            v[i] = x
            norma += x * x
        }
        val n = if (norma > 0) sqrt(norma) else 1.0
        val puntajes = DoubleArray(clases.size) { k -> sesgo[k] + v.entries.sumOf { (i, x) -> x / n * pesos[k][i] } }
        val m = puntajes.max()
        val e = puntajes.map { exp(it - m) }
        val s = e.sum()
        return DoubleArray(e.size) { e[it] / s }
    }

    companion object {
        private val TOKEN = Regex("[a-z0-9]+")
        private val MARCAS = Regex("\\p{Mn}+")
        private val json = Json { ignoreUnknownKeys = true }

        fun desdeJson(texto: String) = ModeloTextoIA(json.decodeFromString<ArchivoModeloIA1>(texto))

        fun normalizar(texto: String): String =
            MARCAS.replace(Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD), "").trim()

        fun rasgos(texto: String): List<String> {
            val ps = TOKEN.findAll(normalizar(texto)).map { it.value }.toList()
            val salida = ArrayList<String>(ps.size * 12)
            for (p in ps) {
                salida += "w:$p"
                if (p.length >= 3) {
                    val marcada = "_${p}_"
                    for (len in 3..4) for (i in 0..marcada.length - len) salida += "c:" + marcada.substring(i, i + len)
                }
            }
            for (i in 0 until ps.size - 1) salida += "b:${ps[i]}_${ps[i + 1]}"
            return salida
        }
    }
}
