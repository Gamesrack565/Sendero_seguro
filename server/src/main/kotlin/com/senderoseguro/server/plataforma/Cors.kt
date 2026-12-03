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
fun origenesPermitidos(config: ApplicationConfig): Set<String> =
    config.propertyOrNull("cors.origenes")?.getString().orEmpty()
        .split(',')
        .map { it.trim().trimEnd('/').lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()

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
