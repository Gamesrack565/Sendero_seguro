package com.escom.sendero_seguro.identidad

import com.escom.sendero_seguro.core.db.ColaAlertaDao
import com.escom.sendero_seguro.core.db.ColaAlertaEntity
import com.escom.sendero_seguro.identidad.datos.local.ColaCancelacionesRoom
import com.escom.sendero_seguro.identidad.dominio.CancelacionMotivo
import com.escom.sendero_seguro.identidad.dominio.MetodoAutenticacion
import com.escom.sendero_seguro.identidad.dominio.SolicitudCancelacion
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColaCancelacionesRoomTest {

    private class DaoEnMemoria : ColaAlertaDao {
        val filas = linkedMapOf<String, ColaAlertaEntity>()
        override suspend fun buscar(alertaId: String) = filas[alertaId]
        override suspend fun reemplazar(e: ColaAlertaEntity) { filas[e.alertaId] = e }
        override suspend fun eliminar(alertaId: String) { filas.remove(alertaId) }
        override suspend fun listarPorTipo(tipo: String) = filas.values.filter { it.tipoElemento == tipo }.sortedBy { it.creadoEn }
        override suspend fun borrarVencidos(ahora: Long) { filas.values.removeAll { it.expiraEn <= ahora } }
    }

    private val ahora = 1_800_000_000_000L
    private val alertaId = "6f0c8a3e-1111-4222-8333-944455556666"

    private fun fila(id: String, tipo: String, canal: String?, paquete: String = "{}") =
        ColaAlertaEntity(id, paquete.toByteArray(), tipo, canal, 0, ahora - 1000, ahora + 3_600_000)

    private fun solicitud() = SolicitudCancelacion(
        alertaId = alertaId, usuarioId = "u1", dispositivoId = "d1", motivo = CancelacionMotivo.FALSA_ALARMA,
        metodo = MetodoAutenticacion.PIN, exitoso = true, intentadoEnMs = ahora
    )

    @Test
    fun `la cancelacion no pisa la alerta que ya salio por la malla o SMS`() = runBlocking {
        val dao = DaoEnMemoria()
        dao.reemplazar(fila(alertaId, "ALERTA_SOS", "SMS"))
        val cola = ColaCancelacionesRoom(dao) { ahora }

        cola.encolar(solicitud())

        assertEquals("ALERTA_SOS", dao.filas[alertaId]?.tipoElemento)
        assertNotNull(dao.filas[ColaCancelacionesRoom.llave(alertaId)])
        assertEquals(listOf(alertaId), cola.pendientes().map { it.alertaId })
    }

    @Test
    fun `una alerta que nunca salio del telefono se borra con sus ubicaciones`() = runBlocking {
        val dao = DaoEnMemoria()
        dao.reemplazar(fila(alertaId, "ALERTA_SOS", "FALLO_TOTAL"))
        dao.reemplazar(fila("tel-1", "TELEMETRIA", "FALLO_TOTAL", """{"alertaIdPadre":"$alertaId"}"""))
        dao.reemplazar(fila("tel-2", "TELEMETRIA", "FALLO_TOTAL", """{"alertaIdPadre":"otra"}"""))
        val cola = ColaCancelacionesRoom(dao) { ahora }

        cola.encolar(solicitud())

        assertNull(dao.filas[alertaId])
        assertNull(dao.filas["tel-1"])
        assertNotNull(dao.filas["tel-2"])
        assertTrue(cola.pendientes().isEmpty())
    }

    @Test
    fun `sin la alerta en la cola la cancelacion se guarda y al llegar se quita`() = runBlocking {
        val dao = DaoEnMemoria()
        val cola = ColaCancelacionesRoom(dao) { ahora }

        cola.encolar(solicitud())
        assertEquals(1, cola.pendientes().size)

        cola.quitar(alertaId)
        assertTrue(dao.filas.isEmpty())
    }

    @Test
    fun `quitar limpia tambien las cancelaciones guardadas con la llave anterior`() = runBlocking {
        val dao = DaoEnMemoria()
        dao.reemplazar(fila(alertaId, "CANCELACION", null))
        dao.reemplazar(fila("otra-alerta", "ALERTA_SOS", "SMS"))
        val cola = ColaCancelacionesRoom(dao) { ahora }

        cola.quitar(alertaId)
        cola.quitar("otra-alerta")

        assertNull(dao.filas[alertaId])
        assertNotNull(dao.filas["otra-alerta"])
    }
}
