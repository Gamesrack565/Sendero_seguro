package com.escom.sendero_seguro.emergencias

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Cuando la cuenta regresiva arranca sin que la persona esté viendo la app (caída, 5 presiones del botón de
 * encendido o palabra clave), se avisa con vibración y una notificación de pantalla completa que abre A-05
 * o la vista de caída, también sobre la pantalla de bloqueo.
 */
internal object AvisoCuentaRegresiva {
    private const val TAG = "MODULO2_AVISO_CUENTA"
    private const val CANAL = "CanalCuentaRegresivaSendero"
    private const val ID = 2003
    const val EXTRA_ABRIR_ALERTA = "sendero_abrir_alerta"

    fun mostrar(context: Context, detonador: TipoDetonador, segundos: Int) {
        vibrar(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val abrir = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ?.putExtra(EXTRA_ABRIR_ALERTA, true)
            ?: return
        val pendiente = PendingIntent.getActivity(
            context, ID, abrir, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CANAL, "Cuenta regresiva de alerta", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Avisa que una alerta está por enviarse para que puedas cancelarla."
                }
            )
        }

        val (titulo, texto) = when (detonador) {
            TipoDetonador.CAIDA_IMPACTO -> "Detectamos una caída" to "¿Estás bien? La alerta se envía en $segundos s si no respondes."
            TipoDetonador.ATAJO_FISICO -> "Alerta por botón de encendido" to "Se envía en $segundos s. Abre para cancelar o elegir qué pasa."
            else -> "Alerta por enviarse" to "Se envía en $segundos s. Abre para cancelar o elegir qué pasa."
        }
        val notificacion = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendiente)
            .setFullScreenIntent(pendiente, true)
            .setAutoCancel(true)
            .setTimeoutAfter((segundos + 5) * 1000L)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID, notificacion)
        } catch (e: SecurityException) {
            Log.w(TAG, "No se pudo mostrar el aviso de cuenta regresiva", e)
        }
    }

    fun ocultar(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID)
    }

    private fun vibrar(context: Context) {
        try {
            val vibrador = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            val patron = longArrayOf(0, 400, 200, 400, 200, 400)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrador.vibrate(VibrationEffect.createWaveform(patron, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrador.vibrate(patron, -1)
            }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo vibrar", e)
        }
    }
}
