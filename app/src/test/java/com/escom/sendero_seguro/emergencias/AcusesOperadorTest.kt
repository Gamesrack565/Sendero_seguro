package com.escom.sendero_seguro.emergencias

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class AcusesOperadorTest {

    private val paquete = PaqueteMalla(
        alertaId = "1a2b3c4d-0000-4000-8000-000000000001",
        folioCorto = "ALR-000123",
        emisorId = "00000000-0000-4000-8000-0000009f8e7d",
        latitud = 19.5045, longitud = -99.1469, nivelBateria = 80,
        timestamp = 1_764_700_000_000L,
    )

    @Test
    fun `el acuse lleva los ids cortos del paquete y la hora real del acuse`() {
        val a = AcusesOperador.desdePaquete(paquete, acusadaEnMs = 1_764_700_060_000L)!!
        assertEquals("1a2b3c4d", a.idCortoAlerta)
        assertEquals("009f8e7d", a.idCortoUsuario)
        assertEquals(Instant.ofEpochMilli(1_764_700_000_000L).toString(), a.activadaEn)
        assertEquals(Instant.ofEpochMilli(1_764_700_060_000L).toString(), a.acusadaEn)
        assertEquals(paquete.alertaId, a.alertaId)
        assertEquals(1_764_700_060_000L + 2 * 60 * 60 * 1000L, a.expiraEnMs)
    }

    @Test
    fun `sin ids validos no hay acuse`() {
        assertNull(AcusesOperador.desdePaquete(paquete.copy(emisorId = "OPERADOR"), 0L))
    }

    @Test
    fun `el lote sigue el contrato ACUSE del servidor`() {
        val a = AcusesOperador.desdePaquete(paquete, 1_764_700_060_000L)!!
        val lote = JSONObject(AcusesOperador.armarLote("dispositivo-1", listOf(a)))
        assertEquals("dispositivo-1", lote.getString("dispositivoId"))
        val e = lote.getJSONArray("elementos").getJSONObject(0)
        assertEquals("ACUSE", e.getString("tipo"))
        assertEquals(a.id, e.getString("id"))
        val d = e.getJSONObject("datos")
        assertEquals("1a2b3c4d", d.getString("idCortoAlerta"))
        assertEquals("009f8e7d", d.getString("idCortoUsuario"))
        assertEquals(a.activadaEn, d.getString("activadaEn"))
        assertEquals(a.acusadaEn, d.getString("acusadaEn"))
        assertEquals(paquete.alertaId, d.getString("alertaId"))
    }

    @Test
    fun `se quitan aceptados, duplicados y rechazos definitivos y los temporales se quedan`() {
        val respuesta = """{"resultados":[
            {"id":"a","resultado":"ACEPTADO"},
            {"id":"b","resultado":"DUPLICADO","referencia":"ALR-1"},
            {"id":"c","resultado":"RECHAZADO","error":{"codigo":"VALIDACION","mensaje":"x","detalle":{"temporal":false}}},
            {"id":"d","resultado":"RECHAZADO","error":{"codigo":"NO_ENCONTRADO","mensaje":"y","detalle":{"temporal":true}}}
        ]}"""
        val (quitar, llegaron) = AcusesOperador.interpretar(respuesta)
        assertEquals(setOf("a", "b", "c"), quitar)
        assertEquals(2, llegaron)
        assertFalse("d" in quitar)
        assertTrue(AcusesOperador.interpretar("no es json").first.isEmpty())
    }
}
