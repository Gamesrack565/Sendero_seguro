package com.escom.sendero_seguro.notificaciones

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import com.escom.sendero_seguro.BuildConfig
import com.escom.sendero_seguro.MainActivity
import com.escom.sendero_seguro.R
import com.escom.sendero_seguro.SenderoApp
import com.escom.sendero_seguro.identidad.puertos.ClavesConfig
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Push con Firebase Cloud Messaging (RF-9, A-13).
 *
 * El servidor manda push a la cuenta que tiene un teléfono con token (`PUT /dispositivos/{id}/push`); sin token,
 * el aviso sale por SMS. La app registra el token al iniciar sesión y cada vez que Firebase lo cambia.
 */
object RegistroPush {
    private const val TAG = "PUSH"
    private const val PREFS = "push"
    private const val CLAVE_ENVIADO = "token_enviado"
    private val http by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build() }

    /** Pide el token a Firebase y lo registra en el servidor si cambió. Sin sesión no hace nada. */
    suspend fun registrar(context: Context, forzar: Boolean = false) {
        val token = runCatching { tokenFirebase() }.getOrNull() ?: return
        enviar(context, token, forzar)
    }

    // Al abrir la app lo piden a la vez SenderoApp, la navegación y Firebase: se manda una sola vez.
    private val candado = Mutex()

    suspend fun enviar(context: Context, token: String, forzar: Boolean = false) = withContext(Dispatchers.IO) { candado.withLock {
        val app = context.applicationContext as SenderoApp
        val sesion = app.identidad.almacen.leerToken()?.takeIf { it.expiraEnMs > System.currentTimeMillis() } ?: return@withLock
        val dispositivo = app.identidad.config.leer(ClavesConfig.DISPOSITIVO_ID) ?: return@withLock
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val clave = "$dispositivo|$token"
        if (!forzar && prefs.getString(CLAVE_ENVIADO, null) == clave) return@withLock
        val cuerpo = JSONObject().put("fcmToken", token).toString().toRequestBody("application/json".toMediaType())
        val peticion = Request.Builder()
            .url("${BuildConfig.API_BASE_URL}dispositivos/$dispositivo/push")
            .header("Authorization", "Bearer ${sesion.token}")
            .put(cuerpo)
            .build()
        runCatching { http.newCall(peticion).execute().use { r -> r.isSuccessful } }
            .onSuccess { ok ->
                if (ok) { prefs.edit().putString(CLAVE_ENVIADO, clave).apply(); Log.i(TAG, "Token de push registrado en el servidor") }
                else Log.w(TAG, "El servidor no aceptó el token")
            }
            .onFailure { Log.i(TAG, "Sin red para registrar el token; se reintenta al volver a abrir la app") }
        Unit
    } }

    /** Al cerrar sesión el token deja de ser de esta cuenta: se olvida para registrarlo con la siguiente. */
    fun olvidar(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(CLAVE_ENVIADO).apply()
    }

    private suspend fun tokenFirebase(): String? = suspendCancellableCoroutine { cont ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { t ->
            cont.resume(if (t.isSuccessful) t.result else null)
        }
    }
}

/**
 * Recibe los push del servidor. Con la app cerrada Android muestra la notificación y, al tocarla, abre la app con
 * los datos del aviso como extras; con la app abierta la notificación se arma aquí con los mismos datos.
 */
class ServicioPush : FirebaseMessagingService() {
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        alcance.launch { RegistroPush.enviar(applicationContext, token) }
    }

    override fun onMessageReceived(mensaje: RemoteMessage) {
        val titulo = mensaje.notification?.title ?: mensaje.data["titulo"] ?: "Sendero Seguro"
        val texto = mensaje.notification?.body ?: mensaje.data["texto"] ?: ""
        Notificaciones.mostrar(applicationContext, titulo, texto, mensaje.data)
        // Aviso sobre una alerta propia (no de la red de apoyo): se actualiza su estado en el teléfono.
        if (mensaje.data["tipo"] != "RED_APOYO") {
            (applicationContext as? SenderoApp)?.emergencias?.alCambiarEstadoEnServidor(mensaje.data["alertaId"])
        }
    }
}

object Notificaciones {
    const val CANAL_AVISOS = "avisos"

    fun crearCanal(context: Context) {
        val nm = context.getSystemService<NotificationManager>() ?: return
        if (nm.getNotificationChannel(CANAL_AVISOS) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CANAL_AVISOS, "Avisos de alertas", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alertas de tu red de apoyo y el seguimiento de tus alertas"
                }
            )
        }
    }

    fun mostrar(context: Context, titulo: String, texto: String, datos: Map<String, String>) {
        crearCanal(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            datos.forEach { (k, v) -> putExtra(k, v) }
        }
        val pendiente = PendingIntent.getActivity(
            context, (datos["alertaId"] ?: titulo).hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CANAL_AVISOS)
            .setSmallIcon(R.drawable.ic_notificacion)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (datos["tipo"] == "RED_APOYO") NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(pendiente)
            .build()
        runCatching { context.getSystemService<NotificationManager>()?.notify((datos["alertaId"] ?: titulo).hashCode(), n) }
    }
}
