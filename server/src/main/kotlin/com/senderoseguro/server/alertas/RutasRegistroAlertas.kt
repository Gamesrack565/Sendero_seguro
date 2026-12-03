package com.senderoseguro.server.alertas

import com.senderoseguro.server.plataforma.AUTH_JWT
import com.senderoseguro.server.plataforma.ApiException
import com.senderoseguro.server.plataforma.Rol
import com.senderoseguro.server.plataforma.ipCliente
import com.senderoseguro.server.plataforma.usuarioActual
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * P4: `POST /alertas` con el token de quien la envía (integrante o coordinador). Responde 201 la primera vez y
 * 200 en un reenvío, con el folio. La dispersión corre después sin que la app espere. También
 * `POST /alertas/{id}/ubicaciones` y `POST /malla/relevos`.
 */
fun Route.rutasRegistroAlertas(registro: RegistroAlertas, ubicaciones: UbicacionesAlerta, descripcion: DescripcionAlerta) {
    authenticate(AUTH_JWT) {
        post("/alertas") {
            val u = call.usuarioActual()
            if (u.rol != Rol.INTEGRANTE && u.rol != Rol.COORDINADOR) {
                throw ApiException(HttpStatusCode.Forbidden, "SIN_PERMISO", "Solo la comunidad envía alertas")
            }
            val entrada = call.receive<AlertaNueva>()
            val ip = call.ipCliente()
            val r = withContext(Dispatchers.IO) { registro.registrar(u.usuarioId, u.dispositivoId, entrada, ip) }
            call.respond(if (r.nueva) HttpStatusCode.Created else HttpStatusCode.OK, r.respuesta())
        }

        // P6: lecturas de ubicación mientras la alerta sigue activa. Solo quien la envió.
        post("/alertas/{id}/ubicaciones") {
            val u = call.usuarioActual()
            val lote = runCatching { call.receive<LoteUbicaciones>() }
                .getOrElse { throw ApiException(HttpStatusCode.BadRequest, "VALIDACION", "Cuerpo inválido: falta lecturas") }
            val r = withContext(Dispatchers.IO) { ubicaciones.agregar(u.usuarioId, call.parameters["id"].orEmpty(), lote) }
            call.respond(r)
        }

        // A-06: relato y tipo que se agregan después del envío. Solo quien la envió y mientras sigue activa.
        patch("/alertas/{id}") {
            val u = call.usuarioActual()
            val cuerpo = runCatching { call.receive<DescripcionNueva>() }
                .getOrElse { throw ApiException(HttpStatusCode.BadRequest, "VALIDACION", "Cuerpo inválido") }
            val r = withContext(Dispatchers.IO) { descripcion.actualizar(u.usuarioId, call.parameters["id"].orEmpty(), cuerpo) }
            call.respond(r)
        }

        // RF-14 y A-01: el teléfono con internet entrega lo que recibió por la malla. Cualquier cuenta con sesión.
        post("/malla/relevos") {
            val u = call.usuarioActual()
            val relevo = call.receive<RelevoMalla>()
            val ip = call.ipCliente()
            val r = withContext(Dispatchers.IO) { registro.registrarRelevo(u.usuarioId, relevo, ip) }
            call.respond(if (r.nueva) HttpStatusCode.Created else HttpStatusCode.OK, r.respuesta())
        }
    }
}
