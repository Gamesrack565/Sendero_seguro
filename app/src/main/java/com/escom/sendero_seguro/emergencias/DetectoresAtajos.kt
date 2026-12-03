package com.escom.sendero_seguro.emergencias

/**
 * Detección de golpe o caída sin dependencias de Android para poder probarla.
 *
 * Se activa por cualquiera de dos caminos:
 *  1. **Golpe fuerte**: una lectura ≥ [umbralGolpeG] (golpear el teléfono, que lo avienten o un impacto al caer),
 *     siempre que el teléfono no viniera ya con sacudidas fuertes (≥ [umbralActividadG]) en los
 *     [ventanaActividadNs] anteriores. Correr o brincar da picos cada ~0.3 s, así que no pasan este filtro;
 *     un golpe aislado sí.
 *  2. **Caída**: caída libre (< [umbralCaidaLibreG]) de al menos [duracionMinimaCaidaLibreNs] seguida de un
 *     impacto ≥ [umbralImpactoG] en el siguiente medio segundo. Detecta caídas desde poca altura cuyo golpe
 *     es menor (cama, pasto).
 *
 * No se espera a que el teléfono quede quieto: la cuenta regresiva de 15 s («¿Estás bien?») es la que permite
 * descartar un falso positivo. Tiempos en nanosegundos (SensorEvent.timestamp).
 */
class DetectorCaidas(
    /** Golpe aislado que basta por sí solo. */
    var umbralGolpeG: Float = UMBRAL_GOLPE_G_POR_DEFECTO,
    /** Impacto que basta si viene después de una caída libre. */
    var umbralImpactoG: Float = UMBRAL_IMPACTO_G_POR_DEFECTO,
    var umbralCaidaLibreG: Float = 0.5f,
    private val duracionMinimaCaidaLibreNs: Long = 80 * MS,
    private val ventanaImpactoNs: Long = 500 * MS,
    /** Sacudidas por encima de esto antes del golpe indican correr o brincar. */
    private val umbralActividadG: Float = 2.0f,
    private val ventanaActividadNs: Long = 700 * MS,
    /** Tras una detección se ignoran lecturas este tiempo (rebotes del teléfono). */
    private val enfriamientoNs: Long = 3_000 * MS
) {
    companion object {
        const val UMBRAL_GOLPE_G_POR_DEFECTO = 3.0f
        const val UMBRAL_IMPACTO_G_POR_DEFECTO = 2.0f
        private const val MS = 1_000_000L
    }

    private var inicioCaidaLibreNs: Long? = null
    private var finCaidaLibreValidaNs: Long? = null
    /** Última lectura con sacudida fuerte que no fue golpe aislado (correr, brincar). */
    private var ultimaActividadNs: Long? = null
    /** Lectura previa por encima del umbral de actividad: un golpe dura varias lecturas a 200 Hz. */
    private var enPicoDesdeNs: Long? = null
    private var ultimaDeteccionNs: Long? = null

    /** Devuelve true cuando esta lectura completa un golpe o una caída. */
    fun procesar(magnitudG: Float, timestampNs: Long): Boolean {
        ultimaDeteccionNs?.let { if (timestampNs - it < enfriamientoNs) return false }

        // Caída libre sostenida.
        if (magnitudG < umbralCaidaLibreG) {
            if (inicioCaidaLibreNs == null) inicioCaidaLibreNs = timestampNs
            enPicoDesdeNs = null
            return false
        }
        inicioCaidaLibreNs?.let { inicio ->
            if (timestampNs - inicio >= duracionMinimaCaidaLibreNs) finCaidaLibreValidaNs = timestampNs
            inicioCaidaLibreNs = null
        }

        // Camino 2: impacto tras caída libre.
        finCaidaLibreValidaNs?.let { fin ->
            if (timestampNs - fin > ventanaImpactoNs) finCaidaLibreValidaNs = null
            else if (magnitudG >= umbralImpactoG) return detectar(timestampNs)
        }

        if (magnitudG < umbralActividadG) {
            // Termina un pico que no llegó a golpe: cuenta como actividad (paso de carrera, brinco).
            enPicoDesdeNs?.let { ultimaActividadNs = timestampNs }
            enPicoDesdeNs = null
            return false
        }

        // Camino 1: golpe fuerte aislado. Las lecturas del mismo pico no cuentan como actividad previa.
        val inicioPico = enPicoDesdeNs ?: timestampNs.also { enPicoDesdeNs = it }
        if (magnitudG >= umbralGolpeG) {
            val actividadPrevia = ultimaActividadNs?.let { inicioPico - it < ventanaActividadNs } == true
            if (!actividadPrevia) return detectar(timestampNs)
        }
        return false
    }

    private fun detectar(timestampNs: Long): Boolean {
        ultimaDeteccionNs = timestampNs
        inicioCaidaLibreNs = null
        finCaidaLibreValidaNs = null
        enPicoDesdeNs = null
        return true
    }

    fun reiniciar() {
        inicioCaidaLibreNs = null
        finCaidaLibreValidaNs = null
        ultimaActividadNs = null
        enPicoDesdeNs = null
        ultimaDeteccionNs = null
    }
}

/**
 * Atajo de 5 presiones del botón de encendido (A-04 / A-12).
 *
 * Android no avisa de las presiones del botón; se cuentan los cambios de pantalla
 * (apagada ↔ encendida), que produce cada presión. Cinco presiones dan cinco cambios.
 */
class ContadorPulsacionesEncendido(
    private val pulsacionesRequeridas: Int = 5,
    /** Las 5 presiones deben ocurrir dentro de esta ventana. */
    private val ventanaMs: Long = 5_000L,
    /** Tras disparar se ignoran presiones este tiempo, para no disparar dos veces seguidas. */
    private val enfriamientoMs: Long = 3_000L
) {
    private val marcas = ArrayDeque<Long>()
    private var ultimoDisparoMs: Long? = null

    /** Registra un cambio de pantalla; devuelve true cuando completa las presiones requeridas. */
    fun registrar(ahoraMs: Long): Boolean {
        ultimoDisparoMs?.let { if (ahoraMs - it < enfriamientoMs) return false }
        marcas.addLast(ahoraMs)
        while (marcas.isNotEmpty() && ahoraMs - marcas.first() > ventanaMs) marcas.removeFirst()
        if (marcas.size >= pulsacionesRequeridas) {
            marcas.clear()
            ultimoDisparoMs = ahoraMs
            return true
        }
        return false
    }

    fun reiniciar() {
        marcas.clear()
    }
}
