package tv.citylink.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.io.File

/**
 * Установка скачанного APK через PackageInstaller. Система сама покажет экран
 * подтверждения (STATUS_PENDING_USER_ACTION → запускаем её intent).
 * Первый раз нужно разрешить «Неизвестные источники» для приложения.
 */
object ApkInstaller {
    private const val ACTION = "tv.citylink.app.INSTALL_STATUS"
    private var registered = false

    fun install(context: Context, apk: File) {
        try {
            installUnsafe(context.applicationContext, apk)
        } catch (e: Exception) {
            // нет экрана «Неизвестные источники» в прошивке, ошибка записи сессии и т.п. — не падаем
            Toast.makeText(context.applicationContext, "Установка не удалась: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun installUnsafe(app: Context, apk: File) {
        if (!app.packageManager.canRequestPackageInstalls()) {
            app.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            Toast.makeText(app, "Разрешите установку из этого приложения и повторите", Toast.LENGTH_LONG).show()
            return
        }
        registerReceiver(app)
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("citylinktv.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(ACTION).setPackage(app.packageName)
            val pi = PendingIntent.getBroadcast(app, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pi.intentSender)
        }
    }

    private fun registerReceiver(app: Context) {
        if (registered) return
        registered = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                        ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    PackageInstaller.STATUS_SUCCESS -> Unit
                    else -> Toast.makeText(
                        ctx,
                        "Установка не удалась: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "?"}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
    }
}
