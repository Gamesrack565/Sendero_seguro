package com.senderoseguro.server.plataforma

import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.content.CachingOptions
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.cachingheaders.CachingHeaders
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.deflate
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.compression.matchContentType
import io.ktor.server.plugins.compression.minimumSize
import io.ktor.server.request.path

/**
 * Entrega de la consola y de las respuestas de texto (pruebas de rendimiento del P4).
 *
 * - Compresión gzip/deflate de JavaScript, CSS, HTML, JSON y SVG desde 1 KiB. Los paquetes de mapa (.mbtiles) y
 *   las fotos ya vienen comprimidos y no se tocan.
 * - Los archivos de `/assets/` llevan un hash en el nombre: cambian de nombre con cada versión, así que el
 *   navegador puede guardarlos un año. `index.html` y `sw.js` no se cachean para que la consola se actualice.
 */
fun Application.configurarEntregaConsola() {
    install(Compression) {
        gzip {
            priority = 1.0
            minimumSize(1024)
            matchContentType(TEXTO, JAVASCRIPT, ContentType.Application.Json, ContentType.Image.SVG, MANIFIESTO)
        }
        deflate {
            priority = 0.5
            minimumSize(1024)
            matchContentType(TEXTO, JAVASCRIPT, ContentType.Application.Json, ContentType.Image.SVG, MANIFIESTO)
        }
    }
    install(CachingHeaders) {
        options { call, contenido ->
            val ruta = call.request.path()
            when {
                ruta.startsWith("/assets/") -> CachingOptions(CacheControl.MaxAge(maxAgeSeconds = 31_536_000, visibility = CacheControl.Visibility.Public))
                ruta == "/sw.js" || contenido.contentType?.withoutParameters() == ContentType.Text.Html -> CachingOptions(CacheControl.NoCache(null))
                else -> null
            }
        }
    }
}

private val TEXTO = ContentType.Text.Any
private val JAVASCRIPT = ContentType.Application.JavaScript
private val MANIFIESTO = ContentType("application", "manifest+json")
