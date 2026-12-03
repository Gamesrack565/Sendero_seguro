package com.escom.sendero_seguro.emergencias

import android.content.Context
import android.util.Log
import com.escom.sendero_seguro.BuildConfig
import com.escom.sendero_seguro.SenderoApp
import com.escom.sendero_seguro.identidad.puertos.ClavesConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Un acuse del modo operador que todavía no llega al servidor (A-14, CU-24, RF-15). */
data class AcusePendiente(
    val id: String,
    val idCortoAlerta: String,
    val idCortoUsuario: String,
    val activadaEn: String,
    val acusadaEn: String,
    val alertaId: String?,
    val folio: String,
    val expiraEnMs: Long,
)

/**
 * Acuses del operador hechos sin señal. Al tocar «Acusar y acudir» el acuse sale por la malla y además se guarda
 * aquí; al volver internet se manda a `/sync/lote` como elemento ACUSE con los ids cortos del paquete y la hora real
 * del acuse (así la meta de 2 minutos de RNF4 se mide con la hora del teléfono). Vigencia de 2 horas (E3, cola_alerta).
 */
object AcusesOperador {
    private const val TAG = "ACUSE_OPERADOR"
    private const val PREFS = "acuses_operador"
    private const val CLAVE = "pendientes"
    private const val VIGENCIA_MS = 2 * 60 * 60 * 1000L
    private val candado = Mutex()
    private val http by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build() }

    private val _pendientes = MutableStateFlow<List<AcusePendiente>>(emptyList())
    val pendientes: StateFlow<List<AcusePendiente>> = _pendientes.asStateFlow()

    fun cargar(context: Context) {
        _pendientes.value = leer(context).filter { it.expiraEnMs > System.currentTimeMillis() }
    }

    /** Guarda el acuse del paquete recibido por la malla. Devuelve false si el paquete no trae los ids cortos. */
    fun encolar(context: Context, paquete: PaqueteMalla, acusadaEnMs: Long = System.currentTimeMillis()): Boolean {
        val nuevo = desdePaquete(paquete, acusadaEnMs) ?: return false
        val lista = leer(context).filterNot { it.idCortoAlerta == nuevo.idCortoAlerta } + nuevo
        guardar(context, lista)
        return true
    }

    /**
     * Manda los acuses pendientes. Se quitan los aceptados, los duplicados y los rechazados definitivos; los
     * rechazados temporales (la alerta aún no llega al servidor) se quedan hasta que venzan.
     * Devuelve cuántos llegaron.
     */
    suspend fun sincronizar(context: Context): Int = withContext(Dispatchers.IO) {
        candado.withLock {
            val vigentes = leer(context).filter { it.expiraEnMs > System.currentTimeMillis() }
            if (vigentes.isEmpty()) { guardar(context, vigentes); return@withLock 0 }
            val app = context.applicationContext as SenderoApp
            val sesion = app.identidad.almacen.leerToken()?.takeIf { it.expiraEnMs > System.currentTimeMillis() }
                ?: return@withLock 0
            val dispositivo = app.identidad.config.leer(ClavesConfig.DISPOSITIVO_ID) ?: return@withLock 0
            val cuerpo = armarLote(dispositivo, vigentes)
            val peticion = Request.Builder()
                .url("${BuildConfig.API_BASE_URL}sync/lote")
                .header("Authorization", "Bearer ${sesion.token}")
                .post(cuerpo.toRequestBody("application/json".toMediaType()))
                .build()
            val respuesta = runCatching {
                http.newCall(peticion).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
            }.getOrNull() ?: return@withLock 0
            val (quitar, llegaron) = interpretar(respuesta)
            quitar.forEach { id -> Log.i(TAG, "Acuse $id resuelto en el servidor") }
            guardar(context, vigentes.filterNot { it.id in quitar })
            llegaron
        }
    }

    /** El acuse del paquete de la malla, o null si el paquete no trae ids cortos válidos. */
    internal fun desdePaquete(paquete: PaqueteMalla, acusadaEnMs: Long): AcusePendiente? {
        val corto = FormatoPaqueteMalla.idCortoAlerta(paquete.alertaId) ?: return null
        val persona = FormatoPaqueteMalla.idCortoUsuario(paquete.emisorId) ?: return null
        return AcusePendiente(
            id = UUID.randomUUID().toString(),
            idCortoAlerta = corto,
            idCortoUsuario = persona,
            activadaEn = Instant.ofEpochMilli(paquete.timestamp).toString(),
            acusadaEn = Instant.ofEpochMilli(acusadaEnMs).toString(),
            alertaId = runCatching { UUID.fromString(paquete.alertaId).toString() }.getOrNull(),
            folio = paquete.folioCorto,
            expiraEnMs = acusadaEnMs + VIGENCIA_MS,
        )
    }

    /** Cuerpo de `/sync/lote` con los acuses como elementos ACUSE (contrato de AcusesSinSenal en el servidor). */
    internal fun armarLote(dispositivoId: String, acuses: List<AcusePendiente>): String {
            val elementos = JSONArray()
            acuses.forEach { a ->
                elementos.put(JSONObject().apply {
                    put("tipo", "ACUSE")
                    put("id", a.id)
                    put("creadoEn", a.acusadaEn)
                    put("datos", JSONObject().apply {
                        put("idCortoAlerta", a.idCortoAlerta)
                        put("idCortoUsuario", a.idCortoUsuario)
                        put("activadaEn", a.activadaEn)
                        put("acusadaEn", a.acusadaEn)
                        a.alertaId?.let { put("alertaId", it) }
                    })
                })
            }
            return JSONObject().put("dispositivoId", dispositivoId).put("elementos", elementos).toString()
    }

    /**
     * Qué acuses se quitan de la cola según la respuesta: aceptados, duplicados y rechazos definitivos.
     * Los rechazos temporales (la alerta todavía no llega al servidor) se conservan.
     */
    internal fun interpretar(respuesta: String): Pair<Set<String>, Int> {
            val resultados = runCatching { JSONObject(respuesta).getJSONArray("resultados") }.getOrNull() ?: return emptySet<String>() to 0
            val quitar = mutableSetOf<String>()
            var llegaron = 0
            for (i in 0 until resultados.length()) {
                val r = resultados.getJSONObject(i)
                val id = r.optString("id")
                when (r.optString("resultado")) {
                    "ACEPTADO", "DUPLICADO" -> { quitar += id; llegaron++ }
                    "RECHAZADO" -> {
                        val temporal = r.optJSONObject("error")?.optJSONObject("detalle")?.optBoolean("temporal", false) ?: false
                        if (!temporal) quitar += id
                    }
                }
            }
            return quitar to llegaron
    }

    private fun leer(context: Context): List<AcusePendiente> {
        val texto = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLAVE, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(texto)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                AcusePendiente(
                    o.getString("id"), o.getString("idCortoAlerta"), o.getString("idCortoUsuario"),
                    o.getString("activadaEn"), o.getString("acusadaEn"), o.optString("alertaId").ifBlank { null },
                    o.optString("folio"), o.getLong("expiraEnMs"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun guardar(context: Context, lista: List<AcusePendiente>) {
        val arr = JSONArray()
        lista.forEach { a ->
            arr.put(JSONObject().apply {
                put("id", a.id); put("idCortoAlerta", a.idCortoAlerta); put("idCortoUsuario", a.idCortoUsuario)
                put("activadaEn", a.activadaEn); put("acusadaEn", a.acusadaEn); put("alertaId", a.alertaId ?: "")
                put("folio", a.folio); put("expiraEnMs", a.expiraEnMs)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CLAVE, arr.toString()).commit()
        _pendientes.value = lista
    }
}
