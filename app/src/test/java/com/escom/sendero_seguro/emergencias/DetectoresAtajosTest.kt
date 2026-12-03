package com.escom.sendero_seguro.emergencias

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectoresAtajosTest {

    private val ms = 1_000_000L // ns por ms

    /** Lecturas cada 5 ms (200 Hz); devuelve cuántas veces detectó golpe o caída. */
    private fun DetectorCaidas.simular(lecturas: List<Float>, inicioMs: Long = 0L): Int =
        lecturas.withIndex().count { (i, g) -> procesar(g, (inicioMs + i * 5L) * ms) }

    private fun repetir(g: Float, msDuracion: Int) = List(msDuracion / 5) { g }

    /** Golpe de ~10 ms con subida y bajada, como lo ve el acelerómetro. */
    private fun golpe(picoG: Float) = listOf(1.5f, picoG, picoG * 0.8f, 1.6f)

    @Test
    fun golpearElTelefonoQuietoLoActiva() {
        assertEquals(1, DetectorCaidas().simular(repetir(1f, 500) + golpe(3.4f) + repetir(1f, 500)))
    }

    @Test
    fun golpeDebilNoLoActiva() {
        assertEquals(0, DetectorCaidas().simular(repetir(1f, 500) + golpe(2.6f) + repetir(1f, 500)))
    }

    @Test
    fun caidaDesdePocaAlturaConImpactoMenorLoActiva() {
        // Caída libre de 200 ms (≈20 cm) a la cama: impacto de solo 2.2 g.
        val lecturas = repetir(1f, 300) + repetir(0.1f, 200) + listOf(2.2f, 1.4f) + repetir(1f, 500)
        assertEquals(1, DetectorCaidas().simular(lecturas))
    }

    @Test
    fun caminarNoLoActiva() {
        val paso = repetir(1f, 450) + listOf(1.4f, 1.7f, 1.9f, 1.6f, 1.2f) + repetir(0.8f, 50)
        assertEquals(0, DetectorCaidas().simular(List(40) { paso }.flatten()))
    }

    @Test
    fun correrConPicosRepetidosNoLoActivaDespuesDelPrimerPaso() {
        // Ya corriendo (picos de 2.5 g), un paso más fuerte de 3.2 g no dispara: hay actividad previa.
        val paso = repetir(1f, 250) + golpe(2.5f) + repetir(0.7f, 30)
        val pasoFuerte = repetir(1f, 250) + golpe(3.2f) + repetir(0.7f, 30)
        val correr = List(10) { paso }.flatten() + pasoFuerte + List(10) { paso }.flatten()
        assertEquals(0, DetectorCaidas().simular(correr))
    }

    @Test
    fun bajonCortoDeLaManoNoCuentaComoCaidaLibre() {
        val lecturas = repetir(1f, 300) + repetir(0.3f, 40) + listOf(2.2f, 1.4f) + repetir(1f, 500)
        assertEquals(0, DetectorCaidas().simular(lecturas))
    }

    @Test
    fun rebotesDelMismoGolpeNoActivanDosVeces() {
        val d = DetectorCaidas()
        val lecturas = repetir(1f, 300) + golpe(4f) + repetir(1f, 100) + golpe(3.5f) + repetir(1f, 200) + golpe(3.2f)
        assertEquals(1, d.simular(lecturas))
        // Pasado el enfriamiento (3 s) otro golpe vuelve a activarlo.
        assertEquals(1, d.simular(repetir(1f, 800) + golpe(3.4f), inicioMs = 10_000L))
    }

    @Test
    fun cincoPresionesEnLaVentanaDisparan() {
        val c = ContadorPulsacionesEncendido()
        val disparos = listOf(0L, 400L, 800L, 1_200L, 1_600L).count { c.registrar(it) }
        assertEquals(1, disparos)
    }

    @Test
    fun cuatroPresionesNoDisparan() {
        val c = ContadorPulsacionesEncendido()
        assertFalse(listOf(0L, 400L, 800L, 1_200L).any { c.registrar(it) })
    }

    @Test
    fun presionesEspaciadasFueraDeLaVentanaNoDisparan() {
        val c = ContadorPulsacionesEncendido()
        // Encender y apagar la pantalla en el uso normal: cambios separados por varios segundos.
        assertFalse(listOf(0L, 2_000L, 4_000L, 6_000L, 8_000L, 10_000L).any { c.registrar(it) })
    }

    @Test
    fun noDisparaDosVecesSeguidas() {
        val c = ContadorPulsacionesEncendido()
        val tiempos = (0 until 10).map { it * 300L }
        assertEquals(1, tiempos.count { c.registrar(it) })
        assertTrue((0 until 5).map { 10_000L + it * 300L }.any { c.registrar(it) })
    }
}
