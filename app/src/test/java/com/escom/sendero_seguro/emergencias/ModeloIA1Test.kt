package com.escom.sendero_seguro.emergencias

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** El modelo IA-1 del teléfono (assets/ia/clasificador.json) da lo mismo que Python y que el servidor. */
class ModeloIA1Test {
    private val modelo = ModeloTextoIA.desdeJson(File("src/main/assets/ia/clasificador.json").readText())

    @Test
    fun daLasMismasProbabilidadesQuePython() {
        val casos = Json.parseToJsonElement(javaClass.getResourceAsStream("/ia/casos_clasificador.json")!!.readBytes().decodeToString()).jsonArray
        assertTrue(casos.size >= 20)
        for (c in casos) {
            val texto = c.jsonObject["texto"]!!.jsonPrimitive.content
            val esperado = c.jsonObject["probabilidades"]!!.jsonArray.map { it.jsonPrimitive.double }
            val real = modelo.probabilidades(texto)
            esperado.forEachIndexed { i, p -> assertTrue("«$texto» ${modelo.clases[i]}: $p contra ${real[i]}", abs(p - real[i]) < 1e-6) }
        }
    }

    @Test
    fun sugiereElTipoConElModeloYExtraeLosDatos() {
        val r = ClasificadorIA1.clasificarCon(modelo, "Un hombre con sudadera gris me viene siguiendo desde hace 10 minutos sobre Wilfrido Massieu")
        assertEquals("PERSONA_SOSPECHOSA", r.codigoTipo)
        assertEquals("clasificador-v3.0", r.origen)
        assertEquals("Wilfrido Massieu", r.donde)
        assertEquals("Hace 10 minutos", r.cuando)
        assertEquals("ASALTO_ROBO", ClasificadorIA1.clasificarCon(modelo, "me asaltaron en la parada y me quitaron el celular").codigoTipo)
        assertEquals("ZONA_SIN_ILUMINACION", ClasificadorIA1.clasificarCon(modelo, "las lamparas del andador estan fundidas y esta muy oscuro").codigoTipo)
    }

    @Test
    fun unRelatoVagoNoSugiereTipo() {
        val r = ClasificadorIA1.clasificarCon(modelo, "No sé qué pasa, tengo miedo")
        assertFalse(r.superaUmbral)
        assertEquals("GENERICA", r.codigoTipo)
    }

    @Test
    fun unUmbralAltoApagaLaSugerencia() {
        assertFalse(ClasificadorIA1.clasificarCon(modelo, "me asaltaron", umbral = 1.01f).superaUmbral)
    }

    @Test
    fun sinModeloUsaLasReglas() {
        assertEquals("reglas", ClasificadorIA1.clasificarCon(null, "Me asaltaron y me quitaron el celular").origen)
    }
}
