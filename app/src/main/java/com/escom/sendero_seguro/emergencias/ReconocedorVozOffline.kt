package com.escom.sendero_seguro.emergencias

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.util.concurrent.Executors

/**
 * Voz a texto 100 % en el teléfono con Vosk (modelo vosk-model-small-es-0.42 en assets/model-es).
 * No necesita internet ni paquetes de idioma de Google: lo usa A-06 cuando no hay señal.
 *
 * La primera vez copia el modelo (~58 MB) de los assets al almacenamiento de la app; después solo lo carga.
 * Todas las devoluciones de llamada llegan en el hilo principal.
 */
internal class ReconocedorVozOffline(private val context: Context) {

    companion object {
        private const val TAG = "MODULO2_VOZ_OFFLINE"
        private const val ASSETS_MODELO = "model-es"
        private const val CARPETA_MODELO = "modelo-voz"
        private const val FRECUENCIA_HZ = 16_000f
    }

    private val hiloCarga = Executors.newSingleThreadExecutor()
    private val principal = Handler(Looper.getMainLooper())

    @Volatile private var modelo: Model? = null
    private var servicio: SpeechService? = null
    private var reconocedor: Recognizer? = null
    /** Sube con cada iniciar/detener: descarta un modelo que termina de cargar después de que la persona paró. */
    private var sesion = 0

    /** Copia y carga el modelo en segundo plano para que el dictado empiece sin espera. */
    fun precargar() {
        hiloCarga.execute { cargarModelo() }
    }

    private fun cargarModelo(): Model? {
        modelo?.let { return it }
        return try {
            val ruta = StorageService.sync(context, ASSETS_MODELO, CARPETA_MODELO)
            Model(ruta).also { modelo = it; Log.i(TAG, "Modelo de voz sin internet listo") }
        } catch (e: Throwable) {
            Log.e(TAG, "No se pudo cargar el modelo de voz sin internet", e)
            null
        }
    }

    fun iniciar(onParcial: (String) -> Unit, onFrase: (String) -> Unit, onError: (String) -> Unit) {
        detener()
        val miSesion = ++sesion
        hiloCarga.execute {
            val m = cargarModelo()
            principal.post {
                if (miSesion != sesion) return@post
                if (m == null) {
                    onError("No se pudo preparar la voz sin internet. Puedes escribirlo.")
                    return@post
                }
                try {
                    val rec = Recognizer(m, FRECUENCIA_HZ)
                    reconocedor = rec
                    servicio = SpeechService(rec, FRECUENCIA_HZ).also {
                        it.startListening(object : RecognitionListener {
                            override fun onPartialResult(hypothesis: String?) {
                                texto(hypothesis, "partial")?.let(onParcial)
                            }
                            override fun onResult(hypothesis: String?) {
                                texto(hypothesis, "text")?.let(onFrase)
                            }
                            override fun onFinalResult(hypothesis: String?) {
                                texto(hypothesis, "text")?.let(onFrase)
                            }
                            override fun onError(exception: Exception?) {
                                Log.e(TAG, "Error del reconocedor sin internet", exception)
                                onError("No se pudo usar el micrófono. Puedes escribirlo.")
                            }
                            override fun onTimeout() {}
                        })
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "No se pudo abrir el micrófono para la voz sin internet", e)
                    liberarSesion()
                    onError("No se pudo usar el micrófono. Puedes escribirlo.")
                }
            }
        }
    }

    fun detener() {
        sesion++
        liberarSesion()
    }

    private fun liberarSesion() {
        runCatching { servicio?.stop() }
        runCatching { servicio?.shutdown() }
        servicio = null
        runCatching { reconocedor?.close() }
        reconocedor = null
    }

    private fun texto(json: String?, clave: String): String? =
        json?.let { runCatching { JSONObject(it).optString(clave) }.getOrNull() }?.trim()?.takeIf { it.isNotEmpty() }
}
