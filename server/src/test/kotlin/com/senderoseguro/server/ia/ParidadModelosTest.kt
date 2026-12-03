package com.senderoseguro.server.ia

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.postgresql.ds.PGSimpleDataSource
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Kotlin tiene que dar lo mismo que `ia/comun.py`: los casos de `resources/ia/casos.json` los calculó Python con los
 * mismos archivos de modelo. No usa base de datos.
 */
class ParidadModelosTest {
    private val casos: JsonObject = Json.parseToJsonElement(
        javaClass.getResourceAsStream("/ia/casos.json")!!.readBytes().decodeToString(),
    ).jsonObject
    private val archivos = ArchivosModelos.incluidos
    private val registro = RegistroModelos(PGSimpleDataSource(), archivos)

    private fun cerca(esperado: Double, real: Double, que: String) =
        assertTrue(abs(esperado - real) < 1e-6, "$que: Python $esperado, Kotlin $real")

    @Test
    fun `IA-1 da las mismas probabilidades que Python`() {
        val modelo = ModeloTexto(archivos.clasificador.texto())
        val lista = casos["clasificador"]!!.jsonArray
        assertTrue(lista.size >= 20)
        for (c in lista) {
            val texto = c.jsonObject["texto"]!!.jsonPrimitive.content
            val esperado = c.jsonObject["probabilidades"]!!.jsonArray.map { it.jsonPrimitive.double }
            val real = modelo.probabilidades(texto)
            esperado.forEachIndexed { i, p -> cerca(p, real[i], "«$texto» clase ${modelo.clases[i]}") }
        }
    }

    @Test
    fun `IA-1 reconoce relatos tipicos`() {
        val modelo = ModeloTexto(archivos.clasificador.texto())
        fun clase(t: String) = modelo.probabilidades(t).let { p -> modelo.clases[p.indices.maxBy { p[it] }] }
        assertEquals("ASALTO_ROBO", clase("me asaltaron en la parada y se llevaron mi celular"))
        assertEquals("PERSONA_SOSPECHOSA", clase("un tipo me viene siguiendo desde el metro"))
        assertEquals("EMERGENCIA_MEDICA", clase("mi compañera se desmayo y no responde"))
        assertEquals("ZONA_SIN_ILUMINACION", clase("las lamparas del andador estan fundidas"))
    }

    @Test
    fun `IA-3 da lo mismo que Python con modelo y patrones`() {
        val ia3 = ModeracionIa3(PGSimpleDataSource(), registro)
        for (c in casos["moderacion"]!!.jsonArray) {
            val o = c.jsonObject
            val texto = o["texto"]!!.jsonPrimitive.content
            val (pers, ofe) = ia3.analizarTexto(texto)
            cerca(o["datosPersonales"]!!.jsonPrimitive.double, pers.probabilidad, "datos personales de «$texto»")
            cerca(o["ofensivo"]!!.jsonPrimitive.double, ofe.probabilidad, "ofensivo de «$texto»")
            assertEquals(o["encontrados"]!!.jsonArray.map { it.jsonPrimitive.content }, pers.encontrados + ofe.encontrados, texto)
        }
        for (c in casos["similitud"]!!.jsonArray) {
            val o = c.jsonObject
            val a = o["a"]!!.jsonPrimitive.content
            val b = o["b"]!!.jsonPrimitive.content
            cerca(o["similitud"]!!.jsonPrimitive.double, ModeloTexto.similitud(a, b), "similitud de «$a» y «$b»")
        }
        // Un texto que no tiene que ver, en el mismo punto y a la misma hora, no es duplicado; el mismo hecho sí.
        val robo = "me asaltaron en la parada y me quitaron el celular"
        assertTrue(ia3.probDuplicado(ModeloTexto.similitud(robo, "compren seguidores baratos en www.promo-ya.com"), 0.0, 0.0, true) < 0.5)
        assertTrue(ia3.probDuplicado(ModeloTexto.similitud(robo, "en la parada me asaltaron, se llevaron mi celular"), 30.0, 1.0, true) > 0.5)
        val (pers, _) = ia3.analizarTexto("El que me robó se llama Juan Pérez, su número es 55 1234 5678")
        assertTrue("teléfono" in pers.encontrados && "nombre" in pers.encontrados, pers.encontrados.toString())
    }

    @Test
    fun `IA-2 e IA-4 dan lo mismo que Python`() {
        val r = archivos.riesgo
        for (c in casos["riesgo"]!!.jsonArray) {
            val x = c.jsonObject["rasgos"]!!.jsonArray.map { it.jsonPrimitive.double }
            cerca(c.jsonObject["riesgo"]!!.jsonPrimitive.double, ModeloTexto.sigmoide(r.sesgo + x.indices.sumOf { r.pesos[it] * x[it] }), "IA-2")
        }
        val p = archivos.prioridad
        assertEquals(19, p.rasgos.size)
        for (c in casos["prioridad"]!!.jsonArray) {
            val x = c.jsonObject["rasgos"]!!.jsonArray.map { it.jsonPrimitive.double }
            val prioridad = p.puntaje(p.sesgo + x.indices.sumOf { p.pesos[it] * x[it] })
            assertEquals(c.jsonObject["prioridad"]!!.jsonPrimitive.int, prioridad)
        }
    }

    @Test
    fun `IA-1 tarda menos de 5 ms por relato`() {
        val modelo = ModeloTexto(archivos.clasificador.texto())
        repeat(50) { modelo.probabilidades("calentando el modelo $it") }
        val inicio = System.nanoTime()
        repeat(200) { modelo.probabilidades("un señor me viene siguiendo desde la salida del metro politecnico y tengo miedo $it") }
        val ms = (System.nanoTime() - inicio) / 1e6 / 200
        assertTrue(ms < 5, "Tardó $ms ms")
    }

    @Test
    fun `las vecinas de una celda son las 8 de alrededor`() {
        val v = PronosticoIa2.vecinas("9g3qrv5")
        assertEquals(8, v.toSet().size)
        assertTrue("9g3qrv5" !in v)
        v.forEach { assertEquals(7, it.length) }
    }
}
