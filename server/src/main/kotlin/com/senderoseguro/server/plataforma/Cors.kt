package com.senderoseguro.server.plataforma

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.config.ApplicationConfig
import io.ktor.server.plugins.cors.routing.CORS

/**
 * CORS para la consola web (W-01 a W-10): el navegador solo deja que una página llame a la API si el
 * servidor dice que esa página está permitida. Solo afecta a navegadores; la app Android, los scripts y la
 * pasarela de SMS no mandan `Origin` y siguen igual. El WebSocket `/ws/consola` no usa CORS (va con ?token=).
 *
 * Los orígenes vienen de `cors.origenes` (CORS_ORIGENES): "esquema://host[:puerto]" separados por comas,
 * sin la ruta (GitHub Pages es https://usuario.github.io aunque la página viva en /repositorio/).
 */
fun origenesPermitidos(config: ApplicationConfig): Set<String> {
    val lista = config.propertyOrNull("cors.origenes")?.getString().orEmpty()
        .split(',')
        .map { it.trim().trimEnd('/').lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()
    if (lista.isEmpty()) return lista
    // La consola que entrega este mismo servidor en «/» también manda Origin (scripts type=module, fetch). Detrás
    // del proxy de Azure el servidor no se reconoce como «mismo origen», así que su dirección pública
    // (la de avisos.urlEnlace) se permite siempre.
    val propio = config.propertyOrNull("avisos.urlEnlace")?.getString()?.let(::origenDe)
    return if (propio != null) lista + propio else lista
}

/** «https://host[:puerto]» de una URL, en minúsculas; nulo si no es http o https. */
internal fun origenDe(url: String): String? {
    val u = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return null
    val esquema = u.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return null
    val host = u.host?.lowercase() ?: return null
    return if (u.port == -1) "$esquema://$host" else "$esquema://$host:${u.port}"
}

fun Application.configurarCors(origenes: Set<String>) {
    if (origenes.isEmpty()) return
    install(CORS) {
        allowOrigins { it.trimEnd('/').lowercase() in origenes }
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Options)
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.IfNoneMatch)
        allowNonSimpleContentTypes = true
        // La exportación (CSV/PDF) manda el nombre del archivo en este encabezado.
        exposeHeader(HttpHeaders.ContentDisposition)
        exposeHeader(HttpHeaders.ETag)
        maxAgeInSeconds = 600
    }
}
