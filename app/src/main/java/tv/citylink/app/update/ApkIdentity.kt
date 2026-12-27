package tv.citylink.app.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

internal data class ApkIdentity(
    val packageName: String,
    val version: String?,
    val code: Long,
    val signers: Set<String>,
) {
    fun accepts(candidate: ApkIdentity, expectedVersion: String): Boolean =
        candidate.packageName == packageName && candidate.version == expectedVersion && candidate.code > code &&
            signers.isNotEmpty() && candidate.signers == signers
}

@Suppress("DEPRECATION")
private fun PackageInfo.identity(): ApkIdentity {
    val certificates = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
    return ApkIdentity(
        packageName, versionName, PackageInfoCompat.getLongVersionCode(this),
        certificates.orEmpty().map { it.toCharsString() }.toSet(),
    )
}

/** Сравниваем текущих подписантов, а не произвольный сертификат из истории ротации. */
@Suppress("DEPRECATION")
internal fun Context.isOwnUpdate(file: File, expectedVersion: String): Boolean {
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val current = packageManager.getPackageInfo(packageName, flags).identity()
    val candidate = packageManager.getPackageArchiveInfo(file.absolutePath, flags)?.identity() ?: return false
    return current.accepts(candidate, expectedVersion)
}
