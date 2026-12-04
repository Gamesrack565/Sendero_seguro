package com.senderoseguro.server.dispersion

import io.ktor.http.HttpHeaders
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/**
 * `GET /enlace/{token}`: ubicación pública para la red de apoyo, sin sesión. La app lo pide como JSON; un navegador
 * (quien abrió el enlace del SMS sin tener la app) se manda a la página de seguimiento de la consola, que pide este
 * mismo JSON.
 */
fun Route.rutasEnlace(enlaces: EnlacesServicio) {
    get("/enlace/{token}") {
        val token = call.parameters["token"].orEmpty()
        val esNavegador = call.request.headers[HttpHeaders.Accept].orEmpty().contains("text/html")
        if (esNavegador && TOKEN.matches(token)) {
            return@get call.respondRedirect("/seguimiento/$token")
        }
        call.respond(enlaces.consultar(token))
    }
}

private val TOKEN = Regex("^[A-Za-z0-9_-]{43}$")
