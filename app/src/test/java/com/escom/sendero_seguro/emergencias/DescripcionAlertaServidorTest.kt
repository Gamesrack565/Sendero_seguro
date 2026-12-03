package com.escom.sendero_seguro.emergencias

import com.escom.sendero_seguro.emergencias.remoto.DescripcionAlertaDto
import com.escom.sendero_seguro.emergencias.remoto.DesgloseRelatoDto
import com.escom.sendero_seguro.emergencias.remoto.ResultadoServidor
import com.escom.sendero_seguro.emergencias.remoto.ResultadoUbicaciones
import com.escom.sendero_seguro.emergencias.remoto.ServidorAlertasRetrofit
import com.escom.sendero_seguro.emergencias.remoto.SugerenciaIA1Dto
import com.escom.sendero_seguro.identidad.AlmacenEnMemoria
import com.escom.sendero_seguro.identidad.datos.remoto.ClienteHttp
import com.escom.sendero_seguro.identidad.datos.remoto.ServicioRemotoRetrofit
import com.escom.sendero_seguro.identidad.dominio.InfoDispositivo
import com.escom.sendero_seguro.identidad.dominio.Resultado
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.UUID

/**
 * A-06: el relato y el tipo que se eligen después del envío llegan a la alerta en el servidor (`PATCH /alertas/{id}`).
 * Necesita el servidor local prendido (`./gradlew :server:run`); si no, se salta.
 */
class DescripcionAlertaServidorTest {

    private val baseUrl = (System.getProperty("sendero.servidor") ?: System.getenv("SENDERO_SERVIDOR")
        ?: "http://localhost:8080/api/v1/").let { if (it.endsWith("/")) it else "$it/" }

    @Test
    fun elRelatoYElTipoLleganALaAlertaDelServidor() = runBlocking<Unit> {
        val arriba = runCatching {
            (URL(baseUrl + "salud").openConnection() as HttpURLConnection).run {
                connectTimeout = 2000; readTimeout = 2000
                responseCode == 200
            }
        }.getOrDefault(false)
        assumeTrue("El servidor no responde en $baseUrl; prueba omitida", arriba)

        val remoto = ServicioRemotoRetrofit(ClienteHttp.crear(baseUrl, AlmacenEnMemoria(), false), ClienteHttp.json)
        val r = remoto.iniciarSesion("5510000001", "sendero123", InfoDispositivo(UUID.randomUUID().toString(), "Pixel de prueba", 34, true))
        assertTrue("No se pudo iniciar sesión: $r", r is Resultado.Exito)
        val token = (r as Resultado.Exito).valor.token
        val servidor = ServidorAlertasRetrofit.crear(baseUrl) { token }
        val alerta = AlertaEmergencia(
            detonador = TipoDetonador.BOTON_SOS, estadoActual = EstadoAlertaE01.ENVIADA,
            latitudInicial = 19.504507, longitudInicial = -99.146911, precisionMetros = 8f, nivelBateria = 64,
            timestampInicio = Instant.now().minusSeconds(30).toEpochMilli(),
        )
        assertTrue(servidor.enviar(alerta) is ResultadoServidor.Registrada)

        val d = DescripcionAlertaDto(
            tipoIncidenteId = 2,
            descripcion = "Un hombre me sigue desde el metro",
            descripcionDetalle = DesgloseRelatoDto(que = "Seguimiento", donde = "Salida del metro"),
            sugerencia = SugerenciaIA1Dto(2, 0.91, aceptada = true, latenciaMs = 35),
        )
        assertEquals(ResultadoUbicaciones.ENTREGADAS, servidor.describir(alerta.idAlerta, d))
        assertEquals("Una alerta que todavía no llega se reintenta",
            ResultadoUbicaciones.REINTENTAR, servidor.describir(UUID.randomUUID().toString(), d))
        assertEquals("Un tipo que no existe no se reintenta",
            ResultadoUbicaciones.DESCARTAR, servidor.describir(alerta.idAlerta, DescripcionAlertaDto(tipoIncidenteId = 999)))
    }
}
