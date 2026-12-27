package tv.citylink.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

object ApkInstaller {
    fun permissionIntent(context: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    /** Серверный клиент повторяет установку после выдачи разрешения из настроек. */
    suspend fun install(context: Context, apk: File) {
        val app = context.applicationContext
        try {
            if (!app.packageManager.canRequestPackageInstalls()) {
                app.startActivity(permissionIntent(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Toast.makeText(app, "Разрешите установку из этого приложения и повторите", Toast.LENGTH_LONG).show()
                return
            }
            commit(app, apk)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Toast.makeText(app, "Установка не удалась", Toast.LENGTH_LONG).show()
        }
    }

    /** Запись большого APK и fsync не должны блокировать интерфейс. */
    suspend fun commit(app: Context, apk: File) = withContext(Dispatchers.IO) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("citylinktv.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                    session.fsync(out)
                }
                currentCoroutineContext().ensureActive()
                val status = Intent(app, InstallStatusReceiver::class.java)
                // PackageInstaller сам добавляет EXTRA_STATUS и системный Intent подтверждения.
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val pi = PendingIntent.getBroadcast(app, id, status, PendingIntent.FLAG_UPDATE_CURRENT or flags)
                session.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}

/** Явный, закрытый для других приложений получатель переживёт пересоздание процесса. */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    val launched = runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    if (launched.isSuccess) return
                }
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> return
        }
        Toast.makeText(context, "Не удалось установить обновление", Toast.LENGTH_LONG).show()
    }
}
