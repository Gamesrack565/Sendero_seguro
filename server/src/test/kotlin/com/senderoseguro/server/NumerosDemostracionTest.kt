package com.senderoseguro.server

import com.senderoseguro.server.avisos.esNumeroDemostracion
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Los números de la demostración nunca llegan al proveedor de SMS. No usa base de datos. */
class NumerosDemostracionTest {
    @Test
    fun `solo el rango 55 0000 0xxx es de demostracion`() {
        assertTrue(esNumeroDemostracion("5500000101"))
        assertTrue(esNumeroDemostracion("+525500000999"))
        assertFalse(esNumeroDemostracion("5510000001"))
        assertFalse(esNumeroDemostracion("5500001000"))
        assertFalse(esNumeroDemostracion("5512345678"))
    }
}
