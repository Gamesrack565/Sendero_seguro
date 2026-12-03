package com.escom.sendero_seguro.identidad.datos.local

import com.escom.sendero_seguro.core.db.ColaAlertaDao
import com.escom.sendero_seguro.core.db.ColaAlertaEntity
import com.escom.sendero_seguro.core.db.ConfigLocalDao
import com.escom.sendero_seguro.core.db.ConfigLocalEntity
import com.escom.sendero_seguro.core.db.ContactoLocalDao
import com.escom.sendero_seguro.core.db.ContactoLocalEntity
import com.escom.sendero_seguro.identidad.dominio.CancelacionMotivo
import com.escom.sendero_seguro.identidad.dominio.Contacto
import com.escom.sendero_seguro.identidad.dominio.MetodoAutenticacion
import com.escom.sendero_seguro.identidad.dominio.NotificacionCanal
import com.escom.sendero_seguro.identidad.dominio.SolicitudCancelacion
import com.escom.sendero_seguro.identidad.puertos.ClavesConfig
import com.escom.sendero_seguro.identidad.puertos.ColaCancelaciones
import com.escom.sendero_seguro.identidad.puertos.RepositorioConfigLocal
import com.escom.sendero_seguro.identidad.puertos.RepositorioContactosLocal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.time.Instant

class RepositorioConfigRoom(
    private val dao: ConfigLocalDao,
    private val reloj: () -> Long = System::currentTimeMillis
) : RepositorioConfigLocal {
    override suspend fun leer(clave: String): String? = dao.leer(clave)
    override suspend fun escribir(clave: String, valor: String) = dao.escribir(ConfigLocalEntity(clave, valor, reloj()))
    override suspend fun borrar(clave: String) = dao.borrar(clave)
    override fun observarTodo(): Flow<Map<String, String>> =
        dao.observarTodo().map { l -> l.associate { it.clave to it.valor } }
}

/**
 * contacto_local solo guarda lo necesario para el SMS sin conexión (ER-06). Lo que falta
 * por subir se marca con la lista CONTACTOS_PENDIENTES de config_local.
 */
class RepositorioContactosRoom(
    private val dao: ContactoLocalDao,
    private val configDao: ConfigLocalDao
) : RepositorioContactosLocal {

    override fun observar(): Flow<List<Contacto>> =
        combine(dao.observar(), configDao.observarTodo()) { contactos, config ->
            val pendientes = pendientesDe(config.firstOrNull { it.clave == ClavesConfig.CONTACTOS_PENDIENTES }?.valor)
            contactos.map { it.aDominio(it.id in pendientes) }
        }

    override suspend fun listar(): List<Contacto> {
        val pendientes = pendientesDe(configDao.leer(ClavesConfig.CONTACTOS_PENDIENTES))
        return dao.listar().map { it.aDominio(it.id in pendientes) }
    }

    override suspend fun guardar(contacto: Contacto) = dao.guardar(contacto.aEntidad())
    override suspend fun guardarTodos(contactos: List<Contacto>) = dao.guardarTodos(contactos.map { it.aEntidad() })
    override suspend fun reemplazarTodos(contactos: List<Contacto>) = dao.reemplazarTodos(contactos.map { it.aEntidad() })
    override suspend fun eliminar(id: String) = dao.eliminar(id)

    private fun pendientesDe(valor: String?): Set<String> =
        valor?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()

    private fun ContactoLocalEntity.aDominio(pendiente: Boolean) = Contacto(
        id = id, nombre = nombre, telefono = telefono, prioridad = prioridad,
        canalPreferido = if (tieneApp == 1) NotificacionCanal.PUSH else NotificacionCanal.SMS,
        tieneApp = tieneApp == 1, pendienteSincronizar = pendiente
    )

    private fun Contacto.aEntidad() = ContactoLocalEntity(id, nombre, telefono, prioridad, if (tieneApp) 1 else 0)
}

/**
 * Deja la cancelación en cola_alerta para el despachador multicanal (Módulo 2/3).
 *
 * La cancelación tiene su propia fila (`<alertaId>:cancelacion`) para no pisar la alerta que sigue en la cola:
 *  - Si la alerta está en la cola y nunca salió del teléfono (todos los canales fallaron), se borra junto con sus
 *    ubicaciones: el servidor nunca supo de ella y no hay nada que cancelar.
 *  - Si no, la alerta se queda en la cola y la cancelación va aparte. Al volver internet llegan las dos; mientras la
 *    alerta no esté en el servidor, la cancelación se reintenta (responde «no existe») hasta que venza.
 *
 * El paquete va en JSON. El despachador debe cifrarlo y firmarlo antes de mandarlo por malla o SMS (RNF9).
 */
class ColaCancelacionesRoom(
    private val dao: ColaAlertaDao,
    private val reloj: () -> Long = System::currentTimeMillis
) : ColaCancelaciones {

    override suspend fun encolar(solicitud: SolicitudCancelacion) {
        val alerta = dao.buscar(solicitud.alertaId)
        if (alerta != null && alerta.tipoElemento in TIPOS_ALERTA && alerta.ultimoCanal in SIN_SALIR) {
            dao.eliminar(solicitud.alertaId)
            dao.listarPorTipo(TIPO_UBICACION)
                .filter { runCatching { JSONObject(String(it.paquete, Charsets.UTF_8)).optString("alertaIdPadre") }.getOrNull() == solicitud.alertaId }
                .forEach { dao.eliminar(it.alertaId) }
            dao.eliminar(llave(solicitud.alertaId))
            return
        }
        val ahora = reloj()
        dao.reemplazar(
            ColaAlertaEntity(
                alertaId = llave(solicitud.alertaId),
                paquete = aJson(solicitud).toByteArray(Charsets.UTF_8),
                tipoElemento = TIPO,
                ultimoCanal = null,
                reintentos = 0,
                creadoEn = ahora,
                expiraEn = ahora + VIGENCIA_MS
            )
        )
    }

    override suspend fun pendientes(): List<SolicitudCancelacion> {
        dao.borrarVencidos(reloj())
        return dao.listarPorTipo(TIPO).mapNotNull { deJson(String(it.paquete, Charsets.UTF_8)) }
    }

    override suspend fun quitar(alertaId: String) {
        dao.eliminar(llave(alertaId))
        // Filas de versiones anteriores, que usaban el id de la alerta como llave.
        if (dao.buscar(alertaId)?.tipoElemento == TIPO) dao.eliminar(alertaId)
    }

    private fun deJson(texto: String): SolicitudCancelacion? = runCatching {
        val o = JSONObject(texto)
        SolicitudCancelacion(
            alertaId = o.getString("alerta_id"),
            usuarioId = o.optString("usuario_id"),
            dispositivoId = if (o.isNull("dispositivo_id")) null else o.getString("dispositivo_id"),
            motivo = if (o.isNull("motivo")) null else CancelacionMotivo.valueOf(o.getString("motivo")),
            metodo = MetodoAutenticacion.valueOf(o.getString("metodo")),
            exitoso = o.getBoolean("exitoso"),
            intentadoEnMs = Instant.parse(o.getString("intentado_en")).toEpochMilli()
        )
    }.getOrNull()

    private fun aJson(s: SolicitudCancelacion): String = JSONObject()
        .put("alerta_id", s.alertaId)
        .put("usuario_id", s.usuarioId)
        .put("dispositivo_id", s.dispositivoId ?: JSONObject.NULL)
        .put("motivo", s.motivo?.name ?: JSONObject.NULL)
        .put("metodo", s.metodo.name)
        .put("exitoso", s.exitoso)
        .put("intentado_en", Instant.ofEpochMilli(s.intentadoEnMs).toString())
        .toString()

    companion object {
        /** Igual que una alerta en cola: 72 h (diccionario de cola_alerta). */
        const val VIGENCIA_MS = 72L * 60 * 60 * 1000
        const val TIPO = "CANCELACION"
        private const val TIPO_UBICACION = "TELEMETRIA"
        /** ALERTA_SOS es como la guarda el Módulo 2 (GestorColaSincronizacion); ALERTA, versiones anteriores. */
        private val TIPOS_ALERTA = setOf("ALERTA_SOS", "ALERTA")
        /** La alerta se encoló porque fallaron internet, la malla y el SMS: no salió del teléfono. */
        private val SIN_SALIR = setOf(null, "FALLO_TOTAL")

        fun llave(alertaId: String) = "$alertaId:cancelacion"
    }
}
