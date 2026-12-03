package com.senderoseguro.server

import com.senderoseguro.server.plataforma.configurarCors
import com.senderoseguro.server.plataforma.configurarErrores
import com.senderoseguro.server.plataforma.configurarSerializacion
import com.senderoseguro.server.plataforma.origenesPermitidos
import com.senderoseguro.server.plataforma.rutasSalud
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CorsTest {

    private val consola = "http://localhost:5173"

    private fun ApplicationTestBuilder.montar() {
        application {
            configurarSerializacion()
            configurarCors(origenesPermitidos(MapApplicationConfig("cors.origenes" to " $consola/ , https://gamesrack565.github.io")))
            configurarErrores()
            routing { route("/api/v1") { rutasSalud { true } } }
        }
    }

    @Test
    fun `lee los origenes separados por comas sin espacios ni diagonal final`() {
        val origenes = origenesPermitidos(MapApplicationConfig("cors.origenes" to " http://localhost:5173/ ,, HTTPS://Gamesrack565.github.io "))
        assertEquals(setOf("http://localhost:5173", "https://gamesrack565.github.io"), origenes)
    }

    @Test
    fun `la direccion publica del propio servidor siempre se permite`() {
        val origenes = origenesPermitidos(MapApplicationConfig(
            "cors.origenes" to "https://gamesrack565.github.io",
            "avisos.urlEnlace" to "https://Sendero-Seguro.azurewebsites.net/api/v1/enlace",
        ))
        assertEquals(setOf("https://gamesrack565.github.io", "https://sendero-seguro.azurewebsites.net"), origenes)
        // Sin lista no hay CORS: no se agrega nada.
        assertEquals(emptySet(), origenesPermitidos(MapApplicationConfig("avisos.urlEnlace" to "http://localhost:8080/api/v1/enlace")))
    }

    @Test
    fun `la consola web permitida recibe el encabezado de CORS`() = testApplication {
        montar()
        val r = client.get("/api/v1/salud") { header(HttpHeaders.Origin, consola) }
        assertEquals(HttpStatusCode.OK, r.status)
        assertEquals(consola, r.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun `la consulta previa del navegador acepta Authorization y PATCH`() = testApplication {
        montar()
        val r = client.options("/api/v1/salud") {
            header(HttpHeaders.Origin, consola)
            header(HttpHeaders.AccessControlRequestMethod, "PATCH")
            header(HttpHeaders.AccessControlRequestHeaders, "authorization,content-type")
        }
        assertEquals(HttpStatusCode.OK, r.status)
        assertEquals(consola, r.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun `una pagina que no esta en la lista no recibe permiso`() = testApplication {
        montar()
        val r = client.get("/api/v1/salud") { header(HttpHeaders.Origin, "https://pagina-cualquiera.com") }
        assertNull(r.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun `la app y los scripts sin Origin siguen igual`() = testApplication {
        montar()
        val r = client.get("/api/v1/salud")
        assertEquals(HttpStatusCode.OK, r.status)
        assertNull(r.headers[HttpHeaders.AccessControlAllowOrigin])
    }
}
