package com.escom.sendero_seguro.emergencias

import com.escom.sendero_seguro.reportes.TipoReporteDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClasificadorIA1Test {

    private fun tipoDe(relato: String) = ClasificadorIA1.clasificar(relato).let { if (it.superaUmbral) it.codigoTipo else "GENERICA" }

    @Test
    fun reconoceCadaTipoDelCatalogo() {
        assertEquals("PERSONA_SOSPECHOSA", tipoDe("Un hombre con sudadera gris me viene siguiendo desde el metro"))
        assertEquals("ASALTO_ROBO", tipoDe("Me asaltaron y me quitaron el celular con una navaja"))
        assertEquals("AGRESION_FISICA", tipoDe("Un tipo me está golpeando y me empujó"))
        assertEquals("EMERGENCIA_MEDICA", tipoDe("Mi amiga se desmayó y no puede respirar, necesitamos ambulancia"))
        assertEquals("ACOSO", tipoDe("Un señor me está acosando y me tocó en el camión"))
        assertEquals("INTENTO_PRIVACION", tipoDe("Me quieren subir a una camioneta a la fuerza"))
        assertEquals("EXTORSION_AMENAZA", tipoDe("Me llegan mensajes con amenazas, me piden un depósito"))
    }

    @Test
    fun yaNoConfundePalabrasDentroDeOtras() {
        // «alarma» contiene «arma» y «despegó» contiene «pego»: antes daban asalto y agresión.
        assertEquals("GENERICA", tipoDe("Sonó la alarma del edificio y el avión despegó"))
    }

    @Test
    fun relatoSinPistasQuedaComoGenerica() {
        val r = ClasificadorIA1.clasificar("No sé qué pasa, tengo miedo")
        assertFalse(r.superaUmbral)
        assertEquals("Genérica", r.nombreTipoSugerido)
    }

    @Test
    fun extraeDondeQuienYCuando() {
        val r = ClasificadorIA1.clasificar(
            "Un hombre con sudadera gris me viene siguiendo desde hace 10 minutos sobre Wilfrido Massieu"
        )
        assertEquals("PERSONA_SOSPECHOSA", r.codigoTipo)
        assertEquals("Wilfrido Massieu", r.donde)
        assertTrue(r.quien, r.quien.startsWith("Un hombre con sudadera gris"))
        assertEquals("Hace 10 minutos", r.cuando)
    }

    @Test
    fun sinDatosUsaValoresPorDefecto() {
        val r = ClasificadorIA1.clasificar("Me robaron")
        assertEquals("Ubicación GNSS actual", r.donde)
        assertEquals("En este momento", r.cuando)
    }

    @Test
    fun resuelveElIdContraElCatalogoDescargado() {
        val catalogo = listOf(
            TipoReporteDto(1, "GENERICA", "Genérica", "ALERTA", esGenerica = true),
            TipoReporteDto(13, "ASALTO_ROBO", "Asalto o robo", "AMBOS", categoria = "FISICO")
        )
        val r = ClasificadorIA1.clasificar("Me asaltaron con pistola").resolverConCatalogo(catalogo)
        assertEquals(13, r.tipoSugeridoId)
        // Un tipo que no está en el catálogo activo no se sugiere.
        val fuera = ClasificadorIA1.clasificar("Me están acosando").resolverConCatalogo(catalogo)
        assertFalse(fuera.superaUmbral)
    }
}
