package com.senderoseguro.server

import com.senderoseguro.server.comunidad.AutorProtegido
import com.senderoseguro.server.comunidad.DecisionEntrada
import com.senderoseguro.server.comunidad.MapaCalorServicio
import com.senderoseguro.server.comunidad.ReporteEntrada
import com.senderoseguro.server.comunidad.ReportesServicio
import com.senderoseguro.server.desarrollo.AlertaPrueba
import com.senderoseguro.server.desarrollo.AlertasPrueba
import com.senderoseguro.server.ia.CambioModeloIa
import com.senderoseguro.server.ia.ClasificacionIa1
import com.senderoseguro.server.ia.ModeracionIa3
import com.senderoseguro.server.ia.PrioridadIa4
import com.senderoseguro.server.ia.PronosticoIa2
import com.senderoseguro.server.ia.RegistroModelos
import com.senderoseguro.server.plataforma.ApiException
import com.senderoseguro.server.plataforma.Rol
import com.senderoseguro.server.plataforma.UsuarioToken
import com.senderoseguro.server.plataforma.transaccion
import java.time.Instant
import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** IA-1 a IA-4 con la base: alta de modelos, cada función conectada a su proceso y los cambios de W-10. */
class ModelosIaTest : PruebaConBaseDatos() {

    private val admin = UsuarioToken(AlertasPrueba.CUENTAS.getValue("admin"), Rol.ADMINISTRADOR, null, null)
    private val registro by lazy { RegistroModelos(dataSource).also { it.sincronizar() } }
    private val ia4 by lazy { PrioridadIa4(registro) }
    private val reportes by lazy {
        ReportesServicio(dataSource, AutorProtegido("llave-de-prueba-de-reportes-anonimos"), ia1 = ClasificacionIa1(registro), ia3 = ModeracionIa3(dataSource, registro))
    }
    private val lat0 = 19.30 + Random.nextDouble(0.0, 0.15)
    private val lon0 = -99.25 + Random.nextDouble(0.0, 0.15)

    private fun tipo(codigo: String) = numero("SELECT id FROM tipo_incidente WHERE codigo = ?", codigo)
    private fun idModelo(codigo: String) = registro.estado(codigo)!!.id

    private fun reporte(descripcion: String, tipo: String = "ASALTO_ROBO", norteM: Double = 0.0) = reportes.crear(
        AlertasPrueba.ANA,
        ReporteEntrada(UUID.randomUUID().toString(), tipo(tipo), null, descripcion, lat0 + norteM / 111_320.0, lon0, 8.0, false, Instant.now().toString()),
        null,
    ).first

    @Test
    fun `al arrancar quedan los cuatro modelos entrenados activos`() {
        val modelos = registro.listar()
        for (codigo in listOf("IA-1", "IA-2", "IA-3", "IA-4")) {
            val m = modelos.first { it.codigo == codigo && it.disponible }
            assertEquals("ACTIVO", m.estado, codigo)
            assertTrue(m.metricasValidacion.containsKey("datos"), codigo)
        }
        assertTrue(modelos.none { it.identificador == "clasificador-v2.3" && it.estado == "ACTIVO" })
        registro.sincronizar()   // otra vez: no duplica
        assertEquals(1, numero("SELECT count(*) FROM modelo_ia WHERE identificador = 'clasificador-v3.0'"))
    }

    @Test
    fun `IA-4 pone prioridad con motivos y la coaccion la sube`() {
        // Lejos de las alertas de otras pruebas, para que no cuenten como cercanas.
        val (alerta, _) = AlertasPrueba.crear(dataSource, AlertaPrueba(tipo = "ASALTO_ROBO", latitud = lat0, longitud = lon0))
        dataSource.transaccion { ia4.calcular(it, alerta) }
        val antes = numero("SELECT prioridad_ia FROM alerta WHERE id = ?", alerta)
        assertTrue(antes in 1..100)
        assertTrue(texto("SELECT prioridad_motivos::text FROM alerta WHERE id = ?", alerta)!!.contains("prioridad 1"))
        sql("UPDATE alerta SET coaccion_detectada = true WHERE id = ?", alerta)
        dataSource.transaccion { ia4.calcular(it, alerta) }
        assertTrue(numero("SELECT prioridad_ia FROM alerta WHERE id = ?", alerta) > antes)
        assertTrue(texto("SELECT prioridad_motivos::text FROM alerta WHERE id = ?", alerta)!!.contains("coacción"))
        assertEquals(2, numero("SELECT count(*) FROM retroalimentacion_ia WHERE alerta_id = ? AND modelo_id = ?", alerta, idModelo("IA-4").toShort()))
    }

    @Test
    fun `IA-4 en prueba calcula pero deja la prioridad del catalogo`() {
        val id = idModelo("IA-4")
        try {
            registro.cambiar(admin, id, CambioModeloIa(estado = "EN_PRUEBA"), null)
            val (alerta, _) = AlertasPrueba.crear(dataSource, AlertaPrueba(tipo = "ACOSO"))
            dataSource.transaccion { ia4.calcular(it, alerta) }
            assertNull(texto("SELECT prioridad_ia::text FROM alerta WHERE id = ?", alerta))
            assertEquals("t", texto("SELECT uso_respaldo::text FROM retroalimentacion_ia WHERE alerta_id = ?", alerta)?.take(1))
        } finally {
            registro.cambiar(admin, id, CambioModeloIa(estado = "ACTIVO"), null)
        }
    }

    @Test
    fun `IA-1 del servidor sugiere el tipo e IA-3 marca datos personales y duplicados`() {
        val textoPrimero = "me asaltaron con una navaja en la parada y me robaron el celular, el ratero se llama juan perez y su numero es 5512345678"
        val textoSegundo = "nos asaltaron en la parada con navaja y se llevaron el celular"
        // Los reportes de corridas anteriores siguen en la base; si alguno cayó a menos del radio, sería el duplicado
        // más parecido. Se rechazan para que esta corrida compare solo contra el suyo.
        sql("UPDATE reporte SET estado = 'RECHAZADO' WHERE descripcion IN (?, ?)", textoPrimero, textoSegundo)
        val primero = reporte(textoPrimero)
        val id1 = UUID.fromString(primero.id)
        assertEquals(tipo("ASALTO_ROBO"), numero("SELECT tipo_sugerido_id FROM reporte WHERE id = ?", id1))
        assertEquals("t", texto("SELECT aceptada::text FROM retroalimentacion_ia WHERE reporte_id = ?", id1)?.take(1))
        val m1 = reportes.paraModerar(id1).analisisIa
        assertNotNull(m1)
        assertTrue(m1.probDatosPersonales >= 0.9 && "teléfono" in m1.datosPersonales, m1.toString())
        assertTrue(m1.sugerencia!!.contains("datos personales"))

        val segundo = reporte(textoSegundo, norteM = 40.0)
        val m2 = reportes.paraModerar(UUID.fromString(segundo.id)).analisisIa!!
        assertTrue(m2.probDuplicado >= 0.5, m2.toString())
        assertEquals(primero.folio, m2.duplicadoDeFolio)

        val ofensivo = reporte("pinches policias no sirven para nada, puro idiota", tipo = "ACOSO", norteM = 3000.0)
        assertTrue(reportes.paraModerar(UUID.fromString(ofensivo.id)).analisisIa!!.probOfensivo >= 0.9)
    }

    @Test
    fun `IA-2 guarda el pronostico de cada celda y franja con la capa`() {
        repeat(4) { i ->
            val r = reporte("me robaron la mochila en la parada del trolebus $i", norteM = i * 20.0)
            reportes.decidir(admin, UUID.fromString(r.id), DecisionEntrada("PUBLICAR"), null)
        }
        val capa = MapaCalorServicio(dataSource, PronosticoIa2(registro)).generar()
        val capaId = numero("SELECT id FROM capa_riesgo WHERE version = ?", capa.version)
        val celdas = numero("SELECT count(DISTINCT celda) FROM pronostico_riesgo WHERE capa_id = ?", capaId)
        assertTrue(celdas >= 9, "celdas $celdas")
        assertEquals(celdas * 8, numero("SELECT count(*) FROM pronostico_riesgo WHERE capa_id = ?", capaId))
        assertTrue(numero("SELECT count(*) FROM pronostico_riesgo WHERE capa_id = ? AND jsonb_array_length(motivos) > 0", capaId) > 0)
    }

    @Test
    fun `W-10 valida los cambios y los deja en la bitacora`() {
        val ia1 = idModelo("IA-1")
        assertEquals("VALIDACION", assertFailsWith<ApiException> { registro.cambiar(admin, ia1, CambioModeloIa(umbralConfianza = 0.99), null) }.codigo)
        assertEquals("VALIDACION", assertFailsWith<ApiException> {
            registro.cambiar(admin, idModelo("IA-2"), CambioModeloIa(parametros = kotlinx.serialization.json.buildJsonObject { put("celda_m", kotlinx.serialization.json.JsonPrimitive(200)) }), null)
        }.codigo)
        val viejo = numero("SELECT id FROM modelo_ia WHERE identificador = 'clasificador-v2.3'")
        assertEquals("MODELO_NO_DISPONIBLE", assertFailsWith<ApiException> { registro.cambiar(admin, viejo, CambioModeloIa(estado = "ACTIVO"), null) }.codigo)
        try {
            assertEquals(0.8, registro.cambiar(admin, ia1, CambioModeloIa(umbralConfianza = 0.8), null).umbralConfianza)
            assertTrue(numero("SELECT count(*) FROM bitacora WHERE accion = 'CAMBIAR_MODELO_IA' AND entidad_id = 'clasificador-v3.0'") > 0)
        } finally {
            registro.cambiar(admin, ia1, CambioModeloIa(umbralConfianza = 0.70), null)
        }
        assertTrue(registro.retroalimentacion(null, 10).size <= 10)
    }
}
